package app.adzero.vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RetryPolicyTest {
    private var now = 1_000_000L
    private val policy = RetryPolicy { now }

    private fun fail(after: Long = 10): Long {
        policy.trying()
        now += after
        return policy.failed()
    }

    @Test fun waitsGrowToAMinuteAndStayThere() =
        assertEquals(listOf(1L, 2, 4, 8, 16, 30, 60, 60, 60), List(9) { fail() / 1_000 })

    @Test fun givesUpAtTheSixthFailureOnlyWhenNothingIsBlocked() {
        repeat(5) { fail(); assertFalse(policy.giveUp(blocked = false)) }
        fail()
        assertTrue(policy.giveUp(blocked = false))
        repeat(100) { fail(); assertFalse(policy.giveUp(blocked = true)) }
    }

    @Test fun aStableTunnelOrAResetStartsTheCountAgain() {
        repeat(5) { fail() }
        assertEquals(1_000, fail(after = 60_001))
        repeat(5) { fail() }
        policy.reset()
        assertEquals(1_000, fail())
        assertFalse(policy.giveUp(blocked = false))
    }

    @Test fun earlyTriesAreFiveSecondsApart() {
        policy.trying()
        assertEquals(5_000, policy.untilEarlyTry())
        now += 3_000
        assertEquals(2_000, policy.untilEarlyTry())
        now += 60_000
        assertEquals(0, policy.untilEarlyTry())
    }
}
