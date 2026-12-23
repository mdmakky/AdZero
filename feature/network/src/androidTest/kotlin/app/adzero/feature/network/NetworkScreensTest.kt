package app.adzero.feature.network

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import app.adzero.data.Usage
import app.adzero.data.UsageRecord
import app.adzero.design.AdZeroTheme
import app.adzero.engine.FlowVerdict
import app.adzero.engine.NetworkKind
import app.adzero.firewall.LiveConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class NetworkScreensTest {
    @get:Rule val rule = createComposeRule()

    @Test fun noAccessOffersOnlyTheSettingsPage() {
        var granted = false
        rule.setContent {
            AdZeroTheme { DataUsageScreen(UsageState.NoAccess, NetRange.TODAY, { null }, {}, { granted = true }, {}, {}) }
        }
        rule.onNodeWithTag(UsageTags.GRANT).performClick()
        assertTrue(granted)
    }

    @Test fun usageListsAppsAndUnattributedTraffic() {
        val usage = Usage(0, 1, listOf(UsageRecord(1, 10_001, NetworkKind.WIFI, 2_000_000, 1_000, 1), UsageRecord(1, -4, NetworkKind.MOBILE, 500, 0, 1)), null)
        rule.setContent {
            AdZeroTheme { DataUsageScreen(UsageState.Ready(usage), NetRange.TODAY, { if (it == 10_001) "Browser" else null }, {}, {}, {}, {}) }
        }
        rule.onNodeWithText("Browser").assertIsDisplayed()
        rule.onNodeWithText("Removed apps").assertIsDisplayed()
    }

    @Test fun connectionsSearchAndDomainHint() {
        val c = listOf(
            LiveConnection(1, 10_001, 6, InetSocketAddress(InetAddress.getByName("192.0.2.1"), 443), NetworkKind.WIFI, FlowVerdict.ALLOWED, "cdn.example.com", 0, 0),
            LiveConnection(2, 10_002, 17, InetSocketAddress(InetAddress.getByName("192.0.2.2"), 53), NetworkKind.WIFI, FlowVerdict.BLOCKED_BY_RULE, null, 0, 0, open = false),
        )
        rule.setContent {
            AdZeroTheme {
                ConnectionsScreen(c, ConnectionsMode.LIVE, { if (it == 10_001) "Browser" else "Game" }, { null }, { null }, {}, {})
            }
        }
        rule.onNodeWithTag(ConnectionTags.ACTIVE).assertIsDisplayed()
        rule.onNodeWithText("Looked up cdn.example.com").assertIsDisplayed()
        rule.onNodeWithTag(ConnectionTags.SEARCH).performTextInput("game")
        rule.onNodeWithText("Game").assertIsDisplayed()
        rule.onNodeWithText("Browser").assertDoesNotExist()
    }

    @Test fun dnsOnlyModeExplainsWhyThereAreNoConnections() {
        rule.setContent { AdZeroTheme { ConnectionsScreen(emptyList(), ConnectionsMode.FIREWALL_OFF, { null }, { null }, { null }, {}, {}) } }
        rule.onNodeWithText("Open firewall settings").assertIsDisplayed()
    }
}

class HealthScreenTest {
    @get:Rule val rule = createComposeRule()

    @Test fun gapsAreNamedAndRowsOpenTheirScreen() {
        val health = app.adzero.vpn.ProtectionHealth.assess(
            app.adzero.vpn.HealthInputs(
                state = app.adzero.vpn.ProtectionState.ON, privateDnsHost = null, failuresInARow = 0, enabledLists = 1,
                resolvers = app.adzero.engine.ResolverStatus(app.adzero.engine.ResolverHealth("Cloudflare", true, null), null, false),
                protocol = "DNS over HTTPS", primary = "Cloudflare", fallback = null,
                firewallSupported = true, firewallOn = false, firewallRunning = false,
                threats = emptyList(), automationRules = 0, now = 0,
            ),
        )
        var opened: app.adzero.vpn.HealthAction? = null
        rule.setContent { AdZeroTheme { ProtectionHealthScreen(health, { opened = it }) {} } }
        rule.onNodeWithText("Protected, with gaps").assertIsDisplayed()
        rule.onNodeWithText("Fully protected").assertDoesNotExist()
        rule.onNodeWithText("No malware or phishing list is on").performClick()
        assertTrue(opened == app.adzero.vpn.HealthAction.THREATS)
    }
}
