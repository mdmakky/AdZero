package app.adzero.feature.reward

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import app.adzero.data.AdAllowance
import app.adzero.data.AdSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class RewardScreenTest {
    @get:Rule val compose = createComposeRule()

    private val log = mutableListOf<String>()

    private fun show(
        allowances: List<AdAllowance>? = listOf(allowance),
        sessions: List<AdSession>? = app.adzero.feature.reward.sessions,
        activityOn: Boolean = true,
        firewallOn: Boolean = true,
        now: Long = NOW,
        fontScale: Float = 1f,
        dark: Boolean = true,
    ) = compose.setContent {
        val d = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
            Themed(dark) {
                RewardScreen(
                    allowances, sessions, activityOn, firewallOn, now, names::get, ::familyName, noIcon,
                    onAllow = { p, m -> log += "allow $p $m" }, onEndAllowance = { log += "end $it" },
                    onOpenApp = { log += "app $it" }, onOpenHow = { log += "how" }, onOpenLab = { log += "lab" },
                    onOpenSettings = { log += "settings" }, onBack = {},
                )
            }
        }
    }

    @Test fun allowanceCountsDownAndEnds() {
        var now by mutableStateOf(NOW)
        compose.setContent {
            Themed {
                RewardScreen(listOf(allowance), sessions, true, true, now, names::get, ::familyName, noIcon,
                    { _, _ -> }, { log += "end $it" }, {}, {}, {}, {}, {})
            }
        }
        val row = compose.onNodeWithTag(RewardTags.allowance("com.example.puzzle"))
        row.assertTextContains("Puzzle Garden").assertTextContains("Ads allowed · 12 min left")
        now = NOW + 3 * MIN
        row.assertTextContains("Ads allowed · 9 min left")
        compose.onNodeWithText("End now").performClick()
        assertEquals(listOf("end com.example.puzzle"), log)
    }

    @Test fun firewallOffSaysAllApps() {
        show(firewallOn = false)
        compose.onNodeWithTag(RewardTags.allowance("com.example.puzzle")).assertTextContains("Ads allowed for all apps · 12 min left")
    }

    @Test fun activityIsGroupedByAppNewestFirst() {
        show()
        compose.onNodeWithTag(RewardTags.app(10_101))
            .assertTextContains("Tower Defense Legends")
            .assertTextContains("AppLovin, Unity Ads · 8 blocked · 2 minutes ago")
            .performClick()
        compose.onNodeWithTag(RewardTags.app(10_102)).assertTextContains("Google AdMob · 3 blocked · 25 minutes ago")
        assertEquals(listOf("app 10101"), log)
    }

    @Test fun highConfidenceRowOffersAllowThroughTheSheet() {
        show(firewallOn = false)
        compose.onNodeWithTag(RewardTags.allow("com.example.towers")).assertTextContains("Allow ads for 15 min").performClick()
        val dialog = hasAnyAncestor(isDialog())
        compose.onNode(hasText("Allow ads in Tower Defense Legends") and dialog).assertIsDisplayed()
        compose.onNode(hasText("ads are allowed for all apps", substring = true) and dialog).assertIsDisplayed()
        compose.onNode(hasText("The app's own ad will play. AdZero does not grant rewards.") and dialog).assertIsDisplayed()
        compose.onNode(hasText("Allow for 15 min") and dialog).performClick()
        assertEquals(listOf("allow com.example.towers 15"), log)
    }

    @Test fun sheetWithFirewallOnHasNoAllAppsText() {
        show()
        compose.onNodeWithTag(RewardTags.allow("com.example.towers")).performClick()
        compose.onNode(hasText("ads are allowed for all apps", substring = true)).assertDoesNotExist()
        compose.onNodeWithText("60 minutes").performClick()
        compose.onNodeWithText("Allow for 60 min").performClick()
        assertEquals(listOf("allow com.example.towers 60"), log)
    }

    @Test fun noAllowForMediumConfidence() {
        show(allowances = emptyList())
        compose.onNodeWithTag(RewardTags.allow("com.example.puzzle")).assertDoesNotExist()
    }

    @Test fun noAllowForAnAlreadyAllowedApp() {
        show(allowances = listOf(AdAllowance("com.example.towers", NOW + MIN, NOW)))
        compose.onNodeWithTag(RewardTags.allow("com.example.towers")).assertDoesNotExist()
    }

    @Test fun notRecordedRowExplainsAndNeverOffersAllow() {
        show()
        compose.onNodeWithTag(RewardTags.NOT_RECORDED)
            .assertTextContains("App not recorded")
            .assertTextContains("1 ad activity Android did not name an app for")
            .performClick()
        compose.onNodeWithText("AdZero never guesses", substring = true).assertIsDisplayed()
        compose.onNode(hasTestTag(RewardTags.allow("null"))).assertDoesNotExist()
        assertTrue(log.isEmpty())
    }

    @Test fun activityOffLinksToSettings() {
        show(activityOn = false, allowances = emptyList())
        compose.onNodeWithTag(RewardTags.ACTIVITY_OFF).assertTextContains("Keep activity on this phone is off, so AdZero has nothing to explain.")
        compose.onNodeWithText("Open Settings").performClick()
        compose.onNodeWithTag(RewardTags.app(10_101)).assertDoesNotExist()
        assertEquals(listOf("settings"), log)
    }

    @Test fun empty() {
        show(sessions = emptyList(), allowances = emptyList())
        compose.onNodeWithTag(RewardTags.EMPTY).assertTextContains("No ad network lookups yet.")
    }

    @Test fun loadingShowsNothing() {
        show(sessions = null, allowances = null)
        compose.onNodeWithTag(RewardTags.EMPTY).assertDoesNotExist()
        compose.onNodeWithText("Ads allowed now").assertDoesNotExist()
    }

    @Test fun howAndLabLinks() {
        show()
        compose.onNodeWithTag(RewardTags.HOW).performClick()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithTag(RewardTags.LAB).performClick()
        assertEquals(listOf("how", "lab"), log)
    }

    @Test fun howPageSaysWhatAdZeroCannotSee() {
        compose.setContent { Themed { RewardHowScreen {} } }
        compose.onNodeWithText("What AdZero cannot see").assertIsDisplayed()
        compose.onNodeWithText("whether the app granted a reward", substring = true).assertExists()
    }

    @Test fun countdownRowKeepsTheNameAt200PercentFont() {
        show(allowances = listOf(AdAllowance("com.example.towers", NOW + 12 * MIN, NOW)), fontScale = 2f)
        compose.onNode(hasText("Tower Defense Legends") and hasAnyAncestor(hasTestTag(RewardTags.allowance("com.example.towers"))), useUnmergedTree = true)
            .assertIsDisplayed()
            .assertNotTruncated()
        compose.onNodeWithText("End now").assertIsDisplayed()
    }

    @Test fun screenshots() {
        var dark by mutableStateOf(true)
        compose.setContent {
            Themed(dark) {
                RewardScreen(listOf(allowance), sessions, true, true, NOW, names::get, ::familyName, noIcon,
                    { _, _ -> }, {}, {}, {}, {}, {}, {})
            }
        }
        compose.capture("reward-dark")
        dark = false
        compose.capture("reward-light")
    }
}
