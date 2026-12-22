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

    @Query("UPDATE blocklist SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("DELETE FROM blocklist WHERE id = :id")
    suspend fun delete(id: Long)
}

@Database(
    entities = [
        Event::class, Rule::class, Blocklist::class, FirewallProfile::class, AppRule::class, FlowEvent::class,
        ProfileRule::class, DomainStat::class, AdSession::class, AdSessionDomain::class, AdAllowance::class,
        RewardApp::class,
    ],
    version = 4,
    autoMigrations = [
        AutoMigration(from = 1, to = 2, spec = SeedDefaultProfile::class),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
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
