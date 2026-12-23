package com.zero7goat.taz.features.files.presentation

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zero7goat.taz.core.settings.ListPage
import com.zero7goat.taz.core.settings.ViewOptions
import com.zero7goat.taz.core.settings.ViewPrefs
import com.zero7goat.taz.core.storage.extensionOf
import com.zero7goat.taz.core.tags.TagTarget
import com.zero7goat.taz.core.ui.FolderLockGate
import com.zero7goat.taz.core.ui.rememberFolderLockActions
import com.zero7goat.taz.core.ui.ActiveFilter
import com.zero7goat.taz.core.ui.ActiveFilterRow
import com.zero7goat.taz.core.ui.BarAction
import com.zero7goat.taz.core.ui.EmptyState
import com.zero7goat.taz.core.ui.FolderActions
import com.zero7goat.taz.core.ui.FolderDialog
import com.zero7goat.taz.core.ui.FolderDialogs
import com.zero7goat.taz.core.ui.FolderPickerSheet
import com.zero7goat.taz.core.ui.LocalSnackbar
import com.zero7goat.taz.core.ui.PageOptionsSheet
import com.zero7goat.taz.core.ui.PageContent
import com.zero7goat.taz.core.ui.PageRow
import com.zero7goat.taz.core.ui.PageSearch
import com.zero7goat.taz.core.ui.CardPlace
import com.zero7goat.taz.core.ui.RowDetail
import com.zero7goat.taz.core.ui.RowTitle
import com.zero7goat.taz.core.ui.rememberFolderCounts
import com.zero7goat.taz.core.ui.rememberFolderLabels
import androidx.compose.ui.text.AnnotatedString
import com.zero7goat.taz.core.ui.PageSpacing
import com.zero7goat.taz.core.ui.PageTopBar
import com.zero7goat.taz.core.ui.RowStatusIcon
import com.zero7goat.taz.core.ui.SelectionAction
import com.zero7goat.taz.core.ui.SelectionBottomBar
import com.zero7goat.taz.core.ui.SelectionMark
import com.zero7goat.taz.core.ui.SheetChoice
import com.zero7goat.taz.core.ui.SheetDivider
import com.zero7goat.taz.core.ui.SheetDone
import com.zero7goat.taz.core.ui.SheetLabel
import com.zero7goat.taz.core.ui.SheetLayoutChoice
import com.zero7goat.taz.core.ui.SheetSwitch
import com.zero7goat.taz.core.ui.TagChipLine
import com.zero7goat.taz.core.ui.PlusButton
import com.zero7goat.taz.core.ui.TazIcons
import com.zero7goat.taz.core.ui.folderStrip
import com.zero7goat.taz.core.ui.folderPathLabel
import com.zero7goat.taz.core.ui.gridLabel
import com.zero7goat.taz.core.ui.keepVisible
import com.zero7goat.taz.core.ui.rememberSelection
import com.zero7goat.taz.core.ui.replaceAllText
import com.zero7goat.taz.core.ui.showUndo
import com.zero7goat.taz.features.files.data.FileEntity
import com.zero7goat.taz.features.files.domain.DateFilter
import com.zero7goat.taz.features.files.domain.FileCategory
import com.zero7goat.taz.features.files.domain.FileSort
import com.zero7goat.taz.features.files.domain.SizeFilter
import com.zero7goat.taz.features.files.domain.formatFileSize
import com.zero7goat.taz.features.tags.BulkTagSheet
import kotlinx.coroutines.launch

/**
 * The stored files: title, search, folder cards, then the files as a list or a grid of image
 * previews and type icons. New opens the add sheet (import, capture, new folder); sort, filters
 * and view are in Sort and view.
 */
