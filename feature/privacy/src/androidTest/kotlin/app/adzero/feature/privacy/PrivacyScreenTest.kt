package app.adzero.feature.privacy

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.unit.dp
import app.adzero.data.AppCount
import app.adzero.data.DayTotal
import app.adzero.data.DomainCount
import app.adzero.data.DomainStat
import app.adzero.design.AdZeroTheme
import app.adzero.engine.AID_DNS
import app.adzero.engine.Category
import app.adzero.engine.CheckId
import app.adzero.engine.CheckResult
import app.adzero.engine.PrivacyScore
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Any text with a digit outside the range chips ("7 days" is a label, not a count). */
internal fun ComposeContentTestRule.assertNoNumbers() {
    val digit = SemanticsMatcher("has a digit") { node ->
        node.config.getOrElseNullable(SemanticsProperties.Text) { null }.orEmpty().any { t -> t.text.any(Char::isDigit) }
    }
    onAllNodes(digit and !hasAnyAncestor(hasTestTag(PrivacyTags.RANGE)) and !hasTestTag(PrivacyTags.RANGE), useUnmergedTree = true)
        .assertCountEquals(0)
}

class PrivacyScreenTest {
    @get:Rule val compose = createComposeRule()

    private val data = PrivacyData(
        totals = listOf(
            DayTotal(20_000, null, false, 972),
            DayTotal(20_000, Category.TRACKERS, true, 188),
            DayTotal(20_000, Category.ADS, true, 97),
            DayTotal(20_000, Category.MALWARE, true, 2),
            DayTotal(20_000, Category.GENERAL, true, 25),
        ),
        trackers = listOf(
            DomainCount("graph.tracker.example", Category.TRACKERS, true, 44, 2),
            DomainCount("ads.example", Category.ADS, true, 90, 1),
        ),
        apps = listOf(
            AppCount(10_050, 10, 61, 61, 4),
            AppCount(DomainStat.NO_UID, 0, 30, 30, 2),
            AppCount(10_051, 50, 0, 0, 3),
        ),
    )
    private val names = mapOf(10_050 to "Weather Pro", 10_051 to "Notes")

    @Composable
    private fun Screen(
        data: PrivacyData? = this.data,
        range: PrivacyRange = PrivacyRange.TODAY,
        activityOn: Boolean = true,
        protectionOn: Boolean = true,
        checks: List<CheckResult>? = null,
        firewall: FirewallNow? = null,
        onRange: (PrivacyRange) -> Unit = {},
        onDomain: (String) -> Unit = {},
        onApp: (Int) -> Unit = {},
        dark: Boolean = true,
    ) = AdZeroTheme(dark) {
        PrivacyScreen(
            data, range, activityOn, protectionOn, checks?.let(PrivacyScore::score), firewall, names::get,
            onRange, onDomain, onApp, {}, {}, {},
        )
    }

    @Test fun heroSplitsBlockedByCategoryWithAtLeast() {
        compose.setContent { Screen() }
        compose.onNodeWithTag(PrivacyTags.HERO)
            .assertTextContains("312").assertTextContains(" blocked").assertTextContains("At least 1,284 lookups")
            .assertTextContains("Trackers 188 · Ads 97 · Malware 2 · Other lists 25")
        compose.onNodeWithTag(PrivacyTags.FOOTNOTE).assertExists()
    }

    @Test fun trackersShowOnlyTrackerListsAndOpenTheDomain() {
        var opened: String? = null
        compose.setContent { Screen(onDomain = { opened = it }) }
        compose.onNodeWithText("graph.tracker.example").assertTextContains("At least 44 lookups · Blocked").performClick()
        compose.onNodeWithText("ads.example").assertDoesNotExist()
        assertEquals("graph.tracker.example", opened)
    }

    @Test fun appsShowOnlyRecordedAppsWithTrackers() {
        var opened: Int? = null
        compose.setContent { Screen(onApp = { opened = it }) }
        list().performScrollToNode(hasText("Weather Pro"))
        compose.onNodeWithText("Weather Pro").assertTextContains("At least 61 tracker lookups").performClick()
        compose.onNodeWithText("App not recorded").assertDoesNotExist()
        compose.onNodeWithText("Notes").assertDoesNotExist()
        assertEquals(10_050, opened)
    }

    @Test fun rangeChipsCallBack() {
        var picked: PrivacyRange? = null
        compose.setContent { Screen(range = PrivacyRange.WEEK, onRange = { picked = it }) }
        compose.onNodeWithText("7 days").assertIsSelected()
        compose.onNodeWithText("30 days").performClick()
        assertEquals(PrivacyRange.MONTH, picked)
    }

    @Test fun emptyStateHasNoNumbers() {
        compose.setContent { Screen(data = PrivacyData(emptyList(), emptyList(), emptyList())) }
        compose.onNodeWithTag(PrivacyTags.EMPTY).assertIsDisplayed()
        compose.onNodeWithTag(PrivacyTags.HERO).assertDoesNotExist()
        compose.onNodeWithTag(PrivacyTags.FOOTNOTE).assertDoesNotExist()
        compose.assertNoNumbers()
    }

    @Test fun noNumbersCheckSeesCounts() {
        compose.setContent { Screen() }
        assertEquals(true, runCatching { compose.assertNoNumbers() }.isFailure)
    }

