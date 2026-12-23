package com.zero7goat.taz.features.notes.presentation

import androidx.room.withTransaction
import com.zero7goat.taz.core.ui.UndoOffers
import com.zero7goat.taz.core.ui.quoted
import com.zero7goat.taz.core.storage.VaultPaths
import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.zero7goat.taz.core.database.FolderAccess
import com.zero7goat.taz.core.database.FolderEntity
import com.zero7goat.taz.core.database.FolderModule
import com.zero7goat.taz.core.database.FolderRepository
import com.zero7goat.taz.core.database.TazDatabase
import com.zero7goat.taz.core.fields.CustomField
import com.zero7goat.taz.core.fields.CustomFields
import com.zero7goat.taz.core.security.FieldCipherException
import com.zero7goat.taz.core.security.folderAccess
import com.zero7goat.taz.core.security.KeystoreFieldCipher
import com.zero7goat.taz.core.tags.Tag
import com.zero7goat.taz.core.tags.TagRepository
import com.zero7goat.taz.core.tags.TagTarget
import com.zero7goat.taz.features.notes.data.NoteFieldsLoad
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import com.zero7goat.taz.features.notes.data.NoteEntity
import com.zero7goat.taz.features.notes.data.NoteImageStore
import com.zero7goat.taz.features.notes.data.NoteRepository
import com.zero7goat.taz.features.notes.domain.Journal
import com.zero7goat.taz.features.notes.domain.NoteJoin
import com.zero7goat.taz.features.notes.domain.NoteSearch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * What the notes screen shows.
 *
 * While [isBrowsing] (no search, no favorites filter), [folders] and [notes] are the
 * contents of [currentFolder] (or the top level). Otherwise they are results across all folders.
 */
data class NotesUiState(
    val notes: List<NoteEntity> = emptyList(),
    val folders: List<FolderEntity> = emptyList(),
    val allFolders: List<FolderEntity> = emptyList(),
    val currentFolder: FolderEntity? = null,
    val path: List<FolderEntity> = emptyList(),
    val isBrowsing: Boolean = true,
    val isLoading: Boolean = true,
    val hasContent: Boolean = false,
    val favoritesOnly: Boolean = false,
    /** Showing the archive: only archived notes, across all folders. */
    val archiveOnly: Boolean = false,
    /** How many notes are archived (outside the trash). */
    val archivedCount: Int = 0,
    /** The search text (trimmed), used to show why a note matched. Empty when not searching. */
    val query: String = "",
    /** Tags of each note, by id. */
    val tags: Map<String, List<Tag>> = emptyMap(),
    /** How many notes sit directly in each folder (null = top level), for folder cards. */
    val itemsByFolder: Map<String?, Int> = emptyMap(),
    /** The line under each shown note's title, by id. */
    val previews: Map<String, com.zero7goat.taz.features.notes.domain.NotePreview> = emptyMap()
)

/** The note currently open in the editor. [noteId] is null when no editor is open. */
data class EditorUiState(
    val noteId: String? = null,
    val folderId: String? = null,
    val isLoaded: Boolean = false,
    val isNewNote: Boolean = true,
    val isDirty: Boolean = false,
    val createdAt: Long = 0L,
    val title: String = "",
    val description: String = "",
    val body: String = "",
    val isFavorite: Boolean = false,
    val isPinned: Boolean = false,
    val colorIndex: Int = 0,
    /** Custom fields, decrypted. Only kept in memory. */
    val fields: List<CustomField> = emptyList(),
    /** False when stored fields exist but cannot be decrypted: they are then never overwritten. */
    val fieldsReadable: Boolean = true,
    /** Asks for the passcode again before the note opens. */
    val isLocked: Boolean = false,
    /** When the reminder notification is due (epoch ms), or null. */
    val remindAt: Long? = null,
    /** The note is in the archive. */
    val isArchived: Boolean = false,
    /** The text or fields changed (not just pin, favorite or colour), so the edit time moves. */
    val contentDirty: Boolean = false,
    /** The note was created in this editor session. If it ends up blank, it is not kept. */
    val startedNew: Boolean = false,
    /** Top-level folder this new note goes into when it is first saved; made if it is missing. */
    val newFolderName: String? = null
) {
    val isBlank: Boolean
        get() = title.isBlank() && description.isBlank() && body.isBlank() &&
            fields.none { it.value.isNotEmpty() && it.value != CustomFields.FALSE }
}

