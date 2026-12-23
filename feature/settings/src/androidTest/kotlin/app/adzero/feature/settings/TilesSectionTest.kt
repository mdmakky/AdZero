package app.adzero.feature.settings

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.adzero.data.Settings
import app.adzero.design.AdZeroTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TilesSectionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun addButtonsWhenAndroidCanAskElseInstructions() {
        val asked = mutableListOf<Boolean>()
        compose.setContent { AdZeroTheme { SettingsScreen(Settings(), {}, {}, {}, "0.8.0", {}, onAddTile = { asked += it }) } }
        compose.onNodeWithText("Add firewall tile").performScrollTo().performClick()
        compose.onNodeWithText("Add protection tile").performClick()
        assertEquals(listOf(true, false), asked)
    }

    @Test fun instructionsBelowAndroid13() {
        compose.setContent { AdZeroTheme { SettingsScreen(Settings(), {}, {}, {}, "0.8.0", {}) } }
        compose.onNodeWithText("tap the pencil (edit) button", substring = true).performScrollTo().assertExists()
        compose.onNodeWithText("Add protection tile").assertDoesNotExist()
    }
}
