package com.zero7goat.taz.core.database

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** A deleted folder and the ids of what sat directly in it. */
class DeletedFolder(
    val folder: FolderEntity,
    val subfolders: List<String>,
    val notes: List<String>,
    val credentials: List<String>,
    val files: List<String>
)

@Dao
interface FolderDao {

    @Query("SELECT * FROM folders WHERE module = :module ORDER BY name ASC")
    fun observeByModule(module: String): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders WHERE module = :module ORDER BY name ASC")
    suspend fun getByModule(module: String): List<FolderEntity>

    @Query("SELECT * FROM folders ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<FolderEntity>>

    @Upsert
    suspend fun upsert(folder: FolderEntity)

    @Update
    suspend fun update(folder: FolderEntity)

    @Delete
    suspend fun delete(folder: FolderEntity)

    @Query("UPDATE folders SET isLocked = :locked WHERE id = :id")
    suspend fun setLocked(id: String, locked: Boolean)

    @Query("UPDATE folders SET icon = :icon, color = :color WHERE id = :id")
    suspend fun setLook(id: String, icon: String?, color: Int)

    @Query("DELETE FROM folders WHERE id = :id")
    suspend fun deleteById(id: String)

    // Deleting a folder without losing anything: its subfolders and items move up one level.

    @Query("UPDATE folders SET parentId = :newParentId WHERE parentId = :folderId")
    suspend fun reparentSubfolders(folderId: String, newParentId: String?)

    @Query("UPDATE notes SET folderId = :newFolderId WHERE folderId = :folderId")
    suspend fun moveNotesOut(folderId: String, newFolderId: String?)

    @Query("UPDATE credentials SET folderId = :newFolderId WHERE folderId = :folderId")
    suspend fun moveCredentialsOut(folderId: String, newFolderId: String?)

    @Query("UPDATE files SET folderId = :newFolderId WHERE folderId = :folderId")
    suspend fun moveFilesOut(folderId: String, newFolderId: String?)

    /**
     * Deletes [folder] but keeps everything in it: its subfolders, notes, logins and files (also
     * those in the trash) move to the folder's parent, or to the top level. All in one transaction,
     * so an interruption leaves either the old state or the new one, never something in between.
     */
    @Transaction
    suspend fun deleteKeepingContents(folder: FolderEntity) {
        val parent = folder.parentId
        reparentSubfolders(folder.id, parent)
        moveNotesOut(folder.id, parent)
        moveCredentialsOut(folder.id, parent)
        moveFilesOut(folder.id, parent)
        deleteById(folder.id)
    }

    // What sits directly in a folder, so deleting it can be undone.

    @Query("SELECT id FROM folders WHERE parentId = :folderId")
    suspend fun subfolderIds(folderId: String): List<String>

    @Query("SELECT id FROM notes WHERE folderId = :folderId")
    suspend fun noteIdsIn(folderId: String): List<String>

    @Query("SELECT id FROM credentials WHERE folderId = :folderId")
    suspend fun credentialIdsIn(folderId: String): List<String>

    @Query("SELECT id FROM files WHERE folderId = :folderId")
    suspend fun fileIdsIn(folderId: String): List<String>

    // Put back only what is still where the deletion left it; anything moved since stays there.

    @Query("UPDATE folders SET parentId = :folderId WHERE id = :id AND parentId IS :from")
    suspend fun putSubfolderBack(id: String, folderId: String, from: String?)

    @Query("UPDATE notes SET folderId = :folderId WHERE id = :id AND folderId IS :from")
    suspend fun putNoteBack(id: String, folderId: String, from: String?)

    @Query("UPDATE credentials SET folderId = :folderId WHERE id = :id AND folderId IS :from")
    suspend fun putCredentialBack(id: String, folderId: String, from: String?)

    @Query("UPDATE files SET folderId = :folderId WHERE id = :id AND folderId IS :from")
    suspend fun putFileBack(id: String, folderId: String, from: String?)

    /** Deletes [folder] like [deleteKeepingContents] and returns what it held. */
    @Transaction
    suspend fun deleteRemembering(folder: FolderEntity): DeletedFolder {
        val deleted = DeletedFolder(folder, subfolderIds(folder.id), noteIdsIn(folder.id), credentialIdsIn(folder.id), fileIdsIn(folder.id))
        deleteKeepingContents(folder)
        return deleted
    }

    /** Brings a deleted folder back with what it held. */
    @Transaction
    suspend fun undoDelete(deleted: DeletedFolder) {
        val folder = deleted.folder
        val left = folder.parentId
        // Its parent may have been deleted meanwhile: then it comes back at the top level.
        val parent = left?.takeIf { exists(it) > 0 }
        upsert(folder.copy(parentId = parent))
        deleted.subfolders.forEach { putSubfolderBack(it, folder.id, parent) }
        deleted.notes.forEach { putNoteBack(it, folder.id, parent) }
        deleted.credentials.forEach { putCredentialBack(it, folder.id, parent) }
        deleted.files.forEach { putFileBack(it, folder.id, parent) }
    }

    @Query("SELECT COUNT(*) FROM folders WHERE id = :id")
    suspend fun exists(id: String): Int

    // Used only by backup and restore.

    @Query("SELECT * FROM folders")
    suspend fun getAll(): List<FolderEntity>

    @Insert
    suspend fun insertAll(folders: List<FolderEntity>)

    @Query("DELETE FROM folders")
    suspend fun deleteAll()
}
