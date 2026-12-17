package com.zero7goat.taz.features.files.presentation

import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.asAndroidBitmap
import com.zero7goat.taz.core.AppContainer
import com.zero7goat.taz.core.ui.ItemLockGate
import com.zero7goat.taz.core.ui.itemLockKey
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zero7goat.taz.core.tags.TagTarget
import com.zero7goat.taz.core.ui.TagPickerSheet
import com.zero7goat.taz.core.ui.TagsSection
import com.zero7goat.taz.features.files.domain.PreviewKind
import com.zero7goat.taz.features.files.domain.previewKind
import com.zero7goat.taz.features.tags.TagsViewModel
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zero7goat.taz.core.storage.extensionOf
import com.zero7goat.taz.core.ui.TazIcons
import com.zero7goat.taz.core.ui.AnimatedIcon
import com.zero7goat.taz.features.files.data.FileEntity
import com.zero7goat.taz.features.files.domain.fileCategory
import com.zero7goat.taz.features.files.domain.FileCategory
import com.zero7goat.taz.features.files.domain.formatFileSize
import com.zero7goat.taz.features.files.domain.keywordList
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.launch

private class FileLoad(val file: FileEntity?)

/**
 * Full-screen view of one stored file: a preview where possible (images, text, PDF), its
 * details, and actions to share, open in another app, edit, favorite and delete.
 */
@Composable
fun FileDetailScreen(fileId: String, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val appContext = LocalContext.current.applicationContext
    val viewModel: FilesViewModel = viewModel(factory = FilesViewModel.factory(appContext))
    val loaded by produceState<FileLoad?>(null, fileId) {
        viewModel.observeFile(fileId).collect { value = FileLoad(it) }
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground
    ) {
        val current = loaded
        val file = current?.file
        when {
            current == null -> BackHandler(onBack = onClose) // still loading
            file == null -> LaunchedEffect(fileId) { onClose() } // deleted or never existed
            // A file with its own lock asks for the passcode again before it is shown.
            else -> ItemLockGate(locked = file.isLocked, itemKey = itemLockKey("FILE", file.id), title = file.displayName) {
                DetailContent(file = file, viewModel = viewModel, onClose = onClose)
            }
        }
    }
}

