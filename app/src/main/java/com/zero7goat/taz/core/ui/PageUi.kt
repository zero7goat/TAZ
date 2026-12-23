@file:OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)

package com.zero7goat.taz.core.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.MutableState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.imePadding
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zero7goat.taz.core.database.FolderEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The building blocks of the three list pages (Notes, Passwords, Files), so they look and behave
 * the same: a quiet top bar with one ⋯ menu, one search bar, folder cards, calm rows, a single
 * New button, a bottom bar while selecting, and undo instead of "are you sure" dialogs.
 */

/** Spacing used across the list pages. */
object PageSpacing {
    val edge = 16.dp
    val gap = 10.dp
    val cardRadius = 18.dp
}

/** An entry of a page's ⋯ menu. */
class PageMenuItem(val label: String, val icon: ImageVector? = null, val onClick: () -> Unit)

/** The app-wide snackbar, provided by the app shell, so list pages can offer Undo. */
val LocalSnackbar = staticCompositionLocalOf<SnackbarHostState?> { null }

/** Shows [message] with an Undo button; [onUndo] runs if it is pressed. */
fun CoroutineScope.showUndo(host: SnackbarHostState?, message: String, onUndo: () -> Unit) {
    host ?: return
    launch {
        host.currentSnackbarData?.dismiss()
        val result = host.showSnackbar(message, actionLabel = "Undo", duration = SnackbarDuration.Short)
        if (result == SnackbarResult.ActionPerformed) onUndo()
    }
}

/** The search of a list page: its text, the hint, and the button that opens Sort and view. */
class PageSearch(
    val state: TextFieldState,
    /** Whether the field shows in place of the title. The page closes it when a folder is opened. */
    val open: MutableState<Boolean>,
    val hint: String,
    /** A dot on the Sort and view button: some filter is on. */
    val filtersActive: Boolean,
    val onOpenOptions: () -> Unit
)

/**
 * The top of a list page. At the top level: the page title with search, Sort and view, and (if the
 * page has more to offer) a ⋯ menu. Inside a folder: a back arrow and the folder's name; tapping
 * the name lists the folders above it to jump to. Search opens in place of the title. While
 * [selectedCount] is above zero it becomes "3 selected" with Cancel and Select all.
 */
