package app.adzero.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.db.SupportSQLiteDatabase
import app.adzero.engine.FlowVerdict
import app.adzero.engine.Mask
import app.adzero.engine.NetworkKind
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "firewall_profile")
data class FirewallProfile(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Block mask ([Mask] bits) for apps that have no [AppRule] in this profile. */
    val blockUnruled: Int = 0,
    /** Icon and copy only; never changes behaviour. */
    @ColumnInfo(defaultValue = "CUSTOM") val template: ProfileTemplate = ProfileTemplate.CUSTOM,
    /** Wall clock, ms; 0 for the default profile and profiles from before M3. Sort order. */
    @ColumnInfo(defaultValue = "0") val createdAt: Long = 0,
) {
    companion object {
        const val DEFAULT_ID = 1L
    }
}

enum class ProfileTemplate { HOME, WORK, STUDY, SLEEP, GAMING, CUSTOM }

/** A domain rule that applies only while its profile is active. Beats the global [Rule] for the same name. */
@Entity(
    tableName = "profile_rule",
    primaryKeys = ["profileId", "domain"],
    foreignKeys = [ForeignKey(FirewallProfile::class, ["id"], ["profileId"], onDelete = ForeignKey.CASCADE)],
)
data class ProfileRule(val profileId: Long, val domain: String, val allow: Boolean)

/** One app's rule in one profile. A row with no flag set is deleted instead: no row means "follow the profile default". */
@Entity(
    tableName = "app_rule",
    primaryKeys = ["profileId", "packageName"],
    foreignKeys = [ForeignKey(FirewallProfile::class, ["id"], ["profileId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("packageName")],
)
data class AppRule(
    val profileId: Long,
    val packageName: String,
    val blockWifi: Boolean,
    val blockMobile: Boolean,
    val blockRoaming: Boolean,
    val blockScreenOff: Boolean,
    val updatedAt: Long,
) {
    val mask: Int
        get() = (if (blockWifi) Mask.WIFI else 0) or (if (blockMobile) Mask.MOBILE else 0) or
            (if (blockRoaming) Mask.ROAMING else 0) or (if (blockScreenOff) Mask.SCREEN_OFF else 0)

    companion object {
        fun of(profileId: Long, packageName: String, mask: Int, updatedAt: Long) = AppRule(
            profileId, packageName,
            blockWifi = mask and Mask.WIFI != 0,
            blockMobile = mask and Mask.MOBILE != 0,
            blockRoaming = mask and Mask.ROAMING != 0,
            blockScreenOff = mask and Mask.SCREEN_OFF != 0,
            updatedAt = updatedAt,
        )
    }
}

/**
 * One new TCP or UDP flow and the verdict on it. No payload, SNI, URL or byte count is ever stored; live byte
 * counts (M6) stay in memory.
 */
@Entity(tableName = "flow_event", indices = [Index("uid", "time")])
data class FlowEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Wall clock, ms. */
    val time: Long,
    /** -1 when Android could not attribute the flow. */
    val uid: Int,
    /** Resolved at write time so the row keeps a name after uninstall; null for unknown, system or shared UIDs. */
    val packageName: String?,
    /** 6 TCP, 17 UDP. DNS to the virtual DNS address is logged in `event`, not here. */
    val protocol: Int,
    /** Numeric IP literal (open question L1 in data-model.md). */
    val remoteAddress: String,
    val remotePort: Int,
    val network: NetworkKind,
    val verdict: FlowVerdict,
    /** M6: a name the same app looked [remoteAddress] up as, just before; null when there was none. A hint only. */
    val domain: String? = null,
)

@Dao
interface FirewallDao {
    @Query("SELECT * FROM firewall_profile ORDER BY id")
    fun profiles(): Flow<List<FirewallProfile>>

    @Query("SELECT * FROM app_rule WHERE profileId = :profileId")
    fun rules(profileId: Long): Flow<List<AppRule>>

    @Upsert
    suspend fun put(rules: List<AppRule>)

    /** Shared-UID groups: every package in the group is written or cleared together. */
    @Query("DELETE FROM app_rule WHERE profileId = :profileId AND packageName IN (:packages)")
    suspend fun clear(profileId: Long, packages: List<String>)

    /** Removes an uninstalled package's rules in every profile. */
    @Query("DELETE FROM app_rule WHERE packageName = :packageName")
    suspend fun forget(packageName: String)

    @Query("UPDATE firewall_profile SET blockUnruled = :mask WHERE id = :profileId")
    suspend fun setUnruledDefault(profileId: Long, mask: Int)

    // ponytail: used by the cascade test only; ProfileDao owns profile writes.
    @Insert
    suspend fun insert(profile: FirewallProfile): Long

    /** Profile 1 is the default and is never deleted. */
    @Query("DELETE FROM firewall_profile WHERE id = :id AND id != 1")
    suspend fun delete(id: Long)
}

/** Same shape and bounds as [EventDao]. */
@Dao
interface FlowEventDao {
    @Query("SELECT * FROM flow_event WHERE uid = :uid ORDER BY id DESC LIMIT 200")
    fun recentFor(uid: Int): Flow<List<FlowEvent>>

    /** Last activity per UID, for the "recently active" sort and filter. */
    @Query("SELECT uid, MAX(time) AS time FROM flow_event GROUP BY uid")
    fun lastActive(): Flow<List<UidActivity>>

    /** Flows since [since] to port 853 or to one of [addresses]: the diagnostics' own-DNS check. */
    @Query("SELECT * FROM flow_event WHERE time >= :since AND (remotePort = 853 OR remoteAddress IN (:addresses)) ORDER BY id DESC LIMIT 1000")
    suspend fun toResolvers(since: Long, addresses: List<String>): List<FlowEvent>

    @Query("SELECT COUNT(*) FROM flow_event")
    suspend fun count(): Int

    // ponytail: scans the table (no time index); fine at MAX_ROWS = 5000, add Index("time") if that grows.
    @Query("SELECT verdict, COUNT(*) AS count FROM flow_event WHERE time >= :since GROUP BY verdict")
    fun verdictCounts(since: Long): Flow<List<VerdictCount>>

    @Query("SELECT * FROM flow_event ORDER BY id DESC LIMIT :limit")
    fun recent(limit: Int): Flow<List<FlowEvent>>

    @Insert
    suspend fun insert(events: List<FlowEvent>)

    @Query("DELETE FROM flow_event WHERE time < :before OR id <= (SELECT MAX(id) FROM flow_event) - :keep")
    suspend fun trim(before: Long, keep: Int)

    @Transaction
    suspend fun insertAndTrim(events: List<FlowEvent>, before: Long, keep: Int) {
        insert(events)
        trim(before, keep)
    }

    @Query("DELETE FROM flow_event")
    suspend fun clear()
}

data class UidActivity(val uid: Int, val time: Long)

data class VerdictCount(val verdict: FlowVerdict, val count: Long)

/** Version 1 to 2 is purely additive; this only seeds profile 1, because callbacks do not run on upgrade. */
internal class SeedDefaultProfile : AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) = seedDefaultProfile(db)
}

