package com.zero7goat.taz.features.files.presentation

import com.zero7goat.taz.core.ui.TazMenu
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.zero7goat.taz.core.reminders.Reminders
import com.zero7goat.taz.core.reminders.expiryDate
import com.zero7goat.taz.core.ui.TazIcons
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** The full-screen tool open on top of a file. */
internal enum class OpenTool { EDIT_IMAGE, SIGN, PAGES, ZIP }

internal val ZipTypes = setOf("application/zip", "application/x-zip-compressed", "application/x-zip")

internal class FileTool(val label: String, val icon: ImageVector, val onClick: () -> Unit)

/** What can be done with this kind of file, right under its preview. */
@Composable
internal fun FileToolRow(tools: List<FileTool>) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        tools.forEach { tool ->
            FilledTonalButton(onClick = tool.onClick) {
                Icon(tool.icon, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text(tool.label)
            }
        }
    }
}

/** The ⋮ menu of a file: what is needed now and then. */
@Composable
internal fun FileMoreMenu(
    canOpen: Boolean,
    lockAvailable: Boolean,
    isLocked: Boolean,
    canShrink: Boolean,
    onOpenExternal: () -> Unit,
    onShrink: () -> Unit,
    onToggleLock: () -> Unit,
    onDelete: () -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(TazIcons.More, contentDescription = "More options") }
        TazMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Open in another app") }, enabled = canOpen,
                leadingIcon = { Icon(TazIcons.OpenExternal, contentDescription = null) },
                onClick = { open = false; onOpenExternal() }
            )
            if (canShrink) {
                DropdownMenuItem(
                    text = { Text("Save a smaller copy") },
                    leadingIcon = { Icon(TazIcons.Storage, contentDescription = null) },
                    onClick = { open = false; onShrink() }
                )
            }
            if (lockAvailable) {
                DropdownMenuItem(
                    text = { Text(if (isLocked) "Stop asking for passcode" else "Ask for passcode to open") },
                    leadingIcon = { Icon(TazIcons.Lock, contentDescription = null) },
                    onClick = { open = false; onToggleLock() }
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text("Delete") },
                leadingIcon = { Icon(TazIcons.Trash, contentDescription = null) },
                onClick = { open = false; onDelete() }
            )
        }
    }
}

/** The words TAZ found in the file, folded away until asked for. */
@Composable
internal fun FileTextSection(text: String, onCopy: () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    com.zero7goat.taz.core.ui.CardPanel(Modifier.padding(top = 16.dp).animateContentSize()) {
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Hide" else "Show") { open = !open }.heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(TazIcons.TextLines, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.size(8.dp))
            Text("Text in this file", modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (open) TextButton(onClick = onCopy) { Text("Copy") }
            Icon(if (open) TazIcons.ChevronUp else TazIcons.ChevronDown, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (open) {
            SelectionContainer {
                // Very long text stays light: the whole of it is in Copy and in search.
                Text(
                    if (text.length > SHOWN_CHARS) text.take(SHOWN_CHARS) + "…" else text,
                    modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}

private const val SHOWN_CHARS = 8_000

@Composable
internal fun ExpiryRow(expiresAt: Long?, onClick: () -> Unit) {
    run {
        val date = expiresAt?.let(::expiryDate)
        val over = date != null && date.isBefore(LocalDate.now())
        DetailRow(
            "Expires",
            when {
                date == null -> "Add a date to be reminded"
                over -> date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)) + " (expired)"
                else -> date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
            },
            color = when {
                date == null -> MaterialTheme.colorScheme.primary
                over -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.onSurface
            },
            modifier = Modifier.clickable(onClickLabel = "Set the date", onClick = onClick)
        )
    }
}

/** Picks the day a document runs out. Asks for notifications the first time, for the reminder. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExpiryPicker(current: Long?, onPicked: (Long?) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val state = rememberDatePickerState(
        initialSelectedDateMillis = current ?: LocalDate.now().plusYears(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                if (Build.VERSION.SDK_INT >= 33 && !Reminders.canNotify(context)) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                state.selectedDateMillis?.let(onPicked) ?: onDismiss()
            }) { Text("Set") }
        },
        dismissButton = {
            Row {
                if (current != null) TextButton(onClick = { onPicked(null) }) { Text("Remove") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    ) { DatePicker(state = state) }
}
