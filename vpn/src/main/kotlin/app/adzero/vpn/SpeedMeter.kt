package app.adzero.vpn

import android.content.Context
import android.text.format.Formatter

/** What the phone is moving right now, in bytes per second. */
data class Speed(val down: Long, val up: Long) {
    fun text(context: Context): String =
        context.getString(R.string.vpn_speed, Formatter.formatShortFileSize(context, down), Formatter.formatShortFileSize(context, up))
}

internal data class ByteCounts(val rx: Long, val tx: Long)

/** Turns growing byte counters, one pair per network interface, into a speed. */
internal class SpeedMeter {
    private var last: Map<String, ByteCounts> = emptyMap()
    private var lastAt = 0L

    /**
     * Null for the first sample. An interface counts from the second time it is seen, so a new network does not show
     * up as one big jump, and a counter that starts over (the interface was made again) counts as nothing.
     */
    fun sample(nowMs: Long, counts: Map<String, ByteCounts>): Speed? {
        val before = last
        val ms = nowMs - lastAt
        val first = lastAt == 0L
        last = counts
        lastAt = nowMs
        if (first || ms <= 0) return null
        fun perSecond(of: (ByteCounts) -> Long) =
            counts.entries.sumOf { (name, now) -> before[name]?.let { (of(now) - of(it)).coerceAtLeast(0) } ?: 0L } * 1000 / ms
        return Speed(down = perSecond { it.rx }, up = perSecond { it.tx })
    }
}
