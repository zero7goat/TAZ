package com.zero7goat.taz.features.files.presentation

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
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zero7goat.taz.core.storage.extensionOf
import com.zero7goat.taz.core.ui.TazIcons
import com.zero7goat.taz.features.files.data.FileEntity
import com.zero7goat.taz.features.files.domain.fileCategory
import com.zero7goat.taz.features.files.domain.FileCategory
import com.zero7goat.taz.features.files.domain.formatFileSize
import com.zero7goat.taz.features.files.domain.keywordList
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class FileLoad(val file: FileEntity?)

/**
 * One stored file. It opens as the file itself: the photo, the PDF, the text, the sound or the
 * video, full screen. What can be done with it is along the bottom, the rest is in the ⋮ menu, and
 * Details holds its tags, words, dates and description.
 */
@Composable
fun FileDetailScreen(fileId: String, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val appContext = LocalContext.current.applicationContext
    val viewModel: FilesViewModel = viewModel(factory = FilesViewModel.factory(appContext))
    // Swiping between photos changes which file this page is about.
    var shownId by rememberSaveable(fileId) { mutableStateOf(fileId) }
    val loaded by produceState<FileLoad?>(null, shownId) {
        viewModel.observeFile(shownId).collect { value = FileLoad(it) }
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
            file == null -> LaunchedEffect(shownId) { onClose() } // deleted or never existed
            // A file with its own lock asks for the passcode again before it is shown.
            else -> ItemLockGate(locked = file.isLocked, itemKey = itemLockKey("FILE", file.id), title = file.displayName) {
                FilePage(file = file, viewModel = viewModel, onShown = { shownId = it }, onClose = onClose)
            }
        }
    }
}

