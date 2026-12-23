package com.zero7goat.taz.features.files.presentation

import com.zero7goat.taz.core.ui.UndoOffers
import com.zero7goat.taz.core.ui.quoted
import com.zero7goat.taz.core.database.FolderAccess
import com.zero7goat.taz.core.security.folderAccess

import androidx.room.withTransaction
import com.zero7goat.taz.core.storage.FileAccess
import com.zero7goat.taz.core.storage.VaultPaths
import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.zero7goat.taz.core.database.FolderEntity
import com.zero7goat.taz.core.database.FolderModule
import com.zero7goat.taz.core.database.FolderRepository
import com.zero7goat.taz.core.database.TazDatabase
import com.zero7goat.taz.core.tags.Tag
import com.zero7goat.taz.core.tags.TagRepository
import com.zero7goat.taz.core.tags.TagTarget
import kotlinx.coroutines.flow.flowOf
import com.zero7goat.taz.core.storage.VaultFileStore
import com.zero7goat.taz.features.files.data.ExternalFile
import com.zero7goat.taz.features.files.data.FileEntity
import com.zero7goat.taz.features.files.data.FileRepository
import com.zero7goat.taz.features.files.data.ImportFailure
import com.zero7goat.taz.features.files.data.ImportResult
import com.zero7goat.taz.features.files.domain.DateFilter
import com.zero7goat.taz.features.files.domain.FileCategory
import com.zero7goat.taz.features.files.domain.FileSort
import com.zero7goat.taz.features.files.domain.FilesQuery
import com.zero7goat.taz.features.files.domain.formatFileSize
import com.zero7goat.taz.features.files.data.ZipItem
import com.zero7goat.taz.features.files.data.ZipTools
import androidx.compose.ui.graphics.asAndroidBitmap
import com.zero7goat.taz.features.files.domain.SizeFilter
import com.zero7goat.taz.features.files.domain.selectFiles
import java.io.File
import java.util.concurrent.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the files screen shows. See [com.zero7goat.taz.features.files.domain.FileSelection]. */
data class FilesUiState(
    val files: List<FileEntity> = emptyList(),
    val folders: List<FolderEntity> = emptyList(),
    val allFolders: List<FolderEntity> = emptyList(),
    val currentFolder: FolderEntity? = null,
    val path: List<FolderEntity> = emptyList(),
    val isBrowsing: Boolean = true,
    val isLoading: Boolean = true,
    val query: FilesQuery = FilesQuery(),
    /** Tags of each file, by id. */
    val tags: Map<String, List<Tag>> = emptyMap(),
    /** How many files sit directly in each folder (null = top level), for folder cards. */
    val itemsByFolder: Map<String?, Int> = emptyMap()
)

data class ImportProgress(val current: Int, val total: Int)

