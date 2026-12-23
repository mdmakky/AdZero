package app.adzero.vpn

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import app.adzero.data.ListUpdater
import app.adzero.data.Settings
import app.adzero.data.SettingsRepository
import dagger.hilt.android.AndroidEntryPoint
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Checks the enabled URL lists for new versions (M5, D2/D3). Exists only while the user has "Update automatically"
 * on; [sync] schedules and cancels it. A failed check waits for the next period: the list in use stays (M1).
 */
@AndroidEntryPoint
class ListUpdateJob : JobService() {
    @Inject lateinit var updater: ListUpdater
    @Inject lateinit var settings: SettingsRepository
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work = CoroutineScope(Dispatchers.Default).launch {
            // The switch may have been turned off after Android queued this run.
            if (settings.settings.first().autoUpdate) updater.updateAll()
            jobFinished(params, false)
        }
        return true
    }

    /** Constraints lost (Wi-Fi gone, battery low): stop now, and wait for the next period. */
    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return false
    }

    companion object {
        /** [WatchdogJob] is 1. Also for `adb shell cmd jobscheduler run -f app.adzero 2`. */
        const val ID = 2

        /**
         * Makes the scheduled job match [settings]: none while automatic updates are off; otherwise periodic every
         * `updateIntervalHours`, persisted, on Wi-Fi only if asked, never on a low battery. Idempotent and cheap:
         * call it after every change of those settings, at boot, after an app update and after a restore.
         */
        fun sync(context: Context, settings: Settings) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (!settings.autoUpdate) return scheduler.cancel(ID)
            val job = JobInfo.Builder(ID, ComponentName(context, ListUpdateJob::class.java))
                .setPeriodic(TimeUnit.HOURS.toMillis(settings.updateIntervalHours.coerceAtLeast(1)))
                .setRequiredNetworkType(if (settings.updateUnmeteredOnly) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY)
                .setRequiresBatteryNotLow(true)
                .setPersisted(true)
                .build()
            val pending = scheduler.getPendingJob(ID)
            // Scheduling again restarts the period, so a boot or a repeated call must not push the check back.
            @Suppress("DEPRECATION") // networkType: the value set above, simpler to compare than requiredNetwork
            val same = pending != null && pending.intervalMillis == job.intervalMillis && pending.networkType == job.networkType &&
                pending.isRequireBatteryNotLow && pending.isPersisted
            if (!same) scheduler.schedule(job)
        }
    }
}
