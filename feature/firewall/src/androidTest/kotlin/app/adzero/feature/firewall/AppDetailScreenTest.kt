package app.adzero.feature.firewall

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.adzero.data.AppGroup
import app.adzero.data.FlowEvent
import app.adzero.data.InstalledPackage
import app.adzero.design.AdZeroTheme
import app.adzero.engine.FlowVerdict
import app.adzero.engine.Mask
import app.adzero.engine.NetworkKind
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AppDetailScreenTest {
    @get:Rule val compose = createComposeRule()

    private val writes = mutableListOf<Int>()
    private var cleared = 0

    private fun show(group: AppGroup?, unruled: Int = 0, flows: List<FlowEvent> = emptyList(), logging: Boolean = true) =
        compose.setContent {
            AdZeroTheme {
                AppDetailScreen(
                    group = group, loading = false, unruled = unruled, flows = flows, loggingEnabled = logging,
                    icon = { null }, onSetRule = { writes += it }, onUseDefault = { cleared++ }, onBack = {},
                )
            }
        }

    private fun app(mask: Int?, vararg packages: String = arrayOf("com.example.news"), conflicting: Boolean = false) =
        AppGroup(10_050, packages.mapIndexed { i, p -> InstalledPackage(p, 10_050, if (i == 0) "News Reader" else "Helper $i", false) }, mask, conflicting)

    @Test fun switchesShowAllowedAndWriteBlockBits() {
        show(app(mask = Mask.MOBILE))
        compose.onNodeWithText("Wi-Fi and other networks").assertIsOn()
        compose.onNodeWithText("Mobile data").assertIsOff()
        compose.onNodeWithText("Wi-Fi and other networks").performClick()
        assertEquals(listOf(Mask.MOBILE or Mask.WIFI), writes)
        compose.onNodeWithText("When the screen is off").performClick()
        assertEquals(Mask.MOBILE or Mask.SCREEN_OFF, writes.last())
    }

    @Test fun roamingIsDisabledWhileMobileIsBlocked() {
        show(app(mask = Mask.MOBILE))
        compose.onNodeWithText("While roaming").assertIsNotEnabled()
        compose.onNodeWithText("Mobile data is already blocked").assertExists()
    }

    @Test fun followingTheDefaultShowsItsBitsAndANewRuleStartsFromThem() {
        show(app(mask = null), unruled = Mask.ALL_NETWORKS)
        compose.onNodeWithText("Mobile data").assertIsOff()
        compose.onNodeWithText("Use the default", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Mobile data").performClick()
        assertEquals(listOf(Mask.WIFI), writes)
    }

    @Test fun ownRuleCanReturnToTheDefault() {
        show(app(mask = 0))
        compose.onNodeWithText("Use the default for apps without a rule").performScrollTo().performClick()
        assertEquals(1, cleared)
    }

    @Test fun sharedUidNoticeAndConflict() {
        show(app(Mask.WIFI, "com.example.news", "com.example.helper", conflicting = true))
        compose.onNodeWithText("Rules differ inside this group", substring = true).performScrollTo().assertExists()
        compose.onNodeWithText("Shares network access with 1 other package", substring = true).performScrollTo().assertExists()
        compose.onNodeWithText("com.example.helper", substring = true).assertExists()
    }

    @Test fun systemUidHasNoControls() {
        show(AppGroup(1000, listOf(InstalledPackage("android", 1000, "Android System", true)), null, false))
        compose.onNodeWithText("Wi-Fi and other networks").assertDoesNotExist()
        compose.onNodeWithText("AdZero never blocks Android system components", substring = true).assertExists()
    }

    @Test fun recentConnectionsAndTheirEmptyStates() {
        val flow = FlowEvent(time = 0, uid = 10_050, packageName = "com.example.news", protocol = 6,
            remoteAddress = "142.250.1.1", remotePort = 443, network = NetworkKind.WIFI, verdict = FlowVerdict.BLOCKED_BY_RULE)
        show(app(mask = Mask.ALL_NETWORKS), flows = listOf(flow))
        compose.onNodeWithText("TCP 142.250.1.1:443").performScrollTo().assertExists()
        compose.onNodeWithText("Wi-Fi · Blocked", substring = true).assertExists()
    }

    @Test fun loggingOffSaysSo() {
        show(app(mask = null), logging = false)
        compose.onNodeWithText("Logging is off in Settings.").performScrollTo().assertExists()
    }

    @Test fun uninstalledAppSaysSo() {
        show(null)
        compose.onNodeWithText("This app is no longer installed.").assertExists()
    }
}
