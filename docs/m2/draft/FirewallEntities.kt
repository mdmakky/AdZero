// DRAFT for review. Not compiled, not referenced by any Gradle build. See docs/m2/data-model.md.
// Intended home: core/data/src/main/kotlin/app/adzero/data/ (beside Database.kt).
package app.adzero.data

import androidx.room.AutoMigration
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
import app.adzero.engine.NetworkKind
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "firewall_profile")
data class FirewallProfile(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Block mask (Mask bits in FirewallDomain.kt) for apps that have no AppRule in this profile. */
    val blockUnruled: Int = 0,
)

/** One app's rule in one profile. A row with no flag set is deleted instead: no row means "follow the profile default". */
@Entity(
    tableName = "app_rule",
    primaryKeys = ["profileId", "packageName"],
    foreignKeys = [
        ForeignKey(FirewallProfile::class, ["id"], ["profileId"], onDelete = ForeignKey.CASCADE),
    ],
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
)

/** One new TCP or UDP flow and the verdict on it. No payload, SNI, URL or byte count is ever stored. */
@Entity(tableName = "flow_event", indices = [Index("uid", "time")])
data class FlowEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val time: Long,
    /** -1 when Android could not attribute the flow. */
    val uid: Int,
    /** Resolved at write time so the row keeps a name after uninstall; null for unknown, system or shared UIDs. */
    val packageName: String?,
    val protocol: Int,
    val remoteAddress: String, // open question L1 in data-model.md
    val remotePort: Int,
    val network: NetworkKind,
    val verdict: FlowVerdict,
)

// Existing Event gains one nullable column (filled once DnsEvent carries the UID):
// data class Event(..., val uid: Int? = null)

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

    @Query("UPDATE firewall_profile SET blockUnruled = :mask WHERE id = :profileId")
    suspend fun setUnruledDefault(profileId: Long, mask: Int)

    @Insert
    suspend fun insert(profile: FirewallProfile): Long

    @Query("UPDATE firewall_profile SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    /** Profile 1 is the default and is never deleted (enforced by the caller, as DefaultBlocklist is). */
    @Query("DELETE FROM firewall_profile WHERE id = :id AND id != 1")
    suspend fun delete(id: Long)
}

/** Same shape and bounds as EventDao. */
@Dao
interface FlowEventDao {
    @Query("SELECT * FROM flow_event WHERE uid = :uid ORDER BY id DESC LIMIT 200")
    fun recentFor(uid: Int): Flow<List<FlowEvent>>

    /** Last activity per UID, for the "recently active" sort and filter. */
    @Query("SELECT uid, MAX(time) AS time FROM flow_event GROUP BY uid")
    fun lastActive(): Flow<List<UidActivity>>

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

/**
 * Version 1 to 2 is purely additive. The Database class becomes:
 *
 * @Database(
 *     entities = [Event::class, Rule::class, Blocklist::class, FirewallProfile::class, AppRule::class, FlowEvent::class],
 *     version = 2,
 *     autoMigrations = [AutoMigration(from = 1, to = 2, spec = SeedDefaultProfile::class)],
 * )
 *
 * DefaultBlocklist.onCreate must insert the same row for fresh installs; callbacks do not run on upgrade.
 */
internal class SeedDefaultProfile : AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) {
        db.execSQL("INSERT OR IGNORE INTO firewall_profile (id, name, blockUnruled) VALUES (1, 'Default', 0)")
    }
}
