package com.zero7goat.taz

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zero7goat.taz.core.database.AttachmentEntity
import com.zero7goat.taz.core.database.FolderEntity
import com.zero7goat.taz.core.database.NameSealer
import com.zero7goat.taz.core.database.SealedNames
import com.zero7goat.taz.core.database.TazDatabase
import com.zero7goat.taz.core.security.SealedText
import com.zero7goat.taz.core.tags.ItemTagEntity
import com.zero7goat.taz.core.tags.TagEntity
import com.zero7goat.taz.features.files.data.FileEntity
import com.zero7goat.taz.features.passkeys.PasskeyEntity
import com.zero7goat.taz.features.passwords.data.CategoryEntity
import com.zero7goat.taz.features.passwords.data.CredentialEntity
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Encrypted names, websites and tags on a real database file. Synthetic data only. */
@RunWith(AndroidJUnit4::class)
class SealedNamesTest {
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

    private fun onDisk(text: String): Boolean = File(context.getDatabasePath(NAME).parent!!).listFiles()!!
        .filter { it.name.startsWith(NAME) }.any { String(it.readBytes(), Charsets.ISO_8859_1).contains(text) }

    private val folders = listOf(FolderEntity("f1", "FILES", "zMARKfolder", null, 1), FolderEntity("f2", "FILES", "AMARKfolder", "f1", 1, isLocked = true))
    private fun login(i: Int, name: String = "MARKlogin$i") = CredentialEntity(
        id = "c$i", folderId = null, serviceName = name, websiteUrl = "https://MARKsite$i.example/", domain = "MARKsite$i.example",
        usernameCipher = byteArrayOf(1), passwordCipher = byteArrayOf(2), noteCipher = byteArrayOf(3), isFavorite = false, createdAt = 1, updatedAt = 2
    )
    private fun file(i: Int, name: String = "MARKfile$i.pdf") = FileEntity(
        id = "d$i", folderId = "f1", originalName = "MARKoriginal$i.pdf", displayName = name, mimeType = "application/pdf", sizeBytes = 5,
        storedPath = "vault/files/d$i", keywords = "MARKkeyword", description = "MARKdescription", isFavorite = false, createdAt = 1, updatedAt = 2
    )
    private val tags = listOf(TagEntity("t1", "MARKtagB", "marktagb", 1), TagEntity("t2", "MARKtagA", "marktaga", 1))
    private val category = CategoryEntity("k1", "MARKcategory", "key", "[\"MARKfield\"]", 1)
    private val passkey = PasskeyEntity("p1", "cred", "MARKrp.example", "MARKuser", "MARKdisplay", "aGk", byteArrayOf(1), 0, 1, 5)

    @Test fun oldNamesAreConvertedAndNothingReadableIsLeft() = runBlocking {
        val logins = (1..90).map { login(it) }
        val files = (1..90).map { file(it) }
        // As 2.9 stored them.
        db.rawFolderDao().insertAll(folders)
        db.rawCredentialDao().insertAll(logins)
        db.rawFileDao().insertAll(files)
        db.rawTagDao().insertAll(tags)
        db.rawCategoryDao().insertAll(listOf(category))
        db.rawPasskeyDao().upsert(passkey)
        db.credentialDao().moveToTrash("c5", 77)
        assertTrue(onDisk("MARK"))
        assertEquals("readable before the conversion", "MARKlogin7", db.credentialDao().getById("c7")!!.serviceName)

        assertTrue(NameSealer.run(db))
        val sql = db.openHelper.writableDatabase
        sql.execSQL("VACUUM")
        sql.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
        assertFalse("something readable is left on disk", onDisk("MARK") || onDisk("marktag"))
        assertFalse("nothing left to convert", NameSealer.run(db))

        db.close()
        open()
        assertEquals("sorted by name, whatever the case", listOf("AMARKfolder", "zMARKfolder"), db.folderDao().getAll().map { it.name })
        assertEquals(folders.toSet(), db.folderDao().observeAll().first().toSet())
        assertEquals(logins.map { listOf(it.id, it.serviceName, it.websiteUrl, it.domain) }.toSet(), db.credentialDao().getAll().map { listOf(it.id, it.serviceName, it.websiteUrl, it.domain) }.toSet())
        assertEquals("edit times stay", setOf(2L), db.credentialDao().getAll().map { it.updatedAt }.toSet())
        assertEquals("MARKlogin5", db.credentialDao().observeTrash().first().single().label)
        assertEquals(files.toSet(), db.fileDao().getAll().toSet())
        assertEquals(tags.toSet(), db.tagDao().getAll().toSet())
        assertEquals(listOf(category), db.categoryDao().getAll())
        assertEquals("MARKuser", db.passkeyDao().forRp("MARKrp.example").single().userName)
        assertTrue(db.passkeyDao().forRp("other.example").isEmpty())
    }