@Composable
fun PageTopBar(
    title: String,
    subtitle: String? = null,
    path: List<FolderEntity>,
    onNavigate: (String?) -> Unit,
    menu: List<PageMenuItem>,
    search: PageSearch,
    selectedCount: Int,
    allSelected: Boolean,
    onClearSelection: () -> Unit,
    onToggleSelectAll: () -> Unit
) {
    // No fade between bar states: a fading-out bar read the new, empty path and crashed on path.last().
    val selecting = selectedCount > 0
    val atRoot = path.isEmpty()
    var searchOpen by search.open
    // Derived, so typing redraws only the field and not this whole bar.
    val hasText by remember(search.state) { derivedStateOf { search.state.text.isNotEmpty() } }
    val searching = !selecting && (searchOpen || hasText)
    // Back closes an open, empty search. With text in it, the page's own Back clears the text first.
    BackHandler(enabled = searching && !hasText) { searchOpen = false }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .padding(start = if (selecting || searching || !atRoot) 4.dp else 20.dp, end = 4.dp, top = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        when {
            selecting -> {
                IconButton(onClick = onClearSelection) { Icon(TazIcons.Close, contentDescription = "Cancel selection") }
                Text(
                    "$selectedCount selected",
                    modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                IconButton(onClick = onToggleSelectAll) {
                    Icon(TazIcons.SelectAll, contentDescription = if (allSelected) "Deselect all" else "Select all")
                }
            }
            searching -> {
                IconButton(onClick = { search.state.replaceAllText(""); searchOpen = false }) {
                    Icon(TazIcons.ArrowBack, contentDescription = "Close search")
                }
                // The keyboard opens only when search was just opened, not on coming back to a search.
                PageSearchField(search.state, search.hint, takeFocus = !hasText, modifier = Modifier.weight(1f))
                OptionsButton(search)
            }
            atRoot -> {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        modifier = Modifier.semantics { heading() },
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    if (!subtitle.isNullOrEmpty()) {
                        Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                IconButton(onClick = { searchOpen = true }) { Icon(TazIcons.Search, contentDescription = search.hint) }
                OptionsButton(search)
                PageMenu(menu)
            }
            else -> {
                IconButton(onClick = { onNavigate(path.getOrNull(path.size - 2)?.id) }) {
                    Icon(TazIcons.ArrowBack, contentDescription = "Back")
                }
                FolderTitle(title, path, onNavigate, Modifier.weight(1f))
                IconButton(onClick = { searchOpen = true }) { Icon(TazIcons.Search, contentDescription = search.hint) }
                OptionsButton(search)
                PageMenu(menu)
            }
        }
    }
}

@Composable
private fun OptionsButton(search: PageSearch) {
    IconButton(onClick = search.onOpenOptions) {
        Box {
            Icon(TazIcons.Sliders, contentDescription = if (search.filtersActive) "Sort and view, filters on" else "Sort and view")
            if (search.filtersActive) {
                Box(Modifier.align(Alignment.TopEnd).size(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
            }
        }
    }
}

/** The text field of a page's search. While it is empty it offers to search the whole app instead. */
@Composable
private fun PageSearchField(state: TextFieldState, hint: String, takeFocus: Boolean, modifier: Modifier) {
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(Unit) { if (takeFocus) runCatching { focus.requestFocus() } }
    val empty by remember(state) { derivedStateOf { state.text.isEmpty() } }
    val openEverything = LocalOpenSearch.current
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface)
            .heightIn(min = 48.dp)
            .padding(start = 18.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.weight(1f)) {
            if (empty) {
                Text(
                    hint, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                state = state,
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                onKeyboardAction = { focusManager.clearFocus() }
            )
        }
        if (!empty) {
            IconButton(onClick = { state.replaceAllText("") }) {
                Icon(TazIcons.Close, contentDescription = "Clear search", modifier = Modifier.size(20.dp))
            }
        } else if (openEverything != null) {
            TextButton(onClick = openEverything) { Text("Everything") }
        }
    }
}

@Composable
private fun FolderTitle(rootLabel: String, path: List<FolderEntity>, onNavigate: (String?) -> Unit, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClickLabel = "Show folder path") { open = true }
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f, fill = false)) {
                Text(
                    text = path.lastOrNull()?.name ?: rootLabel,
                    modifier = Modifier.semantics { heading() },
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold)
                )
                Text(
                    text = (listOf(rootLabel) + path.dropLast(1).map { it.name }).joinToString(" / "),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Icon(
                TazIcons.ChevronDown,
                contentDescription = null,
                modifier = Modifier.padding(start = 4.dp).size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        TazMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(rootLabel) },
                leadingIcon = { Icon(TazIcons.Folder, contentDescription = null) },
                onClick = { open = false; onNavigate(null) }
            )
            path.dropLast(1).forEachIndexed { index, folder ->
                DropdownMenuItem(
                    text = { Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(TazIcons.Folder, contentDescription = null) },
                    modifier = Modifier.padding(start = (12 * (index + 1)).dp),
                    onClick = { open = false; onNavigate(folder.id) }
                )
            }
        }
    }
}

/** The ⋯ button, on pages that have more to offer. */
@Composable
private fun PageMenu(all: List<PageMenuItem>) {
    if (all.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(TazIcons.More, contentDescription = "More options") }
        TazMenu(expanded = open, onDismissRequest = { open = false }) {
            all.forEach { item ->
                DropdownMenuItem(
                    text = { Text(item.label) },
                    leadingIcon = item.icon?.let { icon -> { Icon(icon, contentDescription = null) } },
                    onClick = { open = false; item.onClick() }
                )
            }
        }
    }
}

/** A filter that is on, shown as a chip that turns it off. */
class ActiveFilter(val label: String, val onClear: () -> Unit)

/** The filters that are on, if any. Nothing is shown when no filter is on. */
@Composable
fun ActiveFilterRow(filters: List<ActiveFilter>) {
    AnimatedVisibility(
        visible = filters.isNotEmpty(),
        enter = expandVertically(tween(150)) + fadeIn(tween(150)),
        exit = shrinkVertically(tween(120)) + fadeOut(tween(100))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = PageSpacing.edge, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            filters.forEach { filter ->
                InputChip(
                    selected = true,
                    onClick = filter.onClear,
                    label = { Text(filter.label) },
                    trailingIcon = {
                        Icon(TazIcons.Close, contentDescription = "Turn off ${filter.label}", modifier = Modifier.size(InputChipDefaults.IconSize))
                    }
                )
            }
        }
    }
}

