package com.zero7goat.taz.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Every schema change gets an explicit migration here. Keep the SQL identical to what
 * Room expects for the entity (see the exported JSON files in app/schemas).
 */
object TazMigrations {

    /** Version 2: adds the notes table. */
    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `notes` (" +
                    "`id` TEXT NOT NULL, " +
                    "`title` TEXT NOT NULL, " +
                    "`description` TEXT NOT NULL, " +
                    "`body` TEXT NOT NULL, " +
                    "`createdAt` INTEGER NOT NULL, " +
                    "`updatedAt` INTEGER NOT NULL, " +
                    "`isFavorite` INTEGER NOT NULL, " +
                    "`isPinned` INTEGER NOT NULL, " +
                    "`colorIndex` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`id`))"
            )
        }
    }

    /**
     * Version 3: notes can live in a folder. Existing notes get a null folderId (top level).
     * If a folder is deleted, its notes are kept and moved to the top level.
     */
    val MIGRATION_2_3: Migration = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "ALTER TABLE `notes` ADD COLUMN `folderId` TEXT " +
                    "REFERENCES `folders`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_notes_folderId` ON `notes` (`folderId`)")
        }
    }

    /**
     * Version 4: adds the credentials table (saved logins). Username, password and notes are
     * stored only as encrypted BLOBs. Notes, folders and everything else are left untouched.
     * If a folder is deleted, its entries are kept and moved to the top level.
     */
    val MIGRATION_3_4: Migration = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `credentials` (" +
                    "`id` TEXT NOT NULL, " +
                    "`folderId` TEXT, " +
                    "`serviceName` TEXT NOT NULL, " +
                    "`websiteUrl` TEXT NOT NULL, " +
                    "`domain` TEXT NOT NULL, " +
                    "`usernameCipher` BLOB NOT NULL, " +
                    "`passwordCipher` BLOB NOT NULL, " +
                    "`noteCipher` BLOB NOT NULL, " +
                    "`isFavorite` INTEGER NOT NULL, " +
                    "`createdAt` INTEGER NOT NULL, " +
                    "`updatedAt` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`id`), " +
                    "FOREIGN KEY(`folderId`) REFERENCES `folders`(`id`) " +
                    "ON UPDATE NO ACTION ON DELETE SET NULL)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_credentials_folderId` ON `credentials` (`folderId`)"
            )
        }
    }

    /**
     * Version 5: adds the files table (metadata of imported files; the files themselves live in
     * private storage, never in the database). Notes, logins and folders are left untouched.
     * If a folder is deleted, its files are kept and moved to the top level.
     */
    val MIGRATION_4_5: Migration = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `files` (" +
                    "`id` TEXT NOT NULL, " +
                    "`folderId` TEXT, " +
                    "`originalName` TEXT NOT NULL, " +
                    "`displayName` TEXT NOT NULL, " +
                    "`mimeType` TEXT NOT NULL, " +
                    "`sizeBytes` INTEGER NOT NULL, " +
                    "`storedPath` TEXT NOT NULL, " +
                    "`keywords` TEXT NOT NULL, " +
                    "`description` TEXT NOT NULL, " +
                    "`isFavorite` INTEGER NOT NULL, " +
                    "`createdAt` INTEGER NOT NULL, " +
                    "`updatedAt` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`id`), " +
                    "FOREIGN KEY(`folderId`) REFERENCES `folders`(`id`) " +
                    "ON UPDATE NO ACTION ON DELETE SET NULL)"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_files_folderId` ON `files` (`folderId`)")
        }
    }

    /**
     * Version 6: the trash. Adds a nullable `deletedAt` column to notes, credentials and files.
     * Every existing row gets NULL, meaning "not in the trash", so nothing about existing data
     * changes. The statements are plain ALTER TABLEs (no table is dropped or rebuilt), so an
     * interrupted migration is rolled back by SQLite's transaction and the old data stays intact.
     */
    val MIGRATION_5_6_SQL: List<String> = listOf(
        "ALTER TABLE `notes` ADD COLUMN `deletedAt` INTEGER",
        "ALTER TABLE `credentials` ADD COLUMN `deletedAt` INTEGER",
        "ALTER TABLE `files` ADD COLUMN `deletedAt` INTEGER"
    )

    val MIGRATION_5_6: Migration = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MIGRATION_5_6_SQL.forEach { db.execSQL(it) }
        }
    }

    /**
     * Version 7: tags, categories and custom fields.
     *
     * Only adds: four new, empty tables and two columns on `credentials`. Every existing login gets
     * the category "login" (what every entry was before) and no custom fields (NULL). No existing
     * row, value or ciphertext is read, changed or re-encrypted. Room runs a migration inside one
     * transaction, so if any statement fails nothing is applied and the version stays 6.
     */
    val MIGRATION_6_7_SQL: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `tags` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
            "`normalizedName` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_tags_normalizedName` ON `tags` (`normalizedName`)",
        "CREATE TABLE IF NOT EXISTS `item_tags` (`tagId` TEXT NOT NULL, `itemType` TEXT NOT NULL, " +
            "`itemId` TEXT NOT NULL, PRIMARY KEY(`tagId`, `itemType`, `itemId`), " +
            "FOREIGN KEY(`tagId`) REFERENCES `tags`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE INDEX IF NOT EXISTS `index_item_tags_itemType_itemId` ON `item_tags` (`itemType`, `itemId`)",
        "CREATE INDEX IF NOT EXISTS `index_item_tags_tagId` ON `item_tags` (`tagId`)",
        "CREATE TABLE IF NOT EXISTS `credential_categories` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
            "`icon` TEXT NOT NULL, `fieldsJson` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        "CREATE TABLE IF NOT EXISTS `note_fields` (`noteId` TEXT NOT NULL, `fieldsCipher` BLOB NOT NULL, " +
            "PRIMARY KEY(`noteId`), FOREIGN KEY(`noteId`) REFERENCES `notes`(`id`) " +
            "ON UPDATE NO ACTION ON DELETE CASCADE )",
        "ALTER TABLE `credentials` ADD COLUMN `category` TEXT NOT NULL DEFAULT 'login'",
        "ALTER TABLE `credentials` ADD COLUMN `fieldsCipher` BLOB"
    )

    val MIGRATION_6_7: Migration = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MIGRATION_6_7_SQL.forEach { db.execSQL(it) }
        }
    }


    /**
     * Version 8 (TAZ 2.0). Only adds: four new, empty tables and new columns with safe defaults.
     * Every existing login, note and file keeps its data exactly; none is read, changed or
     * re-encrypted here. Files are encrypted later, one at a time, by VaultFileMigrator, which can be
     * interrupted safely. Room runs this inside one transaction: if any statement fails nothing is
     * applied and the version stays 7.
     */
    val MIGRATION_7_8_SQL: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `app_links` (`packageName` TEXT NOT NULL, `credentialId` TEXT NOT NULL, " +
            "`createdAt` INTEGER NOT NULL, PRIMARY KEY(`packageName`, `credentialId`), " +
            "FOREIGN KEY(`credentialId`) REFERENCES `credentials`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE INDEX IF NOT EXISTS `index_app_links_credentialId` ON `app_links` (`credentialId`)",
        "CREATE TABLE IF NOT EXISTS `note_versions` (`id` TEXT NOT NULL, `noteId` TEXT NOT NULL, " +
            "`title` TEXT NOT NULL, `description` TEXT NOT NULL, `body` TEXT NOT NULL, `savedAt` INTEGER NOT NULL, " +
            "PRIMARY KEY(`id`), FOREIGN KEY(`noteId`) REFERENCES `notes`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE INDEX IF NOT EXISTS `index_note_versions_noteId` ON `note_versions` (`noteId`)",
        "CREATE TABLE IF NOT EXISTS `note_templates` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
            "`title` TEXT NOT NULL, `body` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        "ALTER TABLE `credentials` ADD COLUMN `historyCipher` BLOB",
        "ALTER TABLE `credentials` ADD COLUMN `isLocked` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `notes` ADD COLUMN `isLocked` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `notes` ADD COLUMN `remindAt` INTEGER",
        "ALTER TABLE `files` ADD COLUMN `isLocked` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `files` ADD COLUMN `encryption` INTEGER NOT NULL DEFAULT 0",
        "CREATE TABLE IF NOT EXISTS `passkeys` (`id` TEXT NOT NULL, `credentialId` TEXT NOT NULL, `rpId` TEXT NOT NULL, " +
            "`userName` TEXT NOT NULL, `userDisplayName` TEXT NOT NULL, `userHandle` TEXT NOT NULL, `privateKeyCipher` BLOB NOT NULL, " +
            "`signCount` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `lastUsedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_passkeys_credentialId` ON `passkeys` (`credentialId`)",
        "CREATE INDEX IF NOT EXISTS `index_passkeys_rpId` ON `passkeys` (`rpId`)"
    )

    val MIGRATION_7_8: Migration = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MIGRATION_7_8_SQL.forEach { db.execSQL(it) }
        }
    }

    /**
     * Version 9 (TAZ 2.4). Adds two columns: the note archive (null = not archived) and the folder
     * lock (0 = not locked). Every existing note and folder keeps its values; no row is read or rewritten.
     */
    val MIGRATION_8_9_SQL: List<String> = listOf(
        "ALTER TABLE `notes` ADD COLUMN `archivedAt` INTEGER",
        "ALTER TABLE `folders` ADD COLUMN `isLocked` INTEGER NOT NULL DEFAULT 0"
    )

    val MIGRATION_8_9: Migration = object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MIGRATION_8_9_SQL.forEach { db.execSQL(it) }
        }
    }

    /**
     * Version 10 (TAZ 2.5). Folders and logins get an optional icon and colour (null and 0 keep the
     * old look), and a new table links files to notes and logins. Nothing existing is rewritten.
     */
    val MIGRATION_9_10_SQL: List<String> = listOf(
        "ALTER TABLE `folders` ADD COLUMN `icon` TEXT",
        "ALTER TABLE `folders` ADD COLUMN `color` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `credentials` ADD COLUMN `icon` TEXT",
        "ALTER TABLE `credentials` ADD COLUMN `color` INTEGER NOT NULL DEFAULT 0",
        "CREATE TABLE IF NOT EXISTS `attachments` (`itemType` TEXT NOT NULL, `itemId` TEXT NOT NULL, " +
            "`fileId` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`itemType`, `itemId`, `fileId`), " +
            "FOREIGN KEY(`fileId`) REFERENCES `files`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE INDEX IF NOT EXISTS `index_attachments_itemType_itemId` ON `attachments` (`itemType`, `itemId`)",
        "CREATE INDEX IF NOT EXISTS `index_attachments_fileId` ON `attachments` (`fileId`)"
    )

    val MIGRATION_9_10: Migration = object : Migration(9, 10) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MIGRATION_9_10_SQL.forEach { db.execSQL(it) }
        }
    }

    /** 2.7: text read from files, encrypted, for search. */
    val MIGRATION_10_11_SQL: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `file_text` (`fileId` TEXT NOT NULL, `textCipher` BLOB, `source` TEXT NOT NULL, " +
            "`readerVersion` INTEGER NOT NULL, `readAt` INTEGER NOT NULL, PRIMARY KEY(`fileId`), " +
            "FOREIGN KEY(`fileId`) REFERENCES `files`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "ALTER TABLE `files` ADD COLUMN `expiresAt` INTEGER"
    )

    val MIGRATION_10_11: Migration = object : Migration(10, 11) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MIGRATION_10_11_SQL.forEach { db.execSQL(it) }
        }
    }

    /**
     * Version 12 (TAZ 2.9). Adds the table for the key that note text is encrypted with. No note is
     * read or changed here: NoteSealer encrypts them afterwards, and can be stopped at any time.
     */
    val MIGRATION_11_12_SQL: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `vault_keys` (`id` TEXT NOT NULL, `wrapped` BLOB NOT NULL, " +
            "`createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))"
    )

    val MIGRATION_11_12: Migration = object : Migration(11, 12) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MIGRATION_11_12_SQL.forEach { db.execSQL(it) }
        }
    }

    val ALL: Array<Migration> = arrayOf(
        MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7,
        MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12
    )
}
