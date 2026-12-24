package com.zero7goat.taz.features.notes.data

import android.content.Context
import androidx.room.withTransaction
import com.zero7goat.taz.core.database.TazDatabase
import com.zero7goat.taz.core.security.SealedText
import com.zero7goat.taz.core.storage.FileAccess
import com.zero7goat.taz.core.storage.VaultPaths
import java.io.File
import java.util.concurrent.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Encrypts notes, earlier versions, templates and note pictures stored before TAZ 2.9, a few at a
 * time in the background. Every text is opened again and compared before it replaces the plain one,
 * in the same transaction. Stopping at any moment is safe: readers tell plain and encrypted text
 * and pictures apart, and the rest is converted on the next start. Edit times are not changed.
 */
object NoteSealer {
    private const val BATCH = 25

    suspend fun run(context: Context) = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val database = TazDatabase.getInstance(app)
        // Remembers, across restarts, that plain text may still sit in freed parts of the database file.
        val leftovers = File(VaultPaths.root(app), ".compact-notes")
        val notes = sealTexts(database) { leftovers.createNewFile() }
        val names = com.zero7goat.taz.core.database.NameSealer.run(database) { leftovers.createNewFile() }
        if (notes || names) leftovers.createNewFile()
        if (leftovers.exists()) try {
            val db = database.openHelper.writableDatabase
            db.execSQL("VACUUM")
            db.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
            leftovers.delete()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Busy or no space: tried again next start.
        }
        FileAccess.noteImages(app).encryptPlain()
    }

    /** Converts all plain text. True if there was any. [before] runs once before the first change. */
    suspend fun sealTexts(database: TazDatabase, before: () -> Unit = {}): Boolean {
        val text = database.vaultText
        val notes = database.rawNoteDao()
        val history = database.rawNoteHistoryDao()
        var any = false

        suspend fun convert(ids: List<String>, one: suspend (String) -> Unit) {
            if (ids.isEmpty()) return
            if (!any) before()
            any = true
            ids.chunked(BATCH).forEach { batch -> database.withTransaction { batch.forEach { one(it) } } }
        }

        suspend fun sealed(plain: String, key: com.zero7goat.taz.core.database.VaultText.Key, aad: String): String {
            if (SealedText.isSealed(plain)) return plain
            val stored = text.seal(plain, key, aad)
            check(text.open(stored, aad) == plain) { "Check failed" }
            return stored
        }

        convert(notes.plainIds(SealedText.MARK)) { id ->
            val note = notes.getById(id) ?: return@convert
            val key = text.current()
            notes.setTexts(
                id, sealed(note.title, key, NoteAad.note(id, "title")),
                sealed(note.description, key, NoteAad.note(id, "description")), sealed(note.body, key, NoteAad.note(id, "body"))
            )
        }
        convert(history.plainVersionIds(SealedText.MARK)) { id ->
            val v = history.versionById(id) ?: return@convert
            val key = text.current()
            history.setVersionTexts(
                id, sealed(v.title, key, NoteAad.version(id, "title")),
                sealed(v.description, key, NoteAad.version(id, "description")), sealed(v.body, key, NoteAad.version(id, "body"))
            )
        }
        val plainTemplates = history.getAllTemplates().filter { t -> listOf(t.name, t.title, t.body).any { it.isNotEmpty() && !SealedText.isSealed(it) } }
        convert(plainTemplates.map { it.id }) { id ->
            val t = history.getAllTemplates().firstOrNull { it.id == id } ?: return@convert
            val key = text.current()
            history.upsertTemplate(
                t.copy(
                    name = sealed(t.name, key, NoteAad.template(id, "name")),
                    title = sealed(t.title, key, NoteAad.template(id, "title")),
                    body = sealed(t.body, key, NoteAad.template(id, "body"))
                )
            )
        }
        return any
    }
}
