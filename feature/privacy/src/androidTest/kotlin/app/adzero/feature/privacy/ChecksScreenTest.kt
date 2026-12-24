package app.adzero.feature.privacy

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.platform.app.InstrumentationRegistry
import app.adzero.data.AppCount
import app.adzero.data.DayTotal
import app.adzero.data.DomainCount
import app.adzero.design.AdZeroTheme
import app.adzero.design.TIPS_TAG
import app.adzero.engine.Category
import app.adzero.engine.CheckId
import app.adzero.engine.CheckResult
import app.adzero.engine.PrivacyScore
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ChecksScreenTest {
    @get:Rule val compose = createComposeRule()

    private val checks = listOf(
        CheckResult.Passed(CheckId.SELF_TEST, "AdZero saw the test lookup"),
        CheckResult.Passed(CheckId.UPSTREAM, "Cloudflare answered in 38 ms"),
        CheckResult.Failed(CheckId.LOCKDOWN, "Lockdown is off", "Open VPN settings"),
        CheckResult.NotApplicable(CheckId.IPV6),
        CheckResult.CouldNotCheck(CheckId.OWN_DNS_APPS, "Firewall is off"),
    )

    @Composable
    private fun Screen(
        result: List<CheckResult>? = checks,
        running: Boolean = false,
        onRun: () -> Unit = {},
        onFix: (CheckId) -> Unit = {},
        dark: Boolean = true,
    ) = AdZeroTheme(dark) { ChecksScreen(result?.let(PrivacyScore::score), running, onRun, onFix, {}) }

    @Test fun oneRowPerCheckWithStateAndDetail() {
        compose.setContent { Screen() }
        row(CheckId.UPSTREAM, "Encrypted DNS server answers").assertTextContains("Passed")
        compose.onNodeWithText("Cloudflare answered", substring = true).assertDoesNotExist()
        row(CheckId.IPV6, "IPv6").assertTextContains("Does not apply")
        list().performScrollToNode(hasTestTag(PrivacyTags.check(CheckId.OWN_DNS_APPS)))
        row(CheckId.OWN_DNS_APPS, "Apps with their own DNS").assertTextContains("Could not check · Firewall is off")
    }

    @Test fun couldNotCheckMeansNoScore() {
        compose.setContent { Screen() }
        compose.onNodeWithTag(PrivacyTags.SCORE).assertTextContains("No number while a check could not run.")
    }

    @Test fun allMeasuredShowsScore() {
        compose.setContent { Screen(checks.filter { it !is CheckResult.CouldNotCheck }) }
        // 25 + 10 earned of 45 applicable.
        compose.onNodeWithTag(PrivacyTags.SCORE).assertTextContains("78 / 100")
    }

    @Test fun fixAndRunAgainCallBack() {
        var fixed: CheckId? = null
        var runs = 0
        compose.setContent { Screen(onFix = { fixed = it }, onRun = { runs++ }) }
        compose.onNodeWithText("Open VPN settings").performClick()
        assertEquals(CheckId.LOCKDOWN, fixed)
        list().performScrollToNode(hasText("Run again"))
        compose.onNodeWithText("Run again").performClick()
        assertEquals(1, runs)
    }

    @Test fun runningDisablesRunAgainAndShowsNoNumbers() {
        compose.setContent { Screen(result = null, running = true) }
        list().performScrollToNode(hasText("Checking…"))
        compose.onNodeWithText("Checking…").assertIsNotEnabled()
        compose.onNodeWithTag(PrivacyTags.SCORE).assertDoesNotExist()
    }

    @Test fun scoringIsExplainedInTheTips() {
        compose.setContent { Screen() }
        compose.onNodeWithText("A passed check earns", substring = true).assertDoesNotExist()
        compose.onNodeWithTag(TIPS_TAG).performClick()
        compose.onNodeWithText("A passed check earns", substring = true).assertExists()
    }

    @Test fun appsWithTheirOwnDnsHaveNoButtonThatLeadsNowhere() {
        compose.setContent { Screen(listOf(CheckResult.Failed(CheckId.OWN_DNS_APPS, "AirDroid used its own DNS.", "See the apps"))) }
        compose.onNodeWithText("AirDroid used its own DNS.", substring = true).assertExists()
        compose.onNodeWithText("See the apps").assertDoesNotExist()
    }

    /** Light and dark captures for review: `adb exec-out run-as app.adzero.feature.privacy.test cat files/<name>.png`. */
    @Test fun screenshots() {
        var dark by mutableStateOf(true)
        var checksScreen by mutableStateOf(false)
        compose.setContent {
            AdZeroTheme(dark) {
                androidx.compose.material3.Surface {
                    if (checksScreen) {
                        ChecksScreen(PrivacyScore.score(checks), false, {}, {}, {})
                    } else {
                        PrivacyScreen(
                            PrivacyData(
                                listOf(
                                    DayTotal(1, null, false, 972), DayTotal(1, Category.TRACKERS, true, 188),
                                    DayTotal(1, Category.ADS, true, 97), DayTotal(1, Category.MALWARE, true, 2),
                                    DayTotal(1, Category.GENERAL, true, 25),
                                ),
                                listOf(
                                    DomainCount("graph.tracker.example", Category.TRACKERS, true, 44, 2),
                                    DomainCount("metrics.example", Category.TRACKERS, false, 12, 1),
                                ),
                                listOf(AppCount(10_050, 10, 61, 61, 4)),
                            ),
                            PrivacyRange.TODAY, true, true,
                            PrivacyScore.score(checks.filter { it !is CheckResult.CouldNotCheck }),
                            FirewallNow(9, 1203, 41, 3), mapOf(10_050 to "Weather Pro")::get,
                            {}, {}, {}, {}, {}, {},
                        )
                    }
                }
            }
        }
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.filesDir
        for (screen in listOf(false, true)) for (theme in listOf(true, false)) {
            checksScreen = screen
            dark = theme
            compose.waitForIdle()
            val name = "${if (screen) "diagnostics" else "dashboard"}-${if (theme) "dark" else "light"}.png"
            File(dir, name).outputStream().use {
                compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }

    private fun row(id: CheckId, title: String) = compose.onNode(hasText(title) and hasAnyAncestor(hasTestTag(PrivacyTags.check(id))))

    private fun list() = compose.onNode(hasScrollAction() and !hasTestTag(PrivacyTags.RANGE))
}
