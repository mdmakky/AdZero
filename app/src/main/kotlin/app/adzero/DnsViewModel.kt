package app.adzero

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.adzero.data.SettingsRepository
import app.adzero.engine.DnsProtocol
import app.adzero.engine.Resolver
import app.adzero.feature.settings.ResolverCheckState
import app.adzero.vpn.Protection
import app.adzero.vpn.ResolverCheck
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Backs the Encrypted DNS screen. A custom resolver is saved only after a real encrypted lookup succeeded. */
@HiltViewModel
class DnsViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val checker: ResolverCheck,
    protection: Protection,
) : ViewModel() {
    val status = protection.resolvers
    val check = MutableStateFlow<ResolverCheckState>(ResolverCheckState.Idle)

    fun choose(primary: Resolver, fallback: Resolver?) {
        viewModelScope.launch { settings.setResolvers(primary, fallback) }
    }

    fun checkAndUse(protocol: DnsProtocol, address: String, ips: String, asFallback: Boolean) {
        if (check.value == ResolverCheckState.Checking) return
        val parsed = Resolver.parse(protocol, address, ips.split(',').filter(String::isNotBlank))
        val r = parsed.getOrElse {
            check.value = ResolverCheckState.Failed(it.message ?: "Not a valid address")
            return
        }
        check.value = ResolverCheckState.Checking
        viewModelScope.launch {
            // Leaving the screen must not drop a resolver the user asked to save.
            withContext(NonCancellable) {
                checker.check(r).fold(
                    { ok ->
                        val s = settings.settings.first()
                        if (asFallback) settings.setResolvers(s.primary, ok.resolver) else settings.setResolvers(ok.resolver, s.fallback?.takeIf { it != ok.resolver })
                        check.value = ResolverCheckState.Idle
                    },
                    { check.value = ResolverCheckState.Failed(it.message ?: "The check failed") },
                )
            }
        }
    }
}
