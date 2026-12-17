@file:OptIn(ExperimentalFoundationApi::class, kotlinx.coroutines.FlowPreview::class)

package com.zero7goat.taz.features.notes.presentation

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.DisposableEffect
import com.zero7goat.taz.core.AppContainer
import com.zero7goat.taz.core.fields.CustomFields
import com.zero7goat.taz.core.ui.AttachmentsSection
import com.zero7goat.taz.core.database.AttachmentOwner
import com.zero7goat.taz.core.ui.ItemLockGate
import com.zero7goat.taz.core.ui.itemLockKey
import com.zero7goat.taz.core.security.ClipboardGuard
import com.zero7goat.taz.core.security.SecureWindow
import com.zero7goat.taz.core.tags.TagTarget
import com.zero7goat.taz.core.ui.CustomFieldsEditor
import com.zero7goat.taz.core.ui.CustomFieldsView
import com.zero7goat.taz.core.ui.TagPickerSheet
import com.zero7goat.taz.core.ui.TagsSection
import com.zero7goat.taz.core.ui.findFragmentActivity
import com.zero7goat.taz.features.tags.TagsViewModel
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zero7goat.taz.core.ui.TazIcons
import com.zero7goat.taz.core.ui.AnimatedIcon
import com.zero7goat.taz.core.ui.replaceAllText
import com.zero7goat.taz.features.notes.data.NoteImageStore
import com.zero7goat.taz.features.notes.domain.Sketches
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import androidx.compose.runtime.snapshotFlow

/**
 * Full-screen note editor. Changes are saved when the editor is left and when the app goes
 * to the background. A new note with no content is never stored.
 *
 * The body is plain text with Markdown-style syntax. The formatting bar inserts that syntax,
 * and Preview shows it styled.
 */
@Composable
fun NoteEditorScreen(noteId: String, onClose: () -> Unit, modifier: Modifier = Modifier, onOpenFile: (String) -> Unit = {}) {
    val appContext = LocalContext.current.applicationContext
    val viewModel: NotesViewModel = viewModel(factory = NotesViewModel.factory(appContext))
    val editor by viewModel.editor.collectAsStateWithLifecycle()

    LaunchedEffect(noteId) { viewModel.openEditor(noteId) }

    // The note colour tints the whole editor and preview, matching its row in the list.
    val background by animateColorAsState(
        targetValue = (if (editor.noteId == noteId) noteTint(editor.colorIndex) else null)
            ?: MaterialTheme.colorScheme.background,
        animationSpec = tween(180),
        label = "note-background"
    )
    Surface(
        modifier = modifier.fillMaxSize(),
        color = background,
        contentColor = MaterialTheme.colorScheme.onBackground
    ) {
        if (editor.noteId == noteId && editor.isLoaded) {
            // A note with its own lock asks for the passcode again before anything is shown.
            ItemLockGate(locked = editor.isLocked && !editor.isNewNote, itemKey = itemLockKey("NOTE", noteId), title = editor.title.ifBlank { "Locked note" }) {
                EditorContent(editor = editor, viewModel = viewModel, onClose = onClose, onOpenFile = onOpenFile)
            }
        } else {
            // Still loading: back simply leaves.
            BackHandler {
                viewModel.closeEditor()
                onClose()
            }
        }
    }
}

