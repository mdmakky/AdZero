package app.adzero.engine

import app.adzero.engine.CheckResult.CouldNotCheck
import app.adzero.engine.CheckResult.Failed
import app.adzero.engine.CheckResult.NotApplicable
import app.adzero.engine.CheckResult.Passed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PrivacyScoreTest {
    private fun all(result: (CheckId) -> CheckResult) = CheckId.entries.map(result)

    @Test fun weightsArePinned() {
        // Changing a weight changes what users see; update this line only on purpose.
        assertEquals(
            "SELF_TEST=25 UPSTREAM=10 PRIVATE_DNS=15 ALWAYS_ON=10 LOCKDOWN=10 IPV6=5 LIST_AGE=10 TRACKER_LIST=10 OWN_DNS_APPS=5",
            CheckId.entries.joinToString(" ") { "$it=${PrivacyScore.WEIGHTS.getValue(it)}" },
        )
        assertEquals(100, PrivacyScore.WEIGHTS.values.sum())
    }

    @Test fun passedEarnsWeightAndFailedEarnsNothing() {
        assertEquals(100, PrivacyScore.score(all { Passed(it, "") }).points)
        assertEquals(0, PrivacyScore.score(all { Failed(it, "", null) }).points)
        val noLockdown = all { if (it == CheckId.LOCKDOWN || it == CheckId.ALWAYS_ON) Failed(it, "", "Open VPN settings") else Passed(it, "") }
        assertEquals(80, PrivacyScore.score(noLockdown).points)
    }

    @Test fun anyCheckThatCouldNotRunHidesTheNumber() {
        val one = all { if (it == CheckId.OWN_DNS_APPS) CouldNotCheck(it, "firewall off") else Passed(it, "") }
        val result = PrivacyScore.score(one)
        assertNull(result.points)
        assertEquals(one, result.checks)
    }

    @Test fun checksThatDoNotApplyLeaveTheTotal() {
        // Without IPv6 the IPv6 check does not apply: 95 points available, scaled to 100.
        val noIpv6 = all { if (it == CheckId.IPV6) NotApplicable(it) else Passed(it, "") }
        assertEquals(100, PrivacyScore.score(noIpv6).points)
        val failedSelfTest = all { if (it == CheckId.IPV6) NotApplicable(it) else if (it == CheckId.SELF_TEST) Failed(it, "", null) else Passed(it, "") }
        assertEquals(74, PrivacyScore.score(failedSelfTest).points) // 70 / 95, rounded
        assertNull(PrivacyScore.score(all { NotApplicable(it) }).points)
        assertNull(PrivacyScore.score(emptyList()).points)
    }
}
