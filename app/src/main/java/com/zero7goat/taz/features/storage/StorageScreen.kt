package com.zero7goat.taz.features.storage

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zero7goat.taz.core.ui.CardGroup
import com.zero7goat.taz.core.ui.CardLine
import com.zero7goat.taz.core.ui.CardPanel
import com.zero7goat.taz.core.ui.GroupLabel
import com.zero7goat.taz.core.ui.PageSpacing
import com.zero7goat.taz.core.ui.SubPageBar
import com.zero7goat.taz.core.database.FolderModule
import com.zero7goat.taz.core.database.TazDatabase
import com.zero7goat.taz.core.storage.FileAccess
import com.zero7goat.taz.core.storage.ShareStaging
import com.zero7goat.taz.core.storage.VaultPaths
import com.zero7goat.taz.core.ui.LocalSnackbar
import com.zero7goat.taz.core.ui.TazIcons
import com.zero7goat.taz.core.ui.rememberFolderAccess
import com.zero7goat.taz.features.files.data.FileEntity
import com.zero7goat.taz.features.files.domain.formatFileSize
import com.zero7goat.taz.features.files.presentation.fileIconFor
import com.zero7goat.taz.features.notes.data.NoteImageStore
import com.zero7goat.taz.features.trash.data.TrashRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** What the storage page shows. Sizes are in bytes. */
data class StorageReport(
    val filesBytes: Long,
    val fileCount: Int,
    val trashBytes: Long,
    val trashFileCount: Int,
    /** Everything in the trash: notes, logins and files. */
    val trashItemCount: Int,
    val imagesBytes: Long,
    val imageCount: Int,
    val unusedImageNames: List<String>,
    val unusedImagesBytes: Long,
    val databaseBytes: Long,
    val tempBytes: Long,
    val freeBytes: Long,
    val biggest: List<FileEntity>,
    /** Files outside the trash, for the duplicate finder. */
    val activeFiles: List<FileEntity> = emptyList()
) {
    val totalBytes: Long get() = filesBytes + trashBytes + imagesBytes + databaseBytes + tempBytes
}

/** Measures TAZ's storage. Reads sizes only: no file content is opened. */
object StorageMeter {

    /** Images newer than this may belong to a note that is still being written, so they count as used. */
    private const val UNUSED_MIN_AGE_MS = 10L * 60 * 1000

    suspend fun measure(context: Context): StorageReport = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val database = TazDatabase.getInstance(app)
        val files = database.fileDao().getAllForStorage()
        val active = files.filter { it.deletedAt == null }
        val trashed = files.filter { it.deletedAt != null }

        val store = NoteImageStore(VaultPaths.root(app))
        // If a note can't be read, nobody can tell which images it shows: none counts as unused.
        val bodies = try {
            database.noteDao().getAllBodies() + database.noteHistoryDao().getAllVersionBodies()
        } catch (e: com.zero7goat.taz.core.security.FieldCipherException) {
            emptyList()
        }
        val referenced = bodies.flatMapTo(HashSet()) { NoteImageStore.referencedImageNames(it) }
        val now = System.currentTimeMillis()
        val imageFiles = store.directory.listFiles()?.filter { it.isFile && NoteImageStore.isValidName(it.name) }.orEmpty()
        val unused = if (bodies.isEmpty()) emptyList() else imageFiles.filter {
            it.name !in referenced && it.lastModified() <= now - UNUSED_MIN_AGE_MS
        }

        val dbName = database.openHelper.databaseName
        val dbBytes = if (dbName == null) 0L else listOf("", "-wal", "-shm", "-journal")
            .sumOf { app.getDatabasePath(dbName + it).let { f -> if (f.isFile) f.length() else 0L } }

        StorageReport(
            filesBytes = active.sumOf { it.sizeBytes },
            fileCount = active.size,
            trashBytes = trashed.sumOf { it.sizeBytes },
            trashFileCount = trashed.size,
            trashItemCount = trashed.size + countTrashed(database, "notes") + countTrashed(database, "credentials"),
            imagesBytes = imageFiles.sumOf { it.length() },
            imageCount = imageFiles.size,
            unusedImageNames = unused.map { it.name },
            unusedImagesBytes = unused.sumOf { it.length() },
            databaseBytes = dbBytes,
            // Only the copies "Clear" removes, so the number matches what it frees.
            tempBytes = sizeOf(File(app.cacheDir, FileAccess.VIEW_DIR)) + sizeOf(File(app.cacheDir, ShareStaging.SHARE_DIR)),
            freeBytes = app.filesDir.usableSpace,
            biggest = active.sortedByDescending { it.sizeBytes }.take(8),
            activeFiles = active
        )
    }

    private fun countTrashed(database: TazDatabase, table: String): Int =
        database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM $table WHERE deletedAt IS NOT NULL")
            .use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    fun sizeOf(file: File): Long =
        if (file.isFile) file.length() else file.listFiles()?.sumOf { sizeOf(it) } ?: 0L
}

