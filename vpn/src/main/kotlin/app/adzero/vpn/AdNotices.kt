package app.adzero.vpn

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Process
import app.adzero.data.ActiveAllowance
import app.adzero.data.AdSession
import app.adzero.data.AllowanceRepository
import app.adzero.engine.AdFinding
import app.adzero.engine.Confidence
import app.adzero.engine.DnsEngine
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * The engine's allowance map (M4). In the full tunnel `DnsGate` names the app before the lookup is resolved, so
 * allowances are per app. In the DNS-only tunnel the app is known only later, so any allowance lifts ad blocks for
 * every app (decision R2(b), spike S2). End times move from the wall clock to the engine's clock.
 */
internal fun engineAllowances(active: List<ActiveAllowance>, perApp: Boolean, wallNow: Long, engineNow: Long): Map<Int, Long> {
    val shift = engineNow - wallNow
    if (!perApp) return active.maxOfOrNull { it.until }?.let { mapOf(DnsEngine.ALL_APPS to it + shift) } ?: emptyMap()
    // ponytail: apps sharing a UID keep the latest end; per-package entries if shared UIDs ever matter here.
    return active.filter { it.uid != null }.groupBy { it.uid!! }.mapValues { (_, a) -> a.maxOf { it.until } + shift }
}

/**
 * When the opt-in "Ads blocked in <app>" notification is shown (decision R5): only for a high-confidence "probably
 * did not load", only for apps with notify on, at most once per app per 10 minutes, never while AdZero is on screen.
 */
internal class NoticeGate(private val clock: () -> Long) {
    private val last = HashMap<String, Long>()

    fun wanted(s: AdSession, notify: Boolean, appOnScreen: Boolean): Boolean {
        val pkg = s.packageName ?: return false
        if (!notify || appOnScreen || s.finding != AdFinding.NOT_LOADED_PROBABLY || s.confidence != Confidence.HIGH) return false
        val now = clock()
        if (last[pkg]?.let { now - it < QUIET_MS } == true) return false
        last[pkg] = now
        return true
    }

    private companion object {
        const val QUIET_MS = 10 * 60_000L
    }
}

class AdNotices internal constructor(private val context: Context) {
    fun show(s: AdSession, label: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.ads_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
        val pkg = s.packageName!!
        val id = pkg.hashCode()
        val allow = Intent(context, AllowAdsReceiver::class.java).putExtra(EXTRA_PACKAGE, pkg).putExtra(EXTRA_NOTIFICATION, id)
        val details = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.putExtra(EXTRA_ROUTE, "reward/session/${s.id}")
            ?.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_protection)
            .setContentTitle(context.getString(R.string.ads_notice_title, label))
            .setContentText(context.getString(R.string.ads_notice_text))
            .setAutoCancel(true)
            .also { b -> details?.let { b.setContentIntent(PendingIntent.getActivity(context, id, it, flags)) } }
            .addAction(
                Notification.Action.Builder(null, context.getString(R.string.ads_notice_allow), PendingIntent.getBroadcast(context, id, allow, flags)).build(),
            )
            .build()
        manager.notify(id, notification)
    }

    companion object {
        const val CHANNEL = "ads"
        const val EXTRA_PACKAGE = "app.adzero.PACKAGE"
        const val EXTRA_NOTIFICATION = "app.adzero.NOTIFICATION"

        /** A route for MainActivity to open, such as "reward/session/12". */
        const val EXTRA_ROUTE = "app.adzero.ROUTE"
        const val ALLOW_MINUTES = 15

        fun appOnScreen(context: Context): Boolean = context.getSystemService(ActivityManager::class.java).runningAppProcesses
            ?.any { it.pid == Process.myPid() && it.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND } == true
    }
}

/** The notification's "Allow 15 min" action. Not exported: only AdZero's own notification can send it. */
@AndroidEntryPoint
class AllowAdsReceiver : BroadcastReceiver() {
    @Inject lateinit var allowances: AllowanceRepository

    override fun onReceive(context: Context, intent: Intent) {
        val pkg = intent.getStringExtra(AdNotices.EXTRA_PACKAGE) ?: return
        context.getSystemService(NotificationManager::class.java).cancel(intent.getIntExtra(AdNotices.EXTRA_NOTIFICATION, 0))
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                allowances.allow(pkg, AdNotices.ALLOW_MINUTES)
            } finally {
                pending.finish()
            }
        }
    }
}
