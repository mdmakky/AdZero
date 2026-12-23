package app.adzero.vpn

import app.adzero.engine.CheckId
import app.adzero.engine.CheckResult
import org.junit.Assert.assertEquals
import org.junit.Test

class NetChecksTest {
    @Test fun unsupportedIsNeverFailed() {
        assertEquals(NetStatus.UNSUPPORTED, NetChecks.reach(NetCheckId.IPV6, hasAddress = false, null).status)
        assertEquals(NetStatus.UNSUPPORTED, NetChecks.fromChecklist(NetCheckId.UPSTREAM, CheckResult.CouldNotCheck(CheckId.UPSTREAM, "off"), on = false).status)
        assertEquals(NetStatus.UNSUPPORTED, NetChecks.networkChange(on = false, 0, 0).status)
        assertEquals(NetStatus.UNSUPPORTED, NetChecks.conflict(ProtectionState.OFF, otherVisible = false).status)
    }

    @Test fun decisions() {
        assertEquals(NetStatus.FAILED, NetChecks.reach(NetCheckId.IPV4, true, Result.failure(java.io.IOException("refused"))).status)
        assertEquals(NetStatus.PASSED, NetChecks.reach(NetCheckId.IPV4, true, Result.success(12)).status)
        assertEquals(NetStatus.WARNING, NetChecks.internet(Caps(validated = false, portal = false, "Wi-Fi")).status)
        assertEquals(NetStatus.FAILED, NetChecks.internet(null).status)
        assertEquals(NetStatus.WARNING, NetChecks.conflict(ProtectionState.OFF_REVOKED, false).status)
        assertEquals(NetStatus.FAILED, NetChecks.vpnState(ProtectionState.OFF_REVOKED).status)
        val failing = NetChecks.protection(CheckResult.Passed(CheckId.SELF_TEST, "ok"), on = true, failuresInARow = 3)
        assertEquals(NetStatus.WARNING to NetAction.DNS_PROVIDER, failing.status to failing.action)
    }
}