@Composable
fun FilesScreen(
    onOpenFile: (String) -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val viewModel: FilesViewModel = viewModel(factory = FilesViewModel.factory(context.applicationContext))
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val importProgress by viewModel.importProgress.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    val latestOnMessage by rememberUpdatedState(onMessage)
    val viewPrefs = remember(context) { ViewPrefs(context.applicationContext) }
    val optionsFlow = remember(viewPrefs) { viewPrefs.options(ListPage.FILES) }
    val options by optionsFlow.collectAsStateWithLifecycle(viewPrefs.lastKnown(ListPage.FILES))

    // The saved sort order is applied to the list as soon as it is read.
    LaunchedEffect(options.sort) {
        FileSort.entries.firstOrNull { it.name == options.sort }?.let(viewModel::setSort)
    }

    val searchState = rememberTextFieldState()
    val searchOpen = rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(searchState) {
        snapshotFlow { searchState.text.toString() }.collect { viewModel.onQueryChange(it) }
    }
    LaunchedEffect(viewModel) { viewModel.messages.collect { latestOnMessage(it) } }

    // The system picker: any type of file, several at once. The app only receives temporary read access.
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> viewModel.importFiles(uris) }

    var selection by rememberSelection()
    var moving by remember { mutableStateOf<Set<String>?>(null) }
    var tagging by remember { mutableStateOf<Set<String>?>(null) }
    var fileToEdit by remember { mutableStateOf<FileEntity?>(null) }
    var joining by remember { mutableStateOf<List<FileEntity>?>(null) }
    joining?.let { files ->
        PdfPagesScreen(
            files = files, viewModel = viewModel,
            onSaved = { saved -> joining = null; latestOnMessage("Saved as \"${saved.displayName}\"") },
            onDismiss = { joining = null }
        )
    }
    var renaming by remember { mutableStateOf<FileEntity?>(null) }
    var folderDialog by remember { mutableStateOf<FolderDialog?>(null) }
    val folderLock = rememberFolderLockActions(state.allFolders) { folder, locked -> viewModel.setFolderLocked(folder, locked) }
    var folderLook by remember { mutableStateOf<com.zero7goat.taz.core.database.FolderEntity?>(null) }
    folderLook?.let { folder ->
        com.zero7goat.taz.core.ui.FolderLookDialog(
            folder = folder,
            onSave = { icon, color -> viewModel.setFolderLook(folder, icon, color); folderLook = null },
            onDismiss = { folderLook = null }
        )
    }
    var showOptions by remember { mutableStateOf(false) }
    var addingFile by remember { mutableStateOf(false) }
    var capturing by remember { mutableStateOf<AddKind?>(null) }
    val requestCapture = rememberCapturePermissions(onDenied = { latestOnMessage(it) }, onReady = { capturing = it })

    val visibleIds = remember(state.files) { state.files.map { it.id } }
    LaunchedEffect(visibleIds) { selection = selection.keepVisible(visibleIds) }
    val selecting = selection.isNotEmpty()
    val selectedFiles = remember(state.files, selection) { state.files.filter { it.id in selection } }
    val inFolder = state.isBrowsing && state.currentFolder != null
    val query = state.query

    BackHandler(enabled = selecting) { selection = emptySet() }
    BackHandler(enabled = !selecting && inFolder) {
        viewModel.openFolder(state.path.getOrNull(state.path.size - 2)?.id)
    }
    // Back with a search or filter on clears it first, instead of leaving the app.
    BackHandler(enabled = !selecting && !state.isBrowsing) {
        searchOpen.value = false
        searchState.replaceAllText("")
        viewModel.setFavoritesOnly(false)
        viewModel.setTypeFilter(null)
        viewModel.setSizeFilter(SizeFilter.ANY)
        viewModel.setDateFilter(DateFilter.ANY)
    }

    // Opening a folder also clears any search or filter, so the folder's contents are shown.
    val openFolder: (String?) -> Unit = { folderId ->
        searchOpen.value = false
        searchState.replaceAllText("")
        viewModel.setFavoritesOnly(false)
        viewModel.setTypeFilter(null)
        viewModel.setSizeFilter(SizeFilter.ANY)
        viewModel.setDateFilter(DateFilter.ANY)
        viewModel.openFolder(folderId)
    }
    val toggle: (String) -> Unit = { id -> selection = if (id in selection) selection - id else selection + id }
    val trash: (Set<String>) -> Unit = { ids ->
        viewModel.deleteFiles(state.files.filter { it.id in ids })
        selection = emptySet()
        scope.showUndo(snackbar, "${countLabel(ids.size)} moved to trash") { viewModel.restoreFiles(ids) }
    }

    // Actions that only make sense for exactly one file appear only then.
    val single = selectedFiles.singleOrNull()
    val moreActions = buildList {
        add(
            if (selectedFiles.all { it.isFavorite }) {
                SelectionAction("Remove from favorites") { viewModel.setFavorite(selectedFiles, false) }
            } else {
                SelectionAction("Add to favorites") { viewModel.setFavorite(selectedFiles, true) }
            }
        )
        add(SelectionAction("Add tags") { tagging = selection })
        if (single != null) {
            add(SelectionAction("Edit details") { fileToEdit = single })
        }
        if (selectedFiles.isNotEmpty()) {
            val kinds = selectedFiles.map { com.zero7goat.taz.features.files.domain.previewKind(it.mimeType, it.displayName) }
            if (selectedFiles.size > 1 && kinds.all { it == com.zero7goat.taz.features.files.domain.PreviewKind.PDF } && selectedFiles.none { it.isLocked }) {
                add(SelectionAction("Join into one PDF") { joining = selectedFiles; selection = emptySet() })
            }
            if (selectedFiles.none { it.isLocked }) {
                if (kinds.all { it == com.zero7goat.taz.features.files.domain.PreviewKind.IMAGE }) {
                    add(SelectionAction("Save smaller copies") { viewModel.makeSmaller(selectedFiles); selection = emptySet() })
                }
                add(SelectionAction("Pack into a ZIP") { viewModel.zip(selectedFiles); selection = emptySet() })
            }
        }
    }

    val activeFilters = buildList {
        if (query.favoritesOnly) add(ActiveFilter("Favorites") { viewModel.setFavoritesOnly(false) })
        query.typeFilter?.let { add(ActiveFilter(it.label) { viewModel.setTypeFilter(null) }) }
        if (query.sizeFilter != SizeFilter.ANY) add(ActiveFilter(query.sizeFilter.label) { viewModel.setSizeFilter(SizeFilter.ANY) })
        if (query.dateFilter != DateFilter.ANY) add(ActiveFilter(query.dateFilter.label) { viewModel.setDateFilter(DateFilter.ANY) })
    }

    Box(modifier = modifier) {
        Column(modifier = Modifier.fillMaxSize()) {
            PageTopBar(
                title = "Files",
                subtitle = state.itemsByFolder.values.sum().takeIf { it > 0 }?.let { if (it == 1) "1 file" else "$it files" },
                path = if (state.isBrowsing) state.path else emptyList(),
                onNavigate = openFolder,
                search = PageSearch(
                    state = searchState,
                    open = searchOpen,
                    hint = "Search names and words in files",
                    filtersActive = activeFilters.isNotEmpty(),
                    onOpenOptions = { showOptions = true }
                ),
                menu = emptyList(),
                selectedCount = selection.size,
                allSelected = selection.size == visibleIds.size,
                onClearSelection = { selection = emptySet() },
                onToggleSelectAll = {
                    selection = if (selection.size == visibleIds.size) emptySet() else visibleIds.toSet()
                }
            )
            ActiveFilterRow(activeFilters)
            AnimatedVisibility(
                visible = importProgress != null,
                enter = expandVertically(tween(150)) + fadeIn(tween(150)),
                exit = shrinkVertically(tween(150)) + fadeOut(tween(150))
            ) {
                val progress = importProgress
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = if (progress != null) "Importing ${progress.current} of ${progress.total}" else "",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            Spacer(Modifier.height(4.dp))

            PageContent(
                targetState = Triple(state.isLoading, state.currentFolder?.id, state.isBrowsing),
                modifier = Modifier.weight(1f),
                resetKey = state.currentFolder?.id
            ) { (loading, _, _) ->
                FolderLockGate(state.allFolders, if (state.isBrowsing) state.currentFolder?.id else null) {
                when {
                    loading -> Box(Modifier.fillMaxSize())
                    state.files.isEmpty() && state.folders.isEmpty() -> Box(
                        modifier = Modifier.fillMaxSize().padding(bottom = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        when {
                            !state.isBrowsing -> EmptyState(
                                icon = TazIcons.Search,
                                title = "No matching files",
                                message = "Search looks at names, keywords, folder names and the words inside files. Try other words or turn off the filters.",
                                actionLabel = "Clear search",
                                onAction = {
                                    searchState.replaceAllText("")
                                    viewModel.setFavoritesOnly(false)
                                    viewModel.setTypeFilter(null)
                                    viewModel.setSizeFilter(SizeFilter.ANY)
                                    viewModel.setDateFilter(DateFilter.ANY)
                                }
                            )
                            state.currentFolder != null -> EmptyState(
                                icon = TazIcons.Folder,
                                title = "This folder is empty",
                                message = "Add files here, or a subfolder with New.",
                                actionLabel = "Add files",
                                onAction = { addingFile = true }
                            )
                            else -> EmptyState(
                                icon = TazIcons.File,
                                title = "Add your first file",
                                message = "Import documents and photos, or capture them straight into TAZ. Your original file is never changed.",
                                actionLabel = "Add files",
                                onAction = { addingFile = true }
                            )
                        }
                    }
                    else -> FilesContent(
                        state = state,
                        options = options,
                        selection = selection,
                        viewModel = viewModel,
                        onOpenFile = onOpenFile,
                        onToggle = toggle,
                        folderActions = FolderActions(
                            onOpen = { openFolder(it.id) },
                            onNewSubfolder = { folderDialog = FolderDialog.Create(it.id) },
                            onRename = { folderDialog = FolderDialog.Rename(it) },
                            onMove = { folderDialog = FolderDialog.Move(it) },
                            onDelete = { folder -> folderLock.guard(folder) { folderDialog = FolderDialog.Delete(folder) } },
                            onToggleLock = if (folderLock.available) folderLock.toggle else null,
                            onChangeLook = { folderLook = it }
                        )
                    )
                }
            }
            }
        }
        AnimatedVisibility(
            visible = !selecting,
            modifier = Modifier.align(Alignment.BottomEnd).padding(PageSpacing.edge),
            enter = scaleIn(tween(150)) + fadeIn(tween(150)),
            exit = scaleOut(tween(100)) + fadeOut(tween(100))
        ) {
            PlusButton("New") { addingFile = true }
        }
        SelectionBottomBar(
            visible = selecting,
            modifier = Modifier.align(Alignment.BottomCenter),
            actions = buildList {
                if (single != null) add(BarAction("Rename", TazIcons.Edit) { renaming = single })
                add(BarAction("Move", TazIcons.FolderMove) { moving = selection })
                if (single != null) {
                    add(
                        BarAction("Share", TazIcons.Share) {
                            scope.launch {
                                launchExternal(context, viewModel, single, ExternalAction.SHARE) { latestOnMessage(it) }
                            }
                        }
                    )
                }
                add(BarAction("Trash", TazIcons.Trash) { trash(selection) })
            },
            more = moreActions
        )
    }

    if (addingFile) {
        AddFileSheet(
            onPick = { kind ->
                addingFile = false
                when (kind) {
                    AddKind.IMPORT -> importLauncher.launch(arrayOf("*/*"))
                    AddKind.FOLDER -> folderDialog = FolderDialog.Create(state.currentFolder?.id)
                    else -> requestCapture(kind)
                }
            },
            onDismiss = { addingFile = false },
            folderLocation = if (state.isBrowsing) folderPathLabel(state.allFolders, state.currentFolder?.id, "Files") else null
        )
    }
    val onCaptured: (java.io.File) -> Unit = { file ->
        capturing = null
        viewModel.importCaptured(file)
    }
    when (capturing) {
        AddKind.PHOTO -> PhotoCaptureDialog(onCaptured = onCaptured, onDismiss = { capturing = null })
        AddKind.VIDEO -> VideoCaptureDialog(onCaptured = onCaptured, onDismiss = { capturing = null })
        AddKind.SCAN -> DocumentScanDialog(onCaptured = onCaptured, onDismiss = { capturing = null })
        AddKind.VOICE -> VoiceRecorderDialog(onCaptured = onCaptured, onDismiss = { capturing = null })
        else -> Unit
    }

    if (showOptions) {
        PageOptionsSheet(onDismiss = { showOptions = false }) {
            SheetLabel("Show")
            SheetSwitch("Favorites only", query.favoritesOnly, viewModel::setFavoritesOnly, icon = TazIcons.Star)
            SheetSwitch("Tags in the list", options.showTags, { on -> scope.launch { viewPrefs.setShowTags(ListPage.FILES, on) } }, icon = TazIcons.Tag)
            SheetLabel("Type")
            ChipLine {
                FilterChip(selected = query.typeFilter == null, onClick = { viewModel.setTypeFilter(null) }, label = { Text("Any") })
                FileCategory.entries.forEach { category ->
                    FilterChip(selected = query.typeFilter == category, onClick = { viewModel.setTypeFilter(category) }, label = { Text(category.label) })
                }
            }
            SheetLabel("Size")
            ChipLine {
                SizeFilter.entries.forEach { filter ->
                    FilterChip(selected = query.sizeFilter == filter, onClick = { viewModel.setSizeFilter(filter) }, label = { Text(filter.label) })
                }
            }
            SheetLabel("Date added")
            ChipLine {
                DateFilter.entries.forEach { filter ->
                    FilterChip(selected = query.dateFilter == filter, onClick = { viewModel.setDateFilter(filter) }, label = { Text(filter.label) })
                }
            }
            SheetDivider()
            SheetLabel("Sort by")
            FileSort.entries.forEach { sort ->
                SheetChoice(sort.label, query.sort == sort) { scope.launch { viewPrefs.setSort(ListPage.FILES, sort.name) } }
            }
            SheetDivider()
            SheetLayoutChoice(options.grid) { grid -> scope.launch { viewPrefs.setGrid(ListPage.FILES, grid) } }
            SheetDone(onClick = { showOptions = false }) {
                TextButton(onClick = {
                    viewModel.setFavoritesOnly(false)
                    viewModel.setTypeFilter(null)
                    viewModel.setSizeFilter(SizeFilter.ANY)
                    viewModel.setDateFilter(DateFilter.ANY)
                }) { Text("Clear filters") }
            }
        }
    }

    FolderDialogs(
        dialog = folderDialog,
        onDone = { folderDialog = null },
        rootLabel = "Files",
        itemsNoun = "files",
        allFolders = state.allFolders,
        onCreate = viewModel::createFolder,
        onRename = viewModel::renameFolder,
        onMove = viewModel::moveFolder,
        onDelete = viewModel::deleteFolder,
        onCreateFolderNow = viewModel::createFolderNow
    )

    moving?.let { ids ->
        val files = state.files.filter { it.id in ids }
        FolderPickerSheet(
            rootLabel = "Files",
            itemNoun = "file",
            itemCount = ids.size,
            folders = state.allFolders,
            currentFolderIds = files.map { it.folderId }.toSet(),
            onMove = { folderId ->
                val previous = files.associate { it.id to it.folderId }
                viewModel.moveFiles(files, folderId)
                moving = null
                selection = emptySet()
                scope.showUndo(snackbar, "${countLabel(ids.size)} moved to ${folderPathLabel(state.allFolders, folderId, "Files")}") {
                    viewModel.moveBack(previous)
                }
            },
            onCreateFolder = viewModel::createFolderNow,
            onDismiss = { moving = null }
        )
    }

    renaming?.let { file ->
        RenameFileDialog(
            file = file,
            onRename = { name -> viewModel.rename(file, name); renaming = null; selection = emptySet() },
            onDismiss = { renaming = null }
        )
    }

    fileToEdit?.let { file ->
        EditFileDetailsDialog(
            file = file,
            onSave = { name, keywords, description ->
                viewModel.updateDetails(file, name, keywords, description)
                fileToEdit = null
                selection = emptySet()
            },
            onDismiss = { fileToEdit = null }
        )
    }

    tagging?.let { ids ->
        BulkTagSheet(TagTarget.FILE, ids) { added ->
            tagging = null
            if (added) selection = emptySet()
        }
    }
}

private fun countLabel(count: Int) = if (count == 1) "1 file" else "$count files"

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ChipLine(content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) { content() }
}