class FilesViewModel(
    private val repository: FileRepository,
    private val folderRepository: FolderRepository,
    tagRepository: TagRepository? = null,
    /** Runs several writes as one, so the list refreshes once (a database transaction in the app). */
    private val batch: suspend (suspend () -> Unit) -> Unit = { it() },
    /** Which locked folders are open; search and filter results leave out what the others hold. */
    folderAccess: Flow<FolderAccess> = flowOf(FolderAccess.OPEN),
    /** App-private folder for files being made; null in tests that make none. */
    private val workRoot: File? = null
) : ViewModel() {

    private val query = MutableStateFlow(FilesQuery())

    val uiState: StateFlow<FilesUiState> = combine(
        repository.observeFiles(),
        folderRepository.observeFolders(FolderModule.FILES),
        query,
        tagRepository?.observeTagsByItem(TagTarget.FILE) ?: flowOf(emptyMap()),
        repository.observeFoundInside(query.map { it.text })
    ) { files, folders, currentQuery, tags, foundInside ->
        val selection = selectFiles(files, folders, currentQuery, System.currentTimeMillis(), foundInside = foundInside)
        FilesUiState(
            files = selection.files,
            folders = selection.folders,
            allFolders = folders,
            currentFolder = selection.currentFolder,
            path = selection.path,
            isBrowsing = selection.isBrowsing,
            isLoading = false,
            query = currentQuery,
            tags = tags,
            itemsByFolder = files.groupingBy { it.folderId }.eachCount()
        )
    }.combine(folderAccess) { state, access ->
        if (state.isBrowsing) state else state.copy(
            files = state.files.filter { !access.hides(state.allFolders, it.folderId) },
            folders = state.folders.filter { !access.hides(state.allFolders, it.parentId) }
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FilesUiState())

    private val _importProgress = MutableStateFlow<ImportProgress?>(null)
    val importProgress: StateFlow<ImportProgress?> = _importProgress.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)

    /** One-off messages for the screen to show (import results). */
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    init {
        // Remove what an interrupted import or an earlier session left behind. Best effort.
        viewModelScope.launch {
            try {
                repository.cleanupLeftovers()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Nothing to do: leftovers are harmless and will be retried next time.
            }
        }
    }

    // ---------- search, filters, folders ----------

    fun onQueryChange(text: String) = query.update { it.copy(text = text) }

    /** Gives a folder its own icon (null = plain folder) and colour (0 = default). */
    fun setFolderLook(folder: FolderEntity, icon: String?, color: Int) {
        viewModelScope.launch { folderRepository.setLook(folder.id, icon, color) }
    }

    /** Locks or unlocks a folder: a locked one asks for the passcode before it opens. */
    fun setFolderLocked(folder: FolderEntity, locked: Boolean) {
        viewModelScope.launch { folderRepository.setLocked(folder.id, locked) }
    }

    fun setFavoritesOnly(value: Boolean) = query.update { it.copy(favoritesOnly = value) }

    fun setSort(sort: FileSort) = query.update { it.copy(sort = sort) }

    fun setTypeFilter(category: FileCategory?) = query.update { it.copy(typeFilter = category) }

    fun setSizeFilter(filter: SizeFilter) = query.update { it.copy(sizeFilter = filter) }

    fun setDateFilter(filter: DateFilter) = query.update { it.copy(dateFilter = filter) }

    fun resetFilters() = query.update {
        it.copy(sort = FileSort.NAME_ASC, typeFilter = null, sizeFilter = SizeFilter.ANY, dateFilter = DateFilter.ANY)
    }

    /** Shows the contents of [folderId], or the top level when null. */
    fun openFolder(folderId: String?) = query.update { it.copy(folderId = folderId) }

    /** Creates a folder inside [parentId] (a subfolder), or at the top level when null. */
    fun createFolder(name: String, parentId: String?) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch { folderRepository.createFolder(FolderModule.FILES, trimmed, parentId) }
    }

    /** Moves a folder with everything in it; never into itself or its own subfolders. */
    /** A small in-memory preview of an image file, or null (see [FileThumbnails]). */
    suspend fun thumbnail(file: FileEntity, sizePx: Int) = FileThumbnails.load(repository, file, sizePx)

    fun moveFolder(folder: FolderEntity, parentId: String?) {
        viewModelScope.launch { folderRepository.moveFolderWithUndo(folder, parentId, viewModelScope) }
    }

    /** Puts trashed files back (Undo). */
    fun restoreFiles(ids: Collection<String>) {
        val targets = ids.toList()
        viewModelScope.launch { batch { targets.forEach { repository.restore(it) } } }
    }

    /** Moves each file back to the folder it was in (Undo). */
    fun moveBack(previous: Map<String, String?>) {
        viewModelScope.launch {
            batch { previous.forEach { (id, folderId) -> repository.getFile(id)?.let { repository.moveFile(it, folderId) } } }
        }
    }

    fun renameFolder(folder: FolderEntity, name: String) {
        viewModelScope.launch { folderRepository.renameFolderWithUndo(folder, name, viewModelScope) }
    }

    /** Deletes the folder and its subfolders. Files inside are kept and move to the top level. */
    fun deleteFolder(folder: FolderEntity) {
        viewModelScope.launch { folderRepository.deleteFolderWithUndo(folder, viewModelScope) }
    }

    private suspend fun effectiveFolderId(): String? {
        val id = query.value.folderId ?: return null
        return if (folderRepository.getFolders(FolderModule.FILES).any { it.id == id }) id else null
    }

    // ---------- import ----------

    /** Copies the chosen documents into private storage, one after another, in the folder being browsed. */
    /** Moves a capture (photo, video, scan, recording) into the vault, then deletes the temporary file. */
    fun importCaptured(file: java.io.File) = importFiles(listOf(Uri.fromFile(file)), cleanup = listOf(file))

    /**
     * Saves a drawn-on copy of image [original] as a new file next to it ("name (marked up).jpg").
     * The original is not changed. The plain copy lives in [workDir] (app-private cache) only while
     * it is encrypted into the vault, then it is deleted.
     */
    suspend fun importMarkedUp(original: FileEntity, image: android.graphics.Bitmap, workDir: java.io.File): Boolean {
        val png = original.mimeType == "image/png"
        val base = original.displayName.substringBeforeLast('.').ifBlank { "Image" }.take(80)
        val dir = java.io.File(workDir, java.util.UUID.randomUUID().toString())
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            try {
                dir.mkdirs()
                val temp = java.io.File(dir, "$base (marked up)." + (if (png) "png" else "jpg"))
                temp.outputStream().use { out ->
                    image.compress(if (png) android.graphics.Bitmap.CompressFormat.PNG else android.graphics.Bitmap.CompressFormat.JPEG, 92, out)
                }
                val result = repository.importUri(Uri.fromFile(temp), original.folderId)
                result is ImportResult.Imported
            } catch (e: Exception) {
                false
            } finally {
                dir.deleteRecursively()
            }
        }
    }

    /**
     * Stores a new file made inside TAZ (joined pages, an edited picture…) in [folderId]. [write] fills
     * a plain temporary copy in app-private cache, which is deleted once it is encrypted. Null on failure.
     */
    suspend fun saveNew(name: String, folderId: String?, write: (File) -> Unit): FileEntity? =
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            val dir = File(workRoot ?: return@withContext null, java.util.UUID.randomUUID().toString())
            try {
                dir.mkdirs()
                val temp = File(dir, com.zero7goat.taz.core.storage.sanitizeFileName(name))
                write(temp)
                (repository.importUri(Uri.fromFile(temp), folderId) as? ImportResult.Imported)?.file
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            } catch (e: OutOfMemoryError) {
                null
            } finally {
                dir.deleteRecursively()
            }
        }

    /** Packs [files] into one ZIP next to them. */
    fun zip(files: List<FileEntity>) {
        if (files.isEmpty()) return
        viewModelScope.launch {
            val name = if (files.size == 1) files.first().displayName.substringBeforeLast('.').ifBlank { "Files" } + ".zip" else "Files.zip"
            val folder = files.map { it.folderId }.distinct().singleOrNull()
            val saved = saveNew(name, folder) { target -> ZipTools.create(files.map { f -> f.displayName to { repository.openContent(f) } }, target) }
            _messages.tryEmit(if (saved != null) "Saved as \"${saved.displayName}\"" else "Couldn't make the ZIP. Check free storage.")
        }
    }

    /** Saves smaller copies of [files] (pictures) next to them. The originals stay. */
    fun makeSmaller(files: List<FileEntity>) {
        viewModelScope.launch {
            var before = 0L
            var after = 0L
            var made = 0
            files.forEach { file ->
                val source = kotlinx.coroutines.withContext(Dispatchers.IO) { repository.resolveBlob(file) } ?: return@forEach
                val saved = saveNew(file.displayName.substringBeforeLast('.').ifBlank { "Image" } + " (smaller).jpg", file.folderId) { target ->
                    val image = decodeImageForViewer(source, SMALLER_SIDE)?.bitmap?.asAndroidBitmap() ?: error("Not a picture")
                    target.outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, it) }
                    if (target.length() >= file.sizeBytes) error("Already small")
                }
                if (saved != null) { made++; before += file.sizeBytes; after += saved.sizeBytes }
            }
            _messages.tryEmit(
                when (made) {
                    0 -> "Already about as small as it gets"
                    1 -> "Saved a smaller copy: ${formatFileSize(before)} → ${formatFileSize(after)}"
                    else -> "Saved $made smaller copies: ${formatFileSize(before)} → ${formatFileSize(after)}"
                }
            )
        }
    }

    /** Unpacks [items] of the ZIP [file] into a new folder next to it, or a single one beside it. */
    fun unzip(file: FileEntity, items: List<ZipItem>) {
        viewModelScope.launch {
            val zip = kotlinx.coroutines.withContext(Dispatchers.IO) { repository.resolveBlob(file) }
            if (zip == null) {
                _messages.tryEmit("The stored copy of this file is missing")
                return@launch
            }
            val folderId = if (items.size == 1) file.folderId else {
                folderRepository.createFolder(FolderModule.FILES, file.displayName.substringBeforeLast('.').ifBlank { "Unpacked" }.take(60), file.folderId).id
            }
            var done = 0
            items.forEach { item ->
                val limit = zip.usableSpace / 3
                if (saveNew(item.name, folderId) { ZipTools.extract(zip, item, it, limit) } != null) done++
            }
            _messages.tryEmit(
                when {
                    done == items.size && done == 1 -> "\"${items.first().name}\" is now in Files"
                    done == items.size -> "Unpacked $done files into a new folder"
                    else -> "Unpacked $done of ${items.size} files. The others couldn't be read."
                }
            )
        }
    }

    fun setExpiresAt(file: FileEntity, expiresAt: Long?) {
        viewModelScope.launch { repository.setExpiresAt(file.id, expiresAt) }
    }

    /** The text TAZ read from the file, or null when there is none (yet). */
    fun observeText(fileId: String): Flow<String?> = repository.observeText(fileId)

    fun importFiles(uris: List<Uri>, cleanup: List<java.io.File> = emptyList()) {
        if (uris.isEmpty()) return
        if (_importProgress.value != null) {
            cleanup.forEach { it.delete() }
            _messages.tryEmit("An import is already running")
            return
        }
        _importProgress.value = ImportProgress(0, uris.size)
        viewModelScope.launch {
            var imported = 0
            var failed = 0
            var lastFailure: ImportFailure? = null
            try {
                val folderId = effectiveFolderId()
                uris.forEachIndexed { index, uri ->
                    _importProgress.value = ImportProgress(index + 1, uris.size)
                    when (val result = repository.importUri(uri, folderId)) {
                        is ImportResult.Imported -> imported++
                        is ImportResult.Failed -> {
                            failed++
                            lastFailure = result.reason
                        }
                    }
                }
            } finally {
                _importProgress.value = null
                cleanup.forEach { it.delete() }
            }
            _messages.tryEmit(importSummary(imported, failed, lastFailure))
        }
    }

    private fun importSummary(imported: Int, failed: Int, lastFailure: ImportFailure?): String {
        val reason = when (lastFailure) {
            ImportFailure.NOT_ENOUGH_STORAGE -> "Not enough free storage"
            ImportFailure.CANNOT_READ -> "The file could not be read"
            ImportFailure.STORAGE_ERROR -> "A storage error occurred"
            null -> ""
        }
        val files = { n: Int -> if (n == 1) "1 file" else "$n files" }
        return when {
            failed == 0 -> "Imported ${files(imported)}"
            imported == 0 -> "Import failed. $reason."
            else -> "Imported ${files(imported)}, ${files(failed)} failed. $reason."
        }
    }

    // ---------- single files ----------

    fun observeFile(id: String): Flow<FileEntity?> = repository.observeFile(id)

    /** Every file outside the trash (the image viewer swipes through those in the same folder). */
    fun observeAllFiles(): Flow<List<FileEntity>> = repository.observeFiles()

    /** The stored copy if it exists and its recorded path is safe, otherwise null. */
    fun resolveBlob(file: FileEntity): File? = repository.resolveBlob(file)

    fun setLocked(id: String, locked: Boolean) {
        viewModelScope.launch { repository.setLocked(id, locked) }
    }

    suspend fun prepareExternal(file: FileEntity): ExternalFile = repository.prepareExternal(file)

    fun toggleFavorite(file: FileEntity) {
        viewModelScope.launch { repository.setFavorite(file.id, !file.isFavorite) }
    }

    fun updateDetails(file: FileEntity, displayName: String, keywords: String, description: String) {
        viewModelScope.launch { repository.updateDetails(file, displayName, keywords, description) }
    }

    /** Changes only the name. */
    fun rename(file: FileEntity, name: String) {
        viewModelScope.launch {
            val before = repository.getFile(file.id) ?: return@launch
            repository.updateDetails(before, name, before.keywords, before.description)
            val after = repository.getFile(file.id)?.displayName ?: return@launch
            if (after != before.displayName) UndoOffers.offer("Renamed to ${quoted(after)}") {
                viewModelScope.launch { repository.getFile(file.id)?.let { repository.updateDetails(it, before.displayName, it.keywords, it.description) } }
            }
        }
    }

    fun moveFile(file: FileEntity, folderId: String?) {
        viewModelScope.launch { repository.moveFile(file, folderId) }
    }

    fun deleteFile(file: FileEntity) {
        viewModelScope.launch {
            repository.delete(file)
            UndoOffers.offer("${quoted(file.displayName)} moved to trash", onList = true) { restoreFiles(listOf(file.id)) }
        }
    }

    // ---------- several files at once ----------

    /** Moves the files to the trash (restorable for 30 days). Stored copies stay until purged. */
    fun deleteFiles(files: List<FileEntity>) {
        viewModelScope.launch { batch { files.forEach { repository.delete(it) } } }
    }

    /**
     * Moves the files one after another, so each gets a unique name in the destination
     * (" (2)" style) even when two selected files share a name.
     */
    fun moveFiles(files: List<FileEntity>, folderId: String?) {
        viewModelScope.launch { batch { files.forEach { repository.moveFile(it, folderId) } } }
    }

    fun setFavorite(files: List<FileEntity>, isFavorite: Boolean) {
        viewModelScope.launch { batch { files.forEach { repository.setFavorite(it.id, isFavorite) } } }
    }

    /** Creates a folder inside [parentId] right away and returns its id (used by the folder picker). */
    suspend fun createFolderNow(name: String, parentId: String?): String? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        return folderRepository.createFolder(FolderModule.FILES, trimmed, parentId).id
    }

    companion object {
        private const val SMALLER_SIDE = 1600

        fun factory(context: Context): ViewModelProvider.Factory {
            val appContext = context.applicationContext
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val database = TazDatabase.getInstance(appContext)
                    val repository = FileRepository(
                        dao = database.fileDao(),
                        store = VaultFileStore(VaultPaths.root(appContext)),
                        cipher = FileAccess.cipher(),
                        appContext = appContext,
                        textDao = database.fileTextDao()
                    )
                    return FilesViewModel(
                        repository,
                        FolderRepository(database.folderDao()),
                        TagRepository(database.tagDao()),
                        batch = { block -> database.withTransaction { block() } },
                        folderAccess = com.zero7goat.taz.core.AppContainer.lockManager(appContext).folderAccess(),
                        workRoot = File(appContext.cacheDir, "making")
                    ) as T
                }
            }
        }
    }
}
