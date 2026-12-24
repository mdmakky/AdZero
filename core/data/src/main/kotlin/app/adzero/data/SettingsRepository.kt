package app.adzero.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.adzero.engine.DnsProvider
import app.adzero.engine.Resolver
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
    /** Off: the service runs M1's DNS-only tunnel. Changing it rebuilds the tunnel and resets open connections. */
    val firewallEnabled: Boolean = false,
    /** Traffic Android cannot attribute to an app (UID -1). Allowed by default so no app breaks for no visible reason. */
    val blockUnknownTraffic: Boolean = false,
    /** A stored ID with no profile row falls back to profile 1 in FirewallRepository. */
    val activeProfileId: Long = FirewallProfile.DEFAULT_ID,
    /** M5 (D3): off until the user turns it on; then lists are checked every [updateIntervalHours]. */
    val autoUpdate: Boolean = false,
    val updateIntervalHours: Long = DEFAULT_UPDATE_INTERVAL_HOURS,
    /** M5: automatic checks only on an unmetered network (Wi-Fi). */
    val updateUnmeteredOnly: Boolean = true,
    /** M5 (D6): wall clock, ms; a manual profile choice holds until then (the next schedule boundary). 0: no hold. */
    val manualProfileUntil: Long = 0,
    /** M7: [Resolver.encode] text; blank means [dnsProvider] over DoH, as in M1–M6. */
    val primaryResolver: String = "",
    /** M7: an encrypted fallback, or blank for none. Never plaintext. */
    val fallbackResolver: String = "",
    /** M7: the automation rule (0 none) that applied when the user chose a profile by hand; the hold ends when it changes. */
    val manualAutomationRule: Long = 0,
    /** M7: the profile to return to when automation stops applying; 0 none. */
    val automationBase: Long = 0,
    /** Banking Mode: the tunnel is taken down while one of [bankingPackages] is in front. Off until the user turns it on. */
    val bankingEnabled: Boolean = false,
    val bankingPackages: Set<String> = emptySet(),
    /** How long after the last banking app left the front the tunnel comes back. */
    val bankingGraceSeconds: Int = DEFAULT_BANKING_GRACE_SECONDS,
    /** Android's "Block connections without VPN" as last seen: it can only be read while a tunnel is up. */
    val lockdownSeen: Boolean = false,
    /** Block the internet while protection is meant to be on but its tunnel is missing. Not in backups. */
    val killSwitchEnabled: Boolean = false,
    /** Show the current download and upload speed in the notification. Not in backups. */
    val liveSpeed: Boolean = false,
) {
    /** The resolver in use; an unreadable stored value falls back to the [dnsProvider] preset. */
    val primary: Resolver get() = Resolver.decode(primaryResolver) ?: Resolver.preset(dnsProvider)
    val fallback: Resolver? get() = Resolver.decode(fallbackResolver)?.takeIf { it != primary }

    companion object {
        /** Weekly (D3). */
        const val DEFAULT_UPDATE_INTERVAL_HOURS = 24L * 7

        /** Long enough for a payment page that opens an SMS or the browser and comes back. */
        const val DEFAULT_BANKING_GRACE_SECONDS = 8
    }
}

@Singleton
class SettingsRepository @Inject constructor(private val store: DataStore<Preferences>) {

    val settings: Flow<Settings> = store.data.map { prefs ->
        Settings(
            onboardingComplete = prefs[ONBOARDING_COMPLETE] ?: false,
            themeMode = ThemeMode.entries.find { it.name == prefs[THEME_MODE] } ?: ThemeMode.SYSTEM,
            dnsProvider = DnsProvider.entries.find { it.name == prefs[DNS_PROVIDER] } ?: DnsProvider.CLOUDFLARE,
            logActivity = prefs[LOG_ACTIVITY] ?: true,
            protectionWanted = prefs[PROTECTION_WANTED] ?: false,
            firewallEnabled = prefs[FIREWALL_ENABLED] ?: false,
            blockUnknownTraffic = prefs[BLOCK_UNKNOWN_TRAFFIC] ?: false,
            activeProfileId = prefs[ACTIVE_PROFILE_ID] ?: FirewallProfile.DEFAULT_ID,
            autoUpdate = prefs[AUTO_UPDATE] ?: false,
            updateIntervalHours = prefs[UPDATE_INTERVAL_HOURS] ?: Settings.DEFAULT_UPDATE_INTERVAL_HOURS,
            updateUnmeteredOnly = prefs[UPDATE_UNMETERED_ONLY] ?: true,
            manualProfileUntil = prefs[MANUAL_PROFILE_UNTIL] ?: 0,
            primaryResolver = prefs[PRIMARY_RESOLVER] ?: "",
            fallbackResolver = prefs[FALLBACK_RESOLVER] ?: "",
            manualAutomationRule = prefs[MANUAL_AUTOMATION_RULE] ?: 0,
            automationBase = prefs[AUTOMATION_BASE] ?: 0,
            bankingEnabled = prefs[BANKING_ENABLED] ?: false,
            killSwitchEnabled = prefs[KILL_SWITCH] ?: false,
            liveSpeed = prefs[LIVE_SPEED] ?: false,
            bankingPackages = prefs[BANKING_PACKAGES] ?: emptySet(),
            bankingGraceSeconds = prefs[BANKING_GRACE_SECONDS] ?: Settings.DEFAULT_BANKING_GRACE_SECONDS,
            lockdownSeen = prefs[LOCKDOWN_SEEN] ?: false,
        )
    }

