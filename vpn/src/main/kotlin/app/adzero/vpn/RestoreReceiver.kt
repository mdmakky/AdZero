package app.adzero.vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Turns protection back on after a reboot or an app update, and re-arms the schedule alarm after those and after
 * a clock or time-zone change: reboot and force-stop cancel alarms, and a zone change moves every local boundary.
 */
@AndroidEntryPoint
class RestoreReceiver : BroadcastReceiver() {
    @Inject lateinit var protection: Protection
    @Inject lateinit var schedule: ScheduleAlarm

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                schedule.sync()
                if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) protection.restore()
            } finally {
                pending.finish()
            }
        }
    }
}
