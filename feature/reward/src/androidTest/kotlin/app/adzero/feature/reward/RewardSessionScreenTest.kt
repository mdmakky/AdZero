package app.adzero.feature.reward

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.adzero.data.AdSession
import app.adzero.data.AdSessionDomain
import org.junit.Rule
import org.junit.Test

class RewardSessionScreenTest {
    @get:Rule val compose = createComposeRule()

    private val towers = sessions.first { it.id == 7L }
    private val domains = listOf(
        AdSessionDomain(7, "ms.applovin.com", true, 4, "applovin"),
        AdSessionDomain(7, "auction.unityads.unity3d.com", true, 2, "unity"),
        AdSessionDomain(7, "ads.example-network.net", false, 1, null),
    )
    private val sources = mapOf("ms.applovin.com" to "HaGeZi Light (ads)")

    private fun show(session: AdSession? = towers, domains: List<AdSessionDomain>? = this.domains, dark: Boolean = true) =
        compose.setContent { Themed(dark) { RewardSessionScreen(session, domains, names::get, ::familyName, sources::get) {} } }

    @Test fun factsComeFirst() {
        show()
        compose.onNodeWithText("Tower Defense Legends").assertIsDisplayed()
        compose.onNode(hasText("Networks")).assertTextContains("AppLovin, Unity Ads")
        compose.onNode(hasText("Started")).assertIsDisplayed()
        compose.onNode(hasText("Last lookup")).assertIsDisplayed()
    }

    @Test fun domainsNameTheirNetworkCountAndSource() {
        show()
        compose.onNode(hasText("ms.applovin.com")).assertTextContains("AppLovin · 4 lookups · Blocked by HaGeZi Light (ads)")
        compose.onNode(hasText("auction.unityads.unity3d.com")).assertTextContains("Unity Ads · 2 lookups · Blocked")
        compose.onNode(hasText("ads.example-network.net")).assertTextContains("Unlisted ad host · 1 lookup · Allowed")
    }

    @Test fun inferenceIsOneSentenceWithAConfidenceChipThatOpensTheRules() {
        show()
        compose.onNodeWithText("The ad probably did not load: AdZero blocked every ad request to AppLovin, Unity Ads.").assertExists()
        compose.assertChipsHaveText(RewardTags.CONFIDENCE)
        compose.onNodeWithTag(RewardTags.CONFIDENCE, useUnmergedTree = true).assertTextContains("High confidence").performClick()
        compose.onNodeWithText("How confidence is set").assertIsDisplayed()
        compose.onNodeWithText("Low: a single blocked lookup", substring = true).assertIsDisplayed()
    }

    @Test fun unrecordedAppIsNeverGuessed() {
        show(session = sessions.first { it.id == 5L }, domains = listOf(AdSessionDomain(5, "ads.example-network.net", true, 1, null)))
        compose.onNodeWithText("App not recorded").assertIsDisplayed()
        compose.onNodeWithTag(RewardTags.CONFIDENCE, useUnmergedTree = true).assertTextContains("Low confidence")
        compose.onNodeWithText("The ad probably did not load: AdZero blocked every ad request to Unlisted ad host.").assertExists()
    }

    @Test fun neverMentionsARewardOrPlayback() {
        show()
        for (word in listOf("reward", "completed", "skip", "watched")) {
            compose.onAllNodes(hasText(word, substring = true, ignoreCase = true), useUnmergedTree = true).assertCountEquals(0)
        }
    }

    @Test fun loadingShowsOnlyTheTitle() {
        show(session = null, domains = null)
        compose.onNodeWithText("Ad activity").assertIsDisplayed()
        compose.onNodeWithTag(RewardTags.INFERENCE).assertDoesNotExist()
    }

    @Test fun screenshots() {
        var dark by mutableStateOf(true)
        compose.setContent { Themed(dark) { RewardSessionScreen(towers, domains, names::get, ::familyName, sources::get) {} } }
        compose.capture("reward-session-dark")
        dark = false
        compose.capture("reward-session-light")
    }
}
