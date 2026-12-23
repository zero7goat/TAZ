package com.zero7goat.taz.features.notes.data

import com.zero7goat.taz.core.database.TrashRow
import com.zero7goat.taz.core.database.VaultText
import com.zero7goat.taz.core.security.FieldCipherException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** What a note shows when its text can't be decrypted on this phone (its key was lost). */
object UnreadableNote {
    const val TITLE = "Can't be read on this phone"
    const val BODY = "The key that protects this note is gone. Restore a backup to get it back."

    fun isOne(note: NoteEntity) = note.title == TITLE && note.body == BODY
}

// DO NOT CHANGE: stored notes depend on these exact values.
internal object NoteAad {
    fun note(id: String, field: String) = "taz.notetext.v1|$id|$field"
    fun version(id: String, field: String) = "taz.noteversion.v1|$id|$field"
    fun template(id: String, field: String) = "taz.notetemplate.v1|$id|$field"
}

/**
 * The notes table as the rest of TAZ sees it: titles, descriptions and text are encrypted on the
 * way in and decrypted on the way out. Every caller goes through this; only the converter uses
 * [raw]. A note that can't be decrypted is shown as [UnreadableNote] and can't be overwritten.
 */
class SealedNoteDao(private val raw: NoteDao, private val text: VaultText) : NoteDao by raw {

    private class Opened(val stored: NoteEntity, val note: NoteEntity)

    /** Lists are read again after every change; only the notes that changed are decrypted again. */
    private val cache = ConcurrentHashMap<String, Opened>()

    private suspend fun open(stored: NoteEntity): NoteEntity {
        cache[stored.id]?.let { if (it.stored == stored) return it.note }
        val title = text.open(stored.title, NoteAad.note(stored.id, "title"))
        val description = text.open(stored.description, NoteAad.note(stored.id, "description"))
        val body = text.open(stored.body, NoteAad.note(stored.id, "body"))
        if (title == null || description == null || body == null) {
            return stored.copy(title = UnreadableNote.TITLE, description = "", body = UnreadableNote.BODY)
        }
        return stored.copy(title = title, description = description, body = body).also { cache[stored.id] = Opened(stored, it) }
    }

    private suspend fun seal(note: NoteEntity, key: VaultText.Key): NoteEntity = withContext(Dispatchers.Default) {
        note.copy(
            title = text.seal(note.title, key, NoteAad.note(note.id, "title")),
            description = text.seal(note.description, key, NoteAad.note(note.id, "description")),
            body = text.seal(note.body, key, NoteAad.note(note.id, "body"))
        )
    }

    private suspend fun openAll(stored: List<NoteEntity>) = withContext(Dispatchers.Default) { stored.map { open(it) } }

    /** Refuses to write over text that can't be read now: it may become readable again. */
    private suspend fun guard(id: String) {
        val stored = raw.getById(id) ?: return
        if (UnreadableNote.isOne(open(stored))) throw FieldCipherException("This note can't be read on this phone")
    }

    override suspend fun upsert(note: NoteEntity) {
        guard(note.id)
        raw.upsert(seal(note, text.current()))
    }

    override suspend fun saveWithFields(note: NoteEntity, fields: NoteFieldsEntity?) {
        guard(note.id)
        raw.saveWithFields(seal(note, text.current()), fields)
    }

    override suspend fun insertAll(notes: List<NoteEntity>) {
        if (notes.isEmpty()) return
        val key = text.current()
        raw.insertAll(notes.map { seal(it, key) })
    }

    override suspend fun setTitle(id: String, title: String, updatedAt: Long) {
        guard(id)
        raw.setTitle(id, text.seal(title, text.current(), NoteAad.note(id, "title")), updatedAt)
    }

    override suspend fun getById(id: String): NoteEntity? = raw.getById(id)?.let { stored -> withContext(Dispatchers.Default) { open(stored) } }

    override fun observeAll(): Flow<List<NoteEntity>> = raw.observeAll().map { rows ->
        val ids = rows.mapTo(HashSet(rows.size)) { it.id }
        cache.keys.retainAll(ids)
        rows.map { open(it) }
    }.flowOn(Dispatchers.Default)

