package app.adzero

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOff
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

// Name order: the onboarding test must run first, on a fresh store; the firewall test tolerates either state.
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
@RunWith(AndroidJUnit4::class)
class AppFlowTest {
    @get:Rule val compose = createEmptyComposeRule()

    // DataStore is a process-wide singleton: deleting its file works for the first test only. A later test that
    // deleted it again would see the cached settings until its first write re-reads the empty file.
    // A second fresh-install test needs a Hilt test module with its own store.
    private fun freshInstall() {
        InstrumentationRegistry.getInstrumentation().targetContext.filesDir.resolve("datastore").deleteRecursively()
    }

    @Test fun onboardingThenThemeChoiceSurvivesRelaunch() {
        freshInstall()
        ActivityScenario.launch(MainActivity::class.java).use {
            repeat(3) { tap("Continue") }
            tap("Get started")
            waitForText("Not protected")
            compose.onNodeWithContentDescription("Settings").performClick()
            waitForText("Match system")
            compose.onNodeWithText("Match system").assertIsSelected()
            compose.onNodeWithText("Dark").performClick()
            compose.waitForIdle()
            compose.onNodeWithText("Dark").assertIsSelected()
            compose.onNodeWithContentDescription("Back").performClick()
            waitForText("Not protected")
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            waitForText("Not protected")
            compose.onNodeWithText("Not protected").assertIsDisplayed()
            compose.onNodeWithContentDescription("Settings").performClick()
            waitForText("Dark")
            compose.onNodeWithText("Dark").assertIsSelected()
        }
    }

    /**
     * The firewall screens against the real repositories: probe B (testing/probe, installed before the tests) gets a
     * Wi-Fi-only rule, and the firewall mode is switched on and back off. Everything is restored, so later
     * tests still run M1's DNS-only tunnel.
     * Blocking itself is proven in FirewallTest.
     */
    @Test fun openFirewallEditARuleAndSwitchTheMode() {
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.waitUntil(5_000) { shown("Continue") || shown("Not protected") || shown("Protected") }
            if (shown("Continue")) {
                repeat(3) { tap("Continue") }
                tap("Get started")
            }
            tap("Advanced")
            tap("App firewall")
            waitForText("Firewall is", substring = true) // off, or on but not running
            compose.onNode(hasSetTextAction()).performTextInput("app.adzero.probe.b")
            // The keyboard shrinks the list, so the matching row is not laid out until it is scrolled to.
            compose.waitUntil(5_000) {
                runCatching { compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("AdZero probe")) }.isSuccess
            }
            tap("AdZero probe")
            waitForText("Network access")
            tap("Mobile data")
            waitForText("Mobile data is already blocked")
            compose.onNodeWithContentDescription("Back").performClick()
            waitForText("Wi-Fi only")
            tap("AdZero probe")
            tap("Use the default for apps without a rule")
            waitForText("Follows the default", substring = true)
            compose.onNodeWithContentDescription("Back").performClick()

            // Protection is off, so the mode changes without the restart dialog.
            compose.onNodeWithContentDescription("Firewall settings").performClick()
            // A settings write recomposes the NavHost, so the row is briefly absent: wait for its new state.
            tap("Block apps per network")
            waitFor(hasText("Block apps per network") and isOn())
            tap("Block apps per network")
            waitFor(hasText("Block apps per network") and isOff())
            compose.onNodeWithContentDescription("Back").performClick()
            waitForText("Firewall is", substring = true) // off, or on but not running
        }
    }

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(5_000) {
        runCatching { compose.onNode(matcher).fetchSemanticsNode() }.isSuccess
    }

    private fun shown(text: String) = runCatching { compose.onNodeWithText(text).fetchSemanticsNode() }.isSuccess

    private fun tap(text: String) {
        waitForText(text)
        // A row under the keyboard is outside the window: bring it into the list's viewport first.
        runCatching { compose.onNodeWithText(text).performScrollTo() }
        compose.onNodeWithText(text).performClick()
        compose.waitForIdle()
    }

    private fun waitForText(text: String, substring: Boolean = false) = compose.waitUntil(5_000) {
        runCatching { compose.onNodeWithText(text, substring).fetchSemanticsNode() }.isSuccess
    }
}