private val BadgeShape = RoundedCornerShape(12.dp)
private val TileShape = RoundedCornerShape(14.dp)

@Composable
private fun FilesContent(
    state: FilesUiState,
    options: ViewOptions,
    selection: Set<String>,
    viewModel: FilesViewModel,
    onOpenFile: (String) -> Unit,
    onToggle: (String) -> Unit,
    folderActions: FolderActions
) {
    val selecting = selection.isNotEmpty()
    val grid = options.grid
    val counts = rememberFolderCounts(state.folders, state.allFolders, state.itemsByFolder)
    val folderLabel = rememberFolderLabels(state.allFolders, "Files")
    LazyVerticalGrid(
        columns = if (grid) GridCells.Adaptive(104.dp) else GridCells.Fixed(1),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = PageSpacing.edge, end = PageSpacing.edge, top = 4.dp, bottom = 112.dp),
        horizontalArrangement = Arrangement.spacedBy(PageSpacing.gap),
        verticalArrangement = Arrangement.spacedBy(if (grid) PageSpacing.gap else 0.dp)
    ) {
        if (state.folders.isNotEmpty()) {
            folderStrip(
                folders = state.folders,
                enabled = !selecting,
                count = { counts[it.id] ?: 0 },
                actions = folderActions
            )
            if (state.files.isNotEmpty()) gridLabel("label-files", "Files")
        }
        itemsIndexed(
            state.files,
            key = { _, file -> file.id },
            contentType = { _, _ -> if (grid) "file-tile" else "file-row" }
        ) { index, file ->
            val location = if (!state.isBrowsing) folderLabel(file.folderId) else null
            if (grid) {
                FileTile(file, viewModel, file.id in selection, selecting, { onOpenFile(file.id) }, { onToggle(file.id) })
            } else {
                PageRow(
                    place = CardPlace.of(index, state.files.size),
                    selected = file.id in selection,
                    selecting = selecting,
                    onOpen = { onOpenFile(file.id) },
                    onToggle = { onToggle(file.id) },
                    leading = { FilePreview(file, viewModel, 40.dp, BadgeShape) }
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        RowTitle(file.displayName)
                        val typeLabel = extensionOf(file.displayName).uppercase().ifEmpty { "FILE" }
                        RowDetail(AnnotatedString(listOfNotNull("$typeLabel  ·  ${formatFileSize(file.sizeBytes)}", location).joinToString("  ·  ")))
                        if (options.showTags) TagChipLine(state.tags[file.id].orEmpty(), modifier = Modifier.padding(top = 6.dp))
                    }
                    if (file.isFavorite) RowStatusIcon(TazIcons.StarFilled, "Favorite")
                }
            }
        }
    }
}

