package com.zero7goat.taz.core

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.zero7goat.taz.core.database.FolderModule
import com.zero7goat.taz.core.database.FolderTree
import com.zero7goat.taz.core.database.TazDatabase
import com.zero7goat.taz.core.settings.FeaturePrefs
import com.zero7goat.taz.core.ui.LockedAppFrame
import com.zero7goat.taz.core.ui.TazIcons
import com.zero7goat.taz.features.notes.data.NoteEntity
import com.zero7goat.taz.features.notes.domain.WidgetRows
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Picks the note a home-screen widget shows. Opened by the launcher; TAZ's lock comes first. */
class NoteWidgetSetupActivity : LockedActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        // Leaving without a choice adds no widget.
        setResult(Activity.RESULT_CANCELED, result)
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        enableEdgeToEdge()
        setContent {
            LockedAppFrame {
                PickNote(
                    onPick = { note ->
                        lifecycleScope.launch {
                            FeaturePrefs(applicationContext).setWidgetNote(listOf(widgetId), note.id)
                            NoteWidget.watch(applicationContext)
                            NoteWidget.refresh(applicationContext)
                            setResult(Activity.RESULT_OK, result)
                            finish()
                        }
                    },
                    onClose = ::finish
                )
            }
        }
    }

    @Composable
    private fun PickNote(onPick: (NoteEntity) -> Unit, onClose: () -> Unit) {
        val notes by produceState<List<NoteEntity>?>(null) {
            value = withContext(Dispatchers.IO) {
                val database = TazDatabase.getInstance(applicationContext)
                val folders = database.folderDao().getByModule(FolderModule.NOTES.name)
                database.noteDao().getAllActive()
                    .filter { !it.isLocked && it.archivedAt == null && FolderTree.lockedBy(folders, it.folderId) { false } == null }
                    .sortedWith(compareByDescending<NoteEntity> { it.isPinned }.thenByDescending { it.updatedAt })
            }
        }
        val scheme = MaterialTheme.colorScheme
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Choose a note", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = onClose) { Icon(TazIcons.Close, contentDescription = "Close") }
            }
            Text(
                "Anyone who sees your home screen can read it, even while TAZ is locked. Locked notes and notes in locked folders aren't offered.",
                style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
            val list = notes ?: return@Column
            if (list.isEmpty()) {
                Text("There is no note to show yet. Write one in TAZ first.", modifier = Modifier.padding(20.dp))
            }
            LazyColumn(Modifier.weight(1f)) {
                items(list, key = { it.id }) { note ->
                    Column(
                        Modifier.fillMaxWidth().clickable { onPick(note) }.heightIn(min = 56.dp).padding(horizontal = 20.dp, vertical = 12.dp)
                    ) {
                        Text(note.title.ifBlank { "Untitled" }, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        WidgetRows.of(note.body).firstOrNull()?.let {
                            Text(it.text, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    HorizontalDivider(Modifier.padding(start = 20.dp), color = scheme.outlineVariant)
                }
            }
        }
    }
}
