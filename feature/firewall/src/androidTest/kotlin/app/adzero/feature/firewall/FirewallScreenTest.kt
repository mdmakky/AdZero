package app.adzero.feature.firewall

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import app.adzero.data.AppGroup
import app.adzero.data.AppRule
import app.adzero.data.InstalledPackage
import app.adzero.design.AdZeroTheme
import app.adzero.engine.Mask
import app.adzero.vpn.ProtectionState
import app.adzero.vpn.ProtectionStatus
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class FirewallScreenTest {
    @get:Rule val compose = createComposeRule()

    private val chat = group(10_001, "Chat")
    private val news = group(10_002, "News Reader", mask = Mask.ALL_NETWORKS)
    private val game = group(10_003, "Example Game", mask = Mask.MOBILE)
    private val play = AppGroup(
        10_004,
        listOf(InstalledPackage("com.google.gms", 10_004, "Google Play services", true), InstalledPackage("com.google.gsf", 10_004, "Services Framework", true)),
        mask = null,
        conflicting = false,
    )
    private val writes = mutableListOf<Pair<Int, Int>>()

    private fun show(
        groups: List<AppGroup>?,
        firewallEnabled: Boolean = true,
        state: ProtectionState = ProtectionState.ON,
        orphans: List<AppRule> = emptyList(),
        onFirewall: (Boolean) -> Unit = {},
    ) = compose.setContent {
        AdZeroTheme {
            FirewallScreen(
                groups = groups, orphans = orphans, unruled = 0, lastActive = emptyMap(),
                firewallEnabled = firewallEnabled, status = ProtectionStatus(state), icon = { null },
                onOpenApp = {}, onSetRule = { uid, mask -> writes += uid to mask }, onRemoveOrphan = {},
                onFirewallEnabledChange = onFirewall, onOpenDefaults = {}, onBack = {},
            )
        }
    }

    @Test fun loadingShowsProgressThenTheList() {
        var groups by mutableStateOf<List<AppGroup>?>(null)
        compose.setContent {
            AdZeroTheme {
                FirewallScreen(
                    groups, emptyList(), 0, emptyMap(), true, ProtectionStatus(ProtectionState.ON), { null },
                    {}, { _, _ -> }, {}, {}, {}, {},
                )
            }
        }
        // AzLoading waits 300 ms before it shows, so quick loads don't flash.
        compose.waitUntil(2_000) { compose.onAllNodes(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText("No apps to show").assertCountEquals(0)
        groups = listOf(chat, news)
        compose.onNodeWithText("Chat").assertExists()
        compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertDoesNotExist()
    }

    @Test fun rowsStateTheirEffectInWords() {
        show(listOf(chat, news, game))
        compose.onNodeWithText("Chat").assertTextContains("Allowed")
        compose.onNodeWithText("News Reader").assertTextContains("Blocked")
        compose.onNodeWithText("Wi-Fi only").assertExists()
        compose.onNodeWithText("Experimental").assertExists()
    }

    @Test fun searchMatchesLabelAndPackage() {
        show(listOf(chat, news, game))
        compose.onNode(hasSetTextAction()).performTextInput("com.news")
        compose.onNodeWithText("News Reader").assertExists()
        compose.onAllNodesWithText("Chat").assertCountEquals(0)
    }

    @Test fun emptySearchOffersToClear() {
        show(listOf(chat))
        compose.onNode(hasSetTextAction()).performTextInput("zzz")
        compose.onNodeWithText("No apps match “zzz”").assertExists()
        compose.onNodeWithText("Clear search").performClick()
        compose.onNodeWithText("Chat").assertExists()
    }

    @Test fun filtersBlockedAndSystem() {
        show(listOf(chat, news, game, play))
        compose.onAllNodesWithText("Google Play services (+1)").assertCountEquals(0)
        compose.onAllNodesWithText("Blocked")[0].performClick() // the chip; the News Reader row also says "Blocked"
        compose.onAllNodesWithText("Chat").assertCountEquals(0)
        compose.onNodeWithText("News Reader").assertExists()
        compose.onNodeWithText("System").performClick()
        compose.onNodeWithText("Google Play services (+1)").assertExists()
    }

    @Test fun longPressAndCustomActionToggleBlocking() {
        show(listOf(chat, news))
        compose.onNodeWithText("Chat").performTouchInput { longClick() }
        compose.waitForIdle()
        assertEquals(listOf(10_001 to Mask.ALL_NETWORKS), writes)
        val allow = compose.onNodeWithText("News Reader").fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals("Allow on all networks", allow.single().label)
        compose.runOnIdle { allow.single().action() }
        assertEquals(10_002 to 0, writes.last())
    }

    @Test fun firewallOffOffersTurnOnAndWarnsAboutTheRestart() {
        var turnedOn = false
        show(listOf(chat), firewallEnabled = false, onFirewall = { turnedOn = it })
        compose.onNodeWithText("Turn on").performClick()
        compose.onNodeWithText("Turning the firewall on or off restarts protection. Open connections will reconnect.").assertExists()
        assertEquals(false, turnedOn)
        compose.onNodeWithText("Continue").performClick()
        assertEquals(true, turnedOn)
    }

    @Test fun notRunningSaysRulesDoNotApply() {
        show(listOf(chat), state = ProtectionState.OFF)
        compose.onNodeWithText("Firewall is not running: these rules apply only while AdZero is on.").assertExists()
    }

    @Test fun orphansCanBeRemoved() {
        show(listOf(chat), orphans = listOf(AppRule.of(1, "com.old.app", Mask.ALL_NETWORKS, 0)))
        compose.onNodeWithText("Not installed").assertExists()
        compose.onNodeWithText("com.old.app").assertExists()
    }

    private fun group(uid: Int, label: String, mask: Int? = null) =
        AppGroup(uid, listOf(InstalledPackage("com." + label.lowercase().replace(" ", ""), uid, label, false)), mask, false)
}
