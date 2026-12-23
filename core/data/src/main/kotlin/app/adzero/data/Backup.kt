package app.adzero.data

import app.adzero.engine.Category
import app.adzero.engine.DnsProvider

/**
 * M5 Task 0: what a backup file holds (decision D9), as immutable values. Lane LB owns the codec and the restore.
 *
 * Holds settings, rules, list descriptors, profiles with their app and domain rules, reward choices and schedules.
 * Never holds logs, statistics, ad sessions or allowances, and no list content: lists are downloaded again after a
 * restore, so a list imported from a file comes back as a descriptor only.
 *
 * Rows reuse the Room entities, which are already plain immutable data classes. Profile ids are kept as written,
 * because a restore replaces everything (D11) and app and domain rules refer to them.
 */
data class Backup(
    val formatVersion: Int = FORMAT_VERSION,
    /** Wall clock, ms, when the file was written. Shown in the restore summary. */
    val createdAt: Long,
    /** `versionName` of the app that wrote it. Information only. */
    val appVersion: String,
    val settings: BackupSettings,
    val rules: List<Rule>,
    val lists: List<BackupList>,
    val profiles: List<FirewallProfile>,
    val appRules: List<AppRule>,
    val profileRules: List<ProfileRule>,
    val rewardApps: List<RewardApp>,
    val schedules: List<ProfileSchedule>,
    /** M7; empty in older files. */
    val automation: List<AutomationRule> = emptyList(),
) {
    companion object {
        /** Raised only for a change an older app cannot read; such a file is refused, not partly applied. */
        const val FORMAT_VERSION = 1
    }
}

/**
 * The settings a backup carries. Not included: onboarding, whether protection is on, and a manual profile hold,
 * which describe this device's state rather than the user's choices.
 */
data class BackupSettings(
    val themeMode: ThemeMode,
    val dnsProvider: DnsProvider,
    val logActivity: Boolean,
    val firewallEnabled: Boolean,
    val blockUnknownTraffic: Boolean,
    val activeProfileId: Long,
    val autoUpdate: Boolean,
    val updateIntervalHours: Long,
    val updateUnmeteredOnly: Boolean,
    /** M7; blank in older files. */
    val primaryResolver: String = "",
    val fallbackResolver: String = "",
)

/** A blocklist without its content. [url] null: imported from a file, so it cannot be fetched again. */
data class BackupList(
    val name: String,
    val url: String?,
    val enabled: Boolean,
    val category: Category,
    /** The bundled default list (id 1), which is kept on restore and never deleted. */
    val isDefault: Boolean,
)
