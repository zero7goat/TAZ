package com.zero7goat.taz.features.notes.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zero7goat.taz.core.database.FolderTree
import com.zero7goat.taz.core.settings.ItemSort
import com.zero7goat.taz.core.settings.ListPage
import com.zero7goat.taz.core.settings.ViewOptions
import com.zero7goat.taz.core.settings.ViewPrefs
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
import com.zero7goat.taz.core.ui.NewButton
import com.zero7goat.taz.core.ui.PageOptionsSheet
import com.zero7goat.taz.core.ui.PageContent
import com.zero7goat.taz.core.ui.PageRow
import com.zero7goat.taz.core.ui.PageSearchBar
import com.zero7goat.taz.core.ui.PageSpacing
import com.zero7goat.taz.core.ui.PageTopBar
import com.zero7goat.taz.core.ui.RowBadge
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
import com.zero7goat.taz.core.ui.TazIcons
import com.zero7goat.taz.core.ui.folderStrip
import com.zero7goat.taz.core.ui.ListDates
import com.zero7goat.taz.core.ui.RowMeta
import com.zero7goat.taz.core.ui.folderPathLabel
import com.zero7goat.taz.core.ui.gridLabel
import com.zero7goat.taz.core.ui.keepVisible
import com.zero7goat.taz.core.ui.rememberSelection
import com.zero7goat.taz.core.ui.replaceAllText
import com.zero7goat.taz.core.ui.showUndo
import com.zero7goat.taz.features.notes.data.NoteEntity
import com.zero7goat.taz.features.notes.domain.NoteSearch
import com.zero7goat.taz.features.notes.domain.NoteChecklist
import com.zero7goat.taz.features.tags.BulkTagSheet
import java.util.UUID
import kotlinx.coroutines.launch

/**
 * The notes page: title, search, folder cards, then the notes as a list or a grid of coloured
 * cards. Tap a note to open it, long-press to select several (actions appear at the bottom).
 * Everything else (sort, view, favourites filter) is in Sort and view, behind the search bar.
 */