private val FilesColor = Color(0xFF5B7FD6)
private val ImagesColor = Color(0xFF3FA68C)
private val TrashColor = Color(0xFFE08A5B)
private val OtherColor = Color(0xFF9A8FD0)

@Composable
fun StorageScreen(onClose: () -> Unit, onOpenFile: (String) -> Unit, onOpenTrash: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    var report by remember { mutableStateOf<StorageReport?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var confirmEmptyTrash by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val folders by remember { TazDatabase.getInstance(context.applicationContext).folderDao().observeByModule(FolderModule.FILES.name) }
        .collectAsStateCompat()
    val access = rememberFolderAccess()
    // Duplicate finder: null = not run, scanning, or the groups found.
    var scanning by remember { mutableStateOf(false) }
    var duplicates by remember { mutableStateOf<List<List<FileEntity>>?>(null) }
    var lastScanFound by remember { mutableStateOf<Int?>(null) }

    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(refresh) {
        try {
            report = StorageMeter.measure(context)
            failed = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = report == null
        }
    }

    /** Runs one clean-up at a time. Whatever happens, the buttons work again and the sizes are measured anew. */
    fun cleanUp(work: suspend () -> String) {
        if (busy) return
        busy = true
        scope.launch {
            val message = try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "That didn't finish. Please try again."
            } finally {
                busy = false
                refresh++
            }
            snackbar?.showSnackbar(message)
        }
    }
    BackHandler(onBack = onClose)

    Column(modifier = modifier.systemBarsPadding()) {
        SubPageBar("Storage", onClose)
        val r = report
        if (r == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (!failed) CircularProgressIndicator() else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("The storage couldn't be measured.")
                    TextButton(onClick = { failed = false; refresh++ }) { Text("Try again") }
                }
            }
            return@Column
        }
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())
        ) {
            CardPanel(Modifier.padding(horizontal = PageSpacing.edge)) {
                Text(formatFileSize(r.totalBytes), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "used by TAZ. ${formatFileSize(r.freeBytes)} free on this phone.",
                    modifier = Modifier.padding(bottom = 14.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                UsageBar(r)
                Spacer(Modifier.height(6.dp))
                Legend(FilesColor, "Files", "${r.fileCount} · ${formatFileSize(r.filesBytes)}")
                Legend(ImagesColor, "Note images and sketches", "${r.imageCount} · ${formatFileSize(r.imagesBytes)}")
                Legend(TrashColor, "Files in the trash", "${r.trashFileCount} · ${formatFileSize(r.trashBytes)}")
                Legend(OtherColor, "Notes, logins and temporary files", formatFileSize(r.databaseBytes + r.tempBytes))
            }

            GroupLabel("Free up space")
            CardGroup {
                CleanupRow(
                    icon = TazIcons.Trash,
                    title = "Empty the trash",
                    detail = when {
                        r.trashItemCount == 0 -> "Nothing to remove"
                        r.trashBytes > 0 -> "${if (r.trashItemCount == 1) "1 item" else "${r.trashItemCount} items"} · frees ${formatFileSize(r.trashBytes)}. Can't be undone."
                        else -> if (r.trashItemCount == 1) "1 item. Can't be undone." else "${r.trashItemCount} items. Can't be undone."
                    },
                    action = "Empty",
                    enabled = r.trashItemCount > 0 && !busy,
                    onAction = { confirmEmptyTrash = true },
                    onOpen = onOpenTrash
                )
                CardLine(54.dp)
                CleanupRow(
                    icon = TazIcons.Image,
                    title = "Unused note images",
                    detail = if (r.unusedImageNames.isEmpty()) "None" else "${r.unusedImageNames.size} no longer in any note · ${formatFileSize(r.unusedImagesBytes)}",
                    action = "Remove",
                    enabled = r.unusedImageNames.isNotEmpty() && !busy,
                    onAction = {
                        cleanUp {
                            withContext(Dispatchers.IO) { NoteImageStore(VaultPaths.root(context.applicationContext)).delete(r.unusedImageNames) }
                            "Freed ${formatFileSize(r.unusedImagesBytes)}"
                        }
                    }
                )
                CardLine(54.dp)
                CleanupRow(
                    icon = TazIcons.Restore,
                    title = "Temporary files",
                    detail = if (r.tempBytes == 0L) "None" else "Copies made to open or share files · ${formatFileSize(r.tempBytes)}",
                    action = "Clear",
                    enabled = r.tempBytes > 0 && !busy,
                    onAction = {
                        cleanUp {
                            withContext(Dispatchers.IO) {
                                FileAccess.clearViewCache(context.applicationContext)
                                ShareStaging.clear(context.applicationContext)
                            }
                            "Temporary files cleared"
                        }
                    }
                )

                CardLine(54.dp)
                CleanupRow(
                    icon = TazIcons.Copy,
                    title = "Duplicate files",
                    detail = when {
                        scanning -> "Comparing files\u2026"
                        lastScanFound == 0 -> "No duplicates found"
                        else -> "Find files stored more than once"
                    },
                    action = "Find",
                    enabled = !scanning && !busy && r.fileCount > 1,
                    onAction = {
                        scanning = true
                        scope.launch {
                            // Files in locked folders that are not open are left out.
                            val visible = r.activeFiles.filter { !access.hides(folders, it.folderId) }
                            val found = try {
                                DuplicateScanner.scan(context, visible)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                null
                            } finally {
                                scanning = false
                            }
                            if (found == null) {
                                snackbar?.showSnackbar("The files couldn't be compared. Please try again.")
                                return@launch
                            }
                            lastScanFound = found.size
                            if (found.isEmpty()) snackbar?.showSnackbar("No duplicates found") else duplicates = found
                        }
                    }
                )
            }

            if (r.biggest.isNotEmpty()) {
                GroupLabel("Biggest files")
                CardGroup {
                    r.biggest.forEachIndexed { index, file ->
                        if (index > 0) CardLine(66.dp)
                        val hidden = access.hides(folders, file.folderId)
                        BigFileRow(file, hidden, onOpen = { onOpenFile(file.id) })
                    }
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }

    duplicates?.let { groups ->
        DuplicatesDialog(
            groups = groups,
            onConfirm = { chosen ->
                duplicates = null
                cleanUp {
                    withContext(Dispatchers.IO) { DuplicateScanner.moveToTrash(context, chosen) }
                    lastScanFound = null
                    if (chosen.size == 1) "1 copy moved to the trash" else "${chosen.size} copies moved to the trash"
                }
            },
            onDismiss = { duplicates = null }
        )
    }

    if (confirmEmptyTrash) {
        AlertDialog(
            onDismissRequest = { confirmEmptyTrash = false },
            title = { Text("Empty the trash?") },
            text = { Text("Everything in the trash (notes, logins and files) is deleted for good. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmEmptyTrash = false
                    cleanUp {
                        val removed = TrashRepository.create(context).emptyTrash()
                        if (removed == 1) "1 item deleted for good" else "$removed items deleted for good"
                    }
                }) { Text("Empty trash") }
            },
            dismissButton = { TextButton(onClick = { confirmEmptyTrash = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun UsageBar(r: StorageReport) {
    val total = r.totalBytes.coerceAtLeast(1L).toFloat()
    val parts = listOf(
        FilesColor to r.filesBytes,
        ImagesColor to r.imagesBytes,
        TrashColor to r.trashBytes,
        OtherColor to r.databaseBytes + r.tempBytes
    ).filter { it.second > 0 }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(14.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .semantics { contentDescription = "Storage used, by kind" }
    ) {
        parts.forEach { (color, bytes) ->
            // Every kind gets at least a sliver, so small ones stay visible.
            Box(Modifier.weight((bytes / total).coerceAtLeast(0.015f)).fillMaxHeight().background(color))
        }
    }
}

@Composable
private fun Legend(color: Color, label: String, value: String) {
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(color, CircleShape))
        Spacer(Modifier.size(10.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun CleanupRow(
    icon: ImageVector,
    title: String,
    detail: String,
    action: String,
    enabled: Boolean,
    onAction: () -> Unit,
    onOpen: (() -> Unit)? = null
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onOpen != null) Modifier.clickable(onClick = onOpen) else Modifier)
            .padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
        Spacer(Modifier.size(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
        TextButton(onClick = onAction, enabled = enabled) { Text(action) }
    }
}

@Composable
private fun BigFileRow(file: FileEntity, hidden: Boolean, onOpen: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (hidden) Modifier else Modifier.clickable(onClick = onOpen))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(36.dp).background(scheme.secondaryContainer, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
            Icon(if (hidden) TazIcons.Lock else fileIconFor(file.mimeType, file.displayName), null, modifier = Modifier.size(20.dp), tint = scheme.onSecondaryContainer)
        }
        Spacer(Modifier.size(12.dp))
        Text(
            if (hidden) "File in a locked folder" else file.displayName,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.size(8.dp))
        Text(formatFileSize(file.sizeBytes), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
    }
}

@Composable
private fun <T> kotlinx.coroutines.flow.Flow<List<T>>.collectAsStateCompat() =
    androidx.compose.runtime.produceState(initialValue = emptyList<T>(), this) { collect { value = it } }
