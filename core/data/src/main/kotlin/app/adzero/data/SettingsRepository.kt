package app.adzero.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.adzero.engine.DnsProvider
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class Settings(
    val onboardingComplete: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dnsProvider: DnsProvider = DnsProvider.CLOUDFLARE,
    val logActivity: Boolean = true,
    /** The user turned protection on and has not turned it off; restored after a reboot. */
    val protectionWanted: Boolean = false,
)

@Singleton
class SettingsRepository @Inject constructor(private val store: DataStore<Preferences>) {

    val settings: Flow<Settings> = store.data.map { prefs ->
        Settings(
            onboardingComplete = prefs[ONBOARDING_COMPLETE] ?: false,
            themeMode = ThemeMode.entries.find { it.name == prefs[THEME_MODE] } ?: ThemeMode.SYSTEM,
            dnsProvider = DnsProvider.entries.find { it.name == prefs[DNS_PROVIDER] } ?: DnsProvider.CLOUDFLARE,
            logActivity = prefs[LOG_ACTIVITY] ?: true,
            protectionWanted = prefs[PROTECTION_WANTED] ?: false,
        )
    }

    suspend fun completeOnboarding() {
        store.edit { it[ONBOARDING_COMPLETE] = true }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        store.edit { it[THEME_MODE] = mode.name }
    }

    suspend fun setDnsProvider(provider: DnsProvider) {
        store.edit { it[DNS_PROVIDER] = provider.name }
    }

    suspend fun setLogActivity(enabled: Boolean) {
        store.edit { it[LOG_ACTIVITY] = enabled }
    }

    suspend fun setProtectionWanted(wanted: Boolean) {
        store.edit { it[PROTECTION_WANTED] = wanted }
    }

    internal companion object {
        val ONBOARDING_COMPLETE = booleanPreferencesKey("onboarding_complete")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DNS_PROVIDER = stringPreferencesKey("dns_provider")
        val LOG_ACTIVITY = booleanPreferencesKey("log_activity")
        val PROTECTION_WANTED = booleanPreferencesKey("protection_wanted")
    }
}
