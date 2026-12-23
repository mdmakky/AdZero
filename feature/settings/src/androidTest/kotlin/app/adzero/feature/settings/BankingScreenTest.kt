package app.adzero.feature.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import app.adzero.data.InstalledPackage
import app.adzero.data.Settings
import app.adzero.design.AdZeroTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class BankingScreenTest {
    @get:Rule val compose = createComposeRule()

    private var settings by mutableStateOf(Settings(protectionWanted = true))
    private var access by mutableStateOf(true)
    private var paused by mutableStateOf<String?>(null)
    private var opened = ""
    private val apps = listOf(
        InstalledPackage("bank.a", 10_001, "bKash", system = false),
        InstalledPackage("bank.b", 10_002, "Nagad", system = false),
        InstalledPackage("sys.pay", 10_003, "Phone Pay", system = true),
    )

    private fun show() = compose.setContent {
        AdZeroTheme {
            BankingScreen(
                settings, apps, access, paused, { null },
                onEnabledChange = { settings = settings.copy(bankingEnabled = it) },
                onSelect = { p, on -> settings = settings.copy(bankingPackages = if (on) settings.bankingPackages + p else settings.bankingPackages - p) },
                onGraceChange = { settings = settings.copy(bankingGraceSeconds = it) },
                onOpenUsageAccess = { opened = "usage" },
                onOpenVpnSettings = { opened = "vpn" },
                onBack = {},
            )
        }
    }

    private fun switchSays(text: String) = compose.onNodeWithTag(BankingTags.SWITCH).assertTextContains(text)

    @Test fun startsOffWithNoAppsThenTurnsOn() {
        show()
        compose.onNodeWithTag(BankingTags.SWITCH).assertIsOff().performClick().assertIsOn()
        switchSays("Add an app to start")
    }

    @Test fun addsAnAppFromTheSearchAndRemovesIt() {
        settings = settings.copy(bankingEnabled = true)
        show()
        compose.onNodeWithText("Add app").performClick()
        compose.onNodeWithTag(BankingTags.pick("sys.pay")).assertDoesNotExist()
        compose.onNodeWithTag(BankingTags.SEARCH).performTextInput("bka")
        compose.onNodeWithTag(BankingTags.pick("bank.b")).assertDoesNotExist()
        compose.onNodeWithTag(BankingTags.pick("bank.a")).assertIsOff().performClick().assertIsOn()
        assertEquals(setOf("bank.a"), settings.bankingPackages)
        switchSays("On · 1 app")
        compose.onNodeWithContentDescription("Remove bKash").assertExists()
    }

    @Test fun removesAnAppAndNamesOneThatIsGone() {
        settings = settings.copy(bankingEnabled = true, bankingPackages = setOf("bank.a", "gone.app"))
        show()
        compose.onNodeWithText("Not installed").assertExists()
        compose.onNodeWithContentDescription("Remove gone.app").performClick()
        compose.onNodeWithContentDescription("Remove bKash").performClick()
        assertEquals(emptySet<String>(), settings.bankingPackages)
    }

    @Test fun saysWhatIsMissing() {
        settings = settings.copy(bankingEnabled = true, bankingPackages = setOf("bank.a"))
        access = false
        show()
        switchSays("Waiting for usage access")
        compose.onNodeWithText("Open settings").performClick()
        assertEquals("usage", opened)

        access = true
        compose.onNodeWithText("Usage access needed").assertDoesNotExist()
        settings = settings.copy(lockdownSeen = true)
        compose.onNodeWithText("Open VPN settings").performClick()
        assertEquals("vpn", opened)

        settings = settings.copy(lockdownSeen = false)
        compose.onNodeWithText("Open VPN settings").assertDoesNotExist()
        switchSays("On · 1 app")

        // With protection off the last answer may be old, so it is not shown.
        settings = settings.copy(lockdownSeen = true, protectionWanted = false)
        compose.onNodeWithText("Open VPN settings").assertDoesNotExist()
        switchSays("Ready, but protection is off")
    }

    @Test fun showsThePauseAndSetsTheGrace() {
        settings = settings.copy(bankingEnabled = true, bankingPackages = setOf("bank.a"))
        paused = "bKash"
        show()
        switchSays("Paused now for bKash")
        compose.onNodeWithTag(BankingTags.GRACE).assertTextContains("8 seconds").performClick()
        compose.onNodeWithText("15 seconds").performClick()
        assertEquals(15, settings.bankingGraceSeconds)
    }
}
