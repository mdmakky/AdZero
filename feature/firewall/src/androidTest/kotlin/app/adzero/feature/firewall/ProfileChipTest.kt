package app.adzero.feature.firewall

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.adzero.data.ProfileRule
import app.adzero.data.ProfileSummary
import app.adzero.data.ProfileTemplate
import app.adzero.design.AdZeroTheme
import app.adzero.engine.Mask
import app.adzero.vpn.ProtectionState
import app.adzero.vpn.ProtectionStatus
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ProfileChipTest {
    @get:Rule val compose = createComposeRule()

    private val calls = mutableListOf<String>()
    private val default = ProfileSummary(1, "Default", ProfileTemplate.CUSTOM, 0, appRules = 12, domainRules = 3, active = true)
    private val work = ProfileSummary(2, "Work", ProfileTemplate.WORK, Mask.MOBILE, appRules = 40, domainRules = 1, active = false)
    private val home = ProfileSummary(3, "Home", ProfileTemplate.HOME, 0, appRules = 0, domainRules = 0, active = false)

    /** Switching marks the chosen profile active, as the repository flow would. */
    private var profiles by mutableStateOf(listOf(default, work, home))
    private fun switch(id: Long) {
        calls += "switch=$id"
        profiles = profiles.map { it.copy(active = it.id == id) }
    }

    @Test fun chipOnTheFirewallScreenSwitchesFromTheSheet() {
        compose.setContent {
            AdZeroTheme {
                FirewallScreen(
                    emptyList(), emptyList(), 0, emptyMap(), true, ProtectionStatus(ProtectionState.ON), { null },
                    {}, { _, _ -> }, {}, {}, {}, {},
                    profiles = profiles, onSwitchProfile = ::switch, onOpenProfiles = { calls += "manage" },
                )
            }
        }
        compose.onNodeWithTag(ProfileTags.CHIP).assertTextEquals("Profile: Default").assertIsNotSelected().performClick()
        compose.onNodeWithTag(ProfileTags.SHEET).assertExists()
        compose.onNodeWithTag(ProfileTags.row(3)).performClick()
        assertEquals(listOf("switch=3"), calls)
        compose.onNodeWithTag(ProfileTags.SHEET).assertDoesNotExist()
        compose.onNodeWithTag(ProfileTags.CHIP).assertTextEquals("Profile: Home")
        compose.onNodeWithText("Home is on.", substring = true).assertIsDisplayed()
        compose.onNodeWithTag(ProfileTags.CHIP).performClick()
        compose.onNodeWithText("Manage profiles").performClick()
        assertEquals(listOf("switch=3", "manage"), calls)
    }

    @Test fun scopedListNamesTheProfileInsteadOfTheChip() {
        compose.setContent {
            AdZeroTheme {
                FirewallScreen(
                    emptyList(), emptyList(), Mask.MOBILE, emptyMap(), true, ProtectionStatus(ProtectionState.ON), { null },
                    {}, { _, _ -> }, {}, {}, {}, {},
                    profiles = profiles, editing = work,
                )
            }
        }
        compose.onNodeWithText("Rules for Work. They apply while Work is on.").assertExists()
        compose.onNodeWithTag(ProfileTags.CHIP).assertDoesNotExist()
    }

    @Test fun noChipBeforeProfilesLoad() {
        compose.setContent {
            AdZeroTheme {
                FirewallScreen(
                    emptyList(), emptyList(), 0, emptyMap(), true, ProtectionStatus(ProtectionState.ON), { null },
                    {}, { _, _ -> }, {}, {}, {}, {},
                )
            }
        }
        compose.onNodeWithTag(ProfileTags.CHIP).assertDoesNotExist()
    }
}
