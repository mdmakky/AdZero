package app.adzero.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import app.adzero.engine.AdFinding
import app.adzero.engine.Confidence
import kotlinx.coroutines.flow.Flow

/**
 * One ad activity: an app's ad network lookups with no gap over 30 s (M4). Lookups and verdicts are observed;
 * the grouping and the [finding] are inferred, with a [confidence].
 */
@Entity(tableName = "ad_session", indices = [Index("uid", "startedAt"), Index("startedAt")])
data class AdSession(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** [DomainStat.NO_UID] when Android did not name the app. */
    val uid: Int,
    /** Resolved when written, and kept after the app is removed. */
    val packageName: String?,
    val startedAt: Long,
    val lastAt: Long,
    /** Catalog family ids, sorted and comma-separated; empty when only an ads list matched. */
    val families: String,
    val blocked: Int,
    val allowed: Int,
    val finding: AdFinding,
    val confidence: Confidence,
)

@Entity(
    tableName = "ad_session_domain",
    primaryKeys = ["sessionId", "domain", "blocked"],
    foreignKeys = [ForeignKey(AdSession::class, ["id"], ["sessionId"], onDelete = ForeignKey.CASCADE)],
)
data class AdSessionDomain(
    val sessionId: Long,
    val domain: String,
    val blocked: Boolean,
    val count: Int,
    /** Catalog family id, or null for a host only an ads list matched ("Unlisted ad host"). */
    val family: String?,
)

/** Ads allowed for one app until [until] (wall clock). A setting, not a log: "Clear activity" keeps it. */
@Entity(tableName = "ad_allowance")
data class AdAllowance(@PrimaryKey val packageName: String, val until: Long, val createdAt: Long)

/** Per-app choices for ad activity. Keyed by package so they survive a reinstall, like firewall rules. */
@Entity(tableName = "reward_app")
data class RewardApp(@PrimaryKey val packageName: String, val monitor: Boolean = true, val notify: Boolean = false)

@Dao
interface RewardDao {
    @Insert
    suspend fun insertSession(session: AdSession): Long

    /** The number of rows changed: 0 when "Clear" or the retention removed the session meanwhile. */
    @Update
    suspend fun updateSession(session: AdSession): Int

    @Upsert
    suspend fun upsertDomains(domains: List<AdSessionDomain>)

    /**
     * Writes each session with its domains (absolute counts): an [AdSession.id] of 0, or one no longer stored,
     * is inserted. Then drops sessions started before [before] and the oldest beyond [keep]. Returns the row ids.
     */
    @Transaction
    suspend fun writeAndTrim(sessions: List<Pair<AdSession, List<AdSessionDomain>>>, before: Long, keep: Int): List<Long> {
        val ids = sessions.map { (session, domains) ->
            val id = if (session.id != 0L && updateSession(session) == 1) session.id else insertSession(session.copy(id = 0))
            upsertDomains(domains.map { it.copy(sessionId = id) })
            id
        }
        trimAge(before)
        trimRows(keep)
        return ids
    }

    @Query("SELECT * FROM ad_session WHERE startedAt >= :from ORDER BY startedAt DESC")
    fun sessions(from: Long): Flow<List<AdSession>>

    @Query("SELECT * FROM ad_session WHERE uid = :uid AND startedAt >= :from ORDER BY startedAt DESC")
    fun sessionsOf(uid: Int, from: Long): Flow<List<AdSession>>

    @Query("SELECT * FROM ad_session WHERE id = :id")
    fun session(id: Long): Flow<AdSession?>

    @Query("SELECT * FROM ad_session_domain WHERE sessionId = :id ORDER BY blocked DESC, count DESC, domain")
    fun domains(id: Long): Flow<List<AdSessionDomain>>

    @Query("DELETE FROM ad_session WHERE startedAt < :before")
    suspend fun trimAge(before: Long)

    @Query(
        """DELETE FROM ad_session WHERE id IN
        (SELECT id FROM ad_session ORDER BY startedAt LIMIT MAX(0, (SELECT COUNT(*) FROM ad_session) - :keep))""",
    )
    suspend fun trimRows(keep: Int)

    /** Domains go with their sessions (foreign key cascade). */
    @Query("DELETE FROM ad_session")
    suspend fun clearSessions()

    @Query("SELECT * FROM ad_allowance WHERE until > :now ORDER BY until")
    fun allowances(now: Long): Flow<List<AdAllowance>>

    @Upsert
    suspend fun upsertAllowance(allowance: AdAllowance)

    @Query("DELETE FROM ad_allowance WHERE packageName = :packageName")
    suspend fun deleteAllowance(packageName: String)

    @Query("DELETE FROM ad_allowance WHERE until <= :now")
    suspend fun deleteExpiredAllowances(now: Long)

    @Query("SELECT * FROM reward_app")
    fun apps(): Flow<List<RewardApp>>

    @Upsert
    suspend fun upsertApp(app: RewardApp)

    @Query("SELECT * FROM reward_app WHERE packageName = :packageName")
    suspend fun app(packageName: String): RewardApp?

    /** Changes one field of an app's row, starting from the defaults when there is none. */
    @Transaction
    suspend fun editApp(packageName: String, edit: (RewardApp) -> RewardApp) {
        upsertApp(edit(app(packageName) ?: RewardApp(packageName)))
    }
}