@Composable
private fun EditorContent(editor: EditorUiState, viewModel: NotesViewModel, onClose: () -> Unit, onOpenFile: (String) -> Unit) {
    // Text lives in TextFieldState while typing (synchronous, no cursor jumps) and is copied
    // into the ViewModel draft when the editor is left or the app is backgrounded.
    val titleState = rememberTextFieldState(editor.title)
    val descriptionState = rememberTextFieldState(editor.description)
    val bodyState = rememberTextFieldState(editor.body)
    var confirmDelete by remember { mutableStateOf(false) }
    // Existing notes open for reading; new notes open ready to type.
    var previewing by rememberSaveable { mutableStateOf(!editor.isNewNote) }
    // The sketch being drawn: a new one, or one already in the note (by its line).
    var sketching by remember { mutableStateOf<SketchTarget?>(null) }
    // True once the body has been focused; the formatting bar only acts on the body.
    var bodyActive by remember { mutableStateOf(false) }
    var imageError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    // The system photo picker needs no storage permission. The picked image is copied into
    // private storage and a reference line is inserted at the cursor.
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                when (val result = viewModel.importImage(uri)) {
                    is NoteImageImport.Imported -> bodyState.insertBlockLine(NoteImageStore.markdownFor(result.name))
                    NoteImageImport.TooLarge -> imageError = "Images can be up to 25 MB."
                    NoteImageImport.Unsupported -> imageError = "This image type isn't supported. Use JPEG, PNG, WebP or GIF."
                    NoteImageImport.Failed -> imageError = "The image couldn't be read or stored. Check free storage and try again."
                }
            }
        }
    }

    fun pushText() {
        viewModel.onTitleChange(titleState.text.toString())
        viewModel.onDescriptionChange(descriptionState.text.toString())
        viewModel.onBodyChange(bodyState.text.toString())
    }

    val context = LocalContext.current
    val tagsViewModel: TagsViewModel = viewModel(factory = TagsViewModel.factory(context.applicationContext))
    val noteId = editor.noteId.orEmpty()
    val allTags by tagsViewModel.tags.collectAsStateWithLifecycle()
    val noteTags by remember(noteId) { tagsViewModel.itemTags(TagTarget.NOTE, noteId) }.collectAsStateWithLifecycle(emptyList())
    var pickingTags by remember { mutableStateOf(false) }
    var pickingReminder by remember { mutableStateOf(false) }
    var showingHistory by remember { mutableStateOf(false) }
    var savingTemplate by remember { mutableStateOf(false) }
    val appLockOn by AppContainer.lockManager(context).hasPasscode.collectAsStateWithLifecycle()
    val templates by viewModel.templates.collectAsStateWithLifecycle(emptyList())
    // Hidden field values are shown only while revealed, and never restored from saved state.
    var revealedFields by remember { mutableStateOf(emptySet<String>()) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { revealedFields = emptySet() }
    // A note holding hidden values is kept out of screenshots and the recent-apps preview.
    if (editor.fields.any { it.isHidden && it.value.isNotEmpty() }) SecureWindowWhileShown()

    fun finish() {
        pushText()
        // A new note that is left empty is never saved, so it keeps no tags either.
        val emptyNew = (editor.isNewNote || editor.startedNew) && titleState.text.isBlank() && descriptionState.text.isBlank() &&
            bodyState.text.isBlank() && editor.fields.none { it.value.isNotEmpty() && it.value != CustomFields.FALSE }
        if (emptyNew) tagsViewModel.setItemTags(TagTarget.NOTE, noteId, emptySet())
        viewModel.closeEditor()
        onClose()
    }

    BackHandler { finish() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        pushText()
        viewModel.saveDraft()
    }
    // Saves as you type: the text is handed over after a short pause, then saved shortly after.
    LaunchedEffect(Unit) {
        snapshotFlow { Triple(titleState.text.toString(), descriptionState.text.toString(), bodyState.text.toString()) }
            .drop(1)
            .debounce(700)
            .collect { pushText() }
    }
    LaunchedEffect(editor.isDirty) {
        if (editor.isDirty) {
            delay(800)
            viewModel.saveDraft()
        }
    }
    // Leaving without Back (another note opened next to the list) still keeps the latest text.
    DisposableEffect(Unit) { onDispose { pushText() } }
    val pending = editor.isDirty || titleState.text.toString() != editor.title ||
        descriptionState.text.toString() != editor.description || bodyState.text.toString() != editor.body

    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .imePadding()
    ) {
        EditorTopBar(
            isPreview = previewing,
            isFavorite = editor.isFavorite,
            savedHint = !previewing && !pending && !editor.isNewNote,
            onBack = { finish() },
            onTogglePreview = { previewing = !previewing },
            onToggleFavorite = viewModel::onFavoriteToggle,
            extras = {
                NoteMoreMenu(
                    isPinned = editor.isPinned,
                    onTogglePin = viewModel::onPinToggle,
                    isArchived = editor.isArchived,
                    onToggleArchive = {
                        pushText()
                        if (editor.isArchived) {
                            viewModel.setEditorArchived(false)
                        } else {
                            viewModel.setEditorArchived(true)
                            finish()
                        }
                    },
                    onDelete = {
                        pushText()
                        if (editor.isNewNote) {
                            // Never saved: nothing to confirm, and no tags are left behind.
                            tagsViewModel.setItemTags(TagTarget.NOTE, noteId, emptySet())
                            viewModel.deleteCurrent()
                            onClose()
                        } else {
                            confirmDelete = true
                        }
                    },
                    lockAvailable = appLockOn,
                    isLocked = editor.isLocked,
                    remindAt = editor.remindAt,
                    onToggleLock = {
                        // The text is handed over first, so a new note is saved and can be locked.
                        pushText()
                        viewModel.setEditorLocked(!editor.isLocked)
                    },
                    onPickReminder = { pickingReminder = true },
                    onClearReminder = { viewModel.setEditorReminder(null) },
                    onHistory = { showingHistory = true },
                    onSaveTemplate = { savingTemplate = true }
                )
            }
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
        ) {
            if (previewing) {
                NotePreview(
                    title = titleState.text.toString(),
                    description = descriptionState.text.toString(),
                    body = bodyState.text.toString(),
                    onBodyChange = { bodyState.replaceAllText(it) },
                    onEditSketch = { line, ref -> sketching = SketchTarget.Edit(line, ref) }
                )
                if (editor.fields.isNotEmpty()) {
                    HorizontalDivider(modifier = Modifier.padding(top = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    CustomFieldsView(
                        fields = editor.fields,
                        revealed = revealedFields,
                        onToggleReveal = { id -> revealedFields = if (id in revealedFields) revealedFields - id else revealedFields + id },
                        onCopy = { field -> ClipboardGuard.copySensitive(context, field.value) }
                    )
                }
                if (!editor.fieldsReadable) UnreadableFieldsNotice()
                TagsSection(
                    tags = noteTags,
                    editable = true,
                    onEdit = { pickingTags = true },
                    onRemove = { tagsViewModel.removeTag(TagTarget.NOTE, noteId, it.id) },
                    modifier = Modifier.padding(top = 20.dp)
                )
                AttachmentsSection(owner = AttachmentOwner.NOTE, itemId = noteId, onOpenFile = onOpenFile, modifier = Modifier.padding(top = 16.dp))
            } else {
                if (editor.isNewNote && titleState.text.isBlank() && bodyState.text.isBlank()) {
                    TemplateChips(templates) { template ->
                        titleState.replaceAllText(template.title)
                        bodyState.replaceAllText(template.body)
                        pushText()
                    }
                    Spacer(Modifier.size(12.dp))
                }
                PlainField(
                    state = titleState,
                    placeholder = "Title",
                    textStyle = MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier.onFocusChanged { if (it.hasFocus) bodyActive = false },
                    lineLimits = TextFieldLineLimits.SingleLine
                )
                Spacer(Modifier.size(8.dp))
                PlainField(
                    state = descriptionState,
                    placeholder = "Description",
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    modifier = Modifier.onFocusChanged { if (it.hasFocus) bodyActive = false }
                )
                ColorRow(selected = editor.colorIndex, onSelect = viewModel::onColorChange)
                TagsSection(
                    tags = noteTags,
                    editable = true,
                    onEdit = { pickingTags = true },
                    onRemove = { tagsViewModel.removeTag(TagTarget.NOTE, noteId, it.id) },
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                AttachmentsSection(owner = AttachmentOwner.NOTE, itemId = noteId, onOpenFile = onOpenFile, modifier = Modifier.padding(bottom = 8.dp))
                if (editor.fieldsReadable) {
                    CustomFieldsEditor(
                        fields = editor.fields,
                        onChange = viewModel::onFieldsChange,
                        revealed = revealedFields,
                        onToggleReveal = { id -> revealedFields = if (id in revealedFields) revealedFields - id else revealedFields + id },
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                } else {
                    UnreadableFieldsNotice()
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.size(16.dp))
                PlainField(
                    state = bodyState,
                    placeholder = "Start writing",
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier
                        .heightIn(min = 320.dp)
                        .onFocusChanged { if (it.hasFocus) bodyActive = true }
                )
            }
            Spacer(Modifier.size(32.dp))
        }
        if (!previewing) {
            FormattingBar(
                enabled = bodyActive,
                body = bodyState,
                onInsertImage = {
                    pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                onSketch = { sketching = SketchTarget.New }
            )
        }
    }

    sketching?.let { target ->
        SketchEditorDialog(
            existing = (target as? SketchTarget.Edit)?.ref,
            onSaved = { name, paper ->
                sketching = null
                when (target) {
                    SketchTarget.New -> if (name != null) bodyState.insertBlockLine(Sketches.markdownFor(name, paper))
                    is SketchTarget.Edit -> bodyState.replaceAllText(
                        Sketches.replaceLine(
                            bodyState.text.toString(), target.lineIndex, target.ref.name,
                            if (name != null) Sketches.markdownFor(name, paper) else ""
                        )
                    )
                }
            },
            onDismiss = { sketching = null }
        )
    }

    if (pickingReminder) {
        ReminderPicker(
            initial = editor.remindAt,
            onPicked = { at ->
                pushText()
                viewModel.setEditorReminder(at)
                pickingReminder = false
            },
            onDismiss = { pickingReminder = false }
        )
    }
    if (showingHistory) {
        val versions by remember(noteId) { viewModel.versions(noteId) }.collectAsStateWithLifecycle(emptyList())
        NoteHistoryDialog(
            versions = versions,
            onRestore = { version ->
                // The current text becomes a version itself the next time the note is saved.
                titleState.replaceAllText(version.title)
                descriptionState.replaceAllText(version.description)
                bodyState.replaceAllText(version.body)
                pushText()
                showingHistory = false
            },
            onDelete = { viewModel.deleteVersion(it.id) },
            onDismiss = { showingHistory = false }
        )
    }
    if (savingTemplate) {
        SaveTemplateDialog(
            onSave = { name ->
                viewModel.saveAsTemplate(name, titleState.text.toString(), bodyState.text.toString())
                savingTemplate = false
            },
            onDismiss = { savingTemplate = false }
        )
    }

    if (pickingTags) {
        TagPickerSheet(
            allTags = allTags,
            initiallySelected = noteTags.mapTo(HashSet()) { it.id },
            onCreate = { tagsViewModel.createOrGet(it) },
            onDone = { ids ->
                tagsViewModel.setItemTags(TagTarget.NOTE, noteId, ids)
                pickingTags = false
            },
            onDismiss = { pickingTags = false }
        )
    }

    imageError?.let { message ->
        AlertDialog(
            onDismissRequest = { imageError = null },
            title = { Text("Image not added") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { imageError = null }) { Text("OK") } }
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Move note to trash?") },
            text = { Text("It will be moved to the trash. You can restore it for 30 days.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    pushText()
                    viewModel.deleteCurrent()
                    onClose()
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel") }
            }
        )
    }
}

/** What the sketch editor is open for. */
private sealed interface SketchTarget {
    data object New : SketchTarget
    data class Edit(val lineIndex: Int, val ref: Sketches.Ref) : SketchTarget
}

@Composable
private fun NotePreview(
    title: String,
    description: String,
    body: String,
    onBodyChange: (String) -> Unit,
    onEditSketch: (Int, Sketches.Ref) -> Unit = { _, _ -> }
) {
    Text(
        text = title.ifBlank { "Untitled" },
        color = MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold)
    )
    if (description.isNotBlank()) {
        Spacer(Modifier.size(8.dp))
        Text(
            text = description,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyLarge
        )
    }
    Spacer(Modifier.size(16.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Spacer(Modifier.size(16.dp))
    MarkdownText(source = body, onSourceChange = onBodyChange, onEditSketch = onEditSketch)
}

@Composable
private fun EditorTopBar(
    isPreview: Boolean,
    isFavorite: Boolean,
    savedHint: Boolean,
    onBack: () -> Unit,
    onTogglePreview: () -> Unit,
    onToggleFavorite: () -> Unit,
    extras: @Composable () -> Unit = {}
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BarButton(TazIcons.ChevronLeft, "Back", onBack)
        // Notes save as you type; this quietly confirms it once everything typed is stored.
        Text(
            text = if (savedHint) "Saved" else "",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelMedium
        )
        Spacer(Modifier.weight(1f))
        TextButton(onClick = onTogglePreview) { Text(if (isPreview) "Edit" else "Preview") }
        BarButton(
            icon = if (isFavorite) TazIcons.StarFilled else TazIcons.Star,
            description = if (isFavorite) "Remove from favorites" else "Add to favorites",
            onClick = onToggleFavorite
        )
        extras()
    }
}

@Composable
private fun BarButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        AnimatedIcon(icon = icon, contentDescription = description)
    }
}

/**
 * Buttons that insert Markdown-style syntax into the body at the cursor, plus undo and redo of
 * body edits (the text field's own edit history). Scrolls sideways on narrow screens.
 */
@Composable
private fun FormattingBar(enabled: Boolean, body: TextFieldState, onInsertImage: () -> Unit, onSketch: () -> Unit = {}) {
    val history = body.undoState
    Column {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FormatIconButton(TazIcons.Undo, "Undo", enabled && history.canUndo) { history.undo() }
            FormatIconButton(TazIcons.Redo, "Redo", enabled && history.canRedo) { history.redo() }
            FormatIconButton(TazIcons.Pen, "Sketch", true, onSketch)
            FormatIconButton(TazIcons.Image, "Insert image", enabled, onInsertImage)
            IconButton(onClick = { body.wrapSelection("**", "**", "bold") }, enabled = enabled) {
                Text("B", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
            }
            IconButton(onClick = { body.wrapSelection("*", "*", "italic") }, enabled = enabled) {
                Text("I", style = MaterialTheme.typography.titleMedium.copy(fontStyle = FontStyle.Italic))
            }
            FormatIconButton(TazIcons.Highlight, "Highlight", enabled) {
                body.wrapSelection("==", "==", "highlight")
            }
            FormatIconButton(TazIcons.Quote, "Quote", enabled) {
                body.toggleLinePrefix("> ")
            }
            FormatIconButton(TazIcons.Checkbox, "Checkbox", enabled) {
                body.toggleLinePrefix("- [ ] ", recognised = listOf("- [ ] ", "- [x] ", "- [X] "))
            }
            FormatIconButton(TazIcons.Link, "Link", enabled) { body.insertLink() }
        }
    }
}

@Composable
private fun FormatIconButton(
    icon: ImageVector,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(imageVector = icon, contentDescription = description)
    }
}

/**
 * Colour picker: one scrollable row of swatches. The chosen one has a ring and a check mark, so
 * the selection is obvious without relying on colour alone. "None" is drawn as an empty circle
 * with a slash.
 */
@Composable
private fun UnreadableFieldsNotice() {
    Text(
        text = "This note's custom fields can't be decrypted on this device. They are kept unchanged.",
        modifier = Modifier.padding(vertical = 8.dp),
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall
    )
}

/** Marks the window secure while shown (no screenshots, blank recent-apps preview). */
@Composable
private fun SecureWindowWhileShown() {
    val activity = LocalContext.current.findFragmentActivity()
    DisposableEffect(activity) {
        val window = activity?.window
        if (window != null) SecureWindow.acquire(window)
        onDispose { if (window != null) SecureWindow.release(window) }
    }
}

@Composable
private fun ColorRow(selected: Int, onSelect: (Int) -> Unit) {
    Column(modifier = Modifier.padding(top = 12.dp, bottom = 10.dp)) {
        Text(
            text = "Colour · ${NoteColorNames.getOrElse(selected) { "None" }}",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelMedium
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NoteColors.forEachIndexed { index, color ->
                ColorSwatch(
                    color = color,
                    name = NoteColorNames.getOrElse(index) { "Colour ${index + 1}" },
                    isSelected = index == selected,
                    onClick = { onSelect(index) }
                )
            }
        }
    }
}

@Composable
private fun ColorSwatch(color: Color?, name: String, isSelected: Boolean, onClick: () -> Unit) {
    val ring by animateColorAsState(
        targetValue = if (isSelected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
        animationSpec = tween(120),
        label = "swatch-ring"
    )
    val outline = MaterialTheme.colorScheme.outline
    Box(
        modifier = Modifier
            .size(44.dp) // a full touch target around a 32dp swatch
            // One radio option per swatch for screen readers ("Note colour: Green, selected").
            .selectable(selected = isSelected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = "Note colour: $name" },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .border(2.dp, ring, CircleShape)
                .padding(4.dp)
                .clip(CircleShape)
                .background(color ?: Color.Transparent)
                .then(if (color == null) Modifier.border(1.dp, outline, CircleShape) else Modifier)
                .drawBehind {
                    if (color == null) {
                        drawLine(outline, Offset(size.width * 0.2f, size.height * 0.8f), Offset(size.width * 0.8f, size.height * 0.2f), 1.5.dp.toPx())
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            if (isSelected && color != null) {
                Icon(
                    imageVector = TazIcons.Check,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = Color(0xFF1C1C1C) // dark check on every (mid-tone) accent reads clearly
                )
            }
        }
    }
}

@Composable
private fun PlainField(
    state: TextFieldState,
    placeholder: String,
    textStyle: TextStyle,
    modifier: Modifier = Modifier,
    lineLimits: TextFieldLineLimits = TextFieldLineLimits.Default
) {
    Box(modifier = modifier.fillMaxWidth()) {
        if (state.text.isEmpty()) {
            Text(
                text = placeholder,
                style = textStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            )
        }
        BasicTextField(
            state = state,
            modifier = Modifier.fillMaxWidth(),
            textStyle = textStyle,
            cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            lineLimits = lineLimits
        )
    }
}
