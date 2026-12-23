package app.adzero.data

import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.sqlite.db.SupportSQLiteDatabase
import app.adzero.engine.Category
import app.adzero.engine.Outcome
import kotlinx.coroutines.flow.Flow

/** One DNS lookup. Domain, type, verdict, list category, app and time are all that is ever stored. */
@Entity(tableName = "event", indices = [Index("time")])
data class Event(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val time: Long,
    val domain: String,
    val type: Int,
    val outcome: Outcome,
    /** The asking app; null for rows written before M2, or until DnsEvent carries the UID. 1051 is the resolver. */
    val uid: Int? = null,
    /** The list category that decided it; null for old rows, user rules and unlisted names. */
    val category: Category? = null,
)

@Entity(tableName = "rule")
data class Rule(@PrimaryKey val domain: String, val allow: Boolean)

@Entity(tableName = "blocklist")
data class Blocklist(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Null for a list imported from a file, which cannot be updated. */
    val url: String?,
    val enabled: Boolean,
    val domains: Int,
    val updatedAt: Long,
    /** Lists from before M3 are GENERAL, which keeps their behaviour. */
    @ColumnInfo(defaultValue = "GENERAL") val category: Category = Category.GENERAL,
    /** M5: validators from the last 200 response, for a conditional request. Null when the server sent none. */
    val etag: String? = null,
    val lastModified: String? = null,
    /** M5: SHA-256 of the installed file, so an unchanged download skips the recompile. Null before M5. */
    val sha256: String? = null,
    /** M5: wall clock, ms, of the last update attempt, success or not; 0 if never checked. */
    @ColumnInfo(defaultValue = "0") val checkedAt: Long = 0,
    /** M5: [ImportError] name of the last failed attempt; null after a success. The old list stays in use. */
    val lastError: String? = null,
)

@Dao
interface EventDao {
    @Query("SELECT * FROM event WHERE :blockedOnly = 0 OR outcome LIKE 'BLOCKED%' ORDER BY id DESC LIMIT 500")
    fun recent(blockedOnly: Boolean): Flow<List<Event>>

    @Insert
    suspend fun insert(events: List<Event>)

    @Query("DELETE FROM event WHERE time < :before OR id <= (SELECT MAX(id) FROM event) - :keep")
    suspend fun trim(before: Long, keep: Int)

    @Transaction
    suspend fun insertAndTrim(events: List<Event>, before: Long, keep: Int) {
        insert(events)
        trim(before, keep)
    }

    @Query("DELETE FROM event")
    suspend fun clear()

    @Query("DELETE FROM flow_event")
    suspend fun clearFlows()

    @Query("DELETE FROM domain_stat")
    suspend fun clearStats()

    /** "Clear activity": the lookup log, the connection log and the statistics (decision D2). */
    @Transaction
    suspend fun clearActivity() {
        clear()
        clearFlows()
        clearStats()
    }
}

@Dao
interface RuleDao {
    @Query("SELECT * FROM rule ORDER BY domain")
    fun all(): Flow<List<Rule>>

    @Upsert
    suspend fun put(rule: Rule)

    @Query("DELETE FROM rule WHERE domain = :domain")
    suspend fun delete(domain: String)
}

@Dao
interface BlocklistDao {
    @Query("SELECT * FROM blocklist ORDER BY id")
    fun all(): Flow<List<Blocklist>>

    @Insert
    suspend fun insert(list: Blocklist): Long

    @Query("UPDATE blocklist SET domains = :domains, updatedAt = :at WHERE id = :id")
    suspend fun setContent(id: Long, domains: Int, at: Long)

    /** M5: a new file is in place. One row update, so the filter recompiles once. */
    @Query(
        "UPDATE blocklist SET domains = :domains, updatedAt = :at, etag = :etag, lastModified = :lastModified, " +
            "sha256 = :sha256, checkedAt = :at, lastError = NULL WHERE id = :id",
    )
    suspend fun setUpdated(id: Long, domains: Int, at: Long, etag: String?, lastModified: String?, sha256: String?)

    /** M5: a download identical to the file in use still refreshes the validators. [updatedAt] stays: no recompile. */
    @Query("UPDATE blocklist SET etag = :etag, lastModified = :lastModified WHERE id = :id")
    suspend fun setValidators(id: Long, etag: String?, lastModified: String?)

    /** M5: an attempt that changed no file (not modified, unchanged, or failed). [updatedAt] stays, so nothing recompiles. */
    @Query("UPDATE blocklist SET checkedAt = :at, lastError = :error WHERE id = :id")
    suspend fun setChecked(id: Long, at: Long, error: String?)

    @Query("UPDATE blocklist SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("DELETE FROM blocklist WHERE id = :id")
    suspend fun delete(id: Long)
}

@Database(
    entities = [
        Event::class, Rule::class, Blocklist::class, FirewallProfile::class, AppRule::class, FlowEvent::class,
        ProfileRule::class, DomainStat::class, AdSession::class, AdSessionDomain::class, AdAllowance::class,
        RewardApp::class, ProfileSchedule::class, AutomationRule::class,
    ],
    version = 7,
    autoMigrations = [
        AutoMigration(from = 1, to = 2, spec = SeedDefaultProfile::class),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7),
    ],
)
abstract class AdZeroDatabase : RoomDatabase() {
    abstract fun events(): EventDao
    abstract fun rules(): RuleDao
    abstract fun blocklists(): BlocklistDao
    abstract fun firewall(): FirewallDao
    abstract fun flowEvents(): FlowEventDao
    abstract fun profiles(): ProfileDao
    abstract fun stats(): StatDao
    abstract fun reward(): RewardDao
    abstract fun schedules(): ScheduleDao
    abstract fun backup(): BackupDao
}

/** Registers the list bundled in assets, so protection works before anything is downloaded. */
internal object DefaultBlocklist : RoomDatabase.Callback() {
    const val ID = 1L
    const val ASSET = "stevenblack_hosts.txt"
    private const val URL = "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts"
    private const val DOMAINS = 91_974
    private const val SNAPSHOT = 1_797_552_000_000L // 2026-12-18

    override fun onCreate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "INSERT INTO blocklist (id, name, url, enabled, domains, updatedAt) VALUES (?, ?, ?, 1, ?, ?)",
            arrayOf<Any>(ID, "StevenBlack hosts", URL, DOMAINS, SNAPSHOT),
        )
        seedDefaultProfile(db)
    }
}
