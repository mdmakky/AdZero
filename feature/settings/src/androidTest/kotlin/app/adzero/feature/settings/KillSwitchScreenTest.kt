package app.adzero.feature.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.adzero.design.AdZeroTheme
import app.adzero.design.TIPS_TAG
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class KillSwitchScreenTest {
    @get:Rule val compose = createComposeRule()

    private var enabled by mutableStateOf(false)
    private var on by mutableStateOf(true)
    private var blocked by mutableStateOf(false)
    private var lockdown by mutableStateOf<Boolean?>(false)
    private var banking by mutableStateOf(false)
    private var fullTunnel by mutableStateOf(true)
    private var opened = 0

    private fun show() = compose.setContent {
        AdZeroTheme { KillSwitchScreen(enabled, on, blocked, lockdown, banking, fullTunnel, { enabled = it }, { opened++ }, {}) }
    }

    private fun switchSays(text: String) = compose.onNodeWithTag(KILL_SWITCH_TAG).assertTextContains(text)

    private fun androidRowSays(text: String) = compose.onNodeWithText("Block connections without VPN").assertTextContains(text)

    @Test fun theSwitchSaysWhatItIsDoing() {
        show()
        switchSays("Off")
        compose.onNodeWithTag(KILL_SWITCH_TAG).assertIsOff().performClick().assertIsOn()
        switchSays("On · ready")
        on = false
        blocked = true
        switchSays("Blocking the internet now")
        blocked = false
        switchSays("Ready, but protection is off")
        enabled = false
        switchSays("Off")
    }

    @Test fun androidsSettingIsShownAsItIsAndOpens() {
        show()
        androidRowSays("Off")
        androidRowSays("An Android setting. Covers restarts too.")
        lockdown = true
        androidRowSays("On")
        lockdown = null
        androidRowSays("Unknown")
        compose.onNodeWithText("Block connections without VPN").performClick()
        assertEquals(1, opened)
    }

    @Test fun warnsAboutBankingModeAndUnsupportedPhones() {
        banking = true
        show()
        androidRowSays("Stops Banking mode from working.")
        fullTunnel = false
        androidRowSays("Not for this phone: it would cut every app off.")
    }

    /** The limits are named, and nothing promises more than the switch can do. */
    @Test fun tipsNameTheLimit() {
        show()
        compose.onNodeWithTag(TIPS_TAG).performClick()
        compose.onNodeWithText("Works while AdZero is running. If Android closes AdZero, only the Android setting blocks.").assertExists()
        for (word in listOf("guarantee", "never leaks", "100%", "fully")) {
            compose.onNodeWithText(word, substring = true, ignoreCase = true).assertDoesNotExist()
        }
    }
}
