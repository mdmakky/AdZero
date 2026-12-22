package app.adzero.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.adzero.data.Backup
import app.adzero.design.Space
import java.text.DateFormat
import java.util.Date

/** What the backup part of the settings screen shows on top, set by the caller after a file was read or written. */
sealed interface BackupPrompt {
    /** A valid file: ask before replacing anything (D11). */
    data class Confirm(val backup: Backup) : BackupPrompt

    /** The file was refused; nothing changed. */
    data class Rejected(val errors: List<String>) : BackupPrompt

    /** [fileLists]: lists imported from a file, which the backup cannot bring back. */
    data class Restored(val fileLists: List<String>, val settingsSaved: Boolean) : BackupPrompt

    data class Exported(val ok: Boolean) : BackupPrompt
}

/**
 * Export and restore rows, and their dialogs. Export always shows the sensitive-data warning first (D10);
 * [onExport] runs only after the user accepts it. The caller opens the system file pickers.
 */
@Composable
internal fun BackupSection(
    prompt: BackupPrompt?,
    onExport: () -> Unit,
    onRestore: () -> Unit,
    onConfirmRestore: (Backup) -> Unit,
    onDismiss: () -> Unit,
) {
    var warning by rememberSaveable { mutableStateOf(false) }
    Action(stringResource(R.string.settings_backup_export), onClick = { warning = true })
    Action(stringResource(R.string.settings_backup_restore), onClick = onRestore)

    if (warning) {
        Dialog(
            title = stringResource(R.string.settings_backup_warning_title),
            body = stringResource(R.string.settings_backup_warning_body),
            confirm = stringResource(R.string.settings_backup_warning_confirm) to { warning = false; onExport() },
            onDismiss = { warning = false },
        )
    }
    when (prompt) {
        null -> Unit
        is BackupPrompt.Confirm -> with(prompt.backup) {
            val fileLists = lists.count { !it.isDefault && it.url == null }
            Dialog(
                title = stringResource(R.string.settings_restore_title),
                body = listOfNotNull(
                    stringResource(R.string.settings_restore_made, DateFormat.getDateTimeInstance().format(Date(createdAt)), appVersion),
                    stringResource(
                        R.string.settings_restore_counts,
                        rules.size, lists.size, profiles.size, appRules.size, profileRules.size, rewardApps.size, schedules.size,
                    ),
                    stringResource(R.string.settings_restore_file_lists, fileLists).takeIf { fileLists > 0 },
                    stringResource(R.string.settings_restore_kept),
                ).joinToString("\n\n"),
                confirm = stringResource(R.string.settings_restore_confirm) to { onConfirmRestore(this) },
                onDismiss = onDismiss,
            )
        }
        is BackupPrompt.Rejected -> Dialog(
            title = stringResource(R.string.settings_restore_rejected_title),
            body = (listOf(stringResource(R.string.settings_restore_rejected_body)) + prompt.errors.map { "• $it" }).joinToString("\n"),
            onDismiss = onDismiss,
        )
        is BackupPrompt.Restored -> Dialog(
            title = stringResource(R.string.settings_restore_done_title),
            body = listOfNotNull(
                stringResource(R.string.settings_restore_done_body),
                stringResource(R.string.settings_restore_done_file_lists, prompt.fileLists.joinToString(", "))
                    .takeIf { prompt.fileLists.isNotEmpty() },
                stringResource(R.string.settings_restore_settings_failed).takeIf { !prompt.settingsSaved },
            ).joinToString("\n\n"),
            onDismiss = onDismiss,
        )
        is BackupPrompt.Exported -> Dialog(
            title = stringResource(if (prompt.ok) R.string.settings_backup_exported else R.string.settings_backup_export_failed),
            body = null,
            onDismiss = onDismiss,
        )
    }
}

@Composable
private fun Action(text: String, onClick: () -> Unit) {
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(horizontal = Space.l, vertical = Space.l),
    )
}

/** [confirm] null: an information dialog with only "OK". */
@Composable
private fun Dialog(title: String, body: String?, onDismiss: () -> Unit, confirm: Pair<String, () -> Unit>? = null) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = body?.let { { Column(Modifier.verticalScroll(rememberScrollState())) { Text(it) } } },
        confirmButton = {
            if (confirm != null) {
                TextButton(confirm.second) { Text(confirm.first) }
            } else {
                TextButton(onDismiss) { Text(stringResource(android.R.string.ok)) }
            }
        },
        dismissButton = confirm?.let { { TextButton(onDismiss) { Text(stringResource(android.R.string.cancel)) } } },
    )
}
