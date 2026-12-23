package app.adzero.vpn.banking

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.util.Log

/** One activity coming to the front or leaving it. */
internal data class ScreenEvent(val packageName: String, val activity: String?, val resumed: Boolean)

/**
 * The activity in front after [events] (oldest first), starting from [last]. Replaying events that were already
 * applied gives the same answer, so callers may query overlapping windows.
 * ponytail: the newest resumed activity only, so in split screen a banking app can count as "left"; that errs
 * towards protection. Track every resumed activity if split screen ever matters.
 */
internal fun latestForeground(last: ScreenEvent?, events: List<ScreenEvent>): ScreenEvent? = events.fold(last) { front, e ->
    when {
        e.resumed -> e
        // Only the activity in front can clear it: the previous one may report late.
        front != null && front.packageName == e.packageName && front.activity == e.activity -> null
        else -> front
    }
}

/** The app in front, from Android's usage events. Needs Usage access. Keeps one activity name in memory, stores nothing. */
internal class ForegroundApp(context: Context) {
    private val usage = context.getSystemService(UsageStatsManager::class.java)
    private var front: ScreenEvent? = null
    private var readUntil = 0L

    /** Blocks on a system service call. Usage events use the wall clock. */
    fun read(now: Long = System.currentTimeMillis()): String? {
        // Everything since the last read, plus some overlap because events can arrive late. After a clock change or
        // at the start it looks back far enough to find an app that has been open for a while.
        val from = if (readUntil in 1..now) readUntil - OVERLAP_MS else now - LOOK_BACK_MS
        val events = try {
            usage.queryEvents(from, now)
        } catch (e: RuntimeException) {
            Log.w("AdZeroBanking", "Usage events not readable", e)
            null
        } ?: return front?.packageName // keep the last answer rather than flap
        val read = buildList {
            val e = UsageEvents.Event()
            while (events.getNextEvent(e)) {
                val resumed = e.eventType == UsageEvents.Event.ACTIVITY_RESUMED
                if (resumed || e.eventType == UsageEvents.Event.ACTIVITY_PAUSED) add(ScreenEvent(e.packageName ?: continue, e.className, resumed))
            }
        }
        front = latestForeground(front, read)
        readUntil = now
        return front?.packageName
    }

    private companion object {
        const val OVERLAP_MS = 10_000L
        const val LOOK_BACK_MS = 3 * 60 * 60_000L
    }
}
