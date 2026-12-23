package app.adzero.feature.reward

import app.adzero.design.TIPS_TAG
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import app.adzero.engine.AdRole
import app.adzero.engine.Category
import app.adzero.engine.Outcome
import app.adzero.engine.Verdict
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class RewardLabScreenTest {
    @get:Rule val compose = createComposeRule()

    private val rows = listOf(
        LabRow("applovin", AdRole.AD_REQUEST, "ms.applovin.com", Verdict(Outcome.BLOCKED_BY_LIST, Category.ADS), null),
        LabRow("applovin", AdRole.MEDIA, "assets.applovin.com", Verdict(Outcome.BLOCKED_BY_LIST, Category.ADS), NOW + 11 * MIN),
        LabRow("unity", AdRole.CONFIG, "config.unityads.unity3d.com", Verdict(Outcome.ALLOWED_BY_RULE), null),
        LabRow("unity", AdRole.TRACKING, "events.unityads.unity3d.com", Verdict(Outcome.BLOCKED_BY_LIST, Category.TRACKERS), null),
        LabRow("google", AdRole.AD_REQUEST, "googleads.g.doubleclick.net", Verdict(Outcome.BLOCKED_BY_RULE), null),
        LabRow("google", AdRole.MEDIA, "tpc.googlesyndication.com", Verdict(Outcome.ALLOWED), null),
    )
    private val log = mutableListOf<String?>()

    private fun show(selected: String? = "com.example.towers", dark: Boolean = true) = compose.setContent {
        Themed(dark) {
            RewardLabScreen(
                names.keys.toList(), selected, "Home", rows, NOW, names::get, ::familyName,
                onSelectApp = { log += it }, onSwitchProfile = { log += "switch" }, onBack = {},
            )
        }
    }

    @Test fun eachHostShowsRoleVerdictAndBadgeUnderItsNetwork() {
        show()
        compose.onNodeWithTag(RewardTags.LAB_SUMMARY).assertTextContains("3 of 6 blocked", substring = true)
            .assertTextContains("Some ad servers are allowed", substring = true)
        compose.onNodeWithText("AppLovin").assertExists() // network headings
        row("ms.applovin.com").assertTextContains("Ad request · Blocked by an ads list", substring = true).assertTextContains("Blocked")
        row("assets.applovin.com").assertTextContains("Media · Allowed for this app: 11 min left", substring = true).assertTextContains("Allowed")
        row("config.unityads.unity3d.com").assertTextContains("Config · Allowed: your rule", substring = true)
        row("events.unityads.unity3d.com").assertTextContains("Tracking · Blocked by a tracker list", substring = true)
        row("googleads.g.doubleclick.net").assertTextContains("Ad request · Blocked: your rule", substring = true)
        row("tpc.googlesyndication.com").assertTextContains("Media · Not listed", substring = true).assertTextContains("Allowed")
    }

    @Test fun pickerOffersAnyAppAndInstalledApps() {
        show()
        compose.onNodeWithTag(RewardTags.APP_PICKER).assertTextContains("Tower Defense Legends").performClick()
        compose.onNodeWithText("Puzzle Garden").performClick()
        compose.onNodeWithTag(RewardTags.APP_PICKER).performClick()
        compose.onNodeWithText("Any app").performClick()
        assertEquals(listOf("com.example.puzzle", null), log)
    }

    @Test fun profileIsReadOnlyWithASwitchLink() {
        show(selected = null)
        compose.onNodeWithTag(RewardTags.APP_PICKER).assertTextContains("Any app")
        compose.onNodeWithText("Home").assertIsDisplayed().performClick() // the profile row opens the switcher
        compose.onNodeWithTag(TIPS_TAG).performClick()
        compose.onNodeWithText("go around AdZero", substring = true).assertIsDisplayed()
        assertEquals(listOf("switch"), log)
    }

    @Test fun screenshots() {
        var dark by mutableStateOf(true)
        compose.setContent {
            Themed(dark) { RewardLabScreen(names.keys.toList(), "com.example.towers", "Home", rows, NOW, names::get, ::familyName, {}, {}, {}) }
        }
        compose.capture("reward-lab-dark")
        dark = false
        compose.capture("reward-lab-light")
    }

    private fun row(host: String) =
        compose.onNode(hasScrollAction()).performScrollToNode(hasTestTag(RewardTags.labRow(host))).let { compose.onNodeWithTag(RewardTags.labRow(host)) }
}
