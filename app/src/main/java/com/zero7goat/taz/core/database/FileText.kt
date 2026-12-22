package com.zero7goat.taz.core.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import com.zero7goat.taz.features.files.data.FileEntity
import kotlinx.coroutines.flow.Flow

/**
 * The text TAZ read from a stored file (TAZ 2.7): the words in a PDF or text file, or what OCR
 * found in a photo or scan. It is as private as the file, so it is kept encrypted with the same
 * key ([textCipher], null when there was no text). It is only used to search, can always be read
 * again from the file, and is never included in backups. Deleting the file removes it (cascade).
 */
@Entity(
    tableName = "file_text",
    foreignKeys = [
        ForeignKey(entity = FileEntity::class, parentColumns = ["id"], childColumns = ["fileId"], onDelete = ForeignKey.CASCADE)
    ]
)
data class FileTextEntity(
    @PrimaryKey val fileId: String,
    val textCipher: ByteArray?,
    /** [FileTextSource.key]: where the text came from. */
    val source: String,
    /** Bumped when reading gets better, so older results are read again. */
    val readerVersion: Int,
    val readAt: Long
) {
    override fun equals(other: Any?): Boolean =
        other is FileTextEntity && other.fileId == fileId && other.readAt == readAt && other.readerVersion == readerVersion
    override fun hashCode(): Int = fileId.hashCode()
    override fun toString(): String = "FileTextEntity(fileId=$fileId, source=$source)"
}

/** How a file's text was found. [key] is stored and must never change. */
enum class FileTextSource(val key: String) {
    /** A plain text file (txt, md, csv…). */
    PLAIN("PLAIN"),
    /** The text layer of a PDF. */
    PDF("PDF"),
    /** OCR of an image, or of PDF pages without a text layer. */
    OCR("OCR"),
    /** Nothing readable (unsupported type, empty, or unreadable). */
    NONE("NONE");

    companion object {
        fun fromKey(key: String): FileTextSource = entries.firstOrNull { it.key == key } ?: NONE
    }
}

@Dao
interface FileTextDao {
    @Upsert
    suspend fun upsert(text: FileTextEntity)

    @Query("SELECT * FROM file_text WHERE fileId = :fileId")
    suspend fun get(fileId: String): FileTextEntity?

    @Query("SELECT * FROM file_text WHERE fileId = :fileId")
    fun observe(fileId: String): Flow<FileTextEntity?>

    @Query("SELECT * FROM file_text WHERE textCipher IS NOT NULL")
    fun observeWithText(): Flow<List<FileTextEntity>>

    /** Files outside the trash that have not been read yet, or were read by an older reader. */
    @Query(
        "SELECT files.* FROM files LEFT JOIN file_text ON file_text.fileId = files.id " +
            "WHERE files.deletedAt IS NULL AND (file_text.fileId IS NULL OR file_text.readerVersion < :readerVersion) " +
            "ORDER BY files.createdAt DESC"
    )
    suspend fun filesToRead(readerVersion: Int): List<FileEntity>

    @Query("SELECT COUNT(*) FROM file_text WHERE textCipher IS NOT NULL")
    fun observeCount(): Flow<Int>

    @Query("DELETE FROM file_text WHERE fileId = :fileId")
    suspend fun delete(fileId: String)

    @Query("DELETE FROM file_text")
    suspend fun deleteAll()
}
