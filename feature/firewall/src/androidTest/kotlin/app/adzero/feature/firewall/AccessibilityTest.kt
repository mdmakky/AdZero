package app.adzero.feature.firewall

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.adzero.data.AppGroup
import app.adzero.data.InstalledPackage
import app.adzero.design.AdZeroTheme
import app.adzero.engine.Mask
import app.adzero.vpn.ProtectionState
import app.adzero.vpn.ProtectionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AccessibilityTest {
    @get:Rule val compose = createComposeRule()

    private val news = AppGroup(10_002, listOf(InstalledPackage("com.example.news", 10_002, "News Reader", false)), Mask.MOBILE, false)
    private val longName = AppGroup(
        10_003,
        listOf(InstalledPackage("com.example.long", 10_003, "A Very Long Application Name For Testing", false)),
        Mask.ALL_NETWORKS,
        false,
    )

    @Composable
    private fun List(dark: Boolean, state: ProtectionState = ProtectionState.ON) = AdZeroTheme(dark) {
        FirewallScreen(
            listOf(news, longName), emptyList(), 0, emptyMap(), true, ProtectionStatus(state), { null },
            {}, { _, _ -> }, {}, {}, {}, {},
        )
    }

    @Test fun rowMergesNameStateAndActionsIntoOneNode() {
        compose.setContent { List(dark = true) }
        val row = compose.onNodeWithText("News Reader").fetchSemanticsNode()
        val texts = row.config[SemanticsProperties.Text].map { it.text }
        assertEquals(listOf("News Reader", "Wi-Fi only"), texts)
        assertEquals("Block on all networks", row.config[SemanticsActions.CustomActions].single().label)
        assertTrue(SemanticsActions.OnLongClick in row.config)
    }

    @Test fun headingAndPoliteBannerInTheLightTheme() {
        compose.setContent { List(dark = false, state = ProtectionState.OFF) }
        compose.onNode(isHeading() and hasText("App firewall")).assertIsDisplayed()
        compose.onNodeWithText("Firewall is not running", substring = true)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
    }

    @Test fun networkRowsAreSwitches() {
        compose.setContent {
            AdZeroTheme(darkTheme = false) {
                AppDetailScreen(news, false, 0, emptyList(), true, { null }, {}, {}, {})
            }
        }
        val isSwitch = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)
        assertEquals(4, compose.onAllNodes(isSwitch).fetchSemanticsNodes().size)
    }

    @Test fun twoHundredPercentFontKeepsStateVisible() {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) { List(dark = true) }
        }
        // The state wraps under the long title instead of being cut off, and rows grow rather than clip.
        compose.onNodeWithText("A Very Long Application Name For Testing").assertHeightIsAtLeast(60.dp)
        compose.onNodeWithText("A Very Long Application Name For Testing").assertTextContains("Blocked")
        compose.onAllNodesWithText("Blocked", useUnmergedTree = true)[1].assertIsDisplayed() // [0] is the filter chip
    }
}