/** Also called from [DefaultBlocklist.onCreate] for fresh installs. */
internal fun seedDefaultProfile(db: SupportSQLiteDatabase) =
    db.execSQL("INSERT OR IGNORE INTO firewall_profile (id, name, blockUnruled) VALUES (1, 'Default', 0)")

/** Profiles as a whole, and their domain rules. App rules stay in [FirewallDao]. */
@Dao
interface ProfileDao {
    @Query(
        """SELECT p.id, p.name, p.template, p.blockUnruled,
            (SELECT COUNT(*) FROM app_rule WHERE profileId = p.id) AS appRules,
            (SELECT COUNT(*) FROM profile_rule WHERE profileId = p.id) AS domainRules,
            p.id = :activeId AS active
        FROM firewall_profile p ORDER BY p.createdAt, p.id""",
    )
    fun summaries(activeId: Long): Flow<List<ProfileSummary>>

    @Query("SELECT * FROM firewall_profile WHERE id = :id")
    suspend fun profile(id: Long): FirewallProfile?

    @Insert
    suspend fun insert(profile: FirewallProfile): Long

    @Query("UPDATE firewall_profile SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    /** Profile 1 is the default and is never deleted. App and domain rules go with the profile (cascade). */
    @Query("DELETE FROM firewall_profile WHERE id = :id AND id != 1")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM profile_rule WHERE profileId = :profileId ORDER BY domain")
    fun domainRules(profileId: Long): Flow<List<ProfileRule>>

    @Upsert
    suspend fun putDomainRule(rule: ProfileRule)

    @Query("DELETE FROM profile_rule WHERE profileId = :profileId AND domain = :domain")
    suspend fun removeDomainRule(profileId: Long, domain: String)

    @Query(
        """INSERT INTO app_rule (profileId, packageName, blockWifi, blockMobile, blockRoaming, blockScreenOff, updatedAt)
        SELECT :to, packageName, blockWifi, blockMobile, blockRoaming, blockScreenOff, updatedAt FROM app_rule WHERE profileId = :from""",
    )
    suspend fun copyAppRules(from: Long, to: Long)

    @Query("INSERT INTO profile_rule (profileId, domain, allow) SELECT :to, domain, allow FROM profile_rule WHERE profileId = :from")
    suspend fun copyDomainRules(from: Long, to: Long)

    /** A copy of profile [id] with its default, app rules and domain rules, named [name]. */
    @Transaction
    suspend fun duplicate(id: Long, name: String, createdAt: Long): Long {
        val source = requireNotNull(profile(id)) { "No profile $id" }
        val copy = insert(source.copy(id = 0, name = name, createdAt = createdAt))
        copyAppRules(id, copy)
        copyDomainRules(id, copy)
        return copy
    }
}
