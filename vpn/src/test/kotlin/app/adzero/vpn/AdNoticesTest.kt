package app.adzero.vpn

import app.adzero.data.ActiveAllowance
import app.adzero.data.AdSession
import app.adzero.engine.AdFinding
import app.adzero.engine.Confidence
import app.adzero.engine.DnsEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdNoticesTest {
    private fun session(pkg: String? = "com.game", finding: AdFinding = AdFinding.NOT_LOADED_PROBABLY, confidence: Confidence = Confidence.HIGH) =
        AdSession(1, 10_100, pkg, 0, 0, "applovin", 3, 0, finding, confidence)

    @Test fun allowancesArePerAppInTheFullTunnelAndForEveryAppOtherwise() {
        val active = listOf(ActiveAllowance("a", 10_100, 5_000), ActiveAllowance("b", 10_200, 9_000), ActiveAllowance("gone", null, 7_000))
        // Wall clock 1,000 is engine clock 101,000.
        assertEquals(mapOf(10_100 to 105_000L, 10_200 to 109_000L), engineAllowances(active, perApp = true, 1_000, 101_000))
        assertEquals(mapOf(DnsEngine.ALL_APPS to 109_000L), engineAllowances(active, perApp = false, 1_000, 101_000))
        assertEquals(emptyMap<Int, Long>(), engineAllowances(emptyList(), perApp = false, 1_000, 101_000))
    }

    @Test fun noticeOnlyForOptedInHighConfidenceFailuresAtMostEveryTenMinutes() {
        var now = 0L
        val gate = NoticeGate { now }
        assertFalse(gate.wanted(session(), notify = false, appOnScreen = false))
        assertFalse(gate.wanted(session(), notify = true, appOnScreen = true))
        assertFalse(gate.wanted(session(confidence = Confidence.MEDIUM), notify = true, appOnScreen = false))
        assertFalse(gate.wanted(session(finding = AdFinding.PARTLY_BLOCKED), notify = true, appOnScreen = false))
        assertFalse(gate.wanted(session(pkg = null), notify = true, appOnScreen = false))
        assertTrue(gate.wanted(session(), notify = true, appOnScreen = false))
        now = 9 * 60_000L
        assertFalse(gate.wanted(session(), notify = true, appOnScreen = false))
        assertTrue(gate.wanted(session(pkg = "com.other"), notify = true, appOnScreen = false))
        now = 10 * 60_000L
        assertTrue(gate.wanted(session(), notify = true, appOnScreen = false))
    }
}
