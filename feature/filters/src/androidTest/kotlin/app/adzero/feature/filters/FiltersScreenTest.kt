package app.adzero.feature.filters

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import app.adzero.data.Blocklist
import app.adzero.data.Download
import app.adzero.data.ImportError
import app.adzero.data.Settings
import app.adzero.design.AdZeroTheme
import app.adzero.engine.Category
import java.text.DateFormat
import java.util.Date
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class FiltersScreenTest {
    @get:Rule val compose = createComposeRule()

    // A real row always has a date; 0 means "never downloaded" (a restored list whose download failed).
    private val steven = Blocklist(1, "StevenBlack", null, true, 80_000, 1_797_552_000_000L, Category.GENERAL)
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
        settings: Settings = Settings(),
        onAuto: (Boolean) -> Unit = {},
        onInterval: (Long) -> Unit = {},
        onUnmetered: (Boolean) -> Unit = {},
        onAcceptSmaller: (Long) -> Unit = {},
    ) = AdZeroTheme {
        FiltersScreen(
            lists, emptyList(), false, null, { _, _ -> }, {}, {}, onUrl, onFile, { _, _ -> }, {}, {},
            settings = settings, onAutoUpdate = onAuto, onUpdateInterval = onInterval, onUnmeteredOnly = onUnmetered,
            onAcceptSmaller = onAcceptSmaller,
        )
    }

    private val inUse = 1_797_552_000_000L // 2026-12-18
    private val checked = inUse + 3 * 86_400_000L
    private fun url(error: String?) =
        Blocklist(2, "HaGeZi Light", "https://example.invalid/light", true, 1_000, inUse, Category.ADS, checkedAt = checked, lastError = error)
    private fun day(at: Long) = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(at))

    @Composable
    private fun Catalog(lists: List<Blocklist> = listOf(steven), onPreset: (ListPreset) -> Unit = {}, progress: Download? = null) =
        AdZeroTheme { CatalogScreen(lists, listOf(trackers, malware), progress != null, null, onPreset, {}, progress) }

    private fun scrollTo(text: String) = compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text, substring = true))

    /** M5 decision 5: a restored URL list that never downloaded says so, and claims no list in use. */
    @Test fun aRestoredListThatNeverDownloadedSaysSo() {
        val restored = url(ImportError.DOWNLOAD_FAILED.name).copy(enabled = false, domains = 0, updatedAt = 0)
        compose.setContent { Screen(lists = listOf(restored)) }
        compose.onNodeWithText("Download failed · blocks nothing yet").assertExists() // the row: one short line
        compose.onNodeWithText("not downloaded", substring = true).assertExists()
        assertEquals(0, compose.onAllNodesWithText("updated", substring = true).fetchSemanticsNodes().size)
        compose.onNodeWithText("HaGeZi Light").performClick() // the details sheet has the whole story
        compose.onNodeWithText("Download failed on", substring = true)
            .assertTextContains("couldn’t download it. This list blocks nothing until it downloads", substring = true)
        assertEquals(0, compose.onAllNodesWithText("Using the list from", substring = true).fetchSemanticsNodes().size)
    }

    /** U5. */
    @Test fun aFailedCheckSaysSoAndNamesTheListInUse() {
        compose.setContent { Screen(lists = listOf(url(ImportError.DOWNLOAD_FAILED.name))) }
        compose.onNodeWithText("Update failed · still using the last copy").assertExists()
        assertEquals(0, compose.onAllNodesWithText("Use the smaller list").fetchSemanticsNodes().size)
        compose.onNodeWithText("HaGeZi Light").performClick()
        compose.onNodeWithText("Last check failed on", substring = true)
            .assertTextContains("couldn’t download it. Using the list from ${day(inUse)}.", substring = true)
        assertEquals(0, compose.onAllNodesWithText("Up to date", substring = true).fetchSemanticsNodes().size)
    }

    @Test fun aRefusedDownloadSaysTheSiteRefused() {
        compose.setContent { Screen(lists = listOf(url(ImportError.REFUSED.name))) }
        compose.onNodeWithText("HaGeZi Light").performClick()
        compose.onNodeWithText("the site refused the download", substring = true).assertExists()
    }

    @Test fun threatRowIsShortAndItsSheetHasTheDetails() {
        val l = Blocklist(5, malware.name, malware.url, true, 1_000, inUse, Category.MALWARE, checkedAt = checked, lastError = ImportError.REFUSED.name)
        compose.setContent { AdZeroTheme { ThreatScreen(listOf(l), listOf(malware), false, true, { _, _ -> }, {}, {}, {}, now = inUse) } }
        compose.onNodeWithText("Update failed · still using the last copy").assertExists()
        assertEquals(0, compose.onAllNodesWithText("GPL-3.0").fetchSemanticsNodes().size) // licence is in the sheet only
        compose.onNodeWithText(malware.name).performClick()
        compose.onNodeWithText("the site refused the download", substring = true).assertExists()
        compose.onNodeWithText("GPL-3.0").assertExists()
    }

    @Test fun aDownloadShowsItsPercentage() {
        compose.setContent { Catalog(progress = Download("HaGeZi Pro", 45, 100)) }
        compose.onNodeWithText("Downloading HaGeZi Pro · 45%").assertExists()
    }

    @Test fun aSuccessfulCheckIsUpToDateAndANeverCheckedListSaysNothing() {
        compose.setContent { Screen(lists = listOf(steven, url(null))) }
        assertEquals(0, compose.onAllNodesWithText("Up to date", substring = true).fetchSemanticsNodes().size) // only a problem shows on the row
        compose.onNodeWithText("HaGeZi Light").performClick() // the details sheet
        compose.onNodeWithText("Up to date · checked ${day(checked)}", substring = true).assertExists()
        assertEquals(1, compose.onAllNodesWithText("Up to date", substring = true).fetchSemanticsNodes().size)
    }

    @Test fun aShrunkenListOffersTheSmallerListOnlyAfterConfirming() {
        var accepted: Long? = null
        compose.setContent { Screen(lists = listOf(url(ImportError.SHRANK.name)), onAcceptSmaller = { accepted = it }) }
        compose.onNodeWithText("New copy is much smaller · not used").assertExists()
        compose.onNodeWithText("Use the smaller list").performClick()
        assertEquals(null, accepted)
        compose.onNode(hasText("Use it") and hasAnyAncestor(isDialog())).performClick()
        assertEquals(2L, accepted)
    }

    @Test fun automaticUpdatesAreOffByDefaultAndShowTheirChoicesWhenOn() {
        var auto: Boolean? = null
        compose.setContent { Screen(onAuto = { auto = it }) }
        scrollTo("Update automatically")
        compose.onNodeWithText("Update automatically", substring = true).assertIsOff().performClick()
        assertEquals(true, auto)
        assertEquals(0, compose.onAllNodesWithText("Wi-Fi only").fetchSemanticsNodes().size)
    }

    @Test fun intervalAndWifiOnlyReportTheirChoice() {
        var hours: Long? = null
        var unmetered: Boolean? = null
        compose.setContent { Screen(settings = Settings(autoUpdate = true), onInterval = { hours = it }, onUnmetered = { unmetered = it }) }
        scrollTo("Wi-Fi only")
        compose.onNodeWithText("Every week").assertIsSelected()
        compose.onNodeWithText("Every day").performClick()
        assertEquals(24L, hours)
        compose.onNodeWithText("Wi-Fi only", substring = true).assertIsOn().performClick()
        assertEquals(false, unmetered)
    }

    @Test fun rowShowsItsCategory() {
        compose.setContent { Screen() }
        compose.onNodeWithText("StevenBlack").assertTextContains("General · 80,000 domains", substring = true)
    }

    @Test fun pickedCategoryGoesWithUrlAndFile() {
        var url: Pair<String, Category>? = null
        var file: Category? = null
        compose.setContent { Screen(onUrl = { u, c -> url = u to c }, onFile = { file = it }) }
        compose.onNodeWithText("Add a list").performClick()
        compose.onNodeWithText("From a file").performClick()
        compose.onNode(hasText("Trackers") and hasAnyAncestor(isDialog())).performClick()
        compose.onNode(hasText("Trackers") and hasAnyAncestor(isDialog())).assertIsSelected()
        compose.onNodeWithText("Choose file").performClick()
        assertEquals(Category.TRACKERS, file)
        compose.onNodeWithText("Add a list").performClick()
        compose.onNodeWithText("From a URL").performClick()
        compose.onNode(hasText("Trackers") and hasAnyAncestor(isDialog())).assertIsSelected() // the last choice stays
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput("https://example.com/hosts")
        compose.onNode(hasText("Add") and hasAnyAncestor(isDialog())).performClick()
        assertEquals("https://example.com/hosts" to Category.TRACKERS, url)
    }

    @Test fun presetShowsLicenceAndSourceBeforeAdding() {
        var added: ListPreset? = null
        compose.setContent { Catalog(onPreset = { added = it }) }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("HaGeZi native trackers (Apple)", substring = true))
        compose.onNodeWithText("HaGeZi native trackers (Apple)", substring = true)
            .assertTextContains("hagezi/dns-blocklists · GPL-3.0", substring = true)
        compose.onAllNodesWithText("Add")[0].performClick()
        assertEquals(trackers, added)
    }

    @Test fun addedPresetIsNotOfferedAgain() {
        compose.setContent { Catalog(lists = listOf(steven, Blocklist(2, trackers.name, trackers.url, true, 10, 1_797_552_000_000L, Category.TRACKERS))) }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("HaGeZi threat intelligence mini", substring = true))
        compose.onAllNodesWithText("hagezi/dns-blocklists", substring = true).fetchSemanticsNodes().size.let { assertEquals(1, it) }
    }

    @Test fun browseListsOpensTheCatalog() {
        var browsed = 0
        compose.setContent { AdZeroTheme { FiltersScreen(listOf(steven), emptyList(), false, null, { _, _ -> }, {}, {}, { _, _ -> }, {}, { _, _ -> }, {}, {}, onBrowse = { browsed++ }) } }
        compose.onNodeWithText("Add a list").performClick()
        compose.onNodeWithText("Browse lists").performClick()
        assertEquals(1, browsed)
    }

    /** The download list filters by type; "All" brings every list back. */
    @Test fun presetsFilterByType() {
        compose.setContent { Catalog() }
        fun chip(text: String) = compose.onNode(hasText(text) and hasAnyAncestor(hasTestTag(PRESET_TYPES_TAG)))
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag(PRESET_TYPES_TAG))
        chip("Malware").performClick()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("HaGeZi threat intelligence mini", substring = true))
        assertEquals(0, compose.onAllNodesWithText("HaGeZi native trackers (Apple)", substring = true).fetchSemanticsNodes().size)
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag(PRESET_TYPES_TAG))
        chip("All").performClick()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("HaGeZi native trackers (Apple)", substring = true))
    }

    /** M8: overlap appears once checked, rule notes beside their rule, and duplicates get their own message. */
    @Test fun overlapRuleNotesAndDuplicateMessage() {
        var checks = 0
        compose.setContent {
            AdZeroTheme {
                FiltersScreen(
                    listOf(url(null).copy(domains = 200)), listOf(app.adzero.data.Rule("www.bad.example", true)), false, ImportError.DUPLICATE,
                    { _, _ -> }, {}, {}, { _, _ -> }, {}, { _, _ -> }, {}, {},
                    ruleNotes = mapOf("www.bad.example" to app.adzero.engine.RuleNote.ALLOWS_THREAT),
                    overlap = mapOf(2L to 50),
                    onCheckOverlap = { checks++ },
                )
            }
        }
        compose.onNodeWithText("50 names (25%) are also in your other lists").assertExists()
        compose.onNodeWithText("Check overlap between lists").assertDoesNotExist() // only one list on
        compose.waitUntil(5_000) { compose.onAllNodesWithText("That list is already added", substring = true).fetchSemanticsNodes().isNotEmpty() } // a snackbar
        compose.onNodeWithText("My rules").performClick()
        scrollTo("A malware or phishing list")
        compose.onNodeWithText("A malware or phishing list blocks this name", substring = true).assertExists()
    }
}
