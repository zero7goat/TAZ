package com.zero7goat.taz.features.passwords.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zero7goat.taz.core.settings.ItemSort
import com.zero7goat.taz.core.settings.ListPage
import com.zero7goat.taz.core.settings.ViewOptions
import com.zero7goat.taz.core.settings.ViewPrefs
import com.zero7goat.taz.core.tags.TagTarget
import com.zero7goat.taz.core.ui.ItemLooks
import com.zero7goat.taz.core.ui.lookColors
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
import com.zero7goat.taz.core.security.ClipboardGuard
import com.zero7goat.taz.core.ui.NewButton
import com.zero7goat.taz.core.ui.PageMenuItem
import com.zero7goat.taz.core.ui.PageOptionsSheet
import com.zero7goat.taz.core.ui.PageContent
import com.zero7goat.taz.core.ui.PageRow
import com.zero7goat.taz.core.ui.PageSearch
import com.zero7goat.taz.core.ui.CardPlace
import com.zero7goat.taz.core.ui.RowDetail
import com.zero7goat.taz.core.ui.RowTitle
import com.zero7goat.taz.core.ui.rememberFolderCounts
import com.zero7goat.taz.core.ui.rememberFolderLabels
import com.zero7goat.taz.core.ui.PageSpacing
import com.zero7goat.taz.core.ui.PageTopBar
import com.zero7goat.taz.core.ui.RowBadge
import com.zero7goat.taz.core.ui.RowStatusIcon
import com.zero7goat.taz.core.ui.SelectionAction
import com.zero7goat.taz.core.ui.SelectionBottomBar
import com.zero7goat.taz.core.ui.SheetChoice
import com.zero7goat.taz.core.ui.SheetDivider
import com.zero7goat.taz.core.ui.SheetDone
import com.zero7goat.taz.core.ui.SheetLabel
import com.zero7goat.taz.core.ui.SheetSwitch
import com.zero7goat.taz.core.ui.TagChipLine
import com.zero7goat.taz.core.ui.TazIcons
import com.zero7goat.taz.core.ui.softBadge
import com.zero7goat.taz.core.ui.folderStrip
import com.zero7goat.taz.core.ui.folderPathLabel
import com.zero7goat.taz.core.ui.gridLabel
import com.zero7goat.taz.core.ui.keepVisible
import com.zero7goat.taz.core.ui.rememberSelection
import com.zero7goat.taz.core.ui.replaceAllText
import com.zero7goat.taz.core.ui.showUndo
import com.zero7goat.taz.features.passwords.domain.Categories
import com.zero7goat.taz.features.passwords.domain.CredentialListItem
import com.zero7goat.taz.features.tags.BulkTagSheet
import java.util.UUID
import kotlinx.coroutines.launch

/**
 * The saved logins: title, search, folder cards, then the logins (service name and username).
 * Password health, the generator and two-factor codes live in the ⋯ menu so the page stays calm;
 * favourites, category and sort are in Sort and view.
 */
