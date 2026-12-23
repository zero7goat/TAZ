package com.zero7goat.taz.core.database

import com.zero7goat.taz.core.ui.UndoOffers
import com.zero7goat.taz.core.ui.quoted
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import java.util.UUID

class FolderRepository(private val folderDao: FolderDao) {

    fun observeFolders(module: FolderModule): Flow<List<FolderEntity>> =
        folderDao.observeByModule(module.name)

    suspend fun getFolders(module: FolderModule): List<FolderEntity> =
        folderDao.getByModule(module.name)

    suspend fun createFolder(
        module: FolderModule,
        name: String,
        parentId: String? = null
    ): FolderEntity {
        val folder = FolderEntity(
            id = UUID.randomUUID().toString(),
            module = module.name,
            name = name,
            parentId = parentId,
            createdAt = System.currentTimeMillis()
        )
        folderDao.upsert(folder)
        return folder
    }

    suspend fun setLocked(folderId: String, locked: Boolean) = folderDao.setLocked(folderId, locked)

    suspend fun setLook(folderId: String, icon: String?, color: Int) = folderDao.setLook(folderId, icon, color)

    suspend fun updateFolder(folder: FolderEntity) {
        folderDao.update(folder)
    }

    /**
     * Moves [folder] (with everything inside) into [newParentId], or to the top level when null.
     * Refuses to put a folder inside itself or its own subfolders. Returns true if it moved.
     */
    suspend fun moveFolder(folder: FolderEntity, newParentId: String?): Boolean {
        val all = folderDao.getByModule(folder.module)
        if (!FolderTree.canMove(all, folder.id, newParentId)) return false
        val current = all.first { it.id == folder.id }
        if (current.parentId == newParentId) return false
        folderDao.update(current.copy(parentId = newParentId))
        return true
    }

    /**
     * Deletes the folder. Nothing inside is lost: subfolders and items move up to the folder's
     * parent (or to the top level).
     */
    suspend fun deleteFolder(folder: FolderEntity) {
        folderDao.deleteKeepingContents(folder)
    }

    /**
     * Deletes the folder and offers to undo it. [scope] outlives the page (the view model's).
     */
    suspend fun deleteFolderWithUndo(folder: FolderEntity, scope: CoroutineScope) {
        val current = folderDao.getByModule(folder.module).firstOrNull { it.id == folder.id } ?: return
        val deleted = folderDao.deleteRemembering(current)
        UndoOffers.offer("Folder ${quoted(current.name)} deleted") { scope.launch { folderDao.undoDelete(deleted) } }
    }

    /** Renames the folder and offers to undo it. */
    suspend fun renameFolderWithUndo(folder: FolderEntity, name: String, scope: CoroutineScope) {
        val clean = name.trim()
        val before = folderDao.getByModule(folder.module).firstOrNull { it.id == folder.id } ?: return
        if (clean.isEmpty() || clean == before.name) return
        folderDao.update(before.copy(name = clean))
        UndoOffers.offer("Renamed to ${quoted(clean)}") {
            scope.launch { folderDao.getByModule(folder.module).firstOrNull { it.id == folder.id }?.let { folderDao.update(it.copy(name = before.name)) } }
        }
    }

    /** Moves the folder and offers to undo it. */
    suspend fun moveFolderWithUndo(folder: FolderEntity, newParentId: String?, scope: CoroutineScope) {
        val before = folderDao.getByModule(folder.module).firstOrNull { it.id == folder.id } ?: return
        if (moveFolder(folder, newParentId)) {
            UndoOffers.offer("Folder ${quoted(before.name)} moved") { scope.launch { moveFolder(before, before.parentId) } }
        }
    }
}
