package app.adzero.data

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.transformLatest

/** Ads allowed for [packageName] until [until] (wall clock). [uid] is null while the package is not installed. */
data class ActiveAllowance(val packageName: String, val uid: Int?, val until: Long)

/**
 * Temporary per-app ad allowances (M4). Stored by package, so one survives a service restart and a
 * reinstall, but never past its end time. They are settings, not logs: "Clear activity" keeps them.
 */
@Singleton
class AllowanceRepository internal constructor(
    private val dao: RewardDao,
    private val apps: InstalledApps,
    private val clock: () -> Long,
) {
    @Inject constructor(dao: RewardDao, apps: InstalledApps) : this(dao, apps, System::currentTimeMillis)

    /** Starts or replaces the app's allowance: it ends [minutes] from now. */
    suspend fun allow(packageName: String, minutes: Int) {
        val now = clock()
        dao.upsertAllowance(AdAllowance(packageName, now + minutes * 60_000L, now))
    }

    suspend fun revoke(packageName: String) = dao.deleteAllowance(packageName)

    /**
     * Allowances not yet ended, soonest end first. Re-emits when one ends (one delay until the next end, no
     * polling), when one changes and when the installed packages change. Ended rows are deleted on the way.
     */
    // ponytail: the delay runs on the monotonic clock, so a wall-clock change shifts expiry until the next emission.
    @OptIn(ExperimentalCoroutinesApi::class)
    val active: Flow<List<ActiveAllowance>> = combine(dao.allowances(0), apps.packages, ::Pair).transformLatest { (rows, packages) ->
        val uids = packages.associate { it.packageName to it.uid }
        while (true) {
            val now = clock()
            val live = rows.filter { it.until > now }
            emit(live.map { ActiveAllowance(it.packageName, uids[it.packageName], it.until) })
            if (live.size < rows.size) dao.deleteExpiredAllowances(now) // re-emits the rows, so this block restarts
            delay((live.firstOrNull() ?: awaitCancellation()).until - now)
        }
    }.distinctUntilChanged()
}
