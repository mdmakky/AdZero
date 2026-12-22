package app.adzero.feature.firewall

import app.adzero.data.AppGroup
import app.adzero.engine.Mask
import java.text.Collator

enum class AppFilter { ALL, BLOCKED, ACTIVE, SYSTEM }

enum class AppSort { NAME, ACTIVE, BLOCKED }

/**
 * FirewallPolicy never blocks UIDs below 10000 in any user (open question S1), so the UI must not offer it.
 * The constants repeat android.os.Process values, as FirewallPolicy does.
 */
val AppGroup.blockable get() = uid % 100_000 >= 10_000

/** The block mask that applies to this group: its own rule, or the profile default when it has none. */
fun AppGroup.effective(unruled: Int) = if (!blockable) 0 else mask ?: unruled

/** The effect of [mask] in words, one resource per part, joined with " · " on screen. */
internal fun summary(mask: Int): List<Int> {
    if (mask and Mask.ALL_NETWORKS == Mask.ALL_NETWORKS) return listOf(R.string.firewall_blocked)
    val parts = mutableListOf<Int>()
    when {
        mask and Mask.MOBILE != 0 -> parts += R.string.firewall_wifi_only
        mask and Mask.WIFI != 0 -> {
            parts += R.string.firewall_mobile_only
            if (mask and Mask.ROAMING != 0) parts += R.string.firewall_blocked_roaming
        }
        mask and Mask.ROAMING != 0 -> parts += R.string.firewall_blocked_roaming
    }
    if (mask and Mask.SCREEN_OFF != 0) parts += R.string.firewall_blocked_screen_off
    return parts.ifEmpty { listOf(R.string.firewall_allowed) }
}

private const val DAY_MS = 86_400_000L

/** The list rows for the current search, filter and sort. Cheap enough to run per keystroke for a few hundred apps. */
internal fun visible(
    groups: List<AppGroup>,
    unruled: Int,
    lastActive: Map<Int, Long>,
    query: String,
    filter: AppFilter,
    sort: AppSort,
    now: Long,
): List<AppGroup> {
    val q = query.trim()
    val recent = now - DAY_MS
    val shown = groups.filter { g ->
        val matches = q.isEmpty() || g.label.contains(q, ignoreCase = true) ||
            g.packages.any { it.packageName.contains(q, ignoreCase = true) }
        matches && when (filter) {
            AppFilter.ALL -> !g.system
            AppFilter.BLOCKED -> g.effective(unruled) != 0
            AppFilter.ACTIVE -> (lastActive[g.uid] ?: 0L) >= recent
            AppFilter.SYSTEM -> g.system
        }
    }
    val collator = Collator.getInstance()
    val byName = compareBy<AppGroup, String>(collator) { it.label }
    return shown.sortedWith(
        when (sort) {
            AppSort.NAME -> byName
            AppSort.ACTIVE -> compareByDescending<AppGroup> { lastActive[it.uid] ?: 0L }.then(byName)
            AppSort.BLOCKED -> compareByDescending<AppGroup> { it.effective(unruled) != 0 }.then(byName)
        },
    )
}
