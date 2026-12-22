package com.zero7goat.taz.features.notes.presentation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zero7goat.taz.core.ui.SheetDivider
import com.zero7goat.taz.core.ui.TazIcons
import com.zero7goat.taz.features.notes.domain.NoteHeading
import java.text.DateFormat
import java.util.Date

/** What the ⋮ sheet of a note shows and does. Rows whose action is null are left out. */
internal class NoteMenuState(
    val isPinned: Boolean,
    val isArchived: Boolean,
    val isLocked: Boolean,
    val remindAt: Long?,
    val stats: String,
    val textPercent: Int,
    val onTogglePin: () -> Unit,
    val onPickReminder: () -> Unit,
    val onClearReminder: () -> Unit,
    val onToggleLock: (() -> Unit)?,
    val onToggleArchive: () -> Unit,
    val onFind: () -> Unit,
    val onSections: (() -> Unit)?,
    val onTextPercent: (Int) -> Unit,
    val onShare: () -> Unit,
    val onSplit: (() -> Unit)?,
    val onHistory: () -> Unit,
    val onSaveTemplate: () -> Unit,
    val onDelete: () -> Unit
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NoteMenuSheet(state: NoteMenuState, onDismiss: () -> Unit) {
    fun run(action: () -> Unit): () -> Unit = { onDismiss(); action() }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.navigationBarsPadding().verticalScroll(rememberScrollState()).padding(bottom = 8.dp)) {
            MenuRow(TazIcons.Search, "Find and replace", run(state.onFind))
            state.onSections?.let { MenuRow(TazIcons.Rows, "Go to section", run(it)) }
            MenuRow(TazIcons.Share, "Share", run(state.onShare))
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(TazIcons.TextTool, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(16.dp))
                Text("Text size", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = { state.onTextPercent(state.textPercent - 10) }, enabled = state.textPercent > 80) { Text("A−") }
                Text("${state.textPercent}%", style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { state.onTextPercent(state.textPercent + 10) }, enabled = state.textPercent < 200) { Text("A+") }
            }
            SheetDivider()
            MenuRow(if (state.isPinned) TazIcons.PinFilled else TazIcons.Pin, if (state.isPinned) "Unpin" else "Pin to top", run(state.onTogglePin))
            MenuRow(
                TazIcons.Calendar,
                if (state.remindAt == null) "Remind me"
                else "Reminder: " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(state.remindAt)),
                run(state.onPickReminder),
                trailing = if (state.remindAt == null) null else {
                    { IconButton(onClick = run(state.onClearReminder)) { Icon(TazIcons.Close, contentDescription = "Remove reminder") } }
                }
            )
            state.onToggleLock?.let {
                MenuRow(TazIcons.Lock, if (state.isLocked) "Stop asking for passcode" else "Ask for passcode to open", run(it))
            }
            MenuRow(TazIcons.Archive, if (state.isArchived) "Unarchive" else "Archive", run(state.onToggleArchive))
            SheetDivider()
            state.onSplit?.let { MenuRow(TazIcons.Copy, "Move text after the cursor to a new note", run(it)) }
            MenuRow(TazIcons.Restore, "Version history", run(state.onHistory))
            MenuRow(TazIcons.Notes, "Save as template", run(state.onSaveTemplate))
            MenuRow(TazIcons.Trash, "Delete", run(state.onDelete))
            Text(
                state.stats,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun MenuRow(icon: ImageVector, label: String, onClick: () -> Unit, trailing: (@Composable () -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp).padding(start = 24.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

/** The headings of the note; tapping one scrolls to it. */
@Composable
internal fun SectionsDialog(headings: List<NoteHeading>, onPick: (NoteHeading) -> Unit, onFoldAll: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Go to section") },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(headings) { heading ->
                    Text(
                        heading.title,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(heading) }
                            .padding(start = ((heading.level - 1) * 16).dp, top = 12.dp, bottom = 12.dp),
                        style = if (heading.level == 1) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        dismissButton = { TextButton(onClick = onFoldAll) { Text("Fold all") } }
    )
}

@Composable
internal fun ShareNoteDialog(onPick: (NoteShareFormat) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Share note as") },
        text = {
            Column {
                NoteShareFormat.entries.forEach { format ->
                    Column(Modifier.fillMaxWidth().clickable { onPick(format) }.padding(vertical = 10.dp)) {
                        Text(format.label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                        Text(format.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** The bar for finding (and replacing) words in the note, above the text. */
@Composable
internal fun FindBar(
    query: String,
    onQuery: (String) -> Unit,
    replacement: String,
    onReplacement: (String) -> Unit,
    position: Int,
    count: Int,
    onStep: (Int) -> Unit,
    onReplace: () -> Unit,
    onReplaceAll: () -> Unit,
    onClose: () -> Unit
) {
    var replacing by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query,
                    onValueChange = onQuery,
                    modifier = Modifier.weight(1f).focusRequester(focus),
                    placeholder = { Text("Find") },
                    singleLine = true,
                    suffix = { if (query.isNotEmpty()) Text(if (count == 0) "None" else "${position + 1} of $count", style = MaterialTheme.typography.bodySmall) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onStep(1) })
                )
                IconButton(onClick = { onStep(-1) }, enabled = count > 0) { Icon(TazIcons.ChevronUp, contentDescription = "Previous") }
                IconButton(onClick = { onStep(1) }, enabled = count > 0) { Icon(TazIcons.ChevronDown, contentDescription = "Next") }
                IconButton(onClick = onClose) { Icon(TazIcons.Close, contentDescription = "Close find") }
            }
            if (replacing) {
                OutlinedTextField(
                    value = replacement,
                    onValueChange = onReplacement,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    placeholder = { Text("Replace with") },
                    singleLine = true
                )
                Row {
                    TextButton(onClick = onReplace, enabled = count > 0) { Text("Replace") }
                    TextButton(onClick = onReplaceAll, enabled = count > 0) { Text("Replace all") }
                }
            } else {
                TextButton(onClick = { replacing = true }) { Text("Replace…") }
            }
        }
    }
}
