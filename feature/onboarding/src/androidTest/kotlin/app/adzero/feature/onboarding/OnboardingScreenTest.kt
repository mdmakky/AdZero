package app.adzero.feature.onboarding

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.adzero.design.AdZeroTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class OnboardingScreenTest {
    @get:Rule val compose = createComposeRule()

    /** M8: the last page explains the VPN permission, Usage access and tiles before "Get started". */
    @Test fun fourPagesEndingWithWhatItAsksFor() {
        var done = 0
        compose.setContent { AdZeroTheme { OnboardingScreen { done++ } } }
        repeat(3) { compose.onNodeWithText("Continue").performClick() }
        compose.onNodeWithText("What AdZero asks for").assertExists()
        compose.onNodeWithText("Usage access is optional", substring = true).assertExists()
        compose.onNodeWithText("Get started").performClick()
        assertEquals(1, done)
    }
}
