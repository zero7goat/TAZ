package com.zero7goat.taz.core.database

import androidx.room.withTransaction
import com.zero7goat.taz.core.security.SealedText

/**
 * Encrypts the names, websites and tags stored before TAZ 3.0, a few at a time. Every text is
 * opened again and compared before it replaces the plain one, in the same transaction. Stopping at
 * any moment is safe: plain and encrypted text are told apart, and the rest follows next start.
 */
object NameSealer {
    private const val BATCH = 40

    /** True if there was any plain text. [before] runs once, before the first change. */
    suspend fun run(database: TazDatabase, before: () -> Unit = {}): Boolean {
        val text = database.vaultText
        val write = database.nameSealingDao()
        var any = false

        suspend fun <T> convert(table: String, read: suspend () -> List<T>, id: (T) -> String, fields: Map<String, (T) -> String>, store: suspend (String, Map<String, String>) -> Unit) {
            fun plain(row: T) = fields.values.any { field -> field(row).let { it.isNotEmpty() && !SealedText.isSealed(it) } }
            val ids = read().filter { plain(it) }.map(id)
            if (ids.isEmpty()) return
            if (!any) before()
            any = true
            ids.chunked(BATCH).forEach { chunk ->
                database.withTransaction {
                    val key = text.current()
                    // Read again inside the transaction: something may have been edited meanwhile.
                    val rows = read().associateBy(id)
                    chunk.forEach { rowId ->
                        val row = rows[rowId] ?: return@forEach
                        store(rowId, fields.mapValues { (name, field) ->
                            val value = field(row)
                            if (SealedText.isSealed(value)) value else {
                                val aad = SealedNames.aad(table, rowId, name)
                                text.seal(value, key, aad).also { check(text.open(it, aad) == value) { "Check failed" } }
                            }
                        })
                    }
                }
            }
        }

        convert("folders", { database.rawFolderDao().getAll() }, { it.id }, mapOf("name" to { it.name })) { id, v ->
            write.folder(id, v.getValue("name"))
        }
        convert(
            "credentials", { database.rawCredentialDao().getAll() }, { it.id },
            mapOf("name" to { it.serviceName }, "url" to { it.websiteUrl }, "domain" to { it.domain })
        ) { id, v -> write.credential(id, v.getValue("name"), v.getValue("url"), v.getValue("domain")) }
        convert(
            "files", { database.rawFileDao().getAll() }, { it.id },
            mapOf("original" to { it.originalName }, "name" to { it.displayName }, "keywords" to { it.keywords }, "description" to { it.description })
        ) { id, v -> write.file(id, v.getValue("original"), v.getValue("name"), v.getValue("keywords"), v.getValue("description")) }
        convert("tags", { database.rawTagDao().getAll() }, { it.id }, mapOf("name" to { it.name }, "key" to { it.normalizedName })) { id, v ->
            write.tag(id, v.getValue("name"), v.getValue("key"))
        }
        convert("credential_categories", { database.rawCategoryDao().getAll() }, { it.id }, mapOf("name" to { it.name }, "fields" to { it.fieldsJson })) { id, v ->
            write.category(id, v.getValue("name"), v.getValue("fields"))
        }
        convert(
            "passkeys", { database.rawPasskeyDao().getAll() }, { it.id },
            mapOf("site" to { it.rpId }, "user" to { it.userName }, "display" to { it.userDisplayName })
        ) { id, v -> write.passkey(id, v.getValue("site"), v.getValue("user"), v.getValue("display")) }
        return any
    }
}
