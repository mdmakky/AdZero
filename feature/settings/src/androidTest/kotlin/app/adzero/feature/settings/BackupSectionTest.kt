package app.adzero.feature.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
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

    private fun screen(
        prompt: BackupPrompt?,
        onExport: (CharArray?) -> Unit = {},
        onConfirm: (Backup) -> Unit = {},
        onUnlock: (ByteArray, CharArray) -> Unit = { _, _ -> },
    ) {
        var shown by mutableStateOf(prompt)
        compose.setContent {
            AdZeroTheme(false) {
                SettingsScreen(
                    Settings(), {}, {}, {}, "0.5.0", {},
                    backupPrompt = shown, onExport = onExport, onConfirmRestore = onConfirm, onDismissBackup = { shown = null }, onUnlock = onUnlock,
                )
            }
        }
    }

    /** D10 and M8: export asks first; without a password the warning is shown before anything is written. */
    @Test fun exportWithoutPasswordShowsTheWarningFirst() {
        val exports = mutableListOf<CharArray?>()
        screen(null, onExport = { exports += it })
        compose.onNodeWithText("Export settings").performScrollTo().performClick()
        compose.onNodeWithText("Protect the backup?").assertExists()
        compose.onNodeWithText("Without a password").performClick()
        compose.onNodeWithText("Anyone who can open the file", substring = true).assertExists()
        assertEquals(0, exports.size)
        compose.onNodeWithText("Choose where to save").performClick()
        assertEquals(listOf<CharArray?>(null), exports)
        compose.onNodeWithText("Protect the backup?").assertDoesNotExist()
    }

    /** M8: a password is the default; it must be long enough and typed twice the same. */
    @Test fun exportWithPasswordNeedsItTwice() {
        val exports = mutableListOf<CharArray?>()
        screen(null, onExport = { exports += it })
        compose.onNodeWithText("Export settings").performScrollTo().performClick()
        compose.onNodeWithText("Choose where to save").assertIsNotEnabled()
        compose.onNodeWithText("Password").performTextInput("short")
        compose.onNodeWithText("Use at least 8 characters", substring = true).assertExists()
        compose.onNodeWithText("Password").performTextReplacement("long enough pass")
        compose.onNodeWithText("Password again").performTextInput("long enough pasz")
        compose.onNodeWithText("The two passwords are different.").assertExists()
        compose.onNodeWithText("Choose where to save").assertIsNotEnabled()
        compose.onNodeWithText("Password again").performTextReplacement("long enough pass")
        compose.onNodeWithText("cannot be opened by anyone", substring = true).assertExists()
        compose.onNodeWithText("Choose where to save").assertIsEnabled().performClick()
        assertEquals("long enough pass", String(exports.single()!!))
    }

    @Test fun lockedFileAsksForThePassword() {
        var got: String? = null
        screen(BackupPrompt.Locked(byteArrayOf(1), wrong = true), onUnlock = { _, pw -> got = String(pw) })
        compose.onNodeWithText("This backup has a password").assertExists()
        compose.onNodeWithText("That password did not open the file", substring = true).assertExists()
        compose.onNodeWithText("Open").assertIsNotEnabled()
        compose.onNodeWithText("Password").performTextInput("secret words")
        compose.onNodeWithText("Open").performClick()
        assertEquals("secret words", got)
    }

    @Test fun encryptedPreviewSaysTheFileIsIntact() {
        screen(BackupPrompt.Confirm(backup, encrypted = true))
        compose.onNodeWithText("has not been changed", substring = true).assertExists()
        compose.onNodeWithText("Automation rules: 0", substring = true).assertExists()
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
