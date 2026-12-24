package com.zero7goat.taz.core

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import com.zero7goat.taz.ui.theme.AccentButton
import com.zero7goat.taz.core.database.TazDatabase
import com.zero7goat.taz.core.storage.FileAccess
import com.zero7goat.taz.core.storage.VaultFileStore
import com.zero7goat.taz.core.storage.VaultPaths
import com.zero7goat.taz.core.ui.LockedAppFrame
import com.zero7goat.taz.features.files.data.FileRepository
import com.zero7goat.taz.features.files.data.ImportResult
import com.zero7goat.taz.features.notes.data.NoteEntity
import com.zero7goat.taz.features.notes.data.NoteRepository
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What opens when something is shared to TAZ from another app: text becomes a note, files are
 * copied into the vault. Nothing is saved before TAZ is unlocked and Save is tapped.
 */
class SaveToTazActivity : LockedActivity() {

    private var text: String = ""
    private var subject: String = ""
    private var files: List<Uri> = emptyList()
    private var saving by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val shared = when (intent.action) {
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            else -> emptyList()
        }
        // Only documents another app offers; never a path, which could name TAZ's own private files.
        files = shared.filter { it.scheme == "content" && it.authority?.substringAfterLast('@')?.startsWith(packageName) == false }.distinct()
        if (shared.isEmpty()) {
            text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.take(MAX_TEXT).orEmpty()
            subject = intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT)?.toString()?.lines()?.firstOrNull()?.take(200).orEmpty()
        }
        if (files.isEmpty() && text.isBlank()) {
            Toast.makeText(this, "TAZ can't save this", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        enableEdgeToEdge()
        setContent { LockedAppFrame { SaveScreen() } }
    }

    @Composable
    private fun SaveScreen() {
        var title by remember { mutableStateOf(subject) }
        val names by produceState(emptyList<String>()) { value = withContext(Dispatchers.IO) { files.map(::nameOf) } }
        val scheme = MaterialTheme.colorScheme
        Column(
            Modifier.fillMaxSize().systemBarsPadding().imePadding().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("Save to TAZ", style = MaterialTheme.typography.headlineSmall)
            if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (files.isEmpty()) {
                OutlinedTextField(title, { title = it }, label = { Text("Title") }, singleLine = true, enabled = !saving, modifier = Modifier.fillMaxWidth())
                Text(text.take(PREVIEW), Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodyLarge)
            } else {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    names.forEach { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    Text("The original stays where it is.", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = ::finish, enabled = !saving) { Text("Cancel") }
                AccentButton(onClick = { save(title) }, enabled = !saving) {
                    Text(when (files.size) { 0 -> "Save as note"; 1 -> "Save file"; else -> "Save ${files.size} files" })
                }
            }
        }
    }

    private fun nameOf(uri: Uri): String = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (e: Exception) {
        null
    } ?: "File"

    private fun save(title: String) {
        if (saving) return
        saving = true
        lifecycleScope.launch {
            val message = try {
                if (files.isEmpty()) saveNote(title) else saveFiles()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            Toast.makeText(applicationContext, message ?: "It couldn't be saved", Toast.LENGTH_SHORT).show()
            saving = false
            if (message != null) finish()
        }
    }

    private suspend fun saveNote(title: String): String {
        val database = TazDatabase.getInstance(applicationContext)
        NoteRepository(database.noteDao(), history = database.noteHistoryDao()).save(
            NoteEntity(
                id = UUID.randomUUID().toString(), folderId = null, title = title.trim(), description = "", body = text,
                createdAt = 0L, updatedAt = 0L, isFavorite = false, isPinned = false, colorIndex = 0
            )
        )
        return "Saved in Notes"
    }

    private suspend fun saveFiles(): String? {
        val database = TazDatabase.getInstance(applicationContext)
        val repository = FileRepository(
            dao = database.fileDao(), store = VaultFileStore(VaultPaths.root(applicationContext)),
            cipher = FileAccess.cipher(), appContext = applicationContext, textDao = database.fileTextDao()
        )
        val failed = files.filter { repository.importUri(it, null) !is ImportResult.Imported }
        val saved = files.size - failed.size
        // Only the ones that didn't work are tried again if Save is tapped a second time.
        files = failed.ifEmpty { files }
        return when {
            failed.isEmpty() -> "Saved in Files"
            saved == 0 -> null
            else -> {
                Toast.makeText(applicationContext, "$saved saved, ${failed.size} couldn't be saved", Toast.LENGTH_LONG).show()
                "Saved in Files"
            }
        }
    }

    private companion object {
        const val MAX_TEXT = 500_000
        const val PREVIEW = 4_000
    }
}