@Composable
fun PasswordsScreen(
    onOpenCredential: (String) -> Unit,
    onOpenHealth: () -> Unit,
    onOpenCodes: () -> Unit,
    modifier: Modifier = Modifier
) {
    val appContext = LocalContext.current.applicationContext
    val viewModel: PasswordsViewModel = viewModel(factory = PasswordsViewModel.factory(appContext))
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val viewPrefs = remember(appContext) { ViewPrefs(appContext) }
    val optionsFlow = remember(viewPrefs) { viewPrefs.options(ListPage.PASSWORDS) }
    val options by optionsFlow.collectAsStateWithLifecycle(viewPrefs.lastKnown(ListPage.PASSWORDS))
    val sort = ItemSort.fromKey(options.sort, ItemSort.NAME)
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current

    val searchState = rememberTextFieldState()
    val searchOpen = rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(searchState) {
        snapshotFlow { searchState.text.toString() }.collect { viewModel.onQueryChange(it) }
    }

    var selection by rememberSelection()
    var moving by remember { mutableStateOf<Set<String>?>(null) }
    var tagging by remember { mutableStateOf<Set<String>?>(null) }
    var renaming by remember { mutableStateOf<Pair<String, String>?>(null) }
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
    var showGenerator by remember { mutableStateOf(false) }

    val items = remember(state.items, sort) { sortLogins(state.items, sort) }
    val visibleIds = remember(items) { items.map { it.id } }
    LaunchedEffect(visibleIds) { selection = selection.keepVisible(visibleIds) }
    val selecting = selection.isNotEmpty()
    val selectedItems = remember(items, selection) { items.filter { it.id in selection } }
    val inFolder = state.isBrowsing && state.currentFolder != null
    val activeCategory = state.categoryFilter?.let { Categories.resolve(it, state.categories) }

    BackHandler(enabled = selecting) { selection = emptySet() }
    BackHandler(enabled = !selecting && inFolder) {
        viewModel.openFolder(state.path.getOrNull(state.path.size - 2)?.id)
    }
    // Back with a search or filter on clears it first, instead of leaving the app.
    BackHandler(enabled = !selecting && !state.isBrowsing) {
        searchOpen.value = false
        searchState.replaceAllText("")
        viewModel.setFavoritesOnly(false)
        viewModel.setCategoryFilter(null)
    }

    val openFolder: (String?) -> Unit = { folderId ->
        searchOpen.value = false
        searchState.replaceAllText("")
        viewModel.setFavoritesOnly(false)
        viewModel.setCategoryFilter(null)
        viewModel.openFolder(folderId)
    }
    val toggle: (String) -> Unit = { id -> selection = if (id in selection) selection - id else selection + id }
    val trash: (Set<String>) -> Unit = { ids ->
        viewModel.deleteCredentials(ids)
        selection = emptySet()
        scope.showUndo(snackbar, "${countLabel(ids.size)} moved to trash") { viewModel.restoreCredentials(ids) }
    }

    // Long-press one login, then copy its username or password without opening it. A login with
    // its own lock must be opened first; the copy is cleared from the clipboard as usual.
    fun copyActions(item: CredentialListItem?): List<SelectionAction> {
        if (item == null) return emptyList()
        fun copy(password: Boolean) {
            selection = emptySet()
            if (item.isLocked) {
                scope.launch { snackbar?.showSnackbar("Open this login to copy from it") }
                return
            }
            scope.launch {
                val value = viewModel.secretFor(item.id, password)
                val what = if (password) "Password" else "Username"
                if (value.isNullOrEmpty()) {
                    snackbar?.showSnackbar("$what is empty")
                } else {
                    ClipboardGuard.copySensitive(appContext, value)
                    snackbar?.showSnackbar("$what copied")
                }
            }
        }
        return listOf(
            SelectionAction("Copy username") { copy(password = false) },
            SelectionAction("Copy password") { copy(password = true) }
        )
    }

    Box(modifier = modifier) {
        Column(modifier = Modifier.fillMaxSize()) {
            PageTopBar(
                title = "Passwords",
                subtitle = state.itemsByFolder.values.sum().takeIf { it > 0 }?.let { if (it == 1) "1 item" else "$it items" },
                path = if (state.isBrowsing) state.path else emptyList(),
                onNavigate = openFolder,
                search = PageSearch(
                    state = searchState,
                    open = searchOpen,
                    hint = "Search names, usernames, sites",
                    filtersActive = state.favoritesOnly || activeCategory != null,
                    onOpenOptions = { showOptions = true }
                ),
                menu = listOf(
                    PageMenuItem("Password health", TazIcons.Shield, onOpenHealth),
                    PageMenuItem("Password generator", TazIcons.Key) { showGenerator = true },
                    PageMenuItem("Two-factor codes", TazIcons.Timer, onOpenCodes)
                ),
                selectedCount = selection.size,
                allSelected = selection.size == visibleIds.size,
                onClearSelection = { selection = emptySet() },
                onToggleSelectAll = {
                    selection = if (selection.size == visibleIds.size) emptySet() else visibleIds.toSet()
                }
            )
            ActiveFilterRow(
                buildList {
                    if (state.favoritesOnly) add(ActiveFilter("Favorites") { viewModel.setFavoritesOnly(false) })
                    if (activeCategory != null) add(ActiveFilter(activeCategory.name) { viewModel.setCategoryFilter(null) })
                }
            )
            Spacer(Modifier.height(4.dp))

            PageContent(
                targetState = Triple(state.isLoading, state.currentFolder?.id, state.isBrowsing),
                modifier = Modifier.weight(1f),
                resetKey = state.currentFolder?.id
            ) { (loading, _, _) ->
                FolderLockGate(state.allFolders, if (state.isBrowsing) state.currentFolder?.id else null) {
                when {
                    loading -> Box(Modifier.fillMaxSize())
                    items.isEmpty() && state.folders.isEmpty() -> Box(
                        modifier = Modifier.fillMaxSize().padding(bottom = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        when {
                            !state.isBrowsing -> EmptyState(
                                icon = TazIcons.Search,
                                title = "No matching logins",
                                message = "Search looks at names, usernames, websites and tags. Try another word, or turn off the filters.",
                                actionLabel = "Clear search",
                                onAction = { searchState.replaceAllText(""); viewModel.setFavoritesOnly(false); viewModel.setCategoryFilter(null) }
                            )
                            state.currentFolder != null -> EmptyState(
                                icon = TazIcons.Folder,
                                title = "This folder is empty",
                                message = "Add a login here, or a subfolder with New.",
                                actionLabel = "New login",
                                onAction = { onOpenCredential(UUID.randomUUID().toString()) }
                            )
                            else -> EmptyState(
                                icon = TazIcons.Lock,
                                title = "Add your first login",
                                message = "Logins are encrypted and never leave this device.",
                                actionLabel = "New login",
                                onAction = { onOpenCredential(UUID.randomUUID().toString()) }
                            )
                        }
                    }
                    else -> {
                        val counts = rememberFolderCounts(state.folders, state.allFolders, state.itemsByFolder)
                        val folderLabel = rememberFolderLabels(state.allFolders, "Passwords")
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(1),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = PageSpacing.edge, end = PageSpacing.edge, top = 4.dp, bottom = 112.dp)
                        ) {
                            if (state.folders.isNotEmpty()) {
                                folderStrip(
                                    folders = state.folders,
                                    enabled = !selecting,
                                    count = { counts[it.id] ?: 0 },
                                    actions = FolderActions(
                                        onOpen = { openFolder(it.id) },
                                        onNewSubfolder = { folderDialog = FolderDialog.Create(it.id) },
                                        onRename = { folderDialog = FolderDialog.Rename(it) },
                                        onMove = { folderDialog = FolderDialog.Move(it) },
                                        onDelete = { folder -> folderLock.guard(folder) { folderDialog = FolderDialog.Delete(folder) } },
                                        onToggleLock = if (folderLock.available) folderLock.toggle else null,
                                        onChangeLook = { folderLook = it }
                                    )
                                )
                                if (items.isNotEmpty()) gridLabel("label-logins", "Logins")
                            }
                            itemsIndexed(items, key = { _, item -> item.id }, contentType = { _, _ -> "login" }) { index, item ->
                                val category = remember(item.category, state.categories) { Categories.resolve(item.category, state.categories) }
                                PageRow(
                                    place = CardPlace.of(index, items.size),
                                    selected = item.id in selection,
                                    selecting = selecting,
                                    onOpen = { onOpenCredential(item.id) },
                                    onToggle = { toggle(item.id) },
                                    leading = {
                                        val seed = if (category.key == Categories.LOGIN.key) item.serviceName else category.key
                                        val (container, content) = lookColors(item.color) ?: softBadge(seed)
                                        val picked = ItemLooks.iconVector(item.icon)
                                        when {
                                            picked != null -> RowBadge(container, content, icon = picked)
                                            category.key == Categories.LOGIN.key -> RowBadge(container, content, text = initialOf(item.serviceName))
                                            else -> RowBadge(container, content, icon = category.icon.vector())
                                        }
                                    }
                                ) {
                                    LoginText(
                                        item = item,
                                        categoryName = category.name.takeIf { category.key != Categories.LOGIN.key },
                                        location = if (!state.isBrowsing) folderLabel(item.folderId) else null,
                                        tags = if (options.showTags) state.tags[item.id].orEmpty() else emptyList(),
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (item.isFavorite) RowStatusIcon(TazIcons.StarFilled, "Favorite")
                                }
                            }
                        }
                    }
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
            NewButton(
                itemLabel = "New login",
                itemIcon = TazIcons.Lock,
                onNewItem = { onOpenCredential(UUID.randomUUID().toString()) },
                folderLocation = folderPathLabel(state.allFolders, state.currentFolder?.id, "Passwords"),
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
            actions = listOfNotNull(
                selectedItems.singleOrNull()?.let { login -> BarAction("Rename", TazIcons.Edit) { renaming = login.id to login.serviceName } },
                BarAction("Move", TazIcons.FolderMove) { moving = selection },
                BarAction("Tags", TazIcons.Tag) { tagging = selection },
                BarAction("Trash", TazIcons.Trash) { trash(selection) }
            ),
            more = copyActions(selectedItems.singleOrNull()) + listOf(
                if (selectedItems.all { it.isFavorite }) {
                    SelectionAction("Remove from favorites") { viewModel.setFavorite(selection, false) }
                } else {
                    SelectionAction("Add to favorites") { viewModel.setFavorite(selection, true) }
                }
            )
        )
    }

    if (showGenerator) PasswordGeneratorDialog(onDismiss = { showGenerator = false })

    FolderDialogs(
        dialog = folderDialog,
        onDone = { folderDialog = null },
        rootLabel = "Passwords",
        itemsNoun = "logins",
        allFolders = state.allFolders,
        onCreate = viewModel::createFolder,
        onRename = viewModel::renameFolder,
        onMove = viewModel::moveFolder,
        onDelete = viewModel::deleteFolder,
        onCreateFolderNow = viewModel::createFolderNow
    )

    moving?.let { ids ->
        FolderPickerSheet(
            rootLabel = "Passwords",
            itemNoun = "login",
            itemCount = ids.size,
            folders = state.allFolders,
            currentFolderIds = items.filter { it.id in ids }.map { it.folderId }.toSet(),
            onMove = { folderId ->
                val previous = items.filter { it.id in ids }.associate { it.id to it.folderId }
                viewModel.moveCredentials(ids, folderId)
                moving = null
                selection = emptySet()
                scope.showUndo(snackbar, "${countLabel(ids.size)} moved to ${folderPathLabel(state.allFolders, folderId, "Passwords")}") {
                    viewModel.moveBack(previous)
                }
            },
            onCreateFolder = viewModel::createFolderNow,
            onDismiss = { moving = null }
        )
    }

    renaming?.let { (id, name) ->
        com.zero7goat.taz.core.ui.FolderNameDialog(
            title = "Rename login",
            initialName = name,
            confirmLabel = "Rename",
            fieldLabel = "Name",
            onConfirm = { viewModel.rename(id, it); renaming = null; selection = emptySet() },
            onDismiss = { renaming = null }
        )
    }

    tagging?.let { ids ->
        BulkTagSheet(TagTarget.LOGIN, ids) { added ->
            tagging = null
            if (added) selection = emptySet()
        }
    }

    if (showOptions) {
        PageOptionsSheet(onDismiss = { showOptions = false }) {
            SheetLabel("Show")
            SheetSwitch("Favorites only", state.favoritesOnly, viewModel::setFavoritesOnly, icon = TazIcons.Star)
            SheetSwitch("Tags in the list", options.showTags, { on -> scope.launch { viewPrefs.setShowTags(ListPage.PASSWORDS, on) } }, icon = TazIcons.Tag)
            SheetDivider()
            SheetLabel("Category")
            SheetChoice("All categories", state.categoryFilter == null) { viewModel.setCategoryFilter(null) }
            state.categories.forEach { category ->
                SheetChoice(category.name, category.key == state.categoryFilter) { viewModel.setCategoryFilter(category.key) }
            }
            SheetDivider()
            SheetLabel("Sort by")
            listOf(ItemSort.NAME, ItemSort.RECENT, ItemSort.CREATED).forEach { option ->
                SheetChoice(option.label, option == sort) { scope.launch { viewPrefs.setSort(ListPage.PASSWORDS, option.key) } }
            }
            SheetDone(onClick = { showOptions = false })
        }
    }
}

@Composable
private fun LoginText(
    item: CredentialListItem,
    categoryName: String?,
    location: String?,
    tags: List<com.zero7goat.taz.core.tags.Tag>,
    modifier: Modifier
) {
    Column(modifier = modifier) {
        RowTitle(item.serviceName.ifBlank { "Untitled" })
        val secondary = listOfNotNull(
            if (item.isLocked) "Locked" else item.username.ifEmpty { null } ?: categoryName,
            location
        ).joinToString("  ·  ")
        if (secondary.isNotEmpty()) RowDetail(androidx.compose.ui.text.AnnotatedString(secondary))
        TagChipLine(tags, modifier = Modifier.padding(top = 6.dp))
    }
}

/** The first letter or emoji of a name. Whole characters only: half an emoji shows as a broken box. */
internal fun initialOf(name: String): String {
    val text = name.trim()
    if (text.isEmpty()) return "?"
    return text.substring(0, text.offsetByCodePoints(0, 1)).uppercase()
}

private fun countLabel(count: Int) = if (count == 1) "1 login" else "$count logins"

private fun sortLogins(items: List<CredentialListItem>, sort: ItemSort): List<CredentialListItem> = when (sort) {
    ItemSort.NAME -> items.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.serviceName })
    ItemSort.RECENT -> items.sortedByDescending { it.updatedAt }
    ItemSort.CREATED -> items.sortedByDescending { it.createdAt }
}
