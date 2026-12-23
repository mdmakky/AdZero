package app.adzero.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update

/** Reads and replaces every table a backup covers, each in one transaction. Logs and statistics are not touched. */
@Dao
interface BackupDao {
    @Query("SELECT * FROM rule ORDER BY domain")
    suspend fun rules(): List<Rule>

    @Query("SELECT * FROM blocklist ORDER BY id")
    suspend fun lists(): List<Blocklist>

    @Query("SELECT * FROM firewall_profile ORDER BY id")
    suspend fun profiles(): List<FirewallProfile>

    @Query("SELECT * FROM app_rule ORDER BY profileId, packageName")
    suspend fun appRules(): List<AppRule>

    @Query("SELECT * FROM profile_rule ORDER BY profileId, domain")
    suspend fun profileRules(): List<ProfileRule>

    @Query("SELECT * FROM reward_app ORDER BY packageName")
    suspend fun rewardApps(): List<RewardApp>

    @Query("SELECT * FROM profile_schedule ORDER BY id")
    suspend fun schedules(): List<ProfileSchedule>

    @Query("SELECT * FROM automation_rule ORDER BY id")
    suspend fun automation(): List<AutomationRule>

    @Query("DELETE FROM automation_rule")
    suspend fun clearAutomation()

    @Insert
    suspend fun insertAutomation(rules: List<AutomationRule>)

    /** The database part of a [Backup], read in one transaction so it is consistent. */
    @Transaction
    suspend fun snapshot(createdAt: Long, appVersion: String, settings: BackupSettings) = Backup(
        createdAt = createdAt,
        appVersion = appVersion,
        settings = settings,
        rules = rules(),
        lists = lists().map { BackupList(it.name, it.url, it.enabled, it.category, isDefault = it.id == DefaultBlocklist.ID) },
        profiles = profiles(),
        appRules = appRules(),
        profileRules = profileRules(),
        rewardApps = rewardApps(),
        schedules = schedules(),
        automation = automation(),
    )

    @Query("DELETE FROM rule")
    suspend fun clearRules()

    /** The bundled list (id 1) stays, with its file. */
    @Query("DELETE FROM blocklist WHERE id != 1")
    suspend fun clearLists()

    /** Profile 1 stays; the others take their app rules, domain rules and schedules with them (cascade). */
    @Query("DELETE FROM firewall_profile WHERE id != 1")
    suspend fun clearProfiles()

    @Query("DELETE FROM app_rule")
    suspend fun clearAppRules()

    @Query("DELETE FROM profile_rule")
    suspend fun clearProfileRules()

    @Query("DELETE FROM reward_app")
    suspend fun clearRewardApps()

    @Query("DELETE FROM profile_schedule")
    suspend fun clearSchedules()

    @Query("UPDATE blocklist SET enabled = :enabled WHERE id = 1")
    suspend fun setDefaultListEnabled(enabled: Boolean)

    @Update
    suspend fun updateProfile(profile: FirewallProfile)

    @Insert
    suspend fun insertRules(rules: List<Rule>)

    @Insert
    suspend fun insertLists(lists: List<Blocklist>): List<Long>

    @Insert
    suspend fun insertProfiles(profiles: List<FirewallProfile>)

    @Insert
    suspend fun insertAppRules(rules: List<AppRule>)

    @Insert
    suspend fun insertProfileRules(rules: List<ProfileRule>)

    @Insert
    suspend fun insertRewardApps(apps: List<RewardApp>)

    @Insert
    suspend fun insertSchedules(schedules: List<ProfileSchedule>)

    /**
     * Replaces everything [backup] covers (D11), in one transaction: any failure leaves the database as it was.
     * List 1 and profile 1 keep their ids. [downloads] are inserted disabled and empty, as descriptors to fetch
     * after the commit; returns their new ids in the same order.
     */
    @Transaction
    suspend fun replace(backup: Backup, downloads: List<BackupList>): List<Long> {
        clearRules()
        clearLists()
        clearProfiles()
        clearAppRules()
        clearProfileRules()
        clearRewardApps()
        clearSchedules()
        clearAutomation()
        setDefaultListEnabled(backup.lists.find { it.isDefault }?.enabled ?: false)
        val (default, others) = backup.profiles.partition { it.id == FirewallProfile.DEFAULT_ID }
        default.forEach { updateProfile(it) }
        insertProfiles(others)
        insertRules(backup.rules)
        insertAppRules(backup.appRules)
        insertProfileRules(backup.profileRules)
        insertRewardApps(backup.rewardApps)
        insertSchedules(backup.schedules)
        insertAutomation(backup.automation)
        return insertLists(
            downloads.map { Blocklist(name = it.name, url = it.url, enabled = false, domains = 0, updatedAt = 0, category = it.category) },
        )
    }
}
