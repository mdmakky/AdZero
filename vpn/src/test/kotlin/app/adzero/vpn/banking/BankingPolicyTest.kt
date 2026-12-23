package app.adzero.vpn.banking

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BankingPolicyTest {
    private val policy = BankingPolicy()
    private var now = 1_000_000L

    private fun at(
        front: String?, after: Long = 1_000, enabled: Boolean = true, access: Boolean = true, lockdown: Boolean = false,
        packages: Set<String> = setOf(A, B),
    ): String? {
        now += after
        return policy.decide(BankingInput(enabled, packages, access, lockdown, front, GRACE, now))
    }

    @Test fun firstDecisionPausesWhenABankingAppIsAlreadyOpen() = assertEquals(A, at(A))

    @Test fun otherAppsNeverPause() {
        assertNull(at(HOME))
        assertNull(at(null))
    }

    @Test fun leavingResumesExactlyWhenTheGraceEnds() {
        at(A)
        assertEquals(A, at(HOME))
        assertEquals(A, at(HOME, GRACE - 1))
        assertNull(at(HOME, 1))
    }

    @Test fun comingBackInsideTheGraceStaysPausedAndStartsItAfresh() {
        at(A)
        at(HOME)
        assertEquals(A, at(A, GRACE - 1))
        assertEquals(A, at(HOME, 5_000))
        assertEquals(A, at(HOME, GRACE - 1))
        assertNull(at(HOME, 1))
    }

    @Test fun switchingBetweenBankingAppsNeverResumesInBetween() {
        assertEquals(A, at(A))
        assertEquals(B, at(B))
        assertEquals(B, at(HOME))
        assertEquals(A, at(A))
    }

    @Test fun neverPausesWhileOffWithoutAccessOrUnderLockdown() {
        assertNull(at(A, enabled = false))
        assertNull(at(A, access = false))
        assertNull(at(A, lockdown = true))
    }

    @Test fun turningOffLosingAccessOrLockdownResumesAtOnce() {
        at(A)
        assertNull(at(A, enabled = false))
        at(A)
        assertNull(at(null, access = false))
        at(A)
        assertNull(at(A, lockdown = true))
    }

    @Test fun removingTheAppResumesAtOnce() {
        at(A)
        assertNull(at(A, packages = setOf(B)))
        at(B)
        at(HOME)
        assertNull("also during its grace", at(HOME, 1, packages = setOf(A)))
    }

    @Test fun screenOffCountsAsLeaving() {
        at(A)
        assertEquals(A, at(null))
        assertNull(at(null, GRACE))
    }

    @Test fun longestPauseEndsAndTheSameAppHasToLeaveFirst() {
        at(A)
        assertEquals(A, at(A, BankingPolicy.MAX_PAUSE_MS - 1))
        assertNull(policy.takeCapped())
        assertNull(at(A, 1))
        assertEquals(A, policy.takeCapped())
        assertNull("told once", policy.takeCapped())
        assertNull(at(A, 60_000))
        assertNull("the gap between two of its screens is not leaving", at(null))
        assertNull(at(A))
        assertNull(at(HOME))
        assertEquals(A, at(A))
    }

    @Test fun switchingBankingAppsDoesNotExtendTheLongestPause() {
        at(A)
        at(B, BankingPolicy.MAX_PAUSE_MS - 1)
        assertNull(at(B, 1))
        assertEquals("another banking app is a new visit", A, at(A))
    }

    @Test fun resumeNowHoldsUntilTheAppHasLeft() {
        at(A)
        policy.resumeNow(now)
        assertNull(policy.paused)
        assertNull(at(A))
        assertNull(at(A, 60_000))
        assertNull(at(HOME))
        assertEquals(A, at(A))
    }

    @Test fun resumeNowWithoutAPauseDoesNothing() {
        policy.resumeNow(now)
        assertEquals(A, at(A))
    }

    @Test fun quickSwitchingIsHeldUntilTheAppSettles() {
        // Six changes in quick succession; removing the app resumes without a grace period.
        repeat(3) {
            assertEquals(A, at(A, 100))
            assertNull(at(HOME, 100, packages = emptySet()))
        }
        assertNull("held", at(A, 100))
        assertNull(at(A, BankingPolicy.SETTLE_MS - 1))
        assertEquals("settled", A, at(A, 1))
    }

    @Test fun theHoldNeverKeepsProtectionDownWhenItMustResumeAtOnce() {
        repeat(3) {
            at(A, 100)
            at(HOME, 100, enabled = false)
        }
        at(A, 100)
        at(A, BankingPolicy.SETTLE_MS)
        assertEquals(A, policy.paused)
        assertNull(at(HOME, 100, enabled = false))
    }

    private companion object {
        const val A = "bank.a"
        const val B = "bank.b"
        const val HOME = "launcher"
        const val GRACE = 8_000L
    }
}
