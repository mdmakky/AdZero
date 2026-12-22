package app.adzero.firewall

import app.adzero.engine.NetworkKind
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnderlyingNetworkTest {
    private fun a(s: String) = InetAddress.getByName(s)

    @Test fun ipv6NeedsADefaultRouteAndAGlobalAddress() {
        assertTrue(hasIpv6(listOf(a("::")), listOf(a("2001:db8::5"))))
        assertFalse("link-local only", hasIpv6(listOf(a("::")), listOf(a("fe80::1"))))
        assertFalse("no v6 default route", hasIpv6(listOf(a("0.0.0.0")), listOf(a("2001:db8::5"))))
        assertFalse("IPv4 only", hasIpv6(listOf(a("0.0.0.0")), listOf(a("192.168.0.150"))))
    }

    @Test fun kindFollowsTheTransport() {
        assertEquals(NetworkKind.WIFI, kindOf(wifi = true, cellular = false))
        assertEquals(NetworkKind.MOBILE, kindOf(wifi = false, cellular = true))
        assertEquals(NetworkKind.OTHER, kindOf(wifi = false, cellular = false)) // ethernet, USB, Bluetooth
    }
}
