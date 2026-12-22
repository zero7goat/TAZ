package com.zero7goat.taz.features.settings.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.material3.OutlinedSecureTextField
import com.zero7goat.taz.features.passwords.presentation.RevealButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.zero7goat.taz.core.backup.BackupError
import com.zero7goat.taz.core.backup.BackupSummary
import com.zero7goat.taz.core.backup.RestoreSummary

/** Progress and outcome of a backup, restore or export. */
sealed interface TransferState {
    data object Idle : TransferState
    data class Working(val message: String) : TransferState
    data class Finished(val title: String, val message: String) : TransferState
    data class Failed(val title: String, val message: String) : TransferState
}

/** Minimum length of a backup passphrase. */
const val MIN_PASSPHRASE_LENGTH = 10

private fun count(n: Int, one: String, many: String = "${one}s"): String = if (n == 1) "1 $one" else "$n $many"

internal fun backupMessage(summary: BackupSummary): String = buildString {
    append("Saved ${count(summary.notes, "note")}, ${count(summary.logins, "login")}, ${count(summary.files, "file")} and ")
    append("${count(summary.folders, "folder")}, encrypted with your passphrase.")
    if (summary.missingFiles > 0 || summary.missingNoteImages > 0) {
        append(" ${count(summary.missingFiles + summary.missingNoteImages, "stored file or image", "stored files or images")} missing on this device and not included.")
    }
    if (summary.skippedLogins > 0) {
        append(" ${count(summary.skippedLogins, "login")} could not be decrypted on this device, so not included.")
    }
    append(" Keep the passphrase safe: without it the backup cannot be opened.")
}

internal fun restoreMessage(summary: RestoreSummary): String = buildString {
    append("Restored ${count(summary.notes, "note")}, ${count(summary.logins, "login")}, ${count(summary.files, "file")} and ${count(summary.folders, "folder")}.")
    if (summary.missingFiles > 0) {
        append(" ${count(summary.missingFiles, "file")} already missing when the backup was made; the details are kept.")
    }
    if (summary.skippedLogins > 0) {
        append(" ${count(summary.skippedLogins, "login")} unreadable on the original device, so not in the backup.")
    }
}

internal fun failureTitle(error: BackupError): String = when (error) {
    BackupError.WRONG_PASSPHRASE -> "Wrong passphrase"
    BackupError.NOT_A_BACKUP -> "Not a TAZ backup"
    BackupError.UNSUPPORTED_VERSION -> "Unsupported backup"
    BackupError.NOT_ENOUGH_STORAGE -> "Not enough storage"
    BackupError.UNREADABLE_LOGINS -> "Backup not created"
    else -> "Couldn't complete"
}

internal fun failureMessage(error: BackupError): String {
    val unchanged = "Nothing on this device was changed."
    return when (error) {
        BackupError.WRONG_PASSPHRASE -> "The passphrase doesn't match this backup, or the file is damaged. $unchanged"
        BackupError.NOT_A_BACKUP -> "This file isn't a TAZ backup. $unchanged"
        BackupError.UNSUPPORTED_VERSION -> "This backup was made by a newer or different version of TAZ. $unchanged"
        BackupError.DAMAGED, BackupError.INVALID_CONTENT -> "The backup file is damaged or has been altered. $unchanged"
        BackupError.INCOMPLETE -> "The backup file is incomplete. It may not have been copied fully. $unchanged"
        BackupError.TOO_LARGE -> "The backup is too large to process. $unchanged"
        BackupError.NOT_ENOUGH_STORAGE -> "There isn't enough free storage. Free some space and try again. $unchanged"
        BackupError.CANNOT_READ -> "The file couldn't be read. $unchanged"
        BackupError.CANNOT_WRITE -> "The backup couldn't be written to the chosen location. Your data was not changed."
        BackupError.UNREADABLE_LOGINS -> "Some logins can't be decrypted on this device, so no backup was created. " +
            "Start the backup again to review them. $unchanged"
        BackupError.FAILED -> "Something went wrong. $unchanged"
    }
}

/**
 * Shown before a backup when some logins cannot be decrypted. Continuing is an explicit choice;
 * without it the backup is not made.
 */
