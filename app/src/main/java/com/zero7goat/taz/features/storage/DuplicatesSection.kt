package com.zero7goat.taz.features.storage

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zero7goat.taz.core.database.TazDatabase
import com.zero7goat.taz.core.storage.FileAccess
import com.zero7goat.taz.core.storage.VaultFileStore
import com.zero7goat.taz.core.storage.VaultPaths
import com.zero7goat.taz.features.files.data.FileEntity
import com.zero7goat.taz.features.files.data.FileRepository
import com.zero7goat.taz.features.files.domain.formatFileSize
import com.zero7goat.taz.features.files.presentation.fileIconFor
import java.security.MessageDigest
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/** Reads and compares stored files. The content is decrypted in memory, a chunk at a time, only to hash it. */
object DuplicateScanner {

    private fun repository(context: Context): FileRepository {
        val app = context.applicationContext
        return FileRepository(
            dao = TazDatabase.getInstance(app).fileDao(),
            store = VaultFileStore(VaultPaths.root(app)),
            cipher = FileAccess.cipher(),
            appContext = app
        )
    }

    /** Duplicate groups among [files] (already limited to what the user may see). */
    suspend fun scan(context: Context, files: List<FileEntity>): List<List<FileEntity>> = withContext(Dispatchers.IO) {
        val repo = repository(context)
        val context0 = coroutineContext
        Duplicates.find(files, size = { it.sizeBytes }) { file ->
            context0.ensureActive()
            try {
                repo.openContent(file)?.use { input ->
                    val digest = MessageDigest.getInstance("SHA-256")
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        digest.update(buffer, 0, n)
                    }
                    digest.digest().joinToString("") { "%02x".format(it) }
                }
            } catch (e: Exception) {
                null
            }
        }
    }

    /** Moves [files] to the trash (they can be restored from there). */
    suspend fun moveToTrash(context: Context, files: List<FileEntity>) {
        val repo = repository(context)
        files.forEach { repo.delete(it) }
    }
}

/**
 * The list of duplicate groups. In each, every copy but the oldest is ticked; the user can change
 * that, but at least one copy of each group always stays.
 */
@Composable
fun DuplicatesDialog(
    groups: List<List<FileEntity>>,
    onConfirm: (List<FileEntity>) -> Unit,
    onDismiss: () -> Unit
) {
    var picked by remember(groups) { mutableStateOf(Duplicates.extras(groups) { it.createdAt }.map { it.id }.toSet()) }
    val pickedFiles = groups.flatten().filter { it.id in picked }
    val freed = pickedFiles.sumOf { it.sizeBytes }
    val dateFormat = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    val scheme = MaterialTheme.colorScheme

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Duplicate files") },
        text = {
            Column(
                Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "Ticked copies go to the trash, where you can restore them. The oldest copy is kept unless you choose otherwise.",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
                groups.forEach { group ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(scheme.surfaceContainerHigh)
                            .padding(vertical = 6.dp)
                    ) {
                        Text(
                            "${group.size} copies · ${formatFileSize(group.first().sizeBytes)} each",
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                        group.sortedBy { it.createdAt }.forEach { file ->
                            val checked = file.id in picked
                            // Never every copy of a group.
                            val othersKept = group.count { it.id != file.id && it.id !in picked }
                            val canTick = checked || othersKept > 0
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = canTick) { picked = if (checked) picked - file.id else picked + file.id }
                                    .padding(start = 4.dp, end = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(checked = checked, onCheckedChange = null, enabled = canTick, modifier = Modifier.padding(12.dp))
                                Box(
                                    Modifier.size(32.dp).background(scheme.secondaryContainer, RoundedCornerShape(9.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(fileIconFor(file.mimeType, file.displayName), null, modifier = Modifier.size(18.dp), tint = scheme.onSecondaryContainer)
                                }
                                Spacer(Modifier.size(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(file.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        (if (checked) "Remove" else "Keep") + " · added " + dateFormat.format(Date(file.createdAt)),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (checked) scheme.error else scheme.onSurfaceVariant,
                                        fontWeight = if (checked) FontWeight.Medium else null
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(pickedFiles) }, enabled = pickedFiles.isNotEmpty()) {
                Text(if (pickedFiles.isEmpty()) "Move to trash" else "Move ${pickedFiles.size} to trash · ${formatFileSize(freed)}")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
