package app.adzero.vpn

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import app.adzero.data.AutomationSignals
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.adzero.data.ScheduleRepository
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch

/** The schedule alarm fired. Only writes the active profile; never starts the VPN (research Q3). */
@AndroidEntryPoint
class ScheduleReceiver : BroadcastReceiver() {
    @Inject lateinit var alarm: ScheduleAlarm

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                alarm.sync()
            } finally {
                pending.finish()
            }
        }
    }
}

/**
 * Every schedule trigger ends in [sync]: the alarm, screen-on, tunnel start, boot, app update, time and zone
 * changes, and schedule edits. Each one computes the profile from scratch and re-arms, so none "applies the next step".
 */
@Singleton
class ScheduleAlarm @Inject constructor(
    @ApplicationContext private val context: Context,
    private val schedules: ScheduleRepository,
) {
    suspend fun sync() = arm(schedules.apply())

    /** Service hook: once at tunnel start, then at every screen-on while a live schedule exists. Runs until cancelled. */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun follow() = coroutineScope {
        sync()
        // drop(1): screenOn() starts with the current state, which the sync above already covered.
        launch {
            schedules.anyLive.flatMapLatest { live -> if (live) screenOn(context).drop(1).filter { it } else emptyFlow() }
                .collect { sync() }
        }
        // M7: automation signals, read only while an enabled rule exists. Cleared when protection stops.
        try {
            schedules.automationLive.flatMapLatest { live -> if (live) automationSignals(context) else flowOf(null) }
                .collect {
                    AutomationSignals.current.value = it
                    sync()
                }
        } finally {
            // Protection stopped: no rule applies any more, so the profile from before automation comes back.
            if (AutomationSignals.current.value != null) {
                AutomationSignals.current.value = null
                withContext(NonCancellable) { sync() }
            }
        }
    }

    /**
     * Inexact, no exact-alarm permission (D5). setAndAllowWhileIdle, not setWindow: in deep Doze setWindow waited
     * for an idle exit (> 10 min), the while-idle alarm fired 1.5–2.6 min late (spike S-A).
     */
    private fun arm(at: Instant?) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        if (at == null) {
            scheduleIntent(context, PendingIntent.FLAG_NO_CREATE)?.let {
                alarms.cancel(it)
                it.cancel()
            }
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), scheduleIntent(context, PendingIntent.FLAG_UPDATE_CURRENT)!!)
        }
    }

    companion object {
        /** True while a schedule alarm is armed; for tests (test-plan A7). */
        fun armed(context: Context): Boolean = scheduleIntent(context, PendingIntent.FLAG_NO_CREATE) != null
    }
}

private fun scheduleIntent(context: Context, flags: Int): PendingIntent? =
    PendingIntent.getBroadcast(context, 0, Intent(context, ScheduleReceiver::class.java), flags or PendingIntent.FLAG_IMMUTABLE)
