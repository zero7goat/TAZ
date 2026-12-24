package com.zero7goat.taz.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.zero7goat.taz.core.security.KeystoreFieldCipher
import com.zero7goat.taz.core.security.VaultMode
import com.zero7goat.taz.features.notes.data.SealedNoteDao
import com.zero7goat.taz.features.notes.data.SealedNoteHistoryDao
import com.zero7goat.taz.core.tags.ItemTagEntity
import com.zero7goat.taz.core.tags.TagDao
import com.zero7goat.taz.core.tags.TagEntity
import com.zero7goat.taz.features.notes.data.NoteFieldsEntity
import com.zero7goat.taz.features.passwords.data.CategoryDao
import com.zero7goat.taz.features.passwords.data.CategoryEntity
import com.zero7goat.taz.features.autofill.AppLinkDao
import com.zero7goat.taz.features.autofill.AppLinkEntity
import com.zero7goat.taz.features.passkeys.PasskeyDao
import com.zero7goat.taz.features.passkeys.PasskeyEntity
import com.zero7goat.taz.features.notes.data.NoteHistoryDao
import com.zero7goat.taz.features.notes.data.NoteTemplateEntity
import com.zero7goat.taz.features.notes.data.NoteVersionEntity
import com.zero7goat.taz.features.files.data.FileDao
import com.zero7goat.taz.features.files.data.FileEntity
import com.zero7goat.taz.features.notes.data.NoteDao
import com.zero7goat.taz.features.notes.data.NoteEntity
import com.zero7goat.taz.features.passwords.data.CredentialDao
import com.zero7goat.taz.features.passwords.data.CredentialEntity

/**
 * TAZ's single Room database. Each schema change bumps the version and adds an explicit
 * migration in [TazMigrations]. Destructive fallback is deliberately never enabled.
 */
@Database(
    entities = [
        FolderEntity::class, NoteEntity::class, CredentialEntity::class, FileEntity::class,
        TagEntity::class, ItemTagEntity::class, CategoryEntity::class, NoteFieldsEntity::class,
        AppLinkEntity::class, NoteVersionEntity::class, NoteTemplateEntity::class, PasskeyEntity::class,
        AttachmentEntity::class, FileTextEntity::class, VaultKeyEntity::class
    ],
    version = 12,
    exportSchema = true
)
abstract class TazDatabase : RoomDatabase() {

    abstract fun rawFolderDao(): FolderDao

    abstract fun rawTagDao(): TagDao

    abstract fun rawCategoryDao(): CategoryDao

    /** The notes as stored. Only the converter needs this; everything else uses [noteDao]. */
    abstract fun rawNoteDao(): NoteDao

    abstract fun vaultKeyDao(): VaultKeyDao

    /** Encrypts notes and names with this vault's own key. */
    val vaultText by lazy { VaultText(vaultKeyDao(), KeystoreFieldCipher()) }

    private val names by lazy { SealedNames(vaultText) }
    private val sealedFolders by lazy { SealedFolderDao(rawFolderDao(), names) }
    private val sealedCredentials by lazy { SealedCredentialDao(rawCredentialDao(), names) }
    private val sealedFiles by lazy { SealedFileDao(rawFileDao(), names) }
    private val sealedTags by lazy { SealedTagDao(rawTagDao(), names) }
    private val sealedCategories by lazy { SealedCategoryDao(rawCategoryDao(), names) }
    private val sealedPasskeys by lazy { SealedPasskeyDao(rawPasskeyDao(), names) }
    private val sealedAttachments by lazy { SealedAttachmentDao(rawAttachmentDao(), sealedFiles) }

    // The tables as TAZ uses them. The raw ones hold encrypted names and are only for the converter.
    fun folderDao(): FolderDao = sealedFolders
    fun credentialDao(): CredentialDao = sealedCredentials
    fun fileDao(): FileDao = sealedFiles
    fun tagDao(): TagDao = sealedTags
    fun categoryDao(): CategoryDao = sealedCategories
    fun passkeyDao(): PasskeyDao = sealedPasskeys
    fun attachmentDao(): AttachmentDao = sealedAttachments

    abstract fun nameSealingDao(): NameSealingDao

    private val sealedNotes by lazy { SealedNoteDao(rawNoteDao(), vaultText) }
    private val sealedHistory by lazy { SealedNoteHistoryDao(rawNoteHistoryDao(), vaultText) }

    fun noteDao(): NoteDao = sealedNotes

    abstract fun rawCredentialDao(): CredentialDao

    abstract fun rawFileDao(): FileDao

    abstract fun fileTextDao(): FileTextDao

    abstract fun appLinkDao(): AppLinkDao

    abstract fun rawNoteHistoryDao(): NoteHistoryDao

    fun noteHistoryDao(): NoteHistoryDao = sealedHistory

    abstract fun rawPasskeyDao(): PasskeyDao

    abstract fun rawAttachmentDao(): AttachmentDao

    companion object {
        // DO NOT RENAME: existing user data depends on this exact value (see DataIdentityTest).
        const val DATABASE_NAME = "taz.db"

        /** The empty decoy vault the duress passcode opens. Never holds real data. */
        const val DECOY_DATABASE_NAME = "taz_decoy.db"

        @Volatile
        private var instance: TazDatabase? = null

        @Volatile
        private var decoyInstance: TazDatabase? = null

        /**
         * The shared database of the vault being shown (see VaultMode). Both stay open once used,
         * so switching vaults never closes a database that some screen is still reading.
         */
        fun getInstance(context: Context): TazDatabase =
            if (VaultMode.isDecoy) {
                decoyInstance ?: synchronized(this) {
                    decoyInstance ?: create(context, DECOY_DATABASE_NAME).also { decoyInstance = it }
                }
            } else {
                instance ?: synchronized(this) {
                    instance ?: create(context, DATABASE_NAME).also { instance = it }
                }
            }

        /** Closes both instances and forgets them. Used only when all data is erased. */
        fun closeAndForget() {
            synchronized(this) {
                instance?.close()
                instance = null
                decoyInstance?.close()
                decoyInstance = null
            }
        }

        fun create(context: Context, name: String = DATABASE_NAME): TazDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                TazDatabase::class.java,
                name
            )
                .addMigrations(*TazMigrations.ALL)
                .build()
    }
}
