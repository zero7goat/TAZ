@file:OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)

package com.zero7goat.taz.core.ui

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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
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
    val rowRadius = 14.dp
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

/**
 * The top of a list page. At the top level: the page title and the ⋯ menu. Inside a folder: a
 * back arrow and the folder's name; tapping the name lists the folders above it to jump to. While
 * [selectedCount] is above zero it becomes "3 selected" with Cancel and Select all.
 */
@Composable
fun PageTopBar(
    title: String,
    subtitle: String? = null,
    path: List<FolderEntity>,
    onNavigate: (String?) -> Unit,
    menu: List<PageMenuItem>,
    selectedCount: Int,
    allSelected: Boolean,
    onClearSelection: () -> Unit,
    onToggleSelectAll: () -> Unit
) {
    // No fade between bar states: a fading-out bar read the new, empty path and crashed on path.last().
    val selecting = selectedCount > 0
    val atRoot = path.isEmpty()
    run {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 72.dp)
                .padding(start = if (selecting || !atRoot) 4.dp else 20.dp, end = 4.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            when {
                selecting -> {
                    IconButton(onClick = onClearSelection) { Icon(TazIcons.Close, contentDescription = "Cancel selection") }
                    AnimatedContent(targetState = selectedCount, modifier = Modifier.weight(1f), label = "count") { n ->
                        Text("$n selected", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                    }
                    IconButton(onClick = onToggleSelectAll) {
                        Icon(TazIcons.SelectAll, contentDescription = if (allSelected) "Deselect all" else "Select all")
                    }
                }
                atRoot -> {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            modifier = Modifier.semantics { heading() },
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold)
                        )
                        if (!subtitle.isNullOrEmpty()) {
                            Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    PageMenu(menu)
                }
                else -> {
                    IconButton(onClick = { onNavigate(path.getOrNull(path.size - 2)?.id) }) {
                        Icon(TazIcons.ArrowBack, contentDescription = "Back")
                    }
                    FolderTitle(title, path, onNavigate, Modifier.weight(1f))
                    PageMenu(menu)
                }
            }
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
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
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

/** The ⋯ button. "Search everything" comes first wherever the app offers it. */
@Composable
private fun PageMenu(items: List<PageMenuItem>) {
    val openSearch = LocalOpenSearch.current
    val all = buildList {
        if (openSearch != null) add(PageMenuItem("Search everything", TazIcons.Search, openSearch))
        addAll(items)
    }
    if (all.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(TazIcons.More, contentDescription = "More options") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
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

/**
 * The page's search bar. The options button on the right opens Sort and view; a dot on it means
 * a filter is on.
 */
@Composable
fun PageSearchBar(
    state: TextFieldState,
    hint: String,
    filtersActive: Boolean,
    onOpenOptions: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = PageSpacing.edge),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Row(
            modifier = Modifier.padding(start = 18.dp, end = 4.dp).heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(TazIcons.Search, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(12.dp))
            Box(modifier = Modifier.weight(1f)) {
                if (state.text.isEmpty()) {
                    Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                }
                BasicTextField(
                    state = state,
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    lineLimits = TextFieldLineLimits.SingleLine
                )
            }
            if (state.text.isNotEmpty()) {
                IconButton(onClick = { state.replaceAllText("") }) {
                    Icon(TazIcons.Close, contentDescription = "Clear search", modifier = Modifier.size(20.dp))
                }
            }
            IconButton(onClick = onOpenOptions) {
                Box {
                    Icon(TazIcons.Sliders, contentDescription = if (filtersActive) "Sort and view, filters on" else "Sort and view")
                    if (filtersActive) {
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .size(8.dp)
                                .background(MaterialTheme.colorScheme.primary, CircleShape)
                        )
                    }
                }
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
    modifier: Modifier = Modifier
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        ExtendedFloatingActionButton(
            onClick = { if (onNewFolder == null) onNewItem() else open = true },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            shape = RoundedCornerShape(18.dp),
            elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 2.dp, pressedElevation = 2.dp),
            icon = { Icon(TazIcons.Plus, contentDescription = null) },
            text = { Text("New") }
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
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
        }
    }
}

// ---------- grid content ----------

/** A small section label across the whole width of the grid ("Folders", "Pinned"). */
fun LazyGridScope.gridLabel(key: String, text: String) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }, contentType = "label") {
        Text(
            text = text,
            modifier = Modifier.padding(start = 6.dp, top = 18.dp, bottom = 4.dp).animateItem(),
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
 * A row in a list page: no divider, rounded when pressed or selected. A tap opens it (or toggles
 * it while selecting); a long-press starts selecting.
 */
@Composable
fun LazyGridItemScope.PageRow(
    selected: Boolean,
    selecting: Boolean,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    leading: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color? = null,
    content: @Composable RowScope.() -> Unit
) {
    // No colour animation per row: it kept a running animation for every visible item.
    val background = when {
        selected -> MaterialTheme.colorScheme.secondaryContainer
        tint != null -> tint
        else -> Color.Transparent
    }
    Row(
        modifier = modifier
            .animateItem()
            .fillMaxWidth()
            .clip(RoundedCornerShape(PageSpacing.rowRadius))
            .background(background)
            .combinedClickable(
                onClick = { if (selecting) onToggle() else onOpen() },
                onLongClick = onToggle,
                onLongClickLabel = if (selected) "Deselect" else "Select",
                role = if (selecting) Role.Checkbox else Role.Button
            )
            .semantics { if (selecting) stateDescription = if (selected) "Selected" else "Not selected" }
            .heightIn(min = 64.dp)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // A plain swap: an animation per row made long lists stutter.
        Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            if (selecting) SelectionMark(selected, Modifier) else leading()
        }
        Spacer(Modifier.width(14.dp))
        content()
    }
}

/** A round letter or icon badge in front of a row. */
@Composable
fun RowBadge(container: Color, content: Color, text: String? = null, icon: ImageVector? = null) {
    Box(
        modifier = Modifier.size(40.dp).background(container, RoundedCornerShape(13.dp)),
        contentAlignment = Alignment.Center
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = content)
        } else {
            Text(text.orEmpty(), color = content, style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** Soft colours for letter badges, picked by name so the same login always gets the same one. */
@Composable
fun badgeColors(seed: String): Pair<Color, Color> {
    return softBadge(seed)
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
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            tonalElevation = 2.dp,
            shadowElevation = 4.dp
        ) {
            Row(modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                actions.forEach { action ->
                    BarButton(action.label, action.icon, action.onClick, Modifier.weight(1f))
                }
                if (more.isNotEmpty()) {
                    var open by remember { mutableStateOf(false) }
                    Box(Modifier.weight(1f)) {
                        BarButton("More", TazIcons.More, { open = true }, Modifier.fillMaxWidth())
                        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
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
        color = MaterialTheme.colorScheme.primary,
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
