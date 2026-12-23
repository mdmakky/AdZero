package app.adzero.vpn

import app.adzero.engine.ResolverHealth
import app.adzero.engine.ResolverStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtectionHealthTest {
    private val now = 10L * 24 * 3600 * 1000
    private val good = HealthInputs(
        state = ProtectionState.ON, privateDnsHost = null, failuresInARow = 0, enabledLists = 2,
        resolvers = ResolverStatus(ResolverHealth("Cloudflare", true, null), null, false),
        protocol = "DNS over HTTPS", primary = "Cloudflare", fallback = null,
        firewallSupported = true, firewallOn = false, firewallRunning = false,
        threats = listOf(ThreatList(true, now - 3_600_000, null)), automationRules = 0, now = now,
    )

    private fun overall(i: HealthInputs) = ProtectionHealth.assess(i).overall

    @Test fun protectedOnlyWhenEveryEssentialPartIsOk() {
        assertEquals(Overall.PROTECTED, overall(good)) // firewall off and no fallback are choices, not gaps
        assertEquals(Overall.NOT_PROTECTED, overall(good.copy(state = ProtectionState.OFF)))
        for (gap in listOf(
            good.copy(enabledLists = 0),
            good.copy(threats = emptyList()),
            good.copy(threats = listOf(ThreatList(true, now - 4L * 24 * 3600 * 1000, null))),
            good.copy(threats = listOf(ThreatList(true, now, "NETWORK"))),
            good.copy(resolvers = ResolverStatus(ResolverHealth("Cloudflare", false, "timeout"), null, false)),
            good.copy(privateDnsHost = "dns.example"),
            good.copy(failuresInARow = 3),
        )) assertEquals(gap.toString(), Overall.GAPS, overall(gap))
    }

    @Test fun fallbackInUseIsAWarningAndUnsupportedFirewallIsNotAGap() {
        val usingFallback = good.copy(
            fallback = "Quad9",
            resolvers = ResolverStatus(ResolverHealth("Cloudflare", false, "timeout"), ResolverHealth("Quad9", true, null), true),
        )
        val h = ProtectionHealth.assess(usingFallback)
        assertEquals(Overall.GAPS, h.overall)
        assertEquals(HealthLevel.WARNING, h.items.single { it.part == HealthPart.ENCRYPTED_DNS }.level)
        val unsupported = ProtectionHealth.assess(good.copy(firewallSupported = false))
        assertEquals(Overall.PROTECTED, unsupported.overall)
        assertEquals(HealthLevel.UNSUPPORTED, unsupported.items.single { it.part == HealthPart.FIREWALL }.level)
        assertTrue(Overall.entries.none { "FULL" in it.name })
    }
}