    @Test fun loadingHasNoNumbers() {
        compose.setContent { Screen(data = null) }
        compose.onNodeWithTag(PrivacyTags.EMPTY).assertDoesNotExist()
        compose.assertNoNumbers()
    }

    @Test fun activityOffHidesHistoryButKeepsLiveSections() {
        compose.setContent {
            Screen(activityOn = false, firewall = FirewallNow(9, 1203, 41, 3), checks = listOf(CheckResult.Passed(CheckId.SELF_TEST, "Seen")))
        }
        compose.onNodeWithTag(PrivacyTags.ACTIVITY_OFF).assertIsDisplayed()
        compose.onNodeWithTag(PrivacyTags.HERO).assertDoesNotExist()
        compose.onNodeWithTag(PrivacyTags.TRACKERS).assertDoesNotExist()
        compose.onNodeWithTag(PrivacyTags.RANGE).assertDoesNotExist()
        compose.onNodeWithTag(PrivacyTags.FIREWALL_FIGURES)
            .assert(hasContentDescription("9")).assert(hasContentDescription("1,203")).assert(hasContentDescription("41"))
            .assertTextContains("open now").assertTextContains("refused")
        compose.onNodeWithText("3 not attributed").assertExists()
        compose.onNodeWithTag(PrivacyTags.SCORE).assertTextContains("100 / 100")
    }

    @Test fun activityOffAloneHasNoNumbers() {
        compose.setContent { Screen(activityOn = false) }
        compose.onNodeWithTag(PrivacyTags.ACTIVITY_OFF).assertIsDisplayed()
        compose.assertNoNumbers()
    }

    @Test fun protectionOffWithNoDataHasNoNumbers() {
        compose.setContent { Screen(protectionOn = false, data = PrivacyData(emptyList(), emptyList(), emptyList())) }
        compose.onNodeWithTag(PrivacyTags.PROTECTION_OFF).assertIsDisplayed()
        compose.onNodeWithTag(PrivacyTags.FIREWALL).assertDoesNotExist()
        compose.assertNoNumbers()
    }

    @Test fun checklistWithCouldNotCheckShowsNoScore() {
        compose.setContent {
            Screen(
                data = PrivacyData(emptyList(), emptyList(), emptyList()),
                checks = listOf(
                    CheckResult.Passed(CheckId.SELF_TEST, "Seen"),
                    CheckResult.CouldNotCheck(CheckId.OWN_DNS_APPS, "Firewall is off"),
                ),
            )
        }
        compose.onNodeWithTag(PrivacyTags.SCORE).assertTextContains("No number while a check could not run.")
        compose.onNodeWithTag(PrivacyTags.check(CheckId.OWN_DNS_APPS)).assertExists()
        compose.assertNoNumbers()
    }

    @Test fun checksThatCouldNotRunForOneReasonAreOneLine() {
        compose.setContent {
            Screen(
                data = PrivacyData(emptyList(), emptyList(), emptyList()),
                checks = listOf(
                    CheckResult.CouldNotCheck(CheckId.ALWAYS_ON, "protection is off"),
                    CheckResult.CouldNotCheck(CheckId.LOCKDOWN, "protection is off"),
                ),
            )
        }
        compose.onNodeWithTag(PrivacyTags.SCORE).assertTextContains("2 checks could not run · protection is off")
        compose.onNodeWithTag(PrivacyTags.check(CheckId.ALWAYS_ON)).assertDoesNotExist()
    }

    @Test fun failedCheckShowsWeightAndFix() {
        compose.setContent {
            Screen(checks = listOf(CheckResult.Failed(CheckId.LOCKDOWN, "Lockdown is off", "Open VPN settings")))
        }
        compose.onNodeWithText("Block connections without VPN").assertTextContains("Needs attention · Lockdown is off").assertTextContains("−10 points")
        compose.onNodeWithText("Open VPN settings").assertExists()
        compose.onNodeWithTag(PrivacyTags.SCORE).assertTextContains("0 / 100")
    }

    @Test fun headingsAndTouchTargetsInLightTheme() {
        compose.setContent { Screen(dark = false) }
        compose.onNode(isHeading() and hasText("Privacy")).assertIsDisplayed()
        compose.onNode(isHeading() and hasText("Most contacted trackers")).assertIsDisplayed()
        compose.onNodeWithText("graph.tracker.example").assertHeightIsAtLeast(48.dp)
    }

    @Test fun residentUidsHaveTheirOwnNames() {
        compose.setContent {
            AdZeroTheme {
                androidx.compose.foundation.layout.Column {
                    androidx.compose.material3.Text(appLabel(DomainStat.NO_UID) { "never" })
                    androidx.compose.material3.Text(appLabel(AID_DNS) { "never" })
                    androidx.compose.material3.Text(appLabel(10_999) { null })
                }
            }
        }
        compose.onNodeWithText("App not recorded").assertExists()
        compose.onNodeWithText("Android DNS resolver").assertExists()
        compose.onNodeWithText("Unknown app (UID 10999)").assertExists()
    }

    private fun list() = compose.onNode(hasScrollAction() and !hasTestTag(PrivacyTags.RANGE))
}
