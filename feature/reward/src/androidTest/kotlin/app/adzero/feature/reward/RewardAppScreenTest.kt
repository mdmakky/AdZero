package app.adzero.feature.reward

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import app.adzero.data.AdAllowance
import app.adzero.data.RewardApp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class RewardAppScreenTest {
    @get:Rule val compose = createComposeRule()

    private val log = mutableListOf<String>()
    private val pkg = "com.example.towers"
    private val towers = sessions.filter { it.packageName == pkg }

    private fun show(
        allowance: AdAllowance? = null,
        settings: RewardApp = RewardApp(pkg),
        userBlocks: List<String> = emptyList(),
        firewallOn: Boolean = true,
        now: Long = NOW,
        dark: Boolean = true,
    ) = compose.setContent {
        Themed(dark) {
            RewardAppScreen(
                pkg, settings, allowance, towers, userBlocks, firewallOn, now, names::get, ::familyName, noIcon,
                onAllow = { log += "allow $it" }, onEndAllowance = { log += "end" },
                onMonitorChange = { log += "monitor $it" }, onNotifyChange = { log += "notify $it" },
                onOpenSession = { log += "session $it" }, onBack = {},
            )
        }
    }

    @Test fun blockedStateAllowsWithDefault15() {
        show()
        compose.onNodeWithText("Ads blocked by your lists").assertIsDisplayed()
        compose.onNodeWithTag(RewardTags.allow(pkg)).assertTextContains("Allow ads for 15 min").performClick()
        compose.onNode(hasText("15 minutes") and isSelectable()).assertIsSelected()
        compose.onNodeWithText("5 minutes").assertIsDisplayed()
        compose.onNodeWithText("The app's own ad will play. AdZero does not grant rewards.").assertIsDisplayed()
        compose.onNode(hasText("ads are allowed for all apps", substring = true)).assertDoesNotExist()
        compose.onNodeWithText("Allow for 15 min").performClick()
        assertEquals(listOf("allow 15"), log)
    }

    @Test fun firewallOffSheetWarnsFirst() {
        show(firewallOn = false)
        compose.onNodeWithTag(RewardTags.allow(pkg)).performClick()
        compose.onNodeWithText(
            "With the app firewall off, AdZero cannot tell apps apart quickly enough, so ads are allowed for all apps until this ends.",
        ).assertIsDisplayed()
    }

    @Test fun allowedStateCountsDownWithRetryNotice() {
        var now by mutableStateOf(NOW)
        compose.setContent {
            Themed {
                RewardAppScreen(pkg, RewardApp(pkg), AdAllowance(pkg, NOW + 9 * MIN, NOW - 10_000), towers, emptyList(), true, now,
                    names::get, ::familyName, noIcon, {}, { log += "end" }, {}, {}, {}, {})
            }
        }
        compose.onNodeWithTag(RewardTags.allowance(pkg)).assertTextContains("Ads allowed for 9 more minutes")
        compose.onNodeWithTag(RewardTags.RETRY_NOTICE)
            .assertTextContains("If the app retried in the last few seconds, wait 10 s and try again.")
        compose.onNodeWithTag(RewardTags.allow(pkg)).assertDoesNotExist()
        now = NOW + 8 * MIN + 30_000
        compose.onNodeWithTag(RewardTags.allowance(pkg)).assertTextContains("Ads allowed for 1 more minute")
        compose.onNodeWithTag(RewardTags.RETRY_NOTICE).assertDoesNotExist()
        compose.onNodeWithText("End now").performClick()
        assertEquals(listOf("end"), log)
    }

    @Test fun sessionsShowFindingAndConfidenceChip() {
        show()
        compose.onNodeWithTag(RewardTags.session(7))
            .assertTextContains("AppLovin, Unity Ads")
            .assertTextContains("Probably did not load · 6 blocked · 2 minutes ago")
            .assertTextContains("High")
            .performClick()
        compose.onNodeWithTag(RewardTags.session(4)).assertTextContains("3 hours ago", substring = true)
        compose.assertChipsHaveText(RewardTags.CONFIDENCE)
        assertEquals(listOf("session 7"), log)
    }

    @Test fun togglesReportTheNewValue() {
        show(settings = RewardApp(pkg, monitor = true, notify = false))
        list().performScrollToNode(hasTestTag(RewardTags.NOTIFY))
        compose.onNodeWithTag(RewardTags.MONITOR).assertIsOn().performClick()
        compose.onNodeWithTag(RewardTags.NOTIFY).assertIsOff().performClick()
        assertEquals(listOf("monitor false", "notify true"), log)
    }

    @Test fun userRuleIsNamedAsNeverLifted() {
        show(userBlocks = listOf("ms.applovin.com"))
        list().performScrollToNode(hasText("Your rule blocking ms.applovin.com still applies."))
        compose.onNodeWithText("Never lifted: your rules, tracker lists and malware lists.").assertIsDisplayed()
    }

    @Test fun screenshots() {
        var dark by mutableStateOf(true)
        compose.setContent {
            Themed(dark) {
                RewardAppScreen(pkg, RewardApp(pkg), null, towers, emptyList(), true, NOW, names::get, ::familyName, noIcon,
                    {}, {}, {}, {}, {}, {})
            }
        }
        compose.capture("reward-app-dark")
        dark = false
        compose.capture("reward-app-light")
    }

    private fun list() = compose.onNode(hasScrollAction())
}
