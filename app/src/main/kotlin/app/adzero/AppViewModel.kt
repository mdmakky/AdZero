package app.adzero

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.adzero.data.InstalledApps
import app.adzero.data.Settings
import app.adzero.data.SettingsRepository
import app.adzero.data.ThemeMode
import app.adzero.engine.DnsProvider
import app.adzero.vpn.Protection
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class AppViewModel @Inject constructor(
    private val repository: SettingsRepository,
    private val protection: Protection,
    private val apps: InstalledApps,
) : ViewModel() {
    val protectionStatus = protection.status


    init {
        viewModelScope.launch { protection.restore() }
    }

    /** Null until settings have been read from disk. */
    val settings: StateFlow<Settings?> =
        repository.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun completeOnboarding() {
        viewModelScope.launch { repository.completeOnboarding() }
    }

    fun startProtection() = protection.start()

    fun stopProtection() = protection.stop()

    fun retryProtection() = protection.retry()

    /**
     * Android tells a running app nothing about changes to its VPN settings, and the app list is only watched while
     * protection runs: read both again whenever the user comes back.
     */
    fun onResume() {
        protection.rereadVpnSettings()
        apps.refresh()
    }

    fun setDnsProvider(provider: DnsProvider) {
        viewModelScope.launch { repository.setDnsProvider(provider) }
    }

    fun setKillSwitch(enabled: Boolean) {
        viewModelScope.launch { repository.setKillSwitchEnabled(enabled) }
    }

    fun setLiveSpeed(enabled: Boolean) {
        viewModelScope.launch { repository.setLiveSpeed(enabled) }
    }

    val speed = protection.speed

    fun setLogActivity(enabled: Boolean) {
        viewModelScope.launch { repository.setLogActivity(enabled) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { repository.setThemeMode(mode) }
    }
}
