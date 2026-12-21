package app.adzero.vpn

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import dagger.hilt.android.AndroidEntryPoint
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Brings protection back after Android kills the process. START_STICKY is not enough: when the process
 * dies the system tears down the VPN first, fails to unbind the dead service and never restarts it
 * (seen on Android 15). 15 minutes is the shortest period Android allows.
 */
@AndroidEntryPoint
class WatchdogJob : JobService() {
    @Inject lateinit var protection: Protection

    override fun onStartJob(params: JobParameters): Boolean {
        CoroutineScope(Dispatchers.Default).launch {
            protection.restore()
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = false

    companion object {
        private const val ID = 1

        fun schedule(context: Context) {
            val job = JobInfo.Builder(ID, ComponentName(context, WatchdogJob::class.java))
                .setPeriodic(TimeUnit.MINUTES.toMillis(15))
                .setPersisted(true)
                .build()
            context.getSystemService(JobScheduler::class.java).schedule(job)
        }

        fun cancel(context: Context) = context.getSystemService(JobScheduler::class.java).cancel(ID)
    }
}