    override suspend fun remindersDue(until: Long) = openAll(raw.remindersDue(until))
    override suspend fun getAll() = openAll(raw.getAll())
    override suspend fun getAllActive() = openAll(raw.getAllActive())

    override suspend fun bodyRows(): List<TextRow> = withContext(Dispatchers.Default) {
        raw.bodyRows().map { TextRow(it.id, text.open(it.text, NoteAad.note(it.id, "body")) ?: throw FieldCipherException("A note can't be read")) }
    }

    override suspend fun getAllBodies(): List<String> = bodyRows().map { it.text }

    override fun observeTrash(): Flow<List<TrashRow>> = raw.observeTrash().map { rows ->
        rows.map { it.copy(label = text.open(it.label, NoteAad.note(it.id, "title")) ?: UnreadableNote.TITLE) }
    }.flowOn(Dispatchers.Default)
}

/** The same for earlier versions of notes and for templates. */
class SealedNoteHistoryDao(private val raw: NoteHistoryDao, private val text: VaultText) : NoteHistoryDao by raw {

    private suspend fun open(row: NoteVersionEntity): NoteVersionEntity {
        val title = text.open(row.title, NoteAad.version(row.id, "title"))
        val description = text.open(row.description, NoteAad.version(row.id, "description"))
        val body = text.open(row.body, NoteAad.version(row.id, "body"))
        return if (title == null || description == null || body == null) row.copy(title = UnreadableNote.TITLE, description = "", body = UnreadableNote.BODY)
        else row.copy(title = title, description = description, body = body)
    }

    /** Null when it can't be read: a template is only offered, never shown as damaged. */
    private suspend fun open(row: NoteTemplateEntity): NoteTemplateEntity? {
        val name = text.open(row.name, NoteAad.template(row.id, "name")) ?: return null
        val title = text.open(row.title, NoteAad.template(row.id, "title")) ?: return null
        val body = text.open(row.body, NoteAad.template(row.id, "body")) ?: return null
        return row.copy(name = name, title = title, body = body)
    }

    override suspend fun insertVersion(version: NoteVersionEntity) = raw.insertVersion(seal(version, text, text.current()))

    override fun observeVersions(noteId: String): Flow<List<NoteVersionEntity>> =
        raw.observeVersions(noteId).map { rows -> rows.map { open(it) } }.flowOn(Dispatchers.Default)

    override suspend fun latestVersion(noteId: String): NoteVersionEntity? = raw.latestVersion(noteId)?.let { open(it) }

    override suspend fun versionBodyRows(): List<TextRow> = withContext(Dispatchers.Default) {
        raw.versionBodyRows().map { TextRow(it.id, text.open(it.text, NoteAad.version(it.id, "body")) ?: throw FieldCipherException("A version can't be read")) }
    }

    override suspend fun getAllVersionBodies(): List<String> = versionBodyRows().map { it.text }

    override fun observeTemplates(): Flow<List<NoteTemplateEntity>> =
        raw.observeTemplates().map { rows -> rows.mapNotNull { open(it) }.sortedBy { it.name.lowercase() } }.flowOn(Dispatchers.Default)

    override suspend fun getAllTemplates(): List<NoteTemplateEntity> = raw.getAllTemplates().mapNotNull { open(it) }

    override suspend fun upsertTemplate(template: NoteTemplateEntity) = raw.upsertTemplate(seal(template, text, text.current()))

    companion object {
        internal fun seal(v: NoteVersionEntity, text: VaultText, key: VaultText.Key) = v.copy(
            title = text.seal(v.title, key, NoteAad.version(v.id, "title")),
            description = text.seal(v.description, key, NoteAad.version(v.id, "description")),
            body = text.seal(v.body, key, NoteAad.version(v.id, "body"))
        )

        internal fun seal(t: NoteTemplateEntity, text: VaultText, key: VaultText.Key) = t.copy(
            name = text.seal(t.name, key, NoteAad.template(t.id, "name")),
            title = text.seal(t.title, key, NoteAad.template(t.id, "title")),
            body = text.seal(t.body, key, NoteAad.template(t.id, "body"))
        )
    }
}
