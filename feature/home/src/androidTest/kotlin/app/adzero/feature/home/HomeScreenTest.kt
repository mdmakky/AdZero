package app.adzero.feature.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.adzero.design.AdZeroTheme
import app.adzero.vpn.ProtectionState
import app.adzero.vpn.ProtectionStatus
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class HomeScreenTest {
    @get:Rule val compose = createComposeRule()

    private var status by mutableStateOf(ProtectionStatus())
    private var lockdownSeen by mutableStateOf(false)
    private val calls = mutableListOf<String>()

    private fun show() = compose.setContent {
        AdZeroTheme {
            HomeScreen(
                status, consentDenied = false, dnsProvider = "Cloudflare",
                onTurnOn = { calls += "on" }, onTurnOff = { calls += "off" }, onOpenSettings = {},
                lockdownSeen = lockdownSeen, onRetry = { calls += "retry" }, onOpenVpnSettings = { calls += "vpn" },
            )
        }
    }

    @Test fun blockedSaysSoAndOffersARetryAndAWayOut() {
        status = ProtectionStatus(ProtectionState.BLOCKED, blocking = true)
        show()
        compose.onNodeWithText("Internet blocked", substring = true).assertExists()
        compose.onNodeWithText("Protected").assertDoesNotExist()
        compose.onNodeWithText("Try now").performClick()
        compose.onNodeWithTag(POWER_TAG).assertIsOn().performClick()
        assertEquals(listOf("retry", "off"), calls)

        status = ProtectionStatus(ProtectionState.ON)
        compose.onNodeWithText("Protected", substring = true).assertExists()
        compose.onNodeWithText("Try now").assertDoesNotExist()
    }

    @Test fun startingSaysWhetherTheInternetIsBlockedMeanwhile() {
        status = ProtectionStatus(ProtectionState.STARTING)
        show()
        val blocked = "The internet is blocked until it is ready."
        compose.onNodeWithText(blocked, substring = true).assertDoesNotExist()
        status = ProtectionStatus(ProtectionState.STARTING, blocking = true)
        compose.onNodeWithText(blocked, substring = true).assertExists()
    }

    @Test fun offUnderLockdownExplainsTheMissingInternet() {
        show()
        val title = "Android may be blocking the internet"
        compose.onNodeWithText(title).assertDoesNotExist()
        lockdownSeen = true
        compose.onNodeWithText(title).assertExists()
        compose.onNodeWithText("Open VPN settings").performClick()
        assertEquals(listOf("vpn"), calls)
        for (state in listOf(ProtectionState.ON, ProtectionState.OFF_REVOKED)) {
            status = ProtectionStatus(state)
            compose.onNodeWithText(title).assertDoesNotExist()
        }
    }
}
