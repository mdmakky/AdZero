package app.adzero.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import app.adzero.data.BackupCrypto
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
    /** A valid file: ask before replacing anything (D11). [encrypted]: it opened with the password, so it is intact. */
    data class Confirm(val backup: Backup, val encrypted: Boolean = false) : BackupPrompt

    /** M8: an encrypted file; ask for its password. [wrong]: the last one did not open it. */
    class Locked(val bytes: ByteArray, val wrong: Boolean = false) : BackupPrompt

    /** Deriving the key from the password takes about a second. */
    data object Working : BackupPrompt

    /** The file was refused; nothing changed. */
    data class Rejected(val errors: List<String>) : BackupPrompt

    /** [fileLists]: lists imported from a file, which the backup cannot bring back. */
    data class Restored(val fileLists: List<String>, val settingsSaved: Boolean) : BackupPrompt

    data class Exported(val ok: Boolean, val encrypted: Boolean = false) : BackupPrompt
}

/**
 * Export and restore rows, and their dialogs. Export first asks how to protect the file (M8): with a password, or
 * without one after the sensitive-data warning (D10). [onExport] gets the password (null: unencrypted) and runs only
 * after the user chose. The caller opens the system file pickers.
 */
@Composable
internal fun BackupSection(
    prompt: BackupPrompt?,
    onExport: (CharArray?) -> Unit,
    onRestore: () -> Unit,
    onConfirmRestore: (Backup) -> Unit,
    onDismiss: () -> Unit,
    onUnlock: (ByteArray, CharArray) -> Unit,
) {
    var exporting by rememberSaveable { mutableStateOf(false) }
    Action(stringResource(R.string.settings_backup_export), onClick = { exporting = true })
    Action(stringResource(R.string.settings_backup_restore), onClick = onRestore)

    if (exporting) ExportDialog(onExport = { exporting = false; onExport(it) }, onDismiss = { exporting = false })
    when (prompt) {
        null -> Unit
        BackupPrompt.Working -> AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.settings_backup_working)) },
            text = { LinearProgressIndicator(Modifier.fillMaxWidth()) },
            confirmButton = {},
        )
        is BackupPrompt.Locked -> UnlockDialog(prompt.wrong, onUnlock = { onUnlock(prompt.bytes, it) }, onDismiss = onDismiss)
        is BackupPrompt.Confirm -> with(prompt.backup) {
            val fileLists = lists.count { !it.isDefault && it.url == null }
            Dialog(
                title = stringResource(R.string.settings_restore_title),
                body = listOfNotNull(
                    stringResource(R.string.settings_restore_made, DateFormat.getDateTimeInstance().format(Date(createdAt)), appVersion),
                    stringResource(R.string.settings_restore_verified).takeIf { prompt.encrypted },
                    stringResource(
                        R.string.settings_restore_counts,
                        rules.size, lists.size, profiles.size, appRules.size, profileRules.size, rewardApps.size, schedules.size,
                        automation.size,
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
            body = stringResource(R.string.settings_backup_exported_encrypted).takeIf { prompt.ok && prompt.encrypted },
            onDismiss = onDismiss,
        )
    }
}

/**
 * With a password (the default) or without. ponytail: the typed password lives in Compose state as a String, which
 * cannot be wiped; it is copied to a CharArray only when the user confirms, and the state is dropped with the dialog.
 */
@Composable
private fun ExportDialog(onExport: (CharArray?) -> Unit, onDismiss: () -> Unit) {
    var encrypt by remember { mutableStateOf(true) }
    var password by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    val short = password.length < BackupCrypto.MIN_PASSWORD
    val mismatch = again.isNotEmpty() && again != password
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_backup_export_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                Choice(encrypt, stringResource(R.string.settings_backup_encrypted), stringResource(R.string.settings_backup_encrypted_body)) { encrypt = true }
                // RC1: the fields sit right under their option, so on a phone (S20) both stay above the keyboard.
                if (encrypt) {
                    PasswordField(password, stringResource(R.string.settings_backup_password), ImeAction.Next) { password = it }
                    PasswordField(again, stringResource(R.string.settings_backup_password_again), ImeAction.Done) { again = it }
                    Text(
                        stringResource(
                            when {
                                mismatch -> R.string.settings_backup_password_mismatch
                                short -> R.string.settings_backup_password_short
                                else -> R.string.settings_backup_password_forget
                            },
                            BackupCrypto.MIN_PASSWORD,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (mismatch) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(Space.m))
                }
                Choice(!encrypt, stringResource(R.string.settings_backup_plain), stringResource(R.string.settings_backup_warning_body)) { encrypt = false }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onExport(if (encrypt) password.toCharArray() else null) },
                enabled = !encrypt || (!short && again == password),
            ) { Text(stringResource(R.string.settings_backup_warning_confirm)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@Composable
private fun UnlockDialog(wrong: Boolean, onUnlock: (CharArray) -> Unit, onDismiss: () -> Unit) {
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_restore_locked_title)) },
        text = {
            Column {
                Text(stringResource(R.string.settings_restore_locked_body))
                Spacer(Modifier.height(Space.m))
                PasswordField(password, stringResource(R.string.settings_backup_password), ImeAction.Done) { password = it }
                if (wrong) {
                    Text(
                        stringResource(R.string.settings_restore_locked_wrong),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onUnlock(password.toCharArray()) }, enabled = password.isNotEmpty()) {
                Text(stringResource(R.string.settings_restore_locked_open))
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@Composable
private fun PasswordField(value: String, label: String, ime: ImeAction, onChange: (String) -> Unit) {
    OutlinedTextField(
        value, onChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        // No suggestions or learning: the keyboard must not remember the password.
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = ime),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun Choice(selected: Boolean, title: String, body: String, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onSelect).padding(vertical = Space.s),
    ) {
        RadioButton(selected, onClick = null)
        Spacer(Modifier.width(Space.m))
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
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
