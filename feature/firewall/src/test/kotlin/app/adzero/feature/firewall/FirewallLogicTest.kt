package app.adzero.feature.firewall

import app.adzero.data.AppGroup
import app.adzero.data.InstalledPackage
import app.adzero.engine.Mask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FirewallLogicTest {
    private fun group(uid: Int, label: String, mask: Int? = null, system: Boolean = false, pkg: String = "com.$label") =
        AppGroup(uid, listOf(InstalledPackage(pkg.lowercase(), uid, label, system)), mask, conflicting = false)

    @Test fun summaryNamesTheResolvedEffect() {
        assertEquals(listOf(R.string.firewall_allowed), summary(0))
        assertEquals(listOf(R.string.firewall_blocked), summary(Mask.ALL_NETWORKS or Mask.ROAMING))
        assertEquals(listOf(R.string.firewall_wifi_only), summary(Mask.MOBILE))
        assertEquals(listOf(R.string.firewall_mobile_only), summary(Mask.WIFI))
        assertEquals(listOf(R.string.firewall_mobile_only, R.string.firewall_blocked_roaming), summary(Mask.WIFI or Mask.ROAMING))
        assertEquals(listOf(R.string.firewall_blocked_roaming), summary(Mask.ROAMING))
        assertEquals(listOf(R.string.firewall_wifi_only, R.string.firewall_blocked_screen_off), summary(Mask.MOBILE or Mask.SCREEN_OFF))
        // Screen-off adds nothing when every network is already blocked.
        assertEquals(listOf(R.string.firewall_blocked), summary(Mask.ALL_NETWORKS or Mask.SCREEN_OFF))
    }

    @Test fun systemUidsAreNotBlockable() {
        assertFalse(group(1000, "Android").blockable)
        assertFalse(group(1_001_000, "Android, work profile").blockable)
        assertTrue(group(10_123, "Chrome", system = true).blockable)
    }

    @Test fun filtersSearchAndSort() {
        val news = group(10_001, "News", mask = Mask.ALL_NETWORKS)
        val chat = group(10_002, "Chat")
        val game = group(10_003, "game", mask = 0)
        val services = group(10_004, "Services", system = true)
        val all = listOf(chat, game, news, services)
        val day = 86_400_000L
        val active = mapOf(10_003 to 5 * day, 10_002 to 1 * day)

        fun run(query: String = "", filter: AppFilter = AppFilter.ALL, sort: AppSort = AppSort.NAME, unruled: Int = 0) =
            visible(all, unruled, active, query, filter, sort, now = 5 * day).map { it.label }

        assertEquals(listOf("Chat", "game", "News"), run())
        assertEquals(listOf("News"), run(filter = AppFilter.BLOCKED))
        // A default that blocks applies to every app without its own rule; "game" is explicitly allowed.
        assertEquals(listOf("Chat", "News", "Services"), run(filter = AppFilter.BLOCKED, unruled = Mask.MOBILE))
        assertEquals(listOf("game"), run(filter = AppFilter.ACTIVE))
        assertEquals(listOf("Services"), run(filter = AppFilter.SYSTEM))
        assertEquals(listOf("News"), run(query = "com.NEWS"))
        assertEquals(listOf("game", "Chat", "News"), run(sort = AppSort.ACTIVE))
        assertEquals(listOf("News", "Chat", "game"), run(sort = AppSort.BLOCKED))
    }
}
