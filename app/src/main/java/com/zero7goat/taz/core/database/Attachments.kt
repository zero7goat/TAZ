package com.zero7goat.taz.core.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Query
import androidx.room.Upsert
import com.zero7goat.taz.features.files.data.FileEntity
import kotlinx.coroutines.flow.Flow

/**
 * A stored file attached to a note or a login (TAZ 2.5). The file itself stays in Files: this only
 * links to it, so one file can be attached to several items. Deleting the file for good removes
 * its links (cascade); links of a note or login are removed when that item is deleted for good.
 */
@Entity(
    tableName = "attachments",
    primaryKeys = ["itemType", "itemId", "fileId"],
    foreignKeys = [
        ForeignKey(
            entity = FileEntity::class,
            parentColumns = ["id"],
            childColumns = ["fileId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["itemType", "itemId"]), Index(value = ["fileId"])]
)
data class AttachmentEntity(
    /** [AttachmentOwner.key]. */
    val itemType: String,
    val itemId: String,
    val fileId: String,
    val createdAt: Long
)

/** What a file can be attached to. [key] is stored and must never change. */
enum class AttachmentOwner(val key: String) {
    NOTE("NOTE"), LOGIN("LOGIN");

    companion object {
        fun fromKey(key: String): AttachmentOwner? = entries.firstOrNull { it.key == key }
    }
}

@Dao
interface AttachmentDao {
    @Upsert
    suspend fun upsert(link: AttachmentEntity)

    @Query("DELETE FROM attachments WHERE itemType = :itemType AND itemId = :itemId AND fileId = :fileId")
    suspend fun delete(itemType: String, itemId: String, fileId: String)

    @Query("DELETE FROM attachments WHERE itemType = :itemType AND itemId = :itemId")
    suspend fun deleteForItem(itemType: String, itemId: String)

    /** The attached files of an item that are not in the trash, oldest attachment first. */
    @Query(
        "SELECT files.* FROM attachments JOIN files ON files.id = attachments.fileId " +
            "WHERE attachments.itemType = :itemType AND attachments.itemId = :itemId AND files.deletedAt IS NULL " +
            "ORDER BY attachments.createdAt ASC"
    )
    fun observeFiles(itemType: String, itemId: String): Flow<List<FileEntity>>

    @Query("SELECT * FROM attachments")
    suspend fun getAll(): List<AttachmentEntity>

    @Query("DELETE FROM attachments")
    suspend fun deleteAll()

    /** Removes links whose note or login no longer exists (the file side is a foreign key). */
    @Query(
        "DELETE FROM attachments WHERE (itemType = 'NOTE' AND itemId NOT IN (SELECT id FROM notes)) " +
            "OR (itemType = 'LOGIN' AND itemId NOT IN (SELECT id FROM credentials))"
    )
    suspend fun deleteOrphans(): Int
}