class NotesViewModel(
    private val repository: NoteRepository,
    private val folderRepository: FolderRepository,
    private val appContext: Context,
    private val imageStore: NoteImageStore,
    tagRepository: TagRepository? = null,
    /** Runs several writes as one, so the list refreshes once (a database transaction in the app). */
    private val batch: suspend (suspend () -> Unit) -> Unit = { it() },
    /** Copies tags and attachments of the notes in the first list to the second note. */
    private val copyLinks: suspend (List<String>, String) -> Unit = { _, _ -> },
    /** Which locked folders are open; search and filter results leave out what the others hold. */
    folderAccess: Flow<FolderAccess> = flowOf(FolderAccess.OPEN)
) : ViewModel() {

    // A drawing cut off when TAZ locked, by note. In memory only; it reopens with the note.
    private var interruptedSketch: Triple<String?, SketchTarget, InterruptedSketch>? = null

    internal fun keepInterruptedSketch(noteId: String?, target: SketchTarget, sketch: InterruptedSketch) {
        interruptedSketch = Triple(noteId, target, sketch)
    }

    internal fun takeInterruptedSketch(noteId: String?): Pair<SketchTarget, InterruptedSketch>? =
        interruptedSketch?.takeIf { it.first == noteId }?.let { interruptedSketch = null; it.second to it.third }

    private val tagsByNote: Flow<Map<String, List<Tag>>> =
        tagRepository?.observeTagsByItem(TagTarget.NOTE) ?: flowOf(emptyMap())

    init {
        // Images inserted into notes and later removed are cleaned up in the background.
        viewModelScope.launch { runCatching { repository.cleanupUnusedImages() } }
        // A checklist ticked in a home-screen widget while this note is open here.
        viewModelScope.launch {
            com.zero7goat.taz.core.NoteWidget.changed.collect { id ->
                editorLock.withLock {
                    val stored = if (_editor.value.noteId == id) repository.getNote(id) else null
                    if (stored != null) _editor.update { if (it.noteId == id && it.isLoaded && !it.isDirty) it.copy(body = stored.body) else it }
                }
            }
        }
    }

    // ---------- list and folders ----------

    private val query = MutableStateFlow("")
    private val favoritesOnly = MutableStateFlow(false)
    private val currentFolderId = MutableStateFlow<String?>(null)

    private val archiveOnly = MutableStateFlow(false)

    private val filters = combine(query, favoritesOnly, currentFolderId, archiveOnly) { text, onlyFavorites, folderId, archive ->
        ListFilters(text, onlyFavorites, folderId, archive)
    }

    private val previews = com.zero7goat.taz.features.notes.domain.NotePreviews()

    val uiState: StateFlow<NotesUiState> = combine(
        repository.observeNotes(),
        folderRepository.observeFolders(FolderModule.NOTES),
        filters,
        tagsByNote
    ) { notes, folders, filters, tags ->
        buildUiState(notes, folders, filters, tags)
    }.combine(folderAccess) { state, access ->
        if (state.isBrowsing) state else state.copy(
            notes = state.notes.filter { !access.hides(state.allFolders, it.folderId) },
            folders = state.folders.filter { !access.hides(state.allFolders, it.parentId) }
        )
    }.map { state -> state.copy(previews = previews.of(state.notes, state.query)) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NotesUiState())

    /**
     * Every note a link can point to, and which notes each one links to, for links and
     * "Linked from". Notes in locked folders that are not open are marked hidden.
     */
    val linkableNotes: StateFlow<List<LinkableNote>> = combine(
        repository.observeNotes(),
        folderRepository.observeFolders(FolderModule.NOTES),
        folderAccess
    ) { notes, folders, access ->
        notes.map { note ->
            LinkableNote(
                id = note.id,
                title = note.title,
                hidden = access.hides(folders, note.folderId),
                linksTo = com.zero7goat.taz.features.notes.domain.NoteLinks.linkedIds(note.body)
            )
        }
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun onQueryChange(value: String) {
        query.value = value
    }

    /** Gives a folder its own icon (null = plain folder) and colour (0 = default). */
    fun setFolderLook(folder: FolderEntity, icon: String?, color: Int) {
        viewModelScope.launch { folderRepository.setLook(folder.id, icon, color) }
    }

    /** Locks or unlocks a folder: a locked one asks for the passcode before it opens. */
    fun setFolderLocked(folder: FolderEntity, locked: Boolean) {
        viewModelScope.launch { folderRepository.setLocked(folder.id, locked) }
    }

    fun setFavoritesOnly(value: Boolean) {
        favoritesOnly.value = value
    }

    fun setArchiveOnly(value: Boolean) {
        archiveOnly.value = value
    }

    /** Shows the contents of [folderId], or the top level when null. */
    fun openFolder(folderId: String?) {
        currentFolderId.value = folderId
    }

    /** Creates a folder inside [parentId] (a subfolder), or at the top level when null. */
    fun createFolder(name: String, parentId: String?) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch { folderRepository.createFolder(FolderModule.NOTES, trimmed, parentId) }
    }

    /** Moves a folder with everything in it; never into itself or its own subfolders. */
    fun moveFolder(folder: FolderEntity, parentId: String?) {
        viewModelScope.launch { folderRepository.moveFolderWithUndo(folder, parentId, viewModelScope) }
    }

    /** Puts trashed notes back (Undo). */
    fun restoreNotes(ids: Collection<String>) {
        val targets = ids.toList()
        viewModelScope.launch { batch { targets.forEach { repository.restoreNote(it) } } }
    }

    /** Moves each note back to the folder it was in (Undo). */
    fun moveBack(previous: Map<String, String?>) {
        viewModelScope.launch { batch { previous.forEach { (id, folderId) -> repository.setFolder(id, folderId) } } }
    }

    fun renameFolder(folder: FolderEntity, name: String) {
        viewModelScope.launch { folderRepository.renameFolderWithUndo(folder, name, viewModelScope) }
    }

    /** Deletes the folder and its subfolders. Notes inside are kept and move to the top level. */
    fun deleteFolder(folder: FolderEntity) {
        viewModelScope.launch { folderRepository.deleteFolderWithUndo(folder, viewModelScope) }
    }

    fun moveNote(note: NoteEntity, folderId: String?) {
        viewModelScope.launch { repository.setFolder(note.id, folderId) }
    }

    fun togglePinned(note: NoteEntity) {
        viewModelScope.launch { repository.setPinned(note.id, !note.isPinned) }
    }

    fun toggleFavorite(note: NoteEntity) {
        viewModelScope.launch { repository.setFavorite(note.id, !note.isFavorite) }
    }

    fun deleteNote(note: NoteEntity) {
        viewModelScope.launch { repository.deleteNote(note.id) }
    }

    // ---------- several notes at once ----------

    /** Moves the notes to the trash (restorable for 30 days), never erases them. */
    fun deleteNotes(ids: Collection<String>) {
        val targets = ids.toList()
        viewModelScope.launch { batch { targets.forEach { repository.deleteNote(it) } } }
    }

    /** Moves the notes into [folderId], or to the top level when null. */
    fun moveNotes(ids: Collection<String>, folderId: String?) {
        val targets = ids.toList()
        viewModelScope.launch { batch { targets.forEach { repository.setFolder(it, folderId) } } }
    }

    fun setFavorite(ids: Collection<String>, isFavorite: Boolean) {
        val targets = ids.toList()
        viewModelScope.launch { batch { targets.forEach { repository.setFavorite(it, isFavorite) } } }
    }

    fun rename(id: String, title: String) {
        viewModelScope.launch {
            val before = repository.getNote(id)?.title ?: return@launch
            try {
                repository.rename(id, title)
            } catch (e: FieldCipherException) {
                return@launch // it can't be read on this phone, so it isn't changed
            }
            if (before != title.trim()) UndoOffers.offer("Renamed to ${quoted(title)}") { viewModelScope.launch { repository.rename(id, before) } }
        }
    }

    fun setPinned(ids: Collection<String>, isPinned: Boolean) {
        val targets = ids.toList()
        viewModelScope.launch { batch { targets.forEach { repository.setPinned(it, isPinned) } } }
    }

    /** Archives the notes (hidden from the list, kept as they are), or brings them back. */
    fun setArchived(ids: Collection<String>, archived: Boolean) {
        val targets = ids.toList()
        val at = if (archived) System.currentTimeMillis() else null
        viewModelScope.launch { batch { targets.forEach { repository.setArchived(it, at) } } }
    }

    /** Creates a folder inside [parentId] right away and returns its id (used by the folder picker). */
    suspend fun createFolderNow(name: String, parentId: String?): String? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        return folderRepository.createFolder(FolderModule.NOTES, trimmed, parentId).id
    }

    /** Copies a picked image into private storage. The editor then inserts a reference to it. */
    suspend fun importImage(uri: Uri): NoteImageImport = importNoteImage(appContext, imageStore, uri)

    /** The folder being browsed, or null if none or if it no longer exists. */
    private suspend fun effectiveFolderId(): String? {
        val id = currentFolderId.value ?: return null
        return if (folderRepository.getFolders(FolderModule.NOTES).any { it.id == id }) id else null
    }

    // ---------- merging, splitting and the journal ----------

    /** What a new note starts with, by its id, until its editor opens. */
    private val prepared = java.util.concurrent.ConcurrentHashMap<String, NewNoteStart>()

    /** Gives the new note [id] a starting point. Call before opening its editor. */
    fun prepareNew(id: String, start: NewNoteStart) {
        prepared[id] = start
    }

    private suspend fun topLevelFolder(name: String): String =
        folderRepository.getFolders(FolderModule.NOTES).firstOrNull { it.parentId == null && it.name.equals(name, ignoreCase = true) }?.id
            ?: folderRepository.createFolder(FolderModule.NOTES, name, null).id

    /** Every note that is not in the trash, by id, for the journal calendar. */
    val allNotes: Flow<Map<String, NoteEntity>> = repository.observeNotes().map { list -> list.associateBy { it.id } }

    /**
     * Gets the journal entry of [day] ready to open and calls [onReady] with its id. An entry in the
     * trash is brought back, since a day has only one.
     */
    fun openJournal(day: java.time.LocalDate, onReady: (id: String, restored: Boolean) -> Unit) {
        viewModelScope.launch {
            val id = Journal.idFor(day)
            val existing = repository.getNote(id)
            if (existing == null) prepareNew(id, NewNoteStart(title = journalTitle(day), folderName = Journal.FOLDER))
            val trashed = existing?.deletedAt != null
            if (trashed) repository.restoreNote(id)
            onReady(id, trashed)
        }
    }

    /**
     * Joins [notes] into one new note, each under its own title, and moves the originals to the
     * trash. [onDone] gets the new note's id, or null if a note's hidden fields can't be read
     * (then nothing changes).
     */
    fun mergeNotes(notes: List<NoteEntity>, onDone: (String?) -> Unit) {
        if (notes.size < 2) return
        viewModelScope.launch {
            val fields = ArrayList<CustomField>()
            for (note in notes) {
                when (val loaded = repository.loadFields(note.id)) {
                    is NoteFieldsLoad.Ok -> fields += loaded.fields
                    else -> { onDone(null); return@launch }
                }
            }
            val id = java.util.UUID.randomUUID().toString()
            val body = NoteJoin.merge(notes.map { note -> note.title to listOf(note.description, note.body).filter { it.isNotBlank() }.joinToString("\n") })
            val done = try {
                val sealed = fields.map { CustomField(java.util.UUID.randomUUID().toString(), it.label, it.type, it.value, it.isHidden) }
                batch {
                    repository.save(
                        NoteEntity(
                            id = id, folderId = notes.first().folderId, title = notes.first().title, description = "", body = body,
                            createdAt = 0L, updatedAt = 0L, isFavorite = notes.any { it.isFavorite }, isPinned = notes.any { it.isPinned },
                            colorIndex = notes.first().colorIndex
                        ),
                        fields = sealed
                    )
                    notes.mapNotNull { it.remindAt }.minOrNull()?.let { repository.setReminder(id, it) }
                    copyLinks(notes.map { it.id }, id)
                    notes.forEach { repository.deleteNote(it.id) }
                }
                true
            } catch (e: FieldCipherException) {
                false
            }
            onDone(id.takeIf { done })
        }
    }

    /** Undoes [mergeNotes]: the originals come back and the merged note goes to the trash. */
    fun undoMerge(mergedId: String, originals: List<String>) {
        viewModelScope.launch {
            batch {
                originals.forEach { repository.restoreNote(it) }
                repository.deleteNote(mergedId)
            }
        }
    }

    /** Stores the second half of the open note as a note of its own next to it, just as protected. */
    fun addSplit(id: String, title: String, body: String, onSaved: () -> Unit) {
        viewModelScope.launch {
            editorLock.withLock {
                val open = _editor.value
                repository.save(
                    NoteEntity(
                        id = id, folderId = open.folderId, title = title, description = "", body = body,
                        createdAt = 0L, updatedAt = 0L, isFavorite = false, isPinned = false, colorIndex = open.colorIndex,
                        isLocked = open.isLocked
                    ),
                    fields = null
                )
            }
            onSaved()
        }
    }

    // ---------- editor ----------

    private val _editor = MutableStateFlow(EditorUiState())
    val editor: StateFlow<EditorUiState> = _editor.asStateFlow()

    // Serializes opening, saving and closing so a quick close-and-reopen cannot race.
    private val editorLock = Mutex()

    /**
     * Opens [noteId] for editing. An id with no stored note starts a new, empty note in the
     * folder currently being browsed.
     */
    fun openEditor(noteId: String) {
        viewModelScope.launch {
            editorLock.withLock {
                val current = _editor.value
                if (current.noteId == noteId && current.isLoaded) return@withLock
                // Another note is still open (side-by-side layout): keep its changes before switching.
                if (current.noteId != null && current.isLoaded) finishLocked()
                val existing = repository.getNote(noteId)
                val loadedFields = if (existing != null) repository.loadFields(noteId) else NoteFieldsLoad.Ok(emptyList())
                _editor.value = if (existing != null) {
                    EditorUiState(
                        fields = (loadedFields as? NoteFieldsLoad.Ok)?.fields.orEmpty(),
                        fieldsReadable = loadedFields is NoteFieldsLoad.Ok,
                        noteId = noteId,
                        folderId = existing.folderId,
                        isLoaded = true,
                        isNewNote = false,
                        createdAt = existing.createdAt,
                        title = existing.title,
                        description = existing.description,
                        body = existing.body,
                        isFavorite = existing.isFavorite,
                        isPinned = existing.isPinned,
                        colorIndex = existing.colorIndex,
                        isLocked = existing.isLocked,
                        remindAt = existing.remindAt,
                        isArchived = existing.archivedAt != null
                    )
                } else {
                    val start = prepared.remove(noteId)
                    EditorUiState(
                        noteId = noteId,
                        folderId = if (start?.folderName != null) null else effectiveFolderId(),
                        newFolderName = start?.folderName,
                        isLoaded = true,
                        isNewNote = true,
                        startedNew = true,
                        title = start?.title.orEmpty(),
                        body = start?.body.orEmpty(),
                        // Text brought in from elsewhere is kept even if nothing more is typed.
                        isDirty = !start?.body.isNullOrBlank(),
                        contentDirty = !start?.body.isNullOrBlank()
                    )
                }
            }
        }
    }

    fun onTitleChange(value: String) =
        updateEditor { if (it.title == value) it else it.copy(title = value, isDirty = true, contentDirty = true) }

    fun onDescriptionChange(value: String) =
        updateEditor { if (it.description == value) it else it.copy(description = value, isDirty = true, contentDirty = true) }

    fun onBodyChange(value: String) =
        updateEditor { if (it.body == value) it else it.copy(body = value, isDirty = true, contentDirty = true) }

    fun onFieldsChange(fields: List<CustomField>) =
        updateEditor { if (!it.fieldsReadable || it.fields == fields) it else it.copy(fields = fields, isDirty = true, contentDirty = true) }

    fun onColorChange(index: Int) =
        updateEditor { if (it.colorIndex == index) it else it.copy(colorIndex = index, isDirty = true) }

    fun onFavoriteToggle() =
        updateEditor { it.copy(isFavorite = !it.isFavorite, isDirty = true) }

    fun onPinToggle() =
        updateEditor { it.copy(isPinned = !it.isPinned, isDirty = true) }

    /** Turns the extra passcode check of the open note on or off (saving it first if new). */
    fun setEditorLocked(locked: Boolean) {
        viewModelScope.launch {
            editorLock.withLock {
                val id = _editor.value.noteId ?: return@withLock
                persistLocked()
                if (repository.getNote(id) == null) return@withLock
                repository.setLocked(id, locked)
                _editor.update { if (it.noteId == id) it.copy(isLocked = locked) else it }
            }
        }
    }

    /** Sets or clears the reminder of the open note (saving it first if new) and schedules it. */
    fun setEditorReminder(remindAt: Long?) {
        viewModelScope.launch {
            editorLock.withLock {
                val id = _editor.value.noteId ?: return@withLock
                persistLocked()
                if (repository.getNote(id) == null) return@withLock
                repository.setReminder(id, remindAt)
                _editor.update { if (it.noteId == id) it.copy(remindAt = remindAt) else it }
            }
            com.zero7goat.taz.core.reminders.Reminders.scheduleCheck(appContext)
        }
    }

    private val _archivedFromEditor = MutableStateFlow<String?>(null)

    /** A note just archived from its editor, so the list can offer Undo. Cleared once shown. */
    val archivedFromEditor: StateFlow<String?> = _archivedFromEditor.asStateFlow()

    fun clearArchivedFromEditor() {
        _archivedFromEditor.value = null
    }

    /**
     * Archives the open note (saving it first if new) or brings it back. Archiving then closes the
     * editor, like leaving it.
     */
    fun setEditorArchived(archived: Boolean) {
        viewModelScope.launch {
            editorLock.withLock {
                val id = _editor.value.noteId ?: return@withLock
                persistLocked()
                if (repository.getNote(id) == null) return@withLock
                repository.setArchived(id, if (archived) System.currentTimeMillis() else null)
                _editor.update { if (it.noteId == id) it.copy(isArchived = archived) else it }
                if (archived) _archivedFromEditor.value = id
            }
        }
    }

    /** Built-in templates first, then the user's own. */
    val templates = repository.observeTemplates().map { custom ->
        com.zero7goat.taz.features.notes.domain.NoteTemplates.builtIn + custom.map {
            com.zero7goat.taz.features.notes.domain.NoteTemplate(it.id, it.name, it.title, it.body, builtIn = false)
        }
    }

    fun saveAsTemplate(name: String, title: String, body: String) {
        if (name.isBlank()) return
        viewModelScope.launch { repository.saveTemplate(name, title, body) }
    }

    fun deleteTemplate(id: String) {
        viewModelScope.launch { repository.deleteTemplate(id) }
    }

    /** Earlier versions of the open note, newest first. */
    fun versions(noteId: String) = repository.observeVersions(noteId)

    fun deleteVersion(id: String) {
        viewModelScope.launch { repository.deleteVersion(id) }
    }

    /** Saves the open note if it changed. Used when the app goes to the background. */
    fun saveDraft() {
        viewModelScope.launch { editorLock.withLock { persistLocked() } }
    }

    /** Saves the open note if it changed, then closes the editor. */
    fun closeEditor() {
        viewModelScope.launch {
            editorLock.withLock {
                finishLocked()
                _editor.value = EditorUiState()
            }
        }
    }

    /** Deletes the open note (if it was ever saved) and closes the editor. */
    fun deleteCurrent() {
        viewModelScope.launch {
            editorLock.withLock {
                // Saved first, so the trash (and a restore from it) holds the latest text.
                persistLocked()
                _editor.value.noteId?.let { id ->
                    val title = repository.getNote(id)?.title
                    repository.deleteNote(id)
                    if (title != null) UndoOffers.offer("${quoted(title)} moved to trash", onList = true) { restoreNotes(listOf(id)) }
                }
                _editor.value = EditorUiState()
            }
        }
    }

    /**
     * Saves the open note when the editor is left. A note created in this session that has been
     * emptied again (it may already have been saved while typing) is removed instead of kept blank.
     */
    private suspend fun finishLocked() {
        val draft = _editor.value
        val id = draft.noteId ?: return
        if (draft.isLoaded && draft.startedNew && !draft.isNewNote && draft.isBlank) {
            repository.purgeNote(id)
            return
        }
        persistLocked()
    }

    private fun updateEditor(transform: (EditorUiState) -> EditorUiState) {
        _editor.update { if (it.noteId == null || !it.isLoaded) it else transform(it) }
    }

    private suspend fun persistLocked() {
        val draft = _editor.value
        val id = draft.noteId ?: return
        if (!draft.isLoaded || !draft.isDirty) return
        if (draft.isNewNote && draft.isBlank) return // never save an empty new note
        val touch = draft.contentDirty || draft.isNewNote
        val folderId = if (draft.isNewNote && draft.newFolderName != null) topLevelFolder(draft.newFolderName) else draft.folderId

        val saved = try {
            repository.save(
                NoteEntity(
                    id = id,
                    folderId = folderId,
                    title = draft.title,
                    description = draft.description,
                    body = draft.body,
                    createdAt = draft.createdAt,
                    updatedAt = 0L,
                    isFavorite = draft.isFavorite,
                    isPinned = draft.isPinned,
                    colorIndex = draft.colorIndex
                ),
                // Unreadable fields are left exactly as stored, never replaced.
                fields = if (draft.fieldsReadable) draft.fields else null,
                touch = touch
            )
        } catch (e: FieldCipherException) {
            // The key is unavailable: save the note itself and keep the stored fields as they were.
            repository.save(
                NoteEntity(
                    id = id, folderId = folderId, title = draft.title, description = draft.description,
                    body = draft.body, createdAt = draft.createdAt, updatedAt = 0L, isFavorite = draft.isFavorite,
                    isPinned = draft.isPinned, colorIndex = draft.colorIndex
                ),
                fields = null,
                touch = touch
            )
        }
        _editor.update {
            if (it.noteId == id) it.copy(isNewNote = false, isDirty = false, contentDirty = false, createdAt = saved.createdAt, folderId = folderId) else it
        }
    }

    companion object {
        fun factory(context: Context): ViewModelProvider.Factory {
            val appContext = context.applicationContext
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val database = TazDatabase.getInstance(appContext)
                    val images = com.zero7goat.taz.core.storage.FileAccess.noteImages(appContext)
                    return NotesViewModel(
                        NoteRepository(database.noteDao(), images, cipher = KeystoreFieldCipher(), history = database.noteHistoryDao()),
                        FolderRepository(database.folderDao()),
                        appContext,
                        images,
                        TagRepository(database.tagDao()),
                        batch = { block -> database.withTransaction { block() } },
                        copyLinks = { from, to ->
                            val tags = TagRepository(database.tagDao())
                            val links = tags.observeTagsByItem(TagTarget.NOTE).first()
                            tags.setItemTags(TagTarget.NOTE, to, from.flatMap { links[it].orEmpty() }.map { it.id }.toSet())
                            val owner = com.zero7goat.taz.core.database.AttachmentOwner.NOTE.key
                            database.attachmentDao().getAll().filter { it.itemType == owner && it.itemId in from }.distinctBy { it.fileId }
                                .forEach { database.attachmentDao().upsert(it.copy(itemId = to)) }
                        },
                        folderAccess = com.zero7goat.taz.core.AppContainer.lockManager(appContext).folderAccess()
                    ) as T
                }
            }
        }
    }
}