/** The square + in the corner. [label] says what it does to screen readers. */
@Composable
fun PlusButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FloatingActionButton(
        onClick = onClick,
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        shape = RoundedCornerShape(18.dp),
        elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 3.dp, pressedElevation = 3.dp)
    ) { Icon(TazIcons.Plus, contentDescription = label) }
}

/**
 * The single New button. A tap opens a short menu: the page's own item, then a folder in the
 * folder being shown ([folderLocation]).
 */
@Composable
fun NewButton(
    itemLabel: String,
    itemIcon: ImageVector,
    onNewItem: () -> Unit,
    folderLocation: String,
    onNewFolder: (() -> Unit)?,
    /** One more thing this page can start, at the end of the menu. */
    extra: PageMenuItem? = null,
    modifier: Modifier = Modifier
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        PlusButton("New") { if (onNewFolder == null) onNewItem() else open = true }
        TazMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(itemLabel) },
                leadingIcon = { Icon(itemIcon, contentDescription = null) },
                onClick = { open = false; onNewItem() }
            )
            if (onNewFolder != null) {
                DropdownMenuItem(
                    text = {
                        Column {
                            Text("New folder")
                            Text("In $folderLocation", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    leadingIcon = { Icon(TazIcons.FolderPlus, contentDescription = null) },
                    onClick = { open = false; onNewFolder() }
                )
            }
            if (extra != null) {
                DropdownMenuItem(
                    text = { Text(extra.label) },
                    leadingIcon = extra.icon?.let { icon -> { Icon(icon, contentDescription = null) } },
                    onClick = { open = false; extra.onClick() }
                )
            }
        }
    }
}

// ---------- grid content ----------

/** A small section label across the whole width of the grid ("Folders", "Pinned"). */
fun LazyGridScope.gridLabel(key: String, text: String) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }, contentType = "label") {
        Text(
            text = text,
            modifier = Modifier.padding(start = 4.dp, top = 20.dp, bottom = 8.dp).animateItem().semantics { heading() },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge
        )
    }
}

/** What can be done with a folder card. */
class FolderActions(
    val onOpen: (FolderEntity) -> Unit,
    val onNewSubfolder: (FolderEntity) -> Unit,
    val onRename: (FolderEntity) -> Unit,
    val onMove: (FolderEntity) -> Unit,
    val onDelete: (FolderEntity) -> Unit,
    /** Locks or unlocks a folder; null hides the option (no app lock set). */
    val onToggleLock: ((FolderEntity) -> Unit)? = null,
    /** Opens the icon and colour picker; null hides the option. */
    val onChangeLook: ((FolderEntity) -> Unit)? = null
)

/**
 * A row in a list page: its slice of the card. A tap opens it (or toggles it while selecting); a
 * long-press starts selecting.
 */
@Composable
fun LazyGridItemScope.PageRow(
    place: CardPlace,
    selected: Boolean,
    selecting: Boolean,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    content: @Composable RowScope.() -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .animateItem()
            .fillMaxWidth()
            // No colour animation per row: it kept a running animation for every visible item.
            .cardSlice(place, if (selected) scheme.secondaryContainer else scheme.surface, lineInset = if (leading != null) 70.dp else 16.dp)
            .combinedClickable(
                onClick = { if (selecting) onToggle() else onOpen() },
                onLongClick = onToggle,
                onLongClickLabel = if (selected) "Deselect" else "Select",
                role = if (selecting) Role.Checkbox else Role.Button
            )
            .semantics { if (selecting) stateDescription = if (selected) "Selected" else "Not selected" }
            .heightIn(min = 66.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // A plain swap: an animation per row made long lists stutter.
        if (leading != null) {
            Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                if (selecting) SelectionMark(selected, Modifier) else leading()
            }
            Spacer(Modifier.width(14.dp))
        } else if (selecting) {
            SelectionMark(selected, Modifier)
            Spacer(Modifier.width(14.dp))
        }
        content()
    }
}

/** The title of a row, with the line below it. */
@Composable
fun RowTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.titleMedium
    )
}

@Composable
fun RowDetail(text: AnnotatedString, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.padding(top = 2.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.bodyMedium
    )
}

