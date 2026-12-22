package app.adzero.engine

import app.adzero.engine.FlowVerdict.ALLOWED
import app.adzero.engine.FlowVerdict.ALLOWED_UNKNOWN
import app.adzero.engine.FlowVerdict.BLOCKED_BY_DEFAULT
import app.adzero.engine.FlowVerdict.BLOCKED_BY_RULE
import app.adzero.engine.FlowVerdict.BLOCKED_SCREEN_OFF
import app.adzero.engine.FlowVerdict.BLOCKED_UNKNOWN
import app.adzero.engine.NetworkKind.MOBILE
import app.adzero.engine.NetworkKind.NONE
import app.adzero.engine.NetworkKind.OTHER
import app.adzero.engine.NetworkKind.WIFI
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FirewallPolicyTest {
    private val app = 10_100

    private fun state(network: NetworkKind = WIFI, roaming: Boolean = false, interactive: Boolean = true) =
        DeviceState(network, roaming, interactive)

    private fun rule(mask: Int, unruled: Int = 0, blockUnknown: Boolean = false) =
        FirewallPolicy(mapOf(app to mask), unruled, blockUnknown)

    @Test fun fullBlockOnAnyNetwork() {
        val policy = rule(Mask.ALL_NETWORKS)
        for (network in listOf(WIFI, MOBILE, OTHER)) assertEquals(BLOCKED_BY_RULE, policy.decide(app, state(network)))
    }

    @Test fun mobileRule() {
        val policy = rule(Mask.MOBILE)
        assertEquals(ALLOWED, policy.decide(app, state(WIFI)))
        assertEquals(BLOCKED_BY_RULE, policy.decide(app, state(MOBILE)))
    }

    @Test fun roamingRule() {
        val policy = rule(Mask.ROAMING)
        assertEquals(ALLOWED, policy.decide(app, state(MOBILE, roaming = false)))
        assertEquals(BLOCKED_BY_RULE, policy.decide(app, state(MOBILE, roaming = true)))
        assertEquals(ALLOWED, policy.decide(app, state(WIFI, roaming = true)))
    }

    @Test fun screenOffRule() {
        val policy = rule(Mask.SCREEN_OFF)
        assertEquals(ALLOWED, policy.decide(app, state(interactive = true)))
        assertEquals(BLOCKED_SCREEN_OFF, policy.decide(app, state(interactive = false)))
    }

    @Test fun networkReasonWinsOverScreenOff() {
        assertEquals(BLOCKED_BY_RULE, rule(Mask.WIFI or Mask.SCREEN_OFF).decide(app, state(WIFI, interactive = false)))
    }

    @Test fun unruledDefault() {
        assertEquals(ALLOWED, FirewallPolicy(emptyMap(), 0, false).decide(app, state(MOBILE)))
        assertEquals(BLOCKED_BY_DEFAULT, FirewallPolicy(emptyMap(), Mask.MOBILE, false).decide(app, state(MOBILE)))
    }

    @Test fun unknownUid() {
        assertEquals(ALLOWED_UNKNOWN, FirewallPolicy(emptyMap(), 0, blockUnknown = false).decide(-1, state()))
        assertEquals(BLOCKED_UNKNOWN, FirewallPolicy(emptyMap(), 0, blockUnknown = true).decide(-1, state()))
    }

    /** PD1: 1051 (DNS resolver) is treated like any other system UID here; the DNS-address check lives in K1. */
    @Test fun systemUidsNeverBlocked() {
        val policy = FirewallPolicy(mapOf(1000 to ALL, AID_DNS to ALL), ALL, blockUnknown = true)
        for (uid in listOf(1000, AID_DNS, 1073)) assertEquals(ALLOWED, policy.decide(uid, state(MOBILE, true, false)))
    }

    @Test fun secondaryUserUsesItsOwnEntryAndSystemRangeByAppId() {
        val otherUser = 1_010_234
        val policy = FirewallPolicy(mapOf(otherUser to Mask.WIFI), 0, false)
        assertEquals(BLOCKED_BY_RULE, policy.decide(otherUser, state(WIFI)))
        assertEquals(ALLOWED, policy.decide(10_234, state(WIFI)))
        assertEquals(ALLOWED, FirewallPolicy(emptyMap(), ALL, false).decide(1_001_000, state(WIFI)))
    }

    @Test fun otherFollowsWifiAndNoneAllows() {
        val policy = rule(Mask.WIFI)
        assertEquals(BLOCKED_BY_RULE, policy.decide(app, state(OTHER)))
    }

    // Before the network underneath is known (the tunnel's first moments), a protected socket can still
    // reach the default network, so any network rule must hold.
    @Test fun unknownNetworkBlocksAppsBlockedOnAnyNetwork() {
        assertEquals(BLOCKED_BY_RULE, rule(Mask.WIFI).decide(app, state(NONE)))
        assertEquals(BLOCKED_BY_RULE, rule(Mask.MOBILE).decide(app, state(NONE)))
        assertEquals(ALLOWED, rule(Mask.SCREEN_OFF).decide(app, state(NONE)))
    }

    @Test fun openAllowsEverything() {
        assertEquals(ALLOWED, FirewallPolicy.OPEN.decide(app, state(MOBILE, true, false)))
        assertEquals(ALLOWED_UNKNOWN, FirewallPolicy.OPEN.decide(-1, state()))
    }

    @Test fun blockedUidsFiltersByDecide() {
        val policy = FirewallPolicy(mapOf(10_001 to Mask.MOBILE, 10_002 to Mask.SCREEN_OFF), 0, blockUnknown = true)
        val among = intArrayOf(10_001, 10_002, 10_003, 1000, -1)
        assertArrayEquals(intArrayOf(10_001, -1), policy.blockedUids(state(MOBILE), among))
        assertArrayEquals(intArrayOf(10_002, -1), policy.blockedUids(state(WIFI, interactive = false), among))
        assertArrayEquals(intArrayOf(), FirewallPolicy.OPEN.blockedUids(state(MOBILE, true, false), among))
    }

    /** Loose guard only; the real budget is measured on device. */
    @Test fun decideDoesNotAllocatePerCall() {
        val policy = FirewallPolicy((0 until 500).associate { 10_000 + it to (it % 16) }, 0, false)
        val s = state(MOBILE, interactive = false)
        repeat(100_000) { policy.decide(10_000 + it % 600, s) } // warm up
        val rt = Runtime.getRuntime()
        System.gc()
        val before = rt.totalMemory() - rt.freeMemory()
        var blocked = 0
        for (i in 0 until 1_000_000) if (policy.decide(10_000 + i % 600, s).blocked) blocked++
        val grown = rt.totalMemory() - rt.freeMemory() - before
        assertTrue(blocked > 0)
        // A boxed Integer per call would be ~16 MB.
        assertTrue("grew $grown bytes", grown < 8_000_000)
    }

    private companion object {
        const val ALL = Mask.WIFI or Mask.MOBILE or Mask.ROAMING or Mask.SCREEN_OFF
    }
}