@Composable
fun UnreadableLoginsDialog(count: Int, onContinue: () -> Unit, onDismiss: () -> Unit) {
    val logins = if (count == 1) "1 login" else "$count logins"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Some logins can't be read") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "$logins can't be decrypted on this device, for example because its encryption key " +
                        "was lost. They cannot be included in a backup and would not be restored from it.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    "Their encrypted data stays on this device unchanged. Everything else, including all " +
                        "readable logins, can still be backed up.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        },
        confirmButton = { TextButton(onClick = onContinue) { Text("Back up without them") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** Asks for a new passphrase (twice) before the user picks where to save a backup. */
@Composable
fun BackupPassphraseDialog(
    passphrase: TextFieldState,
    confirm: TextFieldState,
    onContinue: () -> Unit,
    onDismiss: () -> Unit
) {
    val first = passphrase.text.toString()
    val tooShort = first.length < MIN_PASSPHRASE_LENGTH
    val mismatch = confirm.text.isNotEmpty() && confirm.text.toString() != first
    val ready = !tooShort && confirm.text.toString() == first
    var reveal by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Back up to a file") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "The backup holds all your notes and their images, logins (including passwords), " +
                        "stored files, folders and app preferences. It does not include your app lock passcode.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    "Everything is encrypted with the passphrase below. You will need it to restore, also on " +
                        "another device. TAZ does not store it and cannot recover it.",
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedSecureTextField(
                    state = passphrase,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Passphrase") },
                    textObfuscationMode = if (reveal) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
                    trailingIcon = { RevealButton(reveal = reveal, onToggle = { reveal = !reveal }) },
                    supportingText = { Text("At least $MIN_PASSPHRASE_LENGTH characters") }
                )
                OutlinedSecureTextField(
                    state = confirm,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Repeat passphrase") },
                    textObfuscationMode = if (reveal) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
                    trailingIcon = { RevealButton(reveal = reveal, onToggle = { reveal = !reveal }) },
                    isError = mismatch,
                    supportingText = if (mismatch) ({ Text("Passphrases don't match") }) else null
                )
            }
        },
        confirmButton = { TextButton(onClick = onContinue, enabled = ready) { Text("Choose location") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** Confirms replacing everything with a backup and asks for its passphrase. */
@Composable
fun RestoreConfirmDialog(passphrase: TextFieldState, onRestore: () -> Unit, onDismiss: () -> Unit) {
    var confirmed by remember { mutableStateOf(false) }
    var reveal by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Restore from backup?") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "All notes, logins, files, folders and preferences currently in TAZ will be replaced by " +
                        "the contents of the backup. Consider making a backup of your current data first.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    "The backup is checked completely before anything is replaced. If it can't be opened or " +
                        "is damaged, your current data stays as it is. Your app lock passcode is not changed.",
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedSecureTextField(
                    state = passphrase,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Backup passphrase") },
                    textObfuscationMode = if (reveal) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
                    trailingIcon = { RevealButton(reveal = reveal, onToggle = { reveal = !reveal }) }
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(value = confirmed, role = Role.Checkbox, onValueChange = { confirmed = it }),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = confirmed, onCheckedChange = null)
                    Spacer(Modifier.size(8.dp))
                    Text("Replace my current data", style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onRestore, enabled = confirmed && passphrase.text.isNotEmpty()) { Text("Restore") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** Explains what the spreadsheet export contains before the user picks where to save it. */
@Composable
fun ExportInfoDialog(onContinue: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Export to spreadsheet") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "Creates an Excel (.xlsx) file with sheets for Notes (including their text), Files (a list " +
                        "of names, folders, keywords and descriptions, not the files themselves), Logins and Folders.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    "Logins are listed by service name and website only. Usernames, passwords and login notes " +
                        "are never exported.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    "The spreadsheet is not encrypted. Anyone who gets the file can read your notes in it. " +
                        "To move your data safely, use an encrypted backup instead.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        },
        confirmButton = { TextButton(onClick = onContinue) { Text("Choose location") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** Shows progress (cannot be dismissed) and then the outcome of a backup, restore or export. */
@Composable
fun TransferDialog(state: TransferState, onDismiss: () -> Unit) {
    when (state) {
        TransferState.Idle -> Unit
        is TransferState.Working -> AlertDialog(
            onDismissRequest = {},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
            title = { Text("Please wait") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(state.message, style = MaterialTheme.typography.bodyMedium)
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        "Keep TAZ open until this finishes.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {}
        )
        is TransferState.Finished -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(state.title) },
            text = { Text(state.message) },
            confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } }
        )
        is TransferState.Failed -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(state.title) },
            text = { Text(state.message) },
            confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } }
        )
    }
}

/**
 * A step-by-step guide for moving TAZ to a new phone with an encrypted backup file. Nothing is
 * sent anywhere: the user copies the file across themselves.
 */
@Composable
fun NewPhoneGuideDialog(onBackUp: () -> Unit, onRestore: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Move to a new phone") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("TAZ has no account or cloud, so your data moves in one encrypted file that you carry over yourself.", style = MaterialTheme.typography.bodyMedium)
                GuideStep(1, "On this phone", "Tap Back up now and choose a passphrase you will remember. Save the .tazbackup file somewhere you can reach, like Downloads.")
                GuideStep(2, "Copy the file", "Move it to the new phone with a USB cable, Quick Share, an SD card or your computer. The file is encrypted, so only your passphrase can open it.")
                GuideStep(3, "On the new phone", "Install TAZ, open Settings → Backup and transfer → Restore from a file (or tap Restore in this guide), pick the file and enter the passphrase.")
                GuideStep(4, "Set it up again", "Turn on the app lock, fingerprint and autofill on the new phone. Passkeys stay tied to the old phone: add new ones on the websites that use them.")
                Text("Keep TAZ on the old phone until you have checked that everything arrived.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = onBackUp) { Text("Back up now") } },
        dismissButton = {
            Row {
                TextButton(onClick = onRestore) { Text("Restore") }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        }
    )
}

@Composable
private fun GuideStep(number: Int, title: String, text: String) {
    Column {
        Text("$number. $title", style = MaterialTheme.typography.titleSmall)
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}
