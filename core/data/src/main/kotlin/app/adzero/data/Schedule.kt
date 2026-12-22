package app.adzero.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow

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

/** M5 Task 0: plain CRUD. Lane LA adds the "which profile now" logic and the alarm. */
@Singleton
class ScheduleRepository @Inject constructor(private val dao: ScheduleDao) {
    val schedules: Flow<List<ProfileSchedule>> = dao.all()

    /** Inserts when [ProfileSchedule.id] is 0; returns the row id (or -1 on a plain update, as Room's upsert does). */
    suspend fun put(schedule: ProfileSchedule): Long = dao.put(schedule)

    suspend fun delete(id: Long) = dao.delete(id)
}
