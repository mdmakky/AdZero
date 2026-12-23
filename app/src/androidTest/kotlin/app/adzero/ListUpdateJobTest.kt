package app.adzero

import android.app.job.JobInfo
import android.app.job.JobScheduler
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.adzero.data.Settings
import app.adzero.vpn.ListUpdateJob
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** U6 (docs/m5/test-plan.md): the job exists only while the switch is on, with the constraints from settings. */
@RunWith(AndroidJUnit4::class)
class ListUpdateJobTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val scheduler = context.getSystemService(JobScheduler::class.java)

    @After fun off() = ListUpdateJob.sync(context, Settings())

    @Suppress("DEPRECATION")
    @Test fun followsTheSettings() {
        ListUpdateJob.sync(context, Settings())
        assertNull(scheduler.getPendingJob(ListUpdateJob.ID)) // D3: off by default

        ListUpdateJob.sync(context, Settings(autoUpdate = true))
        val weekly = scheduler.getPendingJob(ListUpdateJob.ID)!!
        assertEquals(TimeUnit.DAYS.toMillis(7), weekly.intervalMillis)
        assertEquals(JobInfo.NETWORK_TYPE_UNMETERED, weekly.networkType)
        assertTrue(weekly.isRequireBatteryNotLow)
        assertTrue(weekly.isPersisted)

        ListUpdateJob.sync(context, Settings(autoUpdate = true, updateIntervalHours = 24, updateUnmeteredOnly = false))
        val daily = scheduler.getPendingJob(ListUpdateJob.ID)!!
        assertEquals(TimeUnit.DAYS.toMillis(1), daily.intervalMillis)
        assertEquals(JobInfo.NETWORK_TYPE_ANY, daily.networkType)

        ListUpdateJob.sync(context, Settings())
        assertNull(scheduler.getPendingJob(ListUpdateJob.ID))
    }
}
