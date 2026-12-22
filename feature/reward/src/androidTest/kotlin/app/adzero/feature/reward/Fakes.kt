package app.adzero.feature.reward

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.platform.app.InstrumentationRegistry
import app.adzero.data.AdAllowance
import app.adzero.data.AdSession
import app.adzero.data.DomainStat
import app.adzero.design.AdZeroTheme
import app.adzero.engine.AdFinding
import app.adzero.engine.Confidence
import java.io.File
import org.junit.Assert.assertFalse

/** Test data shaped like real rows. Fixed clock, so countdowns and relative times are deterministic. */
internal const val NOW = 1_766_400_000_000L
internal const val MIN = 60_000L

internal val names = mapOf("com.example.towers" to "Tower Defense Legends", "com.example.puzzle" to "Puzzle Garden")
internal val families = mapOf("applovin" to "AppLovin", "unity" to "Unity Ads", "google" to "Google AdMob")
internal fun familyName(id: String) = families[id] ?: id
internal val noIcon: AppIconLoader = { null }

internal fun session(
    id: Long, uid: Int, pkg: String?, ago: Long, families: String, blocked: Int, allowed: Int,
    finding: AdFinding, confidence: Confidence,
) = AdSession(id, uid, pkg, NOW - ago * MIN - 40_000, NOW - ago * MIN, families, blocked, allowed, finding, confidence)

internal val sessions = listOf(
    session(7, 10_101, "com.example.towers", 2, "applovin,unity", 6, 0, AdFinding.NOT_LOADED_PROBABLY, Confidence.HIGH),
    session(6, 10_102, "com.example.puzzle", 25, "google", 3, 4, AdFinding.PARTLY_BLOCKED, Confidence.MEDIUM),
    session(5, DomainStat.NO_UID, null, 40, "", 1, 0, AdFinding.NOT_LOADED_PROBABLY, Confidence.LOW),
    session(4, 10_101, "com.example.towers", 180, "applovin", 2, 0, AdFinding.NOT_LOADED_PROBABLY, Confidence.HIGH),
)

internal val allowance = AdAllowance("com.example.puzzle", NOW + 12 * MIN - 5_000, NOW - 3 * MIN)

/** Chips carry text: colour is never the only signal (ui-plan.md, accessibility). */
internal fun ComposeContentTestRule.assertChipsHaveText(tag: String) {
    val emptyChip = SemanticsMatcher("chip without text") { node ->
        node.config.getOrElseNullable(SemanticsProperties.TestTag) { null } == tag &&
            node.config.getOrElseNullable(SemanticsProperties.Text) { null }.orEmpty().all { it.text.isBlank() }
    }
    onAllNodes(emptyChip, useUnmergedTree = true).assertCountEquals(0)
}

internal fun SemanticsNodeInteraction.assertNotTruncated() {
    val results = mutableListOf<TextLayoutResult>()
    fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(results)
    assertFalse("text is cut off", results.single().hasVisualOverflow)
}

/** Light and dark captures: `adb exec-out run-as app.adzero.feature.reward.test cat files/<name>.png`. */
internal fun ComposeContentTestRule.capture(name: String) {
    waitForIdle()
    val dir = InstrumentationRegistry.getInstrumentation().targetContext.filesDir
    File(dir, "$name.png").outputStream().use { onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
}

@Composable
internal fun Themed(dark: Boolean = true, content: @Composable () -> Unit) =
    AdZeroTheme(dark) { androidx.compose.material3.Surface(content = content) }
