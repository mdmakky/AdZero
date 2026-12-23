package app.adzero

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.adzero.data.InstalledApps
import app.adzero.data.NetworkUsage
import app.adzero.data.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** Backs the Banking Mode screen. It only stores choices; the running service acts on them. */
@HiltViewModel
class BankingViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val usage: NetworkUsage,
    private val apps: InstalledApps,
) : ViewModel() {
    val packages = apps.packages
    val usageAccess = MutableStateFlow(usage.hasAccess())

    /** Usage access is granted in Android's settings, and apps come and go, so both are read again on return. */
    fun onReturn() {
        usageAccess.value = usage.hasAccess()
        apps.refresh()
    }

    fun setEnabled(enabled: Boolean) = run { settings.setBankingEnabled(enabled) }
    fun select(packageName: String, selected: Boolean) = run { settings.setBankingApp(packageName, selected) }
    fun setGrace(seconds: Int) = run { settings.setBankingGraceSeconds(seconds) }

    private fun run(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}