    @Test fun everythingWrittenNowIsEncrypted() = runBlocking {
        db.folderDao().upsert(folders[0])
        db.folderDao().update(folders[0].copy(name = "MARKrenamed"))
        db.credentialDao().upsert(login(1))
        db.credentialDao().setName("c1", "MARKsecond", 9)
        db.fileDao().insert(file(1))
        db.fileDao().updateMetadata("d1", "MARKnew.pdf", "MARKwords", "MARKabout", 9)
        db.fileDao().move("d1", null, "MARKmoved.pdf")
        db.fileDao().moveToTrash("d1", 3)
        db.fileDao().restoreFromTrash("d1", "MARKback.pdf")
        db.tagDao().insert(tags[0])
        db.tagDao().rename("t1", "MARKother", "markother")
        db.categoryDao().upsert(category)
        db.passkeyDao().upsert(passkey)
        val deleted = db.folderDao().deleteRemembering(db.folderDao().getAll().single())
        db.folderDao().undoDelete(deleted)

        assertFalse(onDisk("MARK") || onDisk("markother"))
        assertEquals("MARKrenamed", db.folderDao().getAll().single().name)
        assertEquals("MARKsecond", db.credentialDao().observeListRows().first().single().serviceName)
        val f = db.fileDao().getById("d1")!!
        assertEquals(listOf("MARKback.pdf", "MARKwords", "MARKabout", "MARKoriginal1.pdf"), listOf(f.displayName, f.keywords, f.description, f.originalName))
        assertEquals(listOf("MARKback.pdf"), db.fileDao().namesInFolder(null).map { it.displayName })
        db.attachmentDao().upsert(AttachmentEntity("NOTE", "n", "d1", 1))
        assertEquals("MARKback.pdf", db.attachmentDao().observeFiles("NOTE", "n").first().single().displayName)
    }

    @Test fun twoTagsCanNotHaveTheSameName() = runBlocking {
        db.tagDao().insertAll(tags)
        try {
            db.tagDao().insert(TagEntity("t3", "marktagA", "marktaga", 1))
            fail("a second tag with the same name was added")
        } catch (expected: SQLiteConstraintException) {
        }
        try {
            db.tagDao().rename("t1", "MARKtaga", "marktaga")
            fail("renamed to a taken name")
        } catch (expected: SQLiteConstraintException) {
        }
        db.tagDao().rename("t1", "MARKTAGB", "marktagb") // only the capitals change
        db.credentialDao().upsert(login(1))
        db.tagDao().insertLinks(listOf(ItemTagEntity("t1", "LOGIN", "c1"), ItemTagEntity("t2", "LOGIN", "c1")))
        assertEquals(listOf("MARKtagA", "MARKTAGB"), db.tagDao().observeItem("LOGIN", "c1").first().map { it.name })
        assertEquals(listOf(1, 1), db.tagDao().observeWithUsage().first().map { it.usage })
    }

    /** If a key is lost, a name says so, and saving the item does not destroy what is stored. */
    @Test fun anUnreadableNameIsNotOverwritten() = runBlocking {
        db.credentialDao().upsert(login(1))
        val stored = db.rawCredentialDao().getById("c1")!!
        val damaged = stored.copy(serviceName = SealedText.MARK + "gone1234:" + stored.serviceName.substringAfterLast(':'))
        db.rawCredentialDao().upsert(damaged)
        val shown = db.credentialDao().getById("c1")!!
        assertEquals(SealedNames.UNREADABLE, shown.serviceName)
        db.credentialDao().upsert(shown.copy(isFavorite = true))
        assertEquals(damaged.serviceName, db.rawCredentialDao().getById("c1")!!.serviceName)
        db.credentialDao().setName("c1", "Named again", 3)
        assertEquals("Named again", db.credentialDao().getById("c1")!!.serviceName)
        assertNull(db.credentialDao().getById("c2"))
    }

    private companion object {
        const val NAME = "sealed-names-test.db"
    }
}
