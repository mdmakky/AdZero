package app.adzero.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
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

@Dao
interface ScheduleDao {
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
        val state = state(now)
        val id = state.profileId
        if (id != null && id != settings.settings.first().activeProfileId) settings.setActiveProfileId(id)
        return state.nextBoundary
    }
}
