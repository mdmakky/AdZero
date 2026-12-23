package app.adzero.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import app.adzero.engine.Automation
import app.adzero.engine.Signals
import app.adzero.engine.Trigger
import app.adzero.engine.TriggerRule
import kotlinx.coroutines.flow.MutableStateFlow
import app.adzero.engine.ScheduleState
import app.adzero.engine.ScheduleWindow
import app.adzero.engine.Schedules
import java.time.Instant
import java.time.ZonedDateTime
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * M5: a time window in which [profileId] should be active. Deleting the profile deletes its schedules.
 * @param days one bit per weekday, Monday = bit 0 … Sunday = bit 6 (`java.time.DayOfWeek.value - 1`).
 * @param startMinute minutes after local midnight, 0..1439. [endMinute] < [startMinute] means the window crosses midnight.
 */
@Entity(
    tableName = "profile_schedule",
    foreignKeys = [ForeignKey(FirewallProfile::class, ["id"], ["profileId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("profileId")],
)
data class ProfileSchedule(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val profileId: Long,
    val days: Int,
    val startMinute: Int,
    val endMinute: Int,
    @ColumnInfo(defaultValue = "1") val enabled: Boolean = true,
)

/**
 * M7: while [condition] holds, [profileId] is active. One rule per condition (unique), so rules cannot conflict;
 * deleting the profile deletes its rule.
 */
@Entity(
    tableName = "automation_rule",
    foreignKeys = [ForeignKey(FirewallProfile::class, ["id"], ["profileId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["condition"], unique = true), Index("profileId")],
)
data class AutomationRule(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val condition: Trigger,
    val profileId: Long,
    @ColumnInfo(defaultValue = "1") val enabled: Boolean = true,
)

/**
 * What the running VPN service sees (screen, network, metered); null while it is not running, so no automation
 * rule matches. Process memory only. ponytail: a global, as the service and the repositories share one process.
 */
object AutomationSignals {
    val current = MutableStateFlow<Signals?>(null)
}

@Dao
interface ScheduleDao {
    @Query("SELECT * FROM automation_rule ORDER BY id")
    fun automation(): Flow<List<AutomationRule>>

    /** A rule for a condition that already has one replaces it (unique index). */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putAutomation(rule: AutomationRule): Long

    @Query("DELETE FROM automation_rule WHERE id = :id")
    suspend fun deleteAutomation(id: Long)

    @Query("SELECT * FROM profile_schedule ORDER BY id")
    fun all(): Flow<List<ProfileSchedule>>

    @Upsert
    suspend fun put(schedule: ProfileSchedule): Long

    @Query("DELETE FROM profile_schedule WHERE id = :id")
    suspend fun delete(id: Long)
}

/**
 * Schedules and "which profile now" (docs/m5/lane-la.md). Every trigger calls [apply]; the alarm itself lives
 * in `:vpn` (`ScheduleAlarm`), which arms the instant [apply] returns.
 */
@Singleton
class ScheduleRepository @Inject constructor(private val dao: ScheduleDao, private val settings: SettingsRepository) {
    val schedules: Flow<List<ProfileSchedule>> = dao.all()

    /** True while at least one schedule can switch the profile; the service listens for screen-on only then. */
    val anyLive: Flow<Boolean> = schedules.map { all -> all.any { it.enabled && it.days and Schedules.ALL_DAYS != 0 } }
        .distinctUntilChanged()

    /**
     * Inserts when [ProfileSchedule.id] is 0; returns the row id (or -1 on a plain update, as Room's upsert does).
     * Ends a manual hold: the hold was until a boundary of the old schedules. Call `ScheduleAlarm.sync()` after.
     */
    suspend fun put(schedule: ProfileSchedule): Long = dao.put(schedule).also { settings.setManualProfileUntil(0) }

    val automation: Flow<List<AutomationRule>> = dao.automation()

    /** True while an enabled automation rule exists; the service reads signals only then. */
    val automationLive: Flow<Boolean> = automation.map { all -> all.any { it.enabled } }.distinctUntilChanged()

    /** Ends a manual hold, like a schedule edit. Call `ScheduleAlarm.sync()` after. */
    suspend fun putAutomation(rule: AutomationRule): Long = dao.putAutomation(rule).also { settings.setManualProfileUntil(0) }

    suspend fun deleteAutomation(id: Long) {
        dao.deleteAutomation(id)
        settings.setManualProfileUntil(0)
    }

    private suspend fun rules() = dao.automation().first().map { TriggerRule(it.id, it.condition, it.profileId, it.enabled) }

    /** The id of the automation rule that applies now; 0 for none. A manual hold remembers it. */
    suspend fun automationKey(): Long = Automation.match(rules(), AutomationSignals.current.value)?.id ?: 0

    suspend fun automationEnabled(): Boolean = rules().any { it.enabled }

    suspend fun delete(id: Long) {
        dao.delete(id)
        settings.setManualProfileUntil(0)
    }

    /** One table read and one settings read. */
    suspend fun state(now: ZonedDateTime = ZonedDateTime.now()): ScheduleState = Schedules.activeAt(
        dao.all().first().map { ScheduleWindow(it.id, it.profileId, it.days, it.startMinute, it.endMinute, it.enabled) },
        settings.settings.first().manualProfileUntil,
        now,
        FirewallProfile.DEFAULT_ID,
    )

    /**
     * Switches to the scheduled profile unless a manual choice holds, and returns the next boundary to arm (null:
     * no alarm). Not a manual switch, so it sets no hold. Safe to call any number of times, late or early.
     */
    suspend fun apply(now: ZonedDateTime = ZonedDateTime.now()): Instant? {
        val s = settings.settings.first()
        val scheduled = Schedules.activeAt(
            dao.all().first().map { ScheduleWindow(it.id, it.profileId, it.days, it.startMinute, it.endMinute, it.enabled) },
            0,
            now,
            FirewallProfile.DEFAULT_ID,
        )
        val match = Automation.match(rules(), AutomationSignals.current.value)
        // M7: manual hold > automation > schedule > the profile from before automation took over.
        val inHold = now.toInstant().toEpochMilli() < s.manualProfileUntil
        val held = inHold && s.manualAutomationRule == (match?.id ?: 0)
        // An automation change ends the hold for good; otherwise it would come back when the condition flips back.
        if (inHold && !held) settings.setManualProfileUntil(0)
        val target = when {
            held -> null
            match != null -> {
                if (s.automationBase == 0L && s.activeProfileId != match.profileId) settings.setAutomationBase(s.activeProfileId)
                match.profileId
            }
            else -> {
                if (s.automationBase != 0L) settings.setAutomationBase(0)
                scheduled.profileId ?: s.automationBase.takeIf { it != 0L }
            }
        }
        if (target != null && target != s.activeProfileId) settings.setActiveProfileId(target)
        return scheduled.nextBoundary
    }
}
