package app.adzero.vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.adzero.data.SettingsRepository
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Turns protection back on after a reboot or an app update, and re-arms the schedule alarm after those and after
 * a clock or time-zone change: reboot and force-stop cancel alarms, and a zone change moves every local boundary.
 * Also keeps the opt-in list update job (M5 LU) in line with its setting after a reboot or an update.
 */
@AndroidEntryPoint
class RestoreReceiver : BroadcastReceiver() {
    @Inject lateinit var protection: Protection
    @Inject lateinit var schedule: ScheduleAlarm
    @Inject lateinit var settings: SettingsRepository

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                schedule.sync()
                if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
                    // A persisted job survives a reboot but not every update path; sync() is idempotent.
                    ListUpdateJob.sync(context, settings.settings.first())
                    protection.restore()
                }
            } finally {
                pending.finish()
            }
        }
    }
}