@Composable
private fun DetailContent(file: FileEntity, viewModel: FilesViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val preview by rememberPreviewState(file, viewModel::resolveBlob)
    var showEdit by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val appLockOn by AppContainer.lockManager(context).hasPasscode.collectAsStateWithLifecycle()
    val pageWidthPx = context.resources.displayMetrics.widthPixels
    val isMissing = preview is PreviewState.Missing

    fun showMessage(text: String) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(text)
        }
    }

    fun external(action: ExternalAction, target: FileEntity = file) {
        scope.launch { launchExternal(context, viewModel, target, action) { showMessage(it) } }
    }

    val tagsViewModel: TagsViewModel = viewModel(factory = TagsViewModel.factory(context.applicationContext))
    val allTags by tagsViewModel.tags.collectAsStateWithLifecycle()
    val fileTags by remember(file.id) { tagsViewModel.itemTags(TagTarget.FILE, file.id) }.collectAsStateWithLifecycle(emptyList())
    var pickingTags by remember { mutableStateOf(false) }
    // The full-screen viewer (images, PDF, text). Saved so rotation keeps it open.
    var viewerOpen by rememberSaveable(file.id) { mutableStateOf(false) }
    val kind = previewKind(file.mimeType, file.displayName)
    val category = fileCategory(file.mimeType, file.displayName)
    val playable = category == FileCategory.AUDIO || category == FileCategory.VIDEO
    // Drawing on an image: the decoded photo while the editor is open.
    var markupPhoto by remember(file.id) { mutableStateOf<android.graphics.Bitmap?>(null) }
    val canMarkUp = kind == PreviewKind.IMAGE && preview is PreviewState.Image
    fun startMarkup() {
        scope.launch {
            val decoded = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                viewModel.resolveBlob(file)?.let { decodeImageForViewer(it, 2400) }
            }
            if (decoded == null) showMessage("This image couldn't be opened for drawing")
            else markupPhoto = decoded.bitmap.asAndroidBitmap().copy(android.graphics.Bitmap.Config.ARGB_8888, false)
        }
    }
    var playing by rememberSaveable(file.id) { mutableStateOf(false) }
    if (playing && playable && !isMissing) {
        MediaPlayerScreen(file, audioOnly = category == FileCategory.AUDIO, resolveBlob = viewModel::resolveBlob, onClose = { playing = false })
        return
    }

    markupPhoto?.let { photo ->
        com.zero7goat.taz.features.notes.presentation.PhotoMarkupDialog(
            photo = photo,
            onSave = { marked ->
                val ok = viewModel.importMarkedUp(file, marked, java.io.File(context.cacheDir, "markup"))
                showMessage(if (ok) "Saved as a new file next to this one" else "Couldn't save the drawing")
                ok
            },
            onDismiss = { markupPhoto = null }
        )
    }
    if (viewerOpen && !isMissing && preview !is PreviewState.Failed) {
        when (kind) {
            PreviewKind.IMAGE -> {
                // Swiping moves through the images of the same folder, in name order.
                val allFiles by remember { viewModel.observeAllFiles() }.collectAsStateWithLifecycle(listOf(file))
                val images = remember(allFiles, file) {
                    allFiles.filter {
                        it.folderId == file.folderId && previewKind(it.mimeType, it.displayName) == PreviewKind.IMAGE
                    }.sortedBy { it.displayName.lowercase() }.ifEmpty { listOf(file) }
                }
                ImageViewer(
                    images = if (images.any { it.id == file.id }) images else listOf(file),
                    startId = file.id,
                    resolveBlob = viewModel::resolveBlob,
                    onClose = { viewerOpen = false },
                    onShare = { external(ExternalAction.SHARE, it) },
                    onOpen = { external(ExternalAction.OPEN, it) }
                )
                return
            }
            PreviewKind.PDF -> {
                val document = (preview as? PreviewState.Pdf)?.document
                if (document != null) {
                    PdfViewer(
                        file = file,
                        document = document,
                        onClose = { viewerOpen = false },
                        onShare = { external(ExternalAction.SHARE) },
                        onOpen = { external(ExternalAction.OPEN) }
                    )
                    return
                }
            }
            PreviewKind.TEXT -> {
                TextViewer(
                    file = file,
                    resolveBlob = viewModel::resolveBlob,
                    onClose = { viewerOpen = false },
                    onShare = { external(ExternalAction.SHARE) },
                    onOpen = { external(ExternalAction.OPEN) }
                )
                return
            }
            PreviewKind.NONE -> Unit
        }
    }

    BackHandler(onBack = onClose)

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().systemBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BarButton(TazIcons.ChevronLeft, "Back", onClose)
                Spacer(Modifier.weight(1f))
                BarButton(
                    icon = if (file.isFavorite) TazIcons.StarFilled else TazIcons.Star,
                    description = if (file.isFavorite) "Remove from favorites" else "Add to favorites",
                    onClick = { viewModel.toggleFavorite(file) }
                )
                IconButton(onClick = { external(ExternalAction.SHARE) }, enabled = !isMissing) {
                    Icon(TazIcons.Share, contentDescription = "Share")
                }
                IconButton(onClick = { external(ExternalAction.OPEN) }, enabled = !isMissing) {
                    Icon(TazIcons.OpenExternal, contentDescription = "Open in another app")
                }
                if (appLockOn) {
                    IconButton(onClick = {
                        viewModel.setLocked(file.id, !file.isLocked)
                        showMessage(if (file.isLocked) "Extra lock removed" else "TAZ will ask for your passcode before opening this file")
                    }) {
                        Icon(
                            TazIcons.Lock,
                            contentDescription = if (file.isLocked) "Stop asking for the passcode to open" else "Ask for the passcode to open",
                            tint = if (file.isLocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                BarButton(TazIcons.Trash, "Delete", onClick = { confirmDelete = true })
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 20.dp),
                contentPadding = PaddingValues(bottom = 32.dp)
            ) {
                item(key = "header") {
                    Column(modifier = Modifier.padding(top = 8.dp, bottom = 16.dp)) {
                        Text(
                            text = file.displayName,
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "${extensionOf(file.displayName).uppercase().ifEmpty { "FILE" }}  \u00B7  ${formatFileSize(file.sizeBytes)}",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                previewItems(preview, file.displayName, pageWidthPx, onOpenViewer = { viewerOpen = true })
                if (canMarkUp) {
                    item(key = "markup") {
                        androidx.compose.material3.FilledTonalButton(
                            onClick = { startMarkup() },
                            modifier = Modifier.padding(top = 12.dp)
                        ) {
                            Icon(TazIcons.Pen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text("Draw on it")
                        }
                    }
                }
                if (playable && !isMissing) {
                    item(key = "play") {
                        androidx.compose.material3.FilledTonalButton(
                            onClick = { playing = true },
                            modifier = Modifier.padding(top = 12.dp)
                        ) { Text(if (category == FileCategory.AUDIO) "Play" else "Play video") }
                    }
                }
                item(key = "tags") {
                    TagsSection(
                        tags = fileTags,
                        editable = true,
                        onEdit = { pickingTags = true },
                        onRemove = { tagsViewModel.removeTag(TagTarget.FILE, file.id, it.id) },
                        modifier = Modifier.padding(top = 20.dp)
                    )
                }
                item(key = "details") {
                    DetailsSection(file = file, onEdit = { showEdit = true })
                }
            }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .systemBarsPadding()
        )
    }

    if (pickingTags) {
        TagPickerSheet(
            allTags = allTags,
            initiallySelected = fileTags.mapTo(HashSet()) { it.id },
            onCreate = { tagsViewModel.createOrGet(it) },
            onDone = { ids ->
                tagsViewModel.setItemTags(TagTarget.FILE, file.id, ids)
                pickingTags = false
            },
            onDismiss = { pickingTags = false }
        )
    }

    if (showEdit) {
        EditFileDetailsDialog(
            file = file,
            onSave = { name, keywords, description ->
                viewModel.updateDetails(file, name, keywords, description)
                showEdit = false
            },
            onDismiss = { showEdit = false }
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Move file to trash?") },
            text = {
                Text(
                    "\"${file.displayName}\" will be moved to the trash. You can restore it for 30 days. " +
                        "The original file you imported is not affected."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    viewModel.deleteFile(file)
                    onClose()
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun DetailsSection(file: FileEntity, onEdit: () -> Unit) {
    Column(modifier = Modifier.padding(top = 24.dp)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Details",
                modifier = Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.titleMedium
            )
            TextButton(onClick = onEdit) { Text("Edit") }
        }
        DetailRow("Original name", file.originalName)
        DetailRow("Type", "${file.mimeType} (${fileCategory(file.mimeType, file.displayName).label})")
        DetailRow("Size", formatFileSize(file.sizeBytes))
        DetailRow("Added", formatTimestamp(file.createdAt))
        if (file.updatedAt != file.createdAt) DetailRow("Details edited", formatTimestamp(file.updatedAt))
        DetailRow("Keywords", keywordList(file.keywords).joinToString(", ").ifEmpty { "None" })
        DetailRow("Description", file.description.ifBlank { "None" })
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Column(modifier = Modifier.padding(vertical = 8.dp)) {
        Text(
            text = label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelMedium
        )
        Text(
            text = value,
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.bodyLarge
        )
    }
}

@Composable
private fun BarButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        AnimatedIcon(icon = icon, contentDescription = description)
    }
}

private val timestampFormatter: DateTimeFormatter =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)

private fun formatTimestamp(millis: Long): String =
    timestampFormatter.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))