@Composable
fun NotesScreen(onOpenNote: (String) -> Unit, modifier: Modifier = Modifier) {
    val appContext = LocalContext.current.applicationContext
    val viewModel: NotesViewModel = viewModel(factory = NotesViewModel.factory(appContext))
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val viewPrefs = remember(appContext) { ViewPrefs(appContext) }
    val optionsFlow = remember(viewPrefs) { viewPrefs.options(ListPage.NOTES) }
    val options by optionsFlow.collectAsStateWithLifecycle(viewPrefs.lastKnown(ListPage.NOTES))
    val sort = ItemSort.fromKey(options.sort, ItemSort.RECENT)
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current

    val searchState = rememberTextFieldState()
    LaunchedEffect(searchState) {
        snapshotFlow { searchState.text.toString() }.collect { viewModel.onQueryChange(it) }
    }

    var selection by rememberSelection()
    var moving by remember { mutableStateOf<Set<String>?>(null) }
    var tagging by remember { mutableStateOf<Set<String>?>(null) }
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

    val notes = remember(state.notes, sort) { sortNotes(state.notes, sort) }
    val visibleIds = remember(notes) { notes.map { it.id } }
    LaunchedEffect(visibleIds) { selection = selection.keepVisible(visibleIds) }
    val selecting = selection.isNotEmpty()
    val selectedNotes = remember(notes, selection) { notes.filter { it.id in selection } }
    val inFolder = state.isBrowsing && state.currentFolder != null

    BackHandler(enabled = selecting) { selection = emptySet() }
    BackHandler(enabled = !selecting && inFolder) {
        viewModel.openFolder(state.path.getOrNull(state.path.size - 2)?.id)
    }
    // Back with a search or filter on clears it first, instead of leaving the app.
    BackHandler(enabled = !selecting && !state.isBrowsing) {
        searchState.replaceAllText("")
        viewModel.setFavoritesOnly(false)
        viewModel.setArchiveOnly(false)
    }

    // Opening a folder also clears any search or filter, so the folder's contents are shown.
    val openFolder: (String?) -> Unit = { folderId ->
        searchState.replaceAllText("")
        viewModel.setFavoritesOnly(false)
        viewModel.setArchiveOnly(false)
        viewModel.openFolder(folderId)
    }
    val toggle: (String) -> Unit = { id -> selection = if (id in selection) selection - id else selection + id }
    val trash: (Set<String>) -> Unit = { ids ->
        viewModel.deleteNotes(ids)
        selection = emptySet()
        scope.showUndo(snackbar, "${countLabel(ids.size, "note")} moved to trash") { viewModel.restoreNotes(ids) }
    }
    val archive: (Set<String>, Boolean) -> Unit = { ids, archived ->
        viewModel.setArchived(ids, archived)
        selection = emptySet()
        val done = if (archived) "archived" else "moved back to Notes"
        scope.showUndo(snackbar, "${countLabel(ids.size, "note")} $done") { viewModel.setArchived(ids, !archived) }
    }

    val archivedFromEditor by viewModel.archivedFromEditor.collectAsStateWithLifecycle()
    LaunchedEffect(archivedFromEditor) {
        val id = archivedFromEditor ?: return@LaunchedEffect
        viewModel.clearArchivedFromEditor()
        scope.showUndo(snackbar, "Note archived") { viewModel.setArchived(listOf(id), false) }
    }

    Box(modifier = modifier) {
        Column(modifier = Modifier.fillMaxSize()) {
            PageTopBar(
                title = "Notes",
                subtitle = state.itemsByFolder.values.sum().takeIf { it > 0 }?.let { countLabel(it, "note") },
                path = if (state.isBrowsing) state.path else emptyList(),
                onNavigate = openFolder,
                menu = emptyList(),
                selectedCount = selection.size,
                allSelected = selection.size == visibleIds.size,
                onClearSelection = { selection = emptySet() },
                onToggleSelectAll = {
                    selection = if (selection.size == visibleIds.size) emptySet() else visibleIds.toSet()
                }
            )
            PageSearchBar(
                state = searchState,
                hint = if (inFolder) "Search all notes" else "Search notes",
                filtersActive = state.favoritesOnly || state.archiveOnly,
                onOpenOptions = { showOptions = true }
            )
            ActiveFilterRow(
                listOfNotNull(
                    if (state.archiveOnly) ActiveFilter("Archived") { viewModel.setArchiveOnly(false) } else null,
                    if (state.favoritesOnly) ActiveFilter("Favorites") { viewModel.setFavoritesOnly(false) } else null
                )
            )
            Spacer(Modifier.height(4.dp))

            PageContent(
                targetState = ContentKey(state.isLoading, state.currentFolder?.id, state.isBrowsing),
                modifier = Modifier.weight(1f),
                resetKey = state.currentFolder?.id
            ) { key ->
                FolderLockGate(state.allFolders, if (state.isBrowsing) state.currentFolder?.id else null) {
                when {
                    key.loading -> Box(Modifier.fillMaxSize())
                    notes.isEmpty() && state.folders.isEmpty() -> Box(
                        modifier = Modifier.fillMaxSize().padding(bottom = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        when {
                            state.archiveOnly && state.archivedCount == 0 -> EmptyState(
                                icon = TazIcons.Archive,
                                title = "No archived notes",
                                message = "Archive notes you want to keep but don't need every day. Long-press notes, then More → Archive.",
                                actionLabel = "Back to notes",
                                onAction = { viewModel.setArchiveOnly(false) }
                            )
                            !state.isBrowsing -> EmptyState(
                                icon = TazIcons.Search,
                                title = "No matching notes",
                                message = "Try other words, or turn off the Favorites filter.",
                                actionLabel = "Clear search",
                                onAction = { searchState.replaceAllText(""); viewModel.setFavoritesOnly(false); viewModel.setArchiveOnly(false) }
                            )
                            state.currentFolder != null -> EmptyState(
                                icon = TazIcons.Folder,
                                title = "This folder is empty",
                                message = "Write a note here, or add a subfolder with New.",
                                actionLabel = "New note",
                                onAction = { onOpenNote(UUID.randomUUID().toString()) }
                            )
                            state.archivedCount > 0 -> EmptyState(
                                icon = TazIcons.Archive,
                                title = "No notes here",
                                message = "${countLabel(state.archivedCount, "note")} ${if (state.archivedCount == 1) "is" else "are"} in the archive.",
                                actionLabel = "Show archive",
                                onAction = { viewModel.setArchiveOnly(true) }
                            )
                            else -> EmptyState(
                                icon = TazIcons.Notes,
                                title = "Write your first note",
                                message = "Ideas, lists and drafts. Everything stays on this device.",
                                actionLabel = "New note",
                                onAction = { onOpenNote(UUID.randomUUID().toString()) }
                            )
                        }
                    }
                    else -> NotesContent(
                        state = state,
                        notes = notes,
                        groupByDate = sort == ItemSort.RECENT,
                        options = options,
                        selection = selection,
                        onOpenNote = onOpenNote,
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
            visible = !selecting && !state.archiveOnly,
            modifier = Modifier.align(Alignment.BottomEnd).padding(PageSpacing.edge),
            enter = scaleIn(tween(150)) + fadeIn(tween(150)),
            exit = scaleOut(tween(100)) + fadeOut(tween(100))
        ) {
            NewButton(
                itemLabel = "New note",
                itemIcon = TazIcons.Notes,
                onNewItem = { onOpenNote(UUID.randomUUID().toString()) },
                folderLocation = folderPathLabel(state.allFolders, state.currentFolder?.id, "Notes"),
                onNewFolder = if (state.isBrowsing) {
                    { folderDialog = FolderDialog.Create(state.currentFolder?.id) }
                } else {
                    null
                }
            )
        }
        SelectionBottomBar(
            visible = selecting,
            modifier = Modifier.align(Alignment.BottomCenter),
            actions = listOf(
                BarAction("Move", TazIcons.FolderMove) { moving = selection },
                if (selectedNotes.all { it.isPinned }) {
                    BarAction("Unpin", TazIcons.Pin) { viewModel.setPinned(selection, false) }
                } else {
                    BarAction("Pin", TazIcons.Pin) { viewModel.setPinned(selection, true) }
                },
                BarAction("Trash", TazIcons.Trash) { trash(selection) }
            ),
            more = listOf(
                if (selectedNotes.all { it.isFavorite }) {
                    SelectionAction("Remove from favorites") { viewModel.setFavorite(selection, false) }
                } else {
                    SelectionAction("Add to favorites") { viewModel.setFavorite(selection, true) }
                },
                if (state.archiveOnly) {
                    SelectionAction("Unarchive") { archive(selection, false) }
                } else {
                    SelectionAction("Archive") { archive(selection, true) }
                },
                SelectionAction("Add tags") { tagging = selection }
            )
        )
    }

    FolderDialogs(
        dialog = folderDialog,
        onDone = { folderDialog = null },
        rootLabel = "Notes",
        itemsNoun = "notes",
        allFolders = state.allFolders,
        onCreate = viewModel::createFolder,
        onRename = viewModel::renameFolder,
        onMove = viewModel::moveFolder,
        onDelete = viewModel::deleteFolder,
        onCreateFolderNow = viewModel::createFolderNow
    )

    moving?.let { ids ->
        FolderPickerSheet(
            rootLabel = "Notes",
            itemNoun = "note",
            itemCount = ids.size,
            folders = state.allFolders,
            currentFolderIds = notes.filter { it.id in ids }.map { it.folderId }.toSet(),
            onMove = { folderId ->
                val previous = notes.filter { it.id in ids }.associate { it.id to it.folderId }
                viewModel.moveNotes(ids, folderId)
                moving = null
                selection = emptySet()
                scope.showUndo(snackbar, "${countLabel(ids.size, "note")} moved to ${folderPathLabel(state.allFolders, folderId, "Notes")}") {
                    viewModel.moveBack(previous)
                }
            },
            onCreateFolder = viewModel::createFolderNow,
            onDismiss = { moving = null }
        )
    }

    tagging?.let { ids ->
        BulkTagSheet(TagTarget.NOTE, ids) { added ->
            tagging = null
            if (added) selection = emptySet()
        }
    }

    if (showOptions) {
        PageOptionsSheet(onDismiss = { showOptions = false }) {
            SheetLabel("Show")
            SheetSwitch("Favorites only", state.favoritesOnly, viewModel::setFavoritesOnly, icon = TazIcons.Star)
            SheetSwitch(
                if (state.archivedCount > 0) "Archived notes (${state.archivedCount})" else "Archived notes",
                state.archiveOnly,
                viewModel::setArchiveOnly,
                icon = TazIcons.Archive
            )
            SheetSwitch("Tags in the list", options.showTags, { on -> scope.launch { viewPrefs.setShowTags(ListPage.NOTES, on) } }, icon = TazIcons.Tag)
            SheetDivider()
            SheetLabel("Sort by")
            ItemSort.entries.forEach { option ->
                SheetChoice(option.label, option == sort) { scope.launch { viewPrefs.setSort(ListPage.NOTES, option.key) } }
            }
            SheetDivider()
            SheetLayoutChoice(options.grid) { grid -> scope.launch { viewPrefs.setGrid(ListPage.NOTES, grid) } }
            SheetDone(onClick = { showOptions = false })
        }
    }
}

/** What the content area is showing; a change of key cross-fades the list. */
private data class ContentKey(val loading: Boolean, val folderId: String?, val browsing: Boolean)

private fun sortNotes(notes: List<NoteEntity>, sort: ItemSort): List<NoteEntity> = when (sort) {
    ItemSort.RECENT -> notes.sortedByDescending { it.updatedAt }
    ItemSort.NAME -> notes.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title.ifBlank { "￿" } })
    ItemSort.CREATED -> notes.sortedByDescending { it.createdAt }
}

internal fun countLabel(count: Int, noun: String) = if (count == 1) "1 $noun" else "$count ${noun}s"

@Composable
private fun NotesContent(
    state: NotesUiState,
    notes: List<NoteEntity>,
    groupByDate: Boolean,
    options: ViewOptions,
    selection: Set<String>,
    onOpenNote: (String) -> Unit,
    onToggle: (String) -> Unit,
    folderActions: FolderActions
) {
    val pinned = notes.filter { it.isPinned }
    val others = notes.filterNot { it.isPinned }
    val selecting = selection.isNotEmpty()
    val grid = options.grid
    val now = remember(notes) { System.currentTimeMillis() }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = PageSpacing.edge - 4.dp, end = PageSpacing.edge - 4.dp, bottom = 112.dp),
        horizontalArrangement = Arrangement.spacedBy(PageSpacing.gap),
        verticalArrangement = Arrangement.spacedBy(if (grid) PageSpacing.gap else 2.dp)
    ) {
        if (state.folders.isNotEmpty()) {
            folderStrip(
                folders = state.folders,
                enabled = !selecting,
                count = { FolderTree.entryCount(state.allFolders, it.id, state.itemsByFolder) },
                actions = folderActions
            )
        }
        // Newest first: group by day ("Today", "Yesterday"...). Other orders keep one list.
        val sections = buildList {
            add("Pinned" to pinned)
            if (groupByDate) {
                others.groupBy { ListDates.section(it.updatedAt, now) }.forEach { add(it.key to it.value) }
            } else {
                add((if (pinned.isEmpty()) "Notes" else "Others") to others)
            }
        }
        sections.forEach { (label, list) ->
            if (list.isEmpty()) return@forEach
            if (groupByDate || pinned.isNotEmpty() || state.folders.isNotEmpty()) gridLabel("label-$label", label)
            noteItems(list, grid, state, options.showTags, selection, selecting, now, onOpenNote, onToggle)
        }
    }
}

private fun LazyGridScope.noteItems(
    notes: List<NoteEntity>,
    grid: Boolean,
    state: NotesUiState,
    showTags: Boolean,
    selection: Set<String>,
    selecting: Boolean,
    now: Long,
    onOpenNote: (String) -> Unit,
    onToggle: (String) -> Unit
) {
    items(
        notes,
        key = { it.id },
        span = { if (grid) GridItemSpan(1) else GridItemSpan(maxLineSpan) },
        contentType = { if (grid) "note-card" else "note-row" }
    ) { note ->
        val selected = note.id in selection
        if (grid) {
            NoteCard(note, state, showTags, selected, selecting, { onOpenNote(note.id) }, { onToggle(note.id) })
        } else {
            NoteRow(note, state, showTags, selected, selecting, now, { onOpenNote(note.id) }, { onToggle(note.id) })
        }
    }
}

@Composable
private fun LazyGridItemScope.NoteRow(
    note: NoteEntity,
    state: NotesUiState,
    showTags: Boolean,
    selected: Boolean,
    selecting: Boolean,
    now: Long,
    onOpen: () -> Unit,
    onToggle: () -> Unit
) {
    val snippet = remember(note.description, note.body, state.query, note.isLocked) {
        if (note.isLocked) "Locked note" else NoteSearch.snippet(note.description, note.body, state.query)
    }
    // A note with checkboxes shows how many are ticked. A locked note shows nothing of its text.
    val checklist = remember(note.body, note.isLocked) { if (note.isLocked) null else NoteChecklist.progress(note.body) }
    val accent = noteColor(note.colorIndex)
    PageRow(
        selected = selected,
        selecting = selecting,
        onOpen = onOpen,
        onToggle = onToggle,
        leading = {
            if (accent != null) {
                RowBadge(container = accent.copy(alpha = 0.32f), content = MaterialTheme.colorScheme.onSurface, icon = TazIcons.Notes)
            } else {
                RowBadge(container = MaterialTheme.colorScheme.surfaceContainerHigh, content = MaterialTheme.colorScheme.onSurfaceVariant, icon = TazIcons.Notes)
            }
        }
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = note.title.ifBlank { "Untitled" },
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium
            )
            val secondary = if (!state.isBrowsing) {
                listOfNotNull(checklist?.label, snippet?.takeIf { it.isNotBlank() }, folderPathLabel(state.allFolders, note.folderId, "Notes")).joinToString("  ·  ")
            } else {
                listOfNotNull(checklist?.label, snippet?.takeIf { it.isNotBlank() }).joinToString("  ·  ")
            }
            if (!secondary.isNullOrEmpty()) {
                Text(
                    text = highlighted(secondary, state.query),
                    modifier = Modifier.padding(top = 2.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            if (showTags) TagChipLine(state.tags[note.id].orEmpty(), modifier = Modifier.padding(top = 6.dp))
        }
        if (note.isPinned) RowStatusIcon(TazIcons.PinFilled, "Pinned")
        if (note.isFavorite) RowStatusIcon(TazIcons.StarFilled, "Favorite")
        if (!selecting) RowMeta(ListDates.short(note.updatedAt, now), Modifier.align(Alignment.Top).padding(top = 2.dp))
    }
}

/** A note as a card in the grid: its colour, title and the first lines of text. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LazyGridItemScope.NoteCard(
    note: NoteEntity,
    state: NotesUiState,
    showTags: Boolean,
    selected: Boolean,
    selecting: Boolean,
    onOpen: () -> Unit,
    onToggle: () -> Unit
) {
    val snippet = remember(note.description, note.body, state.query, note.isLocked) {
        if (note.isLocked) "Locked note" else NoteSearch.snippet(note.description, note.body, state.query)
    }
    // A note with checkboxes shows how many are ticked. A locked note shows nothing of its text.
    val checklist = remember(note.body, note.isLocked) { if (note.isLocked) null else NoteChecklist.progress(note.body) }
    val shape = RoundedCornerShape(PageSpacing.cardRadius)
    val background = noteTint(note.colorIndex) ?: MaterialTheme.colorScheme.surfaceContainerLow
    Box(
        modifier = Modifier
            .animateItem()
            .fillMaxWidth()
            .heightIn(min = 120.dp)
            .clip(shape)
            .background(background)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                shape = shape
            )
            .combinedClickable(
                onClick = { if (selecting) onToggle() else onOpen() },
                onLongClick = onToggle,
                onLongClickLabel = if (selected) "Deselect" else "Select",
                role = if (selecting) Role.Checkbox else Role.Button
            )
            .semantics { if (selecting) stateDescription = if (selected) "Selected" else "Not selected" }
            .padding(14.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    text = note.title.ifBlank { "Untitled" },
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall
                )
                if (selecting) {
                    SelectionMark(selected, Modifier.padding(start = 6.dp))
                } else {
                    if (note.isPinned) Icon(TazIcons.PinFilled, "Pinned", Modifier.padding(start = 6.dp).size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (note.isFavorite) Icon(TazIcons.StarFilled, "Favorite", Modifier.padding(start = 4.dp).size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (!snippet.isNullOrEmpty()) {
                Text(
                    text = highlighted(snippet, state.query),
                    modifier = Modifier.padding(top = 6.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (checklist != null) {
                Text(
                    text = checklist.label,
                    modifier = Modifier.padding(top = 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium
                )
            }
            if (!state.isBrowsing) {
                Text(
                    text = folderPathLabel(state.allFolders, note.folderId, "Notes"),
                    modifier = Modifier.padding(top = 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            if (showTags) TagChipLine(state.tags[note.id].orEmpty(), modifier = Modifier.padding(top = 8.dp))
        }
    }
}

/** [text] with the words of [query] in bold. */
private fun highlighted(text: String, query: String): AnnotatedString =
    buildAnnotatedString {
        append(text)
        NoteSearch.highlightRanges(text, query).forEach { range ->
            addStyle(SpanStyle(fontWeight = FontWeight.Bold), range.first, range.last + 1)
        }
    }
