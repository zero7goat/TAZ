package com.zero7goat.taz

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zero7goat.taz.core.database.FolderEntity
import com.zero7goat.taz.core.database.TazDatabase
import com.zero7goat.taz.features.notes.data.NoteEntity
import com.zero7goat.taz.features.notes.data.NoteSealer
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Encrypted notes and folder undo on a real database file. Synthetic data only. */
@RunWith(AndroidJUnit4::class)
class SealedNotesTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var db: TazDatabase

    @Before fun setUp() {
        context.deleteDatabase(NAME)
        open()
    }

    private fun open() {
        db = Room.databaseBuilder(context, TazDatabase::class.java, NAME).build()
    }

    @After fun tearDown() {
        db.close()
        context.deleteDatabase(NAME)
    }

    private fun note(i: Int, folder: String? = null) = NoteEntity(
        id = "n$i", folderId = folder, title = "MARKERTITLE$i", description = "", body = "MARKERBODY$i " + "words ".repeat(300), createdAt = 1, updatedAt = 2,
        isFavorite = false, isPinned = false, colorIndex = 0
    )

    /** True if [text] is anywhere in the database's files. */
    private fun onDisk(text: String): Boolean = File(context.getDatabasePath(NAME).parent!!).listFiles()!!
        .filter { it.name.startsWith(NAME) }.any { String(it.readBytes(), Charsets.ISO_8859_1).contains(text) }

    @Test fun oldNotesAreConvertedAndNothingReadableIsLeft() = runBlocking {
        val notes = (1..60).map { note(it) }
        db.rawNoteDao().insertAll(notes) // as 2.8 stored them
        assertTrue(onDisk("MARKERTITLE7") && onDisk("MARKERBODY60"))
        assertEquals("readable before the conversion", "MARKERTITLE7", db.noteDao().getById("n7")!!.title)

        assertTrue(NoteSealer.sealTexts(db))
        val sql = db.openHelper.writableDatabase
        sql.execSQL("VACUUM")
        sql.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }

        assertFalse("titles left on disk", onDisk("MARKERTITLE"))
        assertFalse("texts left on disk", onDisk("MARKERBODY"))
        assertEquals(notes.sortedBy { it.id }, db.noteDao().getAll().sortedBy { it.id })
        assertFalse("nothing left to convert", NoteSealer.sealTexts(db))

        db.close()
        open() // the key is read again from the database and the Keystore
        assertEquals(notes.sortedBy { it.id }, db.noteDao().observeAll().first().sortedBy { it.id })
        db.noteDao().upsert(note(7).copy(title = "MARKERNEW"))
        assertEquals("MARKERNEW", db.noteDao().getById("n7")!!.title)
        assertFalse(onDisk("MARKERNEW"))
    }

    @Test fun aDeletedFolderComesBackWithItsContents() = runBlocking {
        val dao = db.folderDao()
        val outer = FolderEntity("outer", "NOTES", "Outer", null, 1)
        val middle = FolderEntity("middle", "NOTES", "Middle", "outer", 1, isLocked = true)
        listOf(outer, middle, FolderEntity("inner", "NOTES", "Inner", "middle", 1)).forEach { dao.upsert(it) }
        db.noteDao().insertAll(listOf(note(1, "middle"), note(2, "middle"), note(3, "outer")))

        val deleted = dao.deleteRemembering(middle)
        assertEquals("outer", db.noteDao().getById("n1")!!.folderId)
        db.noteDao().setFolder("n2", null) // moved elsewhere meanwhile
        dao.undoDelete(deleted)

        val folders = dao.getAll().associateBy { it.id }
        assertEquals(middle, folders["middle"])
        assertEquals("middle", folders["inner"]!!.parentId)
        assertEquals("middle", db.noteDao().getById("n1")!!.folderId)
        assertNull(db.noteDao().getById("n2")!!.folderId)
        assertEquals("outer", db.noteDao().getById("n3")!!.folderId)
    }

    private companion object {
        const val NAME = "sealed-test.db"
    }
}
