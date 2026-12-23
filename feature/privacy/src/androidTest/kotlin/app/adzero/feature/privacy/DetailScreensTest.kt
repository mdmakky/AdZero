package app.adzero.feature.privacy

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import app.adzero.data.DomainCount
import app.adzero.data.DomainDay
import app.adzero.data.DomainStat
import app.adzero.design.AdZeroTheme
import app.adzero.engine.AID_DNS
import app.adzero.engine.Category
import app.adzero.engine.Outcome
import app.adzero.engine.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DetailScreensTest {
    @get:Rule val compose = createComposeRule()

    private val today = 20_000
    private val days = listOf(
        DomainDay(today, 10_050, true, 4),
        DomainDay(today - 1, 10_050, true, 3),
        DomainDay(today, DomainStat.NO_UID, true, 2),
        DomainDay(today, AID_DNS, true, 1),
    )

    private fun domain(
        days: List<DomainDay>? = this.days,
        verdict: Verdict? = Verdict(Outcome.BLOCKED_BY_LIST, Category.TRACKERS),
        activityOn: Boolean = true,
        profile: String? = "Work",
        onRule: (Boolean, Boolean) -> Unit = { _, _ -> },
        onApp: (Int) -> Unit = {},
    ) = compose.setContent {
        AdZeroTheme {
            DomainScreen(
                "graph.tracker.example", Category.TRACKERS, verdict, days, PrivacyRange.WEEK, activityOn, profile,
                mapOf(10_050 to "Weather Pro")::get, {}, onApp, onRule, {}, today,
            )
        }
    }

    @Test fun domainShowsCategoryVerdictAndApps() {
        var opened: Int? = null
        domain(onApp = { opened = it })
        compose.onNodeWithText("Tracker").assertIsDisplayed()
        compose.onNodeWithText("Blocked by a tracker list").assertIsDisplayed()
        val bars = compose.onNodeWithTag(PrivacyTags.DAYS).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()
        assertTrue(bars, bars.startsWith("At least 10 lookups."))
        list().performScrollToNode(hasText("Weather Pro"))
        compose.onNodeWithText("Weather Pro").assertTextContains("At least 7 lookups").performClick()
        assertEquals(10_050, opened)
        list().performScrollToNode(hasText("App not recorded"))
        list().performScrollToNode(hasText("Android DNS resolver"))
    }

    @Test fun domainActionsSayWhereTheyApply() {
        val calls = mutableListOf<Pair<Boolean, Boolean>>()
        domain(onRule = { a, p -> calls += a to p })
        compose.onNodeWithText("Allow in every profile").performClick()
        compose.onNodeWithText("Allow only in Work").performClick()
        assertEquals(listOf(true to false, true to true), calls)
    }

    @Test fun allowedDomainOffersBlockAndNoProfileActionWithoutProfile() {
        domain(verdict = Verdict(Outcome.ALLOWED), profile = null)
        compose.onNodeWithText("Allowed: no list you enabled contains it").assertIsDisplayed()
        compose.onNodeWithText("Block in every profile").assertIsDisplayed()
        compose.onNodeWithText("only in", substring = true).assertDoesNotExist()
    }

    @Test fun domainEmptyAndOffHaveNoNumbers() {
        domain(days = emptyList(), verdict = null)
        compose.onNodeWithTag(PrivacyTags.EMPTY).assertIsDisplayed()
        compose.assertNoNumbers()
    }

    @Test fun domainActivityOffHasNoNumbers() {
        domain(activityOn = false, verdict = null)
        compose.onNodeWithTag(PrivacyTags.ACTIVITY_OFF).assertIsDisplayed()
        compose.onNodeWithTag(PrivacyTags.DAYS).assertDoesNotExist()
        compose.assertNoNumbers()
    }

    private val domains = listOf(
        DomainCount("graph.tracker.example", Category.TRACKERS, true, 44, 1),
        DomainCount("cdn.example", null, false, 20, 1),
    )

    private fun app(
        uid: Int = 10_050,
        app: PrivacyApp? = PrivacyApp("Weather Pro", "com.example.weather", 2),
        domains: List<DomainCount>? = this.domains,
        connections: AppConnections? = null,
        onDomain: (String) -> Unit = {},
        onRule: (() -> Unit)? = {},
    ) = compose.setContent {
        AdZeroTheme {
            AppPrivacyScreen(uid, app, domains, PrivacyRange.TODAY, true, connections, null, { null }, {}, onDomain, onRule, {})
        }
    }

    @Test fun appShowsSplitSharedAndDomains() {
        var opened: String? = null
        app(connections = AppConnections(12, 3), onDomain = { opened = it })
        compose.onNodeWithText("Shared by 2 apps").assertIsDisplayed()
        compose.onNodeWithText("12 allowed · 3 refused").assertIsDisplayed()
        compose.onNodeWithTag(PrivacyTags.HERO).assertTextContains("44").assertTextContains("At least 64 lookups").assertTextContains("Trackers 44")
        list().performScrollToNode(hasText("graph.tracker.example"))
        compose.onNodeWithText("graph.tracker.example").performClick()
        assertEquals("graph.tracker.example", opened)
    }

    @Test fun notRecordedNeverGuessesAnApp() {
        app(uid = DomainStat.NO_UID, app = null, onRule = null)
        compose.onNodeWithText("App not recorded").assertIsDisplayed()
        compose.onNodeWithText("does not guess", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Firewall rule for this app").assertDoesNotExist()
    }

    @Test fun appEmptyHasNoNumbers() {
        app(domains = emptyList(), app = PrivacyApp("Weather Pro", "com.example.weather"))
        compose.onNodeWithTag(PrivacyTags.EMPTY).assertIsDisplayed()
        compose.assertNoNumbers()
    }

    private fun list() = compose.onNode(hasScrollAction() and !hasTestTag(PrivacyTags.RANGE))
}
