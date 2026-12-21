package app.adzero

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppFlowTest {
    @get:Rule val compose = createEmptyComposeRule()

    // DataStore is a process-wide singleton: this works for one test only.
    // A second test needs a Hilt test module with its own store.
    @Before fun freshInstall() {
        InstrumentationRegistry.getInstrumentation().targetContext.filesDir.resolve("datastore").deleteRecursively()
    }

    @Test fun onboardingThenThemeChoiceSurvivesRelaunch() {
        ActivityScenario.launch(MainActivity::class.java).use {
            tap("Continue")
            tap("Continue")
            tap("Get started")
            waitForText("Protection is off")
            compose.onNodeWithContentDescription("Settings").performClick()
            waitForText("Match system")
            compose.onNodeWithText("Match system").assertIsSelected()
            compose.onNodeWithText("Dark").performClick()
            compose.waitForIdle()
            compose.onNodeWithText("Dark").assertIsSelected()
            compose.onNodeWithContentDescription("Back").performClick()
            waitForText("Protection is off")
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            waitForText("Protection is off")
            compose.onNodeWithText("Protection is off").assertIsDisplayed()
            compose.onNodeWithContentDescription("Settings").performClick()
            waitForText("Dark")
            compose.onNodeWithText("Dark").assertIsSelected()
        }
    }

    private fun tap(text: String) {
        waitForText(text)
        compose.onNodeWithText(text).performClick()
        compose.waitForIdle()
    }

    private fun waitForText(text: String) = compose.waitUntil(5_000) {
        runCatching { compose.onNodeWithText(text).fetchSemanticsNode() }.isSuccess
    }
}
