package app.adzero.feature.filters

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import app.adzero.data.Blocklist
import app.adzero.design.AdZeroTheme
import app.adzero.engine.Category
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class FiltersScreenTest {
    @get:Rule val compose = createComposeRule()

    private val steven = Blocklist(1, "StevenBlack", null, true, 80_000, 0, Category.GENERAL)
    private val trackers = ListPreset(
        "HaGeZi native trackers (Apple)",
        "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard/native.apple-onlydomains.txt",
        Category.TRACKERS,
        "hagezi/dns-blocklists",
        "GPL-3.0",
    )
    private val malware = ListPreset("HaGeZi threat intelligence mini", "https://example.invalid/tif.mini", Category.MALWARE, "hagezi/dns-blocklists", "GPL-3.0")

    @Composable
    private fun Screen(
        lists: List<Blocklist> = listOf(steven),
        onUrl: (String, Category) -> Unit = { _, _ -> },
        onFile: (Category) -> Unit = {},
        onPreset: (ListPreset) -> Unit = {},
    ) = AdZeroTheme {
        FiltersScreen(
            lists, emptyList(), false, null, { _, _ -> }, {}, {}, {}, {}, { _, _ -> }, {}, {},
            presets = listOf(trackers, malware), onAddPreset = onPreset, onAddUrlAs = onUrl, onAddFileAs = onFile,
        )
    }

    @Test fun rowShowsItsCategory() {
        compose.setContent { Screen() }
        compose.onNodeWithText("StevenBlack").assertTextContains("General · 80,000 domains", substring = true)
    }

    @Test fun pickedCategoryGoesWithUrlAndFile() {
        var url: Pair<String, Category>? = null
        var file: Category? = null
        compose.setContent { Screen(onUrl = { u, c -> url = u to c }, onFile = { file = it }) }
        compose.onAllNodesWithText("Trackers")[0].performClick()
        compose.onAllNodesWithText("Trackers")[0].assertIsSelected()
        compose.onNodeWithText("Import file").performClick()
        assertEquals(Category.TRACKERS, file)
        compose.onNodeWithText("Add from URL").performClick()
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput("https://example.com/hosts")
        compose.onNode(hasText("Add") and hasAnyAncestor(isDialog())).performClick()
        assertEquals("https://example.com/hosts" to Category.TRACKERS, url)
    }

    @Test fun presetShowsLicenceAndSourceBeforeAdding() {
        var added: ListPreset? = null
        compose.setContent { Screen(onPreset = { added = it }) }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("HaGeZi native trackers (Apple)", substring = true))
        compose.onNodeWithText("HaGeZi native trackers (Apple)", substring = true)
            .assertTextContains("Trackers · From hagezi/dns-blocklists · Licence GPL-3.0", substring = true)
        compose.onAllNodesWithText("Add")[0].performClick()
        assertEquals(trackers, added)
    }

    @Test fun addedPresetIsNotOfferedAgain() {
        compose.setContent { Screen(lists = listOf(steven, Blocklist(2, trackers.name, trackers.url, true, 10, 0, Category.TRACKERS))) }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("HaGeZi threat intelligence mini", substring = true))
        compose.onAllNodesWithText("From hagezi", substring = true).fetchSemanticsNodes().size.let { assertEquals(1, it) }
    }
}
