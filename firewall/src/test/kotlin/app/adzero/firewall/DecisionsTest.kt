package app.adzero.firewall

import app.adzero.engine.AID_DNS
import app.adzero.engine.DeviceState
import app.adzero.engine.FirewallPolicy
import app.adzero.engine.FlowVerdict
import app.adzero.engine.Mask
import app.adzero.engine.NetworkKind
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DecisionsTest {
    private val blocked = 10_666
    private val dns = InetAddress.getByName("10.215.173.2")
    private val app = InetSocketAddress("10.215.173.1", 40_000)
    private val web = InetSocketAddress("93.184.216.34", 443)
    private var owner: (InetSocketAddress) -> Int = { 10_100 }
    private var protects = true
    private var lookupDelayMs = 0L
    private var blockUnknown = false
    private val out = LinkedBlockingQueue<Triple<Long, Int, FlowVerdict>>()
    private val protected = LinkedBlockingQueue<Int>()

    private val decisions = Decisions(
        ownerUid = { _, _, dst -> Thread.sleep(lookupDelayMs); owner(dst) },
        protect = { fd -> protected.add(fd); protects },
        policy = { FirewallPolicy(mapOf(blocked to Mask.ALL_NETWORKS), 0, blockUnknown) },
        state = { DeviceState(NetworkKind.WIFI, roaming = false, interactive = true) },
        dnsServers = setOf(dns),
        decided = { id, uid, verdict -> out.add(Triple(id, uid, verdict)) },
    )

    @After fun tearDown() = decisions.close()

    private fun next() = out.poll(2, TimeUnit.SECONDS)!!

    @Test fun allowedFlowIsProtected() {
        decisions.submit(1, TCP, app, web, fd = 7)
        assertEquals(Triple(1L, 10_100, FlowVerdict.ALLOWED), next())
        assertEquals(7, protected.poll(1, TimeUnit.SECONDS))
    }

    @Test fun blockedAppIsRefusedAndNeverProtected() {
        owner = { blocked }
        decisions.submit(2, UDP, app, web, fd = 8)
        assertEquals(Triple(2L, blocked, FlowVerdict.BLOCKED_BY_RULE), next())
        assertTrue(protected.isEmpty())
    }

    @Test fun resolverMayOnlyReachTheVirtualDns() {
        owner = { AID_DNS }
        decisions.submit(3, TCP, app, InetSocketAddress("8.8.8.8", 853), fd = 9)
        assertEquals(FlowVerdict.BLOCKED_PRIVATE_DNS, next().third)
        decisions.submit(4, UDP, app, InetSocketAddress("8.8.8.8", 443), fd = 10)
        assertEquals(FlowVerdict.BLOCKED_PRIVATE_DNS, next().third)
        decisions.submit(5, TCP, app, InetSocketAddress(dns, 53), fd = 11)
        assertEquals(FlowVerdict.ALLOWED, next().third)
    }

    @Test fun unknownFollowsTheSetting() {
        owner = { -1 }
        decisions.submit(6, TCP, app, web, fd = 12)
        assertEquals(FlowVerdict.ALLOWED_UNKNOWN, next().third)
        blockUnknown = true
        decisions.submit(7, TCP, app, web, fd = 13)
        assertEquals(FlowVerdict.BLOCKED_UNKNOWN, next().third)
    }

    @Test fun lookupFailureCountsAsUnknown() {
        owner = { throw SecurityException("not the active VPN") }
        decisions.submit(8, TCP, app, web, fd = 14)
        assertEquals(Triple(8L, -1, FlowVerdict.ALLOWED_UNKNOWN), next())
    }

    @Test fun protectFailureRefuses() {
        protects = false
        decisions.submit(9, TCP, app, web, fd = 15)
        assertEquals(FlowVerdict.FAILED, next().third)
    }

    @Test fun answersInOrderAndSubmitNeverWaitsForTheLookup() {
        lookupDelayMs = 20
        val started = System.nanoTime()
        repeat(50) { decisions.submit(it.toLong(), TCP, app, web, fd = it) }
        assertTrue("submit blocked", System.nanoTime() - started < 50_000_000)
        lookupDelayMs = 0
        repeat(50) { assertEquals(it.toLong(), next().first) }
    }

    private companion object {
        const val TCP = 6
        const val UDP = 17
    }
}
