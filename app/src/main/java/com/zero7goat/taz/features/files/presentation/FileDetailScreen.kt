package com.zero7goat.taz.features.files.presentation

import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.foundation.layout.width
import com.zero7goat.taz.core.ui.CardPanel
import com.zero7goat.taz.core.ui.PageSpacing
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
    val fileText by remember(file.id) { viewModel.observeText(file.id) }.collectAsStateWithLifecycle(null)
    val isZip = file.mimeType in ZipTypes || extensionOf(file.displayName) == "zip"
    var tool by remember(file.id) { mutableStateOf<OpenTool?>(null) }
    var pickingExpiry by remember { mutableStateOf(false) }
    LaunchedEffect(viewModel) { viewModel.messages.collect { showMessage(it) } }
    val onToolSaved: (FileEntity) -> Unit = { saved ->
        tool = null
        showMessage("Saved as \"${saved.displayName}\" next to this one")
    }
    when (tool) {
        OpenTool.EDIT_IMAGE -> ImageEditScreen(file, viewModel, onSaved = onToolSaved, onDismiss = { tool = null })
        OpenTool.SIGN -> SignPdfScreen(file, viewModel, onSaved = onToolSaved, onDismiss = { tool = null })
        OpenTool.PAGES -> PdfPagesScreen(listOf(file), viewModel, onSaved = onToolSaved, onDismiss = { tool = null })
        OpenTool.ZIP -> ZipContentsDialog(file, viewModel, onUnpack = { tool = null; viewModel.unzip(file, it) }, onDismiss = { tool = null })
        null -> Unit
    }
    if (pickingExpiry) {
        ExpiryPicker(file.expiresAt, onPicked = { viewModel.setExpiresAt(file, it); pickingExpiry = false }, onDismiss = { pickingExpiry = false })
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
                BarButton(TazIcons.ArrowBack, "Back", onClose)
                Spacer(Modifier.weight(1f))
                BarButton(
                    icon = if (file.isFavorite) TazIcons.StarFilled else TazIcons.Star,
                    description = if (file.isFavorite) "Remove from favorites" else "Add to favorites",
                    onClick = { viewModel.toggleFavorite(file) }
                )
                IconButton(onClick = { external(ExternalAction.SHARE) }, enabled = !isMissing) {
                    Icon(TazIcons.Share, contentDescription = "Share")
                }
                FileMoreMenu(
                    canOpen = !isMissing,
                    lockAvailable = appLockOn,
                    isLocked = file.isLocked,
                    canShrink = kind == PreviewKind.IMAGE && !isMissing && file.sizeBytes > 300_000,
                    onOpenExternal = { external(ExternalAction.OPEN) },
                    onShrink = { viewModel.makeSmaller(listOf(file)) },
                    onToggleLock = {
                        viewModel.setLocked(file.id, !file.isLocked)
                        showMessage(if (file.isLocked) "Extra lock removed" else "TAZ will ask for your passcode before opening this file")
                    },
                    onDelete = { confirmDelete = true }
                )
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f),
                contentPadding = PaddingValues(start = PageSpacing.edge, end = PageSpacing.edge, bottom = 32.dp)
            ) {
                item(key = "header") {
                    Column(modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 16.dp)) {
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
                val tools = buildList {
                    if (canMarkUp) {
                        add(FileTool("Draw on it", TazIcons.Pen) { startMarkup() })
                        add(FileTool("Crop or hide", TazIcons.Crop) { tool = OpenTool.EDIT_IMAGE })
                    }
                    if (kind == PreviewKind.PDF && preview is PreviewState.Pdf) {
                        add(FileTool("Sign", TazIcons.Pen) { tool = OpenTool.SIGN })
                        add(FileTool("Pages", TazIcons.Rows) { tool = OpenTool.PAGES })
                    }
                    if (playable && !isMissing) add(FileTool(if (category == FileCategory.AUDIO) "Play" else "Play video", TazIcons.Play) { playing = true })
                    if (isZip && !isMissing) add(FileTool("Look inside", TazIcons.Archive) { tool = OpenTool.ZIP })
                }
                if (tools.isNotEmpty()) {
                    item(key = "tools") { FileToolRow(tools) }
                    if (tools.size > 1) item(key = "tip") {
                        com.zero7goat.taz.core.ui.OneTimeTip(
                            "file_tools", "These tools fit this kind of file. They save a new copy and leave the original alone.",
                            Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                }
                fileText?.let { text ->
                    item(key = "text") {
                        FileTextSection(text, onCopy = {
                            com.zero7goat.taz.core.security.ClipboardGuard.copySensitive(context, text)
                            showMessage("Text copied")
                        })
                    }
                }
                item(key = "tags") {
                    CardPanel(Modifier.padding(top = 16.dp)) {
                        TagsSection(
                        tags = fileTags,
                        editable = true,
                        onEdit = { pickingTags = true },
                        onRemove = { tagsViewModel.removeTag(TagTarget.FILE, file.id, it.id) },
                        )
                    }
                }
                item(key = "details") {
                    DetailsSection(file = file, onEdit = { showEdit = true }, onSetExpiry = { pickingExpiry = true })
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
private fun DetailsSection(file: FileEntity, onEdit: () -> Unit, onSetExpiry: () -> Unit) {
    CardPanel(Modifier.padding(top = 16.dp)) {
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
        if (file.originalName != file.displayName) DetailRow("Original name", file.originalName)
        DetailRow("Type", extensionOf(file.displayName).uppercase().ifEmpty { fileCategory(file.mimeType, file.displayName).label })
        DetailRow("Size", formatFileSize(file.sizeBytes))
        DetailRow("Added", formatTimestamp(file.createdAt))
        if (file.updatedAt != file.createdAt) DetailRow("Details edited", formatTimestamp(file.updatedAt))
        ExpiryRow(file.expiresAt, onSetExpiry)
        keywordList(file.keywords).takeIf { it.isNotEmpty() }?.let { DetailRow("Keywords", it.joinToString(", ")) }
        if (file.description.isNotBlank()) DetailRow("Description", file.description)
    }
}

@Composable
internal fun DetailRow(label: String, value: String, color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface, modifier: Modifier = Modifier) {
    Row(modifier = modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(label, Modifier.width(112.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        Text(value, Modifier.weight(1f), color = color, style = MaterialTheme.typography.bodyMedium)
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