/** What a new note starts with: text shared to TAZ, or the title and folder of a journal entry. */
data class NewNoteStart(val title: String = "", val body: String = "", val folderName: String? = null)

internal fun journalTitle(day: java.time.LocalDate): String =
    day.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.FULL))

/** A note as links see it. */
data class LinkableNote(val id: String, val title: String, val hidden: Boolean, val linksTo: Set<String>)

private data class ListFilters(val text: String, val favoritesOnly: Boolean, val folderId: String?, val archiveOnly: Boolean)

private fun buildUiState(
    everyNote: List<NoteEntity>,
    allFolders: List<FolderEntity>,
    filters: ListFilters,
    tags: Map<String, List<Tag>>
): NotesUiState {
    val (text, onlyFavorites, folderId, archive) = filters
    // Archived notes live only in the archive view; everywhere else they are left out.
    val (archived, active) = everyNote.partition { it.archivedAt != null }
    val allNotes = if (archive) archived else active
    val folderById = allFolders.associateBy { it.id }
    val current = folderId?.let { folderById[it] }
    val needle = text.trim()
    val browsing = needle.isEmpty() && !onlyFavorites && !archive

    val notes: List<NoteEntity>
    val folders: List<FolderEntity>
    if (browsing) {
        folders = allFolders.filter { it.parentId == current?.id }
        notes = allNotes.filter { note ->
            val noteFolderId = note.folderId
            if (current == null) {
                // Top level also catches a note whose folder no longer exists.
                noteFolderId == null || noteFolderId !in folderById
            } else {
                noteFolderId == current.id
            }
        }
    } else {
        folders = if (needle.isNotEmpty() && !onlyFavorites && !archive) {
            allFolders.filter { it.name.contains(needle, ignoreCase = true) }
        } else {
            emptyList()
        }
        notes = allNotes.filter { note ->
            (!onlyFavorites || note.isFavorite) && (needle.isEmpty() || note.matches(needle, tags[note.id].orEmpty()))
        }
    }

    val path = generateSequence(current) { folder -> folder.parentId?.let { folderById[it] } }
        .toList()
        .asReversed()

    return NotesUiState(
        notes = notes,
        folders = folders,
        allFolders = allFolders,
        currentFolder = current,
        path = path,
        isBrowsing = browsing,
        isLoading = false,
        hasContent = active.isNotEmpty() || allFolders.isNotEmpty(),
        favoritesOnly = onlyFavorites,
        archiveOnly = archive,
        archivedCount = archived.size,
        query = needle,
        tags = tags,
        itemsByFolder = active.groupingBy { it.folderId }.eachCount()
    )
}

/** Every word must appear in the title, description, text or a tag name of the note. */
private fun NoteEntity.matches(needle: String, tags: List<Tag>): Boolean =
    NoteSearch.matches(title, description, body + "\n" + tags.joinToString(" ") { it.name }, needle)