    suspend fun completeOnboarding() {
        store.edit { it[ONBOARDING_COMPLETE] = true }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        store.edit { it[THEME_MODE] = mode.name }
    }

    suspend fun setDnsProvider(provider: DnsProvider) {
        store.edit {
            it[DNS_PROVIDER] = provider.name
            it[PRIMARY_RESOLVER] = ""
        }
    }

    /** A preset primary also sets [Settings.dnsProvider], so older code paths and backups agree. */
    suspend fun setResolvers(primary: Resolver, fallback: Resolver?) {
        store.edit {
            it[PRIMARY_RESOLVER] = Resolver.encode(primary)
            it[FALLBACK_RESOLVER] = fallback?.let(Resolver::encode).orEmpty()
            primary.preset?.let { p -> it[DNS_PROVIDER] = p.name }
        }
    }

    suspend fun setLogActivity(enabled: Boolean) {
        store.edit { it[LOG_ACTIVITY] = enabled }
    }

    suspend fun setProtectionWanted(wanted: Boolean) {
        store.edit { it[PROTECTION_WANTED] = wanted }
    }

    suspend fun setFirewallEnabled(enabled: Boolean) {
        store.edit { it[FIREWALL_ENABLED] = enabled }
    }

    suspend fun setBlockUnknownTraffic(block: Boolean) {
        store.edit { it[BLOCK_UNKNOWN_TRAFFIC] = block }
    }

    suspend fun setActiveProfileId(id: Long) {
        store.edit { it[ACTIVE_PROFILE_ID] = id }
    }

    suspend fun setAutoUpdate(enabled: Boolean) {
        store.edit { it[AUTO_UPDATE] = enabled }
    }

    suspend fun setUpdateIntervalHours(hours: Long) {
        store.edit { it[UPDATE_INTERVAL_HOURS] = hours }
    }

    suspend fun setUpdateUnmeteredOnly(unmeteredOnly: Boolean) {
        store.edit { it[UPDATE_UNMETERED_ONLY] = unmeteredOnly }
    }

    suspend fun setManualProfileUntil(until: Long) {
        store.edit { it[MANUAL_PROFILE_UNTIL] = until }
    }

    /** M7: a manual choice; one write so a crash never leaves half a hold. */
    suspend fun setManualHold(until: Long, automationRule: Long) {
        store.edit {
            it[MANUAL_PROFILE_UNTIL] = until
            it[MANUAL_AUTOMATION_RULE] = automationRule
            it[AUTOMATION_BASE] = 0
        }
    }

    suspend fun setAutomationBase(id: Long) {
        store.edit { it[AUTOMATION_BASE] = id }
    }

    suspend fun setKillSwitchEnabled(enabled: Boolean) {
        store.edit { it[KILL_SWITCH] = enabled }
    }

    suspend fun setLiveSpeed(enabled: Boolean) {
        store.edit { it[LIVE_SPEED] = enabled }
    }

    suspend fun setBankingEnabled(enabled: Boolean) {
        store.edit { it[BANKING_ENABLED] = enabled }
    }

    /** Adds or removes one app in a single write, so quick taps never undo each other. */
    suspend fun setBankingApp(packageName: String, selected: Boolean) {
        store.edit {
            val now = it[BANKING_PACKAGES].orEmpty()
            it[BANKING_PACKAGES] = if (selected) now + packageName else now - packageName
        }
    }

    suspend fun setBankingGraceSeconds(seconds: Int) {
        store.edit { it[BANKING_GRACE_SECONDS] = seconds }
    }

    suspend fun setLockdownSeen(on: Boolean) {
        store.edit { it[LOCKDOWN_SEEN] = on }
    }

    internal companion object {
        val ONBOARDING_COMPLETE = booleanPreferencesKey("onboarding_complete")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DNS_PROVIDER = stringPreferencesKey("dns_provider")
        val LOG_ACTIVITY = booleanPreferencesKey("log_activity")
        val PROTECTION_WANTED = booleanPreferencesKey("protection_wanted")
        val FIREWALL_ENABLED = booleanPreferencesKey("firewall_enabled")
        val BLOCK_UNKNOWN_TRAFFIC = booleanPreferencesKey("block_unknown_traffic")
        val ACTIVE_PROFILE_ID = longPreferencesKey("active_profile_id")
        val AUTO_UPDATE = booleanPreferencesKey("auto_update")
        val UPDATE_INTERVAL_HOURS = longPreferencesKey("update_interval_hours")
        val UPDATE_UNMETERED_ONLY = booleanPreferencesKey("update_unmetered_only")
        val MANUAL_PROFILE_UNTIL = longPreferencesKey("manual_profile_until")
        val PRIMARY_RESOLVER = stringPreferencesKey("primary_resolver")
        val FALLBACK_RESOLVER = stringPreferencesKey("fallback_resolver")
        val MANUAL_AUTOMATION_RULE = longPreferencesKey("manual_automation_rule")
        val AUTOMATION_BASE = longPreferencesKey("automation_base")
        val KILL_SWITCH = booleanPreferencesKey("kill_switch_enabled")
        val LIVE_SPEED = booleanPreferencesKey("live_speed")
        val BANKING_ENABLED = booleanPreferencesKey("banking_enabled")
        val BANKING_PACKAGES = stringSetPreferencesKey("banking_packages")
        val BANKING_GRACE_SECONDS = intPreferencesKey("banking_grace_seconds")
        val LOCKDOWN_SEEN = booleanPreferencesKey("lockdown_seen")
    }
}