@Composable
private fun FilePage(file: FileEntity, viewModel: FilesViewModel, onShown: (String) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var renaming by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val appLockOn by AppContainer.lockManager(context).hasPasscode.collectAsStateWithLifecycle()

    fun showMessage(text: String) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(text)
        }
    }

    fun external(action: ExternalAction) {
        scope.launch { launchExternal(context, viewModel, file, action) { showMessage(it) } }
    }

    val kind = previewKind(file.mimeType, file.displayName)
    val category = fileCategory(file.mimeType, file.displayName)
    val isZip = file.mimeType in ZipTypes || extensionOf(file.displayName) == "zip"
    var showDetails by rememberSaveable { mutableStateOf(false) }
    // Sound and video start by themselves when the file is opened, not when coming back from the details.
    var openedBefore by rememberSaveable { mutableStateOf(false) }
    // Drawing on an image: the decoded photo while the editor is open.
    var markupPhoto by remember(file.id) { mutableStateOf<android.graphics.Bitmap?>(null) }
    fun startMarkup() {
        scope.launch {
            val decoded = withContext(Dispatchers.IO) {
                viewModel.resolveBlob(file)?.let { decodeImageForViewer(it, 2400) }
            }
            if (decoded == null) showMessage("This image couldn't be opened for drawing")
            else markupPhoto = decoded.bitmap.asAndroidBitmap().copy(android.graphics.Bitmap.Config.ARGB_8888, false)
        }
    }
    var tool by remember(file.id) { mutableStateOf<OpenTool?>(null) }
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

    val share = FileTool("Share", TazIcons.Share) { external(ExternalAction.SHARE) }
    val details = FileTool("Details", TazIcons.Info) { showDetails = true }
    val openElsewhere = FileTool("Open in another app", TazIcons.OpenExternal) { external(ExternalAction.OPEN) }
    val menu: @Composable () -> Unit = {
        FileMoreMenu(
            isFavorite = file.isFavorite,
            lockAvailable = appLockOn,
            isLocked = file.isLocked,
            canShrink = kind == PreviewKind.IMAGE && file.sizeBytes > 300_000,
            onToggleFavorite = { viewModel.toggleFavorite(file) },
            onRename = { renaming = true },
            onOpenExternal = { external(ExternalAction.OPEN) },
            onShrink = { viewModel.makeSmaller(listOf(file)) },
            onToggleLock = {
                viewModel.setLocked(file.id, !file.isLocked)
                showMessage(if (file.isLocked) "Extra lock removed" else "TAZ will ask for your passcode before opening this file")
            },
            onDelete = { confirmDelete = true }
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        when {
            showDetails -> FileDetailsPage(file, viewModel, onBack = { showDetails = false }, showMessage = ::showMessage)

            kind == PreviewKind.IMAGE -> {
                // Swiping moves through the photos of the same folder, in name order. A photo with its
                // own lock is only ever shown on its own, after its passcode.
                val allFiles by remember { viewModel.observeAllFiles() }.collectAsStateWithLifecycle(listOf(file))
                val images = remember(allFiles, file) {
                    if (file.isLocked) listOf(file)
                    else allFiles.filter {
                        it.folderId == file.folderId && !it.isLocked && previewKind(it.mimeType, it.displayName) == PreviewKind.IMAGE
                    }.sortedBy { it.displayName.lowercase() }
                }
                ImageViewer(
                    images = if (images.any { it.id == file.id }) images else listOf(file),
                    startId = file.id,
                    resolveBlob = viewModel::resolveBlob,
                    onClose = onClose,
                    onShown = { onShown(it.id) },
                    tools = listOf(
                        share,
                        FileTool("Draw", TazIcons.Pen) { startMarkup() },
                        FileTool("Crop or hide", TazIcons.Crop) { tool = OpenTool.EDIT_IMAGE },
                        details
                    ),
                    menu = menu
                )
            }

            kind == PreviewKind.PDF -> {
                val pdf by rememberPdfState(file, viewModel::resolveBlob)
                when (val state = pdf) {
                    PdfState.Loading -> {
                        BackHandler(onBack = onClose)
                        Column(Modifier.fillMaxSize()) {
                            ViewerBar(file.displayName, null, onClose, MaterialTheme.colorScheme.surface, menu)
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        }
                    }
                    PdfState.Missing -> PlainFilePage(file, TazIcons.File, MISSING, null, onClose, listOf(details), menu)
                    PdfState.Failed -> PlainFilePage(
                        file, TazIcons.File, "TAZ couldn't show this PDF. It may be damaged or protected with a password.",
                        openElsewhere, onClose, listOf(share, details), menu
                    )
                    is PdfState.Ready -> PdfViewer(
                        file = file,
                        document = state.document,
                        onClose = onClose,
                        tools = listOf(
                            share,
                            FileTool("Sign", TazIcons.Pen) { tool = OpenTool.SIGN },
                            FileTool("Pages", TazIcons.Rows) { tool = OpenTool.PAGES },
                            details
                        ),
                        menu = menu
                    )
                }
            }

            kind == PreviewKind.TEXT -> TextViewer(
                file = file,
                resolveBlob = viewModel::resolveBlob,
                onClose = onClose,
                tools = listOf(share, details),
                menu = menu
            )

            category == FileCategory.AUDIO || category == FileCategory.VIDEO -> {
                val autoPlay = remember { !openedBefore }
                LaunchedEffect(Unit) { openedBefore = true }
                MediaPlayerScreen(
                    file = file,
                    audioOnly = category == FileCategory.AUDIO,
                    resolveBlob = viewModel::resolveBlob,
                    onClose = onClose,
                    autoPlay = autoPlay,
                    tools = listOf(share, details),
                    menu = menu
                )
            }

            isZip -> PlainFilePage(
                file, TazIcons.Archive, "A ZIP holds other files. Look inside to see them and unpack what you need.",
                FileTool("Look inside", TazIcons.Archive) { tool = OpenTool.ZIP }, onClose, listOf(share, details), menu
            )

            else -> PlainFilePage(
                file, fileIconFor(file.mimeType, file.displayName), "TAZ keeps this kind of file safe but can't show it here.",
                openElsewhere, onClose, listOf(share, details), menu
            )
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .systemBarsPadding()
                .padding(bottom = if (showDetails) 0.dp else 72.dp)
        )
    }

    if (renaming) {
        RenameFileDialog(
            file = file,
            onRename = { name -> renaming = false; viewModel.rename(file, name) },
            onDismiss = { renaming = false }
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

private const val MISSING = "The stored copy of this file is missing, so it can't be shown, opened or shared. You can delete the entry."

/** Everything about a file that isn't the file: its name, tags, the words in it, dates and description. */
@Composable
private fun FileDetailsPage(file: FileEntity, viewModel: FilesViewModel, onBack: () -> Unit, showMessage: (String) -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val tagsViewModel: TagsViewModel = viewModel(factory = TagsViewModel.factory(context.applicationContext))
    val allTags by tagsViewModel.tags.collectAsStateWithLifecycle()
    val fileTags by remember(file.id) { tagsViewModel.itemTags(TagTarget.FILE, file.id) }.collectAsStateWithLifecycle(emptyList())
    val fileText by remember(file.id) { viewModel.observeText(file.id) }.collectAsStateWithLifecycle(null)
    var pickingTags by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var pickingExpiry by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().systemBarsPadding()) {
        com.zero7goat.taz.core.ui.SubPageBar(title = "Details", onBack = onBack)
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = PageSpacing.edge, end = PageSpacing.edge, bottom = 32.dp)
        ) {
            item(key = "header") {
                Column(modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp)) {
                    Text(
                        text = file.displayName,
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.titleLarge
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${extensionOf(file.displayName).uppercase().ifEmpty { "FILE" }}  ·  ${formatFileSize(file.sizeBytes)}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            item(key = "tags") {
                CardPanel(Modifier.padding(top = 16.dp)) {
                    TagsSection(
                        tags = fileTags,
                        editable = true,
                        onEdit = { pickingTags = true },
                        onRemove = { tagsViewModel.removeTag(TagTarget.FILE, file.id, it.id) }
                    )
                }
            }
            item(key = "details") {
                DetailsSection(file = file, onEdit = { editing = true }, onSetExpiry = { pickingExpiry = true })
            }
            fileText?.let { text ->
                item(key = "text") {
                    FileTextSection(text, onCopy = {
                        com.zero7goat.taz.core.security.ClipboardGuard.copySensitive(context, text)
                        showMessage("Text copied")
                    })
                }
            }
        }
    }

    if (pickingExpiry) {
        ExpiryPicker(file.expiresAt, onPicked = { viewModel.setExpiresAt(file, it); pickingExpiry = false }, onDismiss = { pickingExpiry = false })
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
    if (editing) {
        EditFileDetailsDialog(
            file = file,
            onSave = { name, keywords, description ->
                viewModel.updateDetails(file, name, keywords, description)
                editing = false
            },
            onDismiss = { editing = false }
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

private val timestampFormatter: DateTimeFormatter =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)

private fun formatTimestamp(millis: Long): String =
    timestampFormatter.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))
