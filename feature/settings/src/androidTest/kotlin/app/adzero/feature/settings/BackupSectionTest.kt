package app.adzero.feature.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.adzero.data.Backup
import app.adzero.data.BackupList
import app.adzero.data.BackupSettings
import app.adzero.data.FirewallProfile
import app.adzero.data.Rule
import app.adzero.data.Settings
import app.adzero.data.ThemeMode
import app.adzero.design.AdZeroTheme
import app.adzero.engine.Category
import app.adzero.engine.DnsProvider
import org.junit.Assert.assertEquals
import org.junit.Rule as JUnitRule
import org.junit.Test

class BackupSectionTest {
    @get:JUnitRule val compose = createComposeRule()

    private val backup = Backup(
        createdAt = 0, appVersion = "0.5.0",
        settings = BackupSettings(ThemeMode.SYSTEM, DnsProvider.CLOUDFLARE, true, false, false, 1, false, 168, true),
        rules = listOf(Rule("a.example", false), Rule("b.example", true)),
        lists = listOf(BackupList("StevenBlack hosts", null, true, Category.GENERAL, true), BackupList("mine.txt", null, true, Category.ADS, false)),
        profiles = listOf(FirewallProfile(1, "Default")),
        appRules = emptyList(), profileRules = emptyList(), rewardApps = emptyList(), schedules = emptyList(),
    )

    private fun screen(prompt: BackupPrompt?, onExport: () -> Unit = {}, onConfirm: (Backup) -> Unit = {}) {
        var shown by mutableStateOf(prompt)
        compose.setContent {
            AdZeroTheme(false) {
                SettingsScreen(
                    Settings(), {}, {}, {}, "0.5.0", {},
                    backupPrompt = shown, onExport = onExport, onConfirmRestore = onConfirm, onDismissBackup = { shown = null },
                )
            }
        }
    }

    /** D10: the warning comes first; export starts only after it is accepted. */
    @Test fun exportShowsTheWarningFirst() {
        var exports = 0
        screen(null, onExport = { exports++ })
        compose.onNodeWithText("Export settings").performScrollTo().performClick()
        compose.onNodeWithText("The file is not encrypted").assertExists()
        assertEquals(0, exports)
        compose.onNodeWithText("Choose where to save").performClick()
        assertEquals(1, exports)
        compose.onNodeWithText("The file is not encrypted").assertDoesNotExist()
    }

    /** D11: a summary before anything is replaced, including the lists that cannot come back. */
    @Test fun restoreAsksWithASummary() {
        var confirmed: Backup? = null
        screen(BackupPrompt.Confirm(backup), onConfirm = { confirmed = it })
        compose.onNodeWithText("Replace your settings with this backup?").assertExists()
        compose.onNodeWithText("Rules: 2", substring = true).assertExists()
        compose.onNodeWithText("Lists imported from a file: 1", substring = true).assertExists()
        compose.onNodeWithText("Replace").performClick()
        assertEquals(backup, confirmed)
    }

    @Test fun rejectedFileListsEveryProblem() {
        screen(BackupPrompt.Rejected(listOf("rules[0].domain: bad", "schedules[0].days: 128 is out of range")))
        compose.onNodeWithText("Nothing was changed", substring = true).assertExists()
        compose.onNodeWithText("schedules[0].days: 128 is out of range", substring = true).assertExists()
        compose.onNodeWithText("OK").performClick()
        compose.onNodeWithText("This file cannot be restored").assertDoesNotExist()
    }

    @Test fun restoredNamesTheFilesToImportAgain() {
        screen(BackupPrompt.Restored(listOf("mine.txt"), settingsSaved = true))
        compose.onNodeWithText("Import these files again: mine.txt", substring = true).assertExists()
    }
}