/** A round letter or icon badge in front of a row. */
@Composable
fun RowBadge(container: Color, content: Color, text: String? = null, icon: ImageVector? = null) {
    Box(
        modifier = Modifier.size(40.dp).background(container, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = content)
        } else {
            Text(text.orEmpty(), color = content, style = MaterialTheme.typography.titleMedium)
        }
    }
}

// ---------- selection ----------

/** A button of the bottom bar shown while selecting. */
class BarAction(val label: String, val icon: ImageVector, val onClick: () -> Unit)

/** The actions for the selected items, at the bottom where thumbs reach them. */
@Composable
fun SelectionBottomBar(visible: Boolean, actions: List<BarAction>, more: List<SelectionAction>, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(150)) + expandVertically(tween(180), expandFrom = Alignment.Top),
        exit = fadeOut(tween(100)) + shrinkVertically(tween(140), shrinkTowards = Alignment.Top)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 6.dp
        ) {
            Row(modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                actions.forEach { action ->
                    BarButton(action.label, action.icon, action.onClick, Modifier.weight(1f))
                }
                if (more.isNotEmpty()) {
                    var open by remember { mutableStateOf(false) }
                    Box(Modifier.weight(1f)) {
                        BarButton("More", TazIcons.More, { open = true }, Modifier.fillMaxWidth())
                        TazMenu(expanded = open, onDismissRequest = { open = false }) {
                            more.forEach { action ->
                                DropdownMenuItem(
                                    text = { Text(action.label) },
                                    enabled = action.enabled,
                                    onClick = { open = false; action.onClick() }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BarButton(label: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick, role = Role.Button)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

// ---------- Sort and view sheet ----------

/** The Sort and view sheet of a page: filters, sort order and how the list looks. */
@Composable
fun PageOptionsSheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            modifier = Modifier
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 16.dp)
        ) {
            Text(
                "Sort and view",
                modifier = Modifier.padding(horizontal = 24.dp),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            content()
        }
    }
}

@Composable
fun SheetLabel(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 4.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelLarge
    )
}

@Composable
fun SheetChoice(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(horizontal = 12.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
fun SheetSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit, icon: ImageVector? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 52.dp)
            .padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(16.dp))
        }
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** List or grid. */
@Composable
fun SheetLayoutChoice(grid: Boolean, onChange: (Boolean) -> Unit) {
    SheetLabel("View")
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp)) {
        SegmentedButton(
            selected = !grid,
            onClick = { onChange(false) },
            shape = SegmentedButtonDefaults.itemShape(0, 2),
            icon = { Icon(TazIcons.Rows, contentDescription = null, modifier = Modifier.size(18.dp)) }
        ) { Text("List") }
        SegmentedButton(
            selected = grid,
            onClick = { onChange(true) },
            shape = SegmentedButtonDefaults.itemShape(1, 2),
            icon = { Icon(TazIcons.Grid, contentDescription = null, modifier = Modifier.size(18.dp)) }
        ) { Text("Grid") }
    }
}

/** A thin divider inside the sheet. */
@Composable
fun SheetDivider() {
    HorizontalDivider(modifier = Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

/** "Done" at the bottom of a sheet. */
@Composable
fun SheetDone(onClick: () -> Unit, extra: (@Composable RowScope.() -> Unit)? = null) {
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        extra?.invoke(this)
        Spacer(Modifier.weight(1f))
        TextButton(onClick = onClick) { Text("Done") }
    }
}

/**
 * A page's main content area. Swaps content in place, without a cross-fade: a fade composes the old and
 * new grids at the same time, which stuttered on folder changes and on the first search letter.
 * [resetKey] (the open folder) starts the grid fresh, so a folder opens at its top.
 */
@Composable
fun <T> PageContent(
    targetState: T,
    modifier: Modifier = Modifier,
    resetKey: Any?,
    content: @Composable (T) -> Unit
) {
    Box(modifier) {
        key(resetKey) { content(targetState) }
    }
}

/**
 * Gives a full-screen page (an editor, Storage) its own snackbar for messages and Undo, shown at
 * the bottom above the keyboard. Pages inside the main tabs already have one.
 */
@Composable
fun WithSnackbar(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val host = remember { SnackbarHostState() }
    ShowUndoOffers(host, isList = false)
    androidx.compose.runtime.CompositionLocalProvider(LocalSnackbar provides host) {
        Box(modifier) {
            content()
            androidx.compose.material3.SnackbarHost(
                host,
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(bottom = 72.dp)
            )
        }
    }
}
