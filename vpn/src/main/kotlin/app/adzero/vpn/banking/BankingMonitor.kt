package app.adzero.vpn.banking

import android.content.Context
import android.os.SystemClock
import app.adzero.data.NetworkUsage
import app.adzero.data.SettingsRepository
import app.adzero.vpn.screenOn
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update

/**
 * Watches for the user's banking apps while a protection session runs. Reads usage events once a second, and only
 * while Banking Mode is on with an app picked, Usage access is granted and the screen is on (or a pause has to end).
 */
class BankingMonitor @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val usage: NetworkUsage,
) {
    private data class Config(val enabled: Boolean, val packages: Set<String>, val graceMs: Long)

    private val resumes = MutableStateFlow(0)

    /** Ends the current pause; that app is ignored until another one has been in front. */
    internal fun resumeNow() = resumes.update { it + 1 }

    /**
     * The package the tunnel must be down for, or null for "run the tunnel". The first value arrives before any
     * tunnel is built.
     *
     * @param lockdown whether Android blocks connections without the VPN.
     * @param onCapped called with the package when a pause ended because it lasted too long.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    internal fun pausedFor(lockdown: () -> Boolean, onCapped: (String) -> Unit): Flow<String?> = flow {
        val policy = BankingPolicy()
        val front = ForegroundApp(context)
        var resumesSeen = resumes.value
        val config = settings.settings.map { Config(it.bankingEnabled, it.bankingPackages, it.bankingGraceSeconds * 1_000L) }.distinctUntilChanged()
        val decisions = combine(config, screenOn(context), resumes, ::Triple).transformLatest { (c, screen, asked) ->
            if (asked != resumesSeen) {
                resumesSeen = asked
                policy.resumeNow(SystemClock.elapsedRealtime())
            }
            while (true) {
                val wanted = c.enabled && c.packages.isNotEmpty()
                val access = wanted && usage.hasAccess()
                // Asked every time, not only with a banking app open: this is also what keeps the screen's warning current.
                val locked = lockdown()
                val app = if (access && screen) front.read() else null
                val now = SystemClock.elapsedRealtime()
                emit(policy.decide(BankingInput(wanted, c.packages, access, locked, app, c.graceMs, now)))
                policy.takeCapped()?.let(onCapped)
                // Nothing can change until the settings or the screen do, and both restart this block.
                if (policy.paused == null && (!c.enabled || !screen)) break
                delay(if (access) POLL_MS else NO_ACCESS_POLL_MS)
            }
        }
        decisions.distinctUntilChanged().collect { emit(it) }
    }.flowOn(Dispatchers.Default)

    private companion object {
        const val POLL_MS = 1_000L
        const val NO_ACCESS_POLL_MS = 5_000L
    }
}