/** An image preview, or the icon of the file's type on a soft background. */
@Composable
private fun FilePreview(file: FileEntity, viewModel: FilesViewModel, size: Dp?, shape: RoundedCornerShape, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val px = with(density) { (size ?: 120.dp).roundToPx() }
    val bitmap by produceState<ImageBitmap?>(FileThumbnails.cached(file, px), file.id, file.updatedAt, px) {
        if (value == null) value = viewModel.thumbnail(file, px)
    }
    val sized = if (size != null) modifier.size(size) else modifier
    Box(
        modifier = sized.clip(shape).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        val image = bitmap
        if (image != null) {
            Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(
                imageVector = if (file.isLocked) TazIcons.Lock else fileIconFor(file.mimeType, file.displayName),
                contentDescription = null,
                modifier = Modifier.size(if (size != null && size < 60.dp) 20.dp else 30.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** A file in the grid: a square preview with its name below. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LazyGridItemScope.FileTile(
    file: FileEntity,
    viewModel: FilesViewModel,
    selected: Boolean,
    selecting: Boolean,
    onOpen: () -> Unit,
    onToggle: () -> Unit
) {
    val shape = TileShape
    Column(
        modifier = Modifier
            .animateItem()
            .clip(shape)
            .combinedClickable(
                onClick = { if (selecting) onToggle() else onOpen() },
                onLongClick = onToggle,
                onLongClickLabel = if (selected) "Deselect" else "Select",
                role = if (selecting) Role.Checkbox else Role.Button
            )
            .semantics { if (selecting) stateDescription = if (selected) "Selected" else "Not selected" }
            .padding(bottom = 6.dp)
    ) {
        Box {
            FilePreview(
                file,
                viewModel,
                size = null,
                shape = shape,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
            )
            if (selecting) {
                SelectionMark(selected, Modifier.align(Alignment.TopEnd).padding(6.dp))
            } else if (file.isFavorite) {
                Icon(
                    TazIcons.StarFilled,
                    contentDescription = "Favorite",
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(16.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
        Text(
            text = file.displayName,
            modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall
        )
    }
}
