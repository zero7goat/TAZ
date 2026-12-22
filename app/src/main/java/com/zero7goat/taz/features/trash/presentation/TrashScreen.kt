package com.zero7goat.taz.features.trash.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.itemsIndexed
import com.zero7goat.taz.core.ui.CardPlace
import com.zero7goat.taz.core.ui.CardRow
import com.zero7goat.taz.core.ui.IconBadge
import com.zero7goat.taz.core.ui.PageNote
import com.zero7goat.taz.core.ui.PageSpacing
import com.zero7goat.taz.core.ui.SubPageBar
import com.zero7goat.taz.core.ui.EmptyState
import com.zero7goat.taz.core.ui.TazIcons
import com.zero7goat.taz.features.trash.domain.TrashItem
import com.zero7goat.taz.features.trash.domain.TrashKind
import com.zero7goat.taz.features.trash.domain.TrashRules

/**
 * Deleted notes, logins and files. Items can be restored for [TrashRules.RETENTION_DAYS] days;
 * after that they are removed for good. Nothing secret is shown here: logins appear by name only.
 */
@Composable
fun TrashScreen(onClose: () -> Unit, modifier: Modifier = Modifier) {
    val viewModel: TrashViewModel = viewModel(factory = TrashViewModel.factory(LocalContext.current.applicationContext))
    val items by viewModel.items.collectAsStateWithLifecycle()
    var confirmEmpty by remember { mutableStateOf(false) }
    var itemToDelete by remember { mutableStateOf<TrashItem?>(null) }
    val now = remember(items) { System.currentTimeMillis() }

    BackHandler(onBack = onClose)

    Column(modifier = modifier.systemBarsPadding()) {
        SubPageBar("Trash", onClose) {
            if (!items.isNullOrEmpty()) TextButton(onClick = { confirmEmpty = true }) { Text("Empty trash") }
        }
        PageNote("Deleted items stay here for ${TrashRules.RETENTION_DAYS} days, then are removed for good.", Modifier.padding(bottom = 8.dp))

        val list = items
        when {
            list == null -> Box(Modifier.weight(1f))
            list.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                EmptyState(
                    icon = TazIcons.Trash,
                    title = "Trash is empty",
                    message = "Notes, logins and files you delete show up here so you can bring them back."
                )
            }
            else -> LazyColumn(
                modifier = Modifier.weight(1f).fillMaxSize(),
                contentPadding = PaddingValues(start = PageSpacing.edge, end = PageSpacing.edge, bottom = 32.dp)
            ) {
                itemsIndexed(list, key = { _, it -> "${it.kind}:${it.id}" }) { index, item ->
                    TrashRow(
                        item = item,
                        place = CardPlace.of(index, list.size),
                        modifier = Modifier.animateItem(),
                        now = now,
                        onRestore = { viewModel.restore(item) },
                        onDeleteForever = { itemToDelete = item }
                    )
                }
            }
        }
    }

    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            title = { Text("Empty trash?") },
            text = { Text("Everything in the trash will be deleted for good. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmEmpty = false
                    viewModel.emptyTrash()
                }) { Text("Empty trash") }
            },
            dismissButton = { TextButton(onClick = { confirmEmpty = false }) { Text("Cancel") } }
        )
    }

    itemToDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { itemToDelete = null },
            title = { Text("Delete for good?") },
            text = { Text("\"${item.displayLabel()}\" will be deleted permanently. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    itemToDelete = null
                    viewModel.deleteForever(item)
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { itemToDelete = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun TrashRow(item: TrashItem, place: CardPlace, now: Long, onRestore: () -> Unit, onDeleteForever: () -> Unit, modifier: Modifier = Modifier) {
    val name = item.displayLabel()
    CardRow(
        title = name,
        subtitle = "${item.kind.label()} · ${daysLeftText(TrashRules.daysLeft(item.deletedAt, now))}",
        place = place,
        modifier = modifier,
        leading = {
            IconBadge(
                when {
                    item.hidden -> TazIcons.Lock
                    item.kind == TrashKind.NOTE -> TazIcons.Notes
                    item.kind == TrashKind.LOGIN -> TazIcons.Key
                    else -> TazIcons.File
                }
            )
        },
        trailing = {
            TextButton(onClick = onRestore) { Text("Restore") }
            IconButton(onClick = onDeleteForever) {
                Icon(TazIcons.Trash, contentDescription = "Delete $name for good", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}

private fun TrashItem.displayLabel(): String = if (hidden) "In a locked folder" else label.ifBlank { "Untitled" }

private fun TrashKind.label(): String = when (this) {
    TrashKind.NOTE -> "Note"
    TrashKind.LOGIN -> "Login"
    TrashKind.FILE -> "File"
}

private fun daysLeftText(days: Int): String = when (days) {
    0 -> "Deleting soon"
    1 -> "1 day left"
    else -> "$days days left"
}
