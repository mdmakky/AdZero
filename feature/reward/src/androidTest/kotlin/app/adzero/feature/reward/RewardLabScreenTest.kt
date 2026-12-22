package app.adzero.feature.reward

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

    @Test fun eachHostShowsFamilyRoleAndVerdict() {
        show()
        row("ms.applovin.com").assertTextContains("AppLovin · Ad request · Blocked by an ads list")
        row("assets.applovin.com").assertTextContains("AppLovin · Media · Allowed for this app: 11 min left")
        row("config.unityads.unity3d.com").assertTextContains("Unity Ads · Config · Allowed: your rule")
        row("events.unityads.unity3d.com").assertTextContains("Unity Ads · Tracking · Blocked by a tracker list")
        row("googleads.g.doubleclick.net").assertTextContains("Google AdMob · Ad request · Blocked: your rule")
        row("tpc.googlesyndication.com").assertTextContains("Google AdMob · Media · Not listed")
    }

    @Test fun pickerOffersAnyAppAndInstalledApps() {
        show()
        compose.onNodeWithTag(RewardTags.APP_PICKER).assertTextContains("App: Tower Defense Legends").performClick()
        compose.onNodeWithText("Puzzle Garden").performClick()
        compose.onNodeWithTag(RewardTags.APP_PICKER).performClick()
        compose.onNodeWithText("Any app").performClick()
        assertEquals(listOf("com.example.puzzle", null), log)
    }

    @Test fun profileIsReadOnlyWithASwitchLink() {
        show(selected = null)
        compose.onNodeWithTag(RewardTags.APP_PICKER).assertTextContains("App: Any app")
        compose.onNodeWithText("Home").assertIsDisplayed()
        compose.onNodeWithText("Switch").performClick()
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
