package app.adzero.feature.firewall

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import app.adzero.data.Settings
import app.adzero.design.AdZeroTheme
import app.adzero.engine.Mask
import app.adzero.vpn.ProtectionState
import app.adzero.vpn.ProtectionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DefaultsScreenTest {
    @get:Rule val compose = createComposeRule()

    private val calls = mutableListOf<String>()

    private fun show(
        settings: Settings = Settings(firewallEnabled = true),
        unruled: Int = 0,
        state: ProtectionState = ProtectionState.ON,
        supported: Boolean = true,
    ) =
        compose.setContent {
            AdZeroTheme {
                FirewallDefaultsScreen(
                    settings = settings, unruled = unruled, status = ProtectionStatus(state),
                    onFirewallEnabledChange = { calls += "firewall=$it" },
                    onUnruledChange = { calls += "unruled=$it" },
                    onBlockUnknownChange = { calls += "unknown=$it" },
                    onOpenSettings = { calls += "settings" },
                    onOpenVpnSettings = { calls += "vpn" },
                    onBack = {},
                    supported = supported,
                )
            }
        }

    @Test fun modeChangeConfirmsWhileRunning() {
        show()
        compose.onNodeWithText("Block apps per network").performClick()
        compose.onNodeWithText("Switch the firewall?").assertExists()
        compose.onNodeWithText("Open connections will reconnect.").assertExists()
        assertEquals(emptyList<String>(), calls)
        compose.onNodeWithText("Continue").performClick()
        assertEquals(listOf("firewall=false"), calls)
    }

    /** M5: a 32-bit-only phone shows the firewall as off and unavailable, even if a restore saved it on. */
    @Test fun unsupportedPhoneCannotTurnTheFirewallOn() {
        show(Settings(firewallEnabled = true), state = ProtectionState.OFF, supported = false)
        compose.onNodeWithText("This phone runs 32-bit apps only", substring = true).assertExists()
        compose.onNodeWithText("Block apps per network").performClick()
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun modeChangeIsDirectWhenProtectionIsOff() {
        show(Settings(firewallEnabled = false), state = ProtectionState.OFF)
        compose.onNodeWithText("Block apps per network").performClick()
        assertEquals(listOf("firewall=true"), calls)
    }

    @Test fun defaultsAndUnknownTraffic() {
        show(unruled = Mask.MOBILE)
        compose.onNodeWithText("Blocked on mobile data").assertIsSelected()
        compose.onNodeWithText("Blocked everywhere").performScrollTo().performClick()
        compose.onNodeWithText("Block").performScrollTo().performClick()
        assertEquals(listOf("unruled=${Mask.ALL_NETWORKS}", "unknown=true"), calls)
        compose.onNodeWithText("Blocking it may break", substring = true).assertExists()
    }

    @Test fun lockdownGuidanceOpensVpnSettings() {
        show()
        compose.onNodeWithText("Keep the firewall on").performScrollTo().performClick()
        assertEquals(listOf("vpn"), calls)
        compose.onNodeWithText("Connection history").performScrollTo().performClick()
        assertEquals(listOf("vpn", "settings"), calls)
    }

    /** Every limit from ui-plan.md "Honest limitation copy" is in the sheet, worded as approved. */
    @Test fun aboutSheetShowsEveryLimit() {
        show()
        compose.onNodeWithText("About the firewall").performScrollTo().performClick()
        val res = InstrumentationRegistry.getInstrumentation().targetContext.resources
        val expected = listOf(
            "Per-app blocking is still being tested on real phones. Check that an app you block is really offline.",
            "Android runs one VPN at a time. Starting another VPN turns AdZero, and the firewall, off.",
            "If AdZero isn’t running, blocked apps can connect. To prevent this, turn on “Always-on VPN” and “Block connections without VPN” in Android. Then nothing connects while AdZero is off, including AdZero’s own updates.",
            "Some apps share one network identity with others. AdZero can only allow or block them together.",
            "Ping and other non-TCP/UDP traffic is refused for every app while the firewall is on. It can’t be matched to an app.",
            "Android may also cut background apps off by itself. AdZero only shows blocks it made.",
            "Some connections can’t be matched to an app. You choose whether they’re allowed.",
        )
        val shown = limits.map { res.getString(it) }
        expected.forEach { assertTrue("missing: $it", it in shown) }
        // PD1 (a): hostname Private DNS fails, as Home says; never claims filtering of those lookups.
        val privateDns = res.getString(R.string.firewall_limit_private_dns)
        assertTrue(privateDns, "sites stop loading while AdZero is on" in privateDns && "Set Private DNS to Automatic" in privateDns)
        shown.forEach { compose.onNodeWithText(it).performScrollTo().assertExists() }
    }
}
