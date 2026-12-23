package app.adzero.feature.firewall

import app.adzero.design.TIPS_TAG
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

class ProfilesTest {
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

    private fun list(dark: Boolean = true) = compose.setContent {
        AdZeroTheme(dark) {
            ProfilesScreen(profiles, ::switch, { calls += "open=$it" }, { n, t -> calls += "create=$n,$t" }, {}, templateApps = { if (it == ProfileTemplate.WORK) 3 else 0 })
        }
    }

    @Composable
    private fun Editor(p: ProfileSummary, rules: List<ProfileRule> = emptyList()) = AdZeroTheme {
        ProfileEditorScreen(
            profile = p, domainRules = rules,
            onRename = { calls += "rename=$it" },
            onUnruledChange = { calls += "unruled=$it" },
            onOpenAppRules = { calls += "apps" },
            onSetDomainRule = { d, allow -> calls += "rule=$d,$allow" },
            onDeleteDomainRule = { calls += "unrule=$it" },
            onDuplicate = { calls += "duplicate" },
            onDelete = { calls += "delete" },
            onBack = {},
        )
    }

    @Test fun listShowsCountsAndSwitchesWithOneNotice() {
        list()
        compose.onNodeWithTag(ProfileTags.row(1)).assertTextContains("Active · 12 app rules · 3 domain rules").assertIsSelected()
        compose.onNodeWithTag(ProfileTags.row(2)).assertTextContains("40 app rules · 1 domain rule").assertIsNotSelected()
        compose.onNodeWithTag(ProfileTags.row(3)).assertTextContains("0 app rules")
        compose.onNodeWithTag(ProfileTags.row(1)).performClick() // already active: nothing happens
        assertEquals(emptyList<String>(), calls)
        compose.onNodeWithTag(ProfileTags.row(2)).performClick()
        assertEquals(listOf("switch=2"), calls)
        compose.onNodeWithTag(ProfileTags.row(2)).assertIsSelected()
        compose.onNodeWithText("Work is on. Newly blocked apps lose their connections now. Cached lookups can take up to a minute.")
            .assertIsDisplayed()
        compose.onNodeWithTag(TIPS_TAG).performClick()
        compose.onNodeWithText("Firewall on or off, lists, DNS provider and logging apply to every profile.").assertIsDisplayed()
    }

    @Test fun editOpensTheEditor() {
        list()
        compose.onNodeWithContentDescription("Edit Work").performClick()
        assertEquals(listOf("open=2"), calls)
    }

    @Test fun createFromTemplates() {
        list()
        compose.onNodeWithTag(ProfileTags.NEW).performScrollTo().performClick()
        compose.onNodeWithText("Starts with no rules.").assertExists() // Home has no starter rules
        val name = compose.onNode(hasSetTextAction())
        name.assertTextContains("Home")
        template("Work").performScrollTo().performClick() // suggestion follows the template
        name.assertTextContains("Work")
        template("Work").assertTextContains("Blocks games, social")
        compose.onNodeWithText("Blocks 3 apps on this phone", substring = true).assertExists()
        template("Gaming").performScrollTo().performClick()
        name.assertTextContains("Gaming")
        template("Custom").performScrollTo().performClick()
        compose.onNodeWithText("Create").assertIsNotEnabled()
        name.performTextInput("Gym")
        template("Home").performScrollTo().performClick() // a typed name is kept
        name.assertTextContains("Gym")
        compose.onNodeWithText("Create").assertIsEnabled().performClick()
        assertEquals(listOf("create=Gym,HOME"), calls)
    }

    private fun template(name: String) = compose.onNode(
        hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton) and hasAnyAncestor(isDialog()),
    )

    @Test fun rename() {
        compose.setContent { Editor(work) }
        compose.onNodeWithTag(ProfileTags.RENAME).performClick()
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement("  Office  ")
        compose.onNodeWithText("Save").performClick()
        assertEquals(listOf("rename=Office"), calls)
    }

    @Test fun duplicate() {
        compose.setContent { Editor(work) }
        compose.onNodeWithTag(ProfileTags.DUPLICATE).performScrollTo().performClick()
        assertEquals(listOf("duplicate"), calls)
    }

    @Test fun deletingTheActiveProfileSaysItSwitchesToDefaultFirst() {
        compose.setContent { Editor(work.copy(active = true)) }
        compose.onNodeWithTag(ProfileTags.DELETE).performScrollTo().performClick()
        compose.onNodeWithText("Delete Work?").assertExists()
        compose.onNodeWithText("Work is on now, so AdZero switches to Default first.", substring = true).assertExists()
        compose.onNodeWithText("Delete").performClick()
        assertEquals(listOf("delete"), calls)
    }

    @Test fun deletingAnInactiveProfileCanBeCancelled() {
        compose.setContent { Editor(work) }
        compose.onNodeWithTag(ProfileTags.DELETE).performScrollTo().performClick()
        compose.onNodeWithText("Its app rules and domain rules are deleted too.").assertExists()
        compose.onNodeWithText("switches to Default", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun defaultCantBeDeleted() {
        compose.setContent { Editor(default) }
        compose.onNodeWithTag(ProfileTags.DELETE).assertDoesNotExist()
        compose.onNodeWithTag(ProfileTags.RENAME).assertDoesNotExist()
        compose.onNodeWithText("Default can’t be renamed or deleted. AdZero uses it whenever no other profile is on.")
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag(ProfileTags.DUPLICATE).assertExists()
    }

    @Test fun defaultForOtherAppsAppRulesAndDomainRules() {
        compose.setContent { Editor(work, listOf(ProfileRule(2, "cdn.example.com", allow = true))) }
        compose.onNodeWithText("Blocked on mobile data").assertIsSelected()
        compose.onNodeWithText("Blocked everywhere").performClick()
        compose.onNodeWithTag(ProfileTags.APP_RULES).assertTextContains("40 app rules").performClick()
        val field = compose.onNode(hasSetTextAction())
        field.performScrollTo().performTextInput("nope")
        compose.onNodeWithText("Block").performScrollTo().performClick()
        compose.onNodeWithText("Enter a domain like example.com").assertExists()
        field.performTextReplacement("https://Ads.Example.com/path")
        compose.onNodeWithText("Block").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Delete rule for cdn.example.com").performScrollTo().performClick()
        assertEquals(listOf("unruled=${Mask.ALL_NETWORKS}", "apps", "rule=ads.example.com,false", "unrule=cdn.example.com"), calls)
    }

    @Test fun accessibilityRowsAreRadioButtonsAndGrowAtTwoHundredPercent() {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                AdZeroTheme(darkTheme = false) {
                    ProfilesScreen(profiles, ::switch, {}, { _, _ -> }, {})
                }
            }
        }
        compose.onNode(isHeading() and hasText("Profiles")).assertIsDisplayed()
        val radio = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
        compose.onNodeWithTag(ProfileTags.row(2)).assert(radio).assertHeightIsAtLeast(60.dp)
            .assertTextContains("Work").assertTextContains("40 app rules · 1 domain rule")
        compose.onNodeWithContentDescription("Edit Work").assertTouchHeightIsEqualTo(48.dp)
    }
}
