package com.zero7goat.taz.features.settings.presentation

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.zero7goat.taz.core.security.CheckupItem
import com.zero7goat.taz.core.security.UnlockEvent
import com.zero7goat.taz.features.passwords.presentation.RevealButton
import com.zero7goat.taz.core.ui.TazIcons
import com.zero7goat.taz.ui.theme.Accent
import com.zero7goat.taz.ui.theme.LocalDarkTheme

/** What protects the vault right now. Tapping a line opens its setting. */
@Composable
internal fun SecurityCheckupDialog(items: List<CheckupItem>, onOpen: (CheckupItem.Topic) -> Unit, onPasswordHealth: () -> Unit, onDismiss: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val open = items.count { !it.good }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (open == 0) "All good" else if (open == 1) "One thing to look at" else "$open things to look at") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                items.sortedBy { it.good }.forEach { item ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpen(item.topic) }.padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            if (item.good) TazIcons.Check else TazIcons.Info,
                            contentDescription = if (item.good) "Good" else "Worth a look",
                            modifier = Modifier.size(20.dp),
                            tint = if (item.good) scheme.onSurfaceVariant else scheme.error
                        )
                        Column {
                            Text(item.title, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
                            Text(item.detail, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        dismissButton = { TextButton(onClick = onPasswordHealth) { Text("Check passwords") } }
    )
}

/** When TAZ was unlocked, newest first. */
@Composable
internal fun UnlockHistoryDialog(events: List<UnlockEvent>, onClear: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Unlock history") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (events.isEmpty()) Text("Nothing yet. From now on, TAZ notes here when it is unlocked.")
                events.asReversed().forEach { event ->
                    Column {
                        Text(
                            event.kind.label, style = MaterialTheme.typography.bodyLarge,
                            color = if (event.kind == UnlockEvent.Kind.WRONG) scheme.error else scheme.onSurface
                        )
                        Text(
                            DateUtils.formatDateTime(context, event.at, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        dismissButton = { if (events.isNotEmpty()) TextButton(onClick = onClear) { Text("Clear") } }
    )
}

/** Asks for the passphrase of the backup to test. */
@Composable
internal fun TestBackupDialog(passphrase: TextFieldState, onTest: () -> Unit, onDismiss: () -> Unit) {
    var reveal by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Test this backup") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("TAZ opens the backup and reads all of it, to be sure it would restore. Nothing in TAZ is changed.")
                OutlinedSecureTextField(
                    state = passphrase,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Backup passphrase") },
                    textObfuscationMode = if (reveal) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
                    trailingIcon = { RevealButton(reveal = reveal, onToggle = { reveal = !reveal }) }
                )
            }
        },
        confirmButton = { TextButton(onClick = onTest, enabled = passphrase.text.isNotEmpty()) { Text("Test") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** Accent colours, each shown as itself. An empty key is the standard black and white. */
@Composable
internal fun AccentDialog(selected: String, onSelect: (String) -> Unit, onDismiss: () -> Unit) {
    val dark = LocalDarkTheme.current
    val options = listOf(Triple("", "Black and white", if (dark) androidx.compose.ui.graphics.Color(0xFFF2F2F2) else androidx.compose.ui.graphics.Color(0xFF111111))) +
        Accent.entries.map { Triple(it.key, it.label, if (dark) it.onDark else it.onLight) }
    val current = Accent.fromKey(selected)?.key.orEmpty()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Accent colour") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                options.forEach { (key, label, color) ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onSelect(key) }.heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        RadioButton(selected = key == current, onClick = { onSelect(key) })
                        Box(Modifier.size(22.dp).background(color, CircleShape))
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
