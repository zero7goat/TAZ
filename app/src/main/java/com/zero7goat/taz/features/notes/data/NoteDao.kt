package com.zero7goat.taz.features.notes.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.zero7goat.taz.core.database.TrashRow
import kotlinx.coroutines.flow.Flow

/** One stored text and the row it belongs to. */
data class TextRow(val id: String, val text: String)

/** The stored rows. TAZ uses them through [SealedNoteDao], which encrypts and decrypts the text. */
@Dao
interface NoteDao {

    /** Inserts the note, or replaces it if the id already exists. */
    @Upsert
    suspend fun upsert(note: NoteEntity)

    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun getById(id: String): NoteEntity?

    /** Pinned notes first, then by last edit. This is only an ordering, not a section. */
    @Query("SELECT * FROM notes WHERE deletedAt IS NULL ORDER BY isPinned DESC, updatedAt DESC")
    fun observeAll(): Flow<List<NoteEntity>>

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun deleteById(id: String)

    // Pin, favorite and folder changes deliberately leave updatedAt untouched.
    @Query("UPDATE notes SET isFavorite = :isFavorite WHERE id = :id")
    suspend fun setFavorite(id: String, isFavorite: Boolean)

    @Query("UPDATE notes SET title = :title, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setTitle(id: String, title: String, updatedAt: Long)

    @Query("UPDATE notes SET isPinned = :isPinned WHERE id = :id")
    suspend fun setPinned(id: String, isPinned: Boolean)

    @Query("UPDATE notes SET isLocked = :locked WHERE id = :id")
    suspend fun setLocked(id: String, locked: Boolean)

    @Query("UPDATE notes SET remindAt = :remindAt WHERE id = :id")
    suspend fun setRemindAt(id: String, remindAt: Long?)

    @Query("UPDATE notes SET archivedAt = :archivedAt WHERE id = :id")
    suspend fun setArchived(id: String, archivedAt: Long?)

    /** Notes outside the trash with a reminder at or before [until]. */
    @Query("SELECT * FROM notes WHERE deletedAt IS NULL AND remindAt IS NOT NULL AND remindAt <= :until")
    suspend fun remindersDue(until: Long): List<NoteEntity>

    @Query("UPDATE notes SET folderId = :folderId WHERE id = :id")
    suspend fun setFolder(id: String, folderId: String?)

    /** Every note body, for finding which note images are still referenced. */
    @Query("SELECT id, body AS text FROM notes")
    suspend fun bodyRows(): List<TextRow>

    suspend fun getAllBodies(): List<String> = bodyRows().map { it.text }

    // Used only while encrypting notes from before 2.9 (NoteSealer).

    @Query(
        "SELECT id FROM notes WHERE (title != '' AND substr(title, 1, length(:mark)) != :mark) " +
            "OR (description != '' AND substr(description, 1, length(:mark)) != :mark) " +
            "OR (body != '' AND substr(body, 1, length(:mark)) != :mark)"
    )
    suspend fun plainIds(mark: String): List<String>

    @Query("UPDATE notes SET title = :title, description = :description, body = :body WHERE id = :id")
    suspend fun setTexts(id: String, title: String, description: String, body: String)

    // Trash. Moving to the trash only sets deletedAt; nothing is removed until the item is purged.

    @Query("UPDATE notes SET deletedAt = :deletedAt WHERE id = :id")
    suspend fun moveToTrash(id: String, deletedAt: Long)

    @Query("UPDATE notes SET deletedAt = NULL WHERE id = :id")
    suspend fun restoreFromTrash(id: String)

    @Query("SELECT id, title AS label, deletedAt, folderId FROM notes WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeTrash(): Flow<List<TrashRow>>

    @Query("SELECT id FROM notes WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun trashedBefore(cutoff: Long): List<String>

    @Query("SELECT id FROM notes WHERE deletedAt IS NOT NULL")
    suspend fun trashedIds(): List<String>

    // Used only by backup, restore and export.

    /** Every row including the trash. Used to recognise the database state after a restore. */
    @Query("SELECT * FROM notes")
    suspend fun getAll(): List<NoteEntity>

    /** Rows that are not in the trash: what a backup or export contains. */
    @Query("SELECT * FROM notes WHERE deletedAt IS NULL")
    suspend fun getAllActive(): List<NoteEntity>

    @Insert
    suspend fun insertAll(notes: List<NoteEntity>)

    // Custom fields (one encrypted blob per note, in their own table).

    @Query("SELECT * FROM note_fields WHERE noteId = :noteId")
    suspend fun getFields(noteId: String): NoteFieldsEntity?

    @Upsert
    suspend fun upsertFields(fields: NoteFieldsEntity)

    @Query("DELETE FROM note_fields WHERE noteId = :noteId")
    suspend fun deleteFields(noteId: String)

    /** Saves the note and its fields together: either both change or neither does. */
    @Transaction
    suspend fun saveWithFields(note: NoteEntity, fields: NoteFieldsEntity?) {
        upsert(note)
        if (fields == null) deleteFields(note.id) else upsertFields(fields)
    }

    @Query("SELECT * FROM note_fields WHERE noteId IN (SELECT id FROM notes WHERE deletedAt IS NULL)")
    suspend fun getAllActiveFields(): List<NoteFieldsEntity>

    @Insert
    suspend fun insertAllFields(fields: List<NoteFieldsEntity>)

    @Query("DELETE FROM notes")
    suspend fun deleteAll()
}
