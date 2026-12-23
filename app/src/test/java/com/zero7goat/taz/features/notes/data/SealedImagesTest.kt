package com.zero7goat.taz.features.notes.data

import com.zero7goat.taz.core.security.AesGcmFieldCipher
import com.zero7goat.taz.core.storage.VaultFileCipher
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SealedImagesTest {
    @get:Rule val folder = TemporaryFolder()
    private val key: SecretKey = SecretKeySpec(ByteArray(32) { 5 }, "AES")
    private val cipher = VaultFileCipher(AesGcmFieldCipher { key })

    @Test fun newPicturesAreStoredEncrypted() {
        val picture = Random(2).nextBytes(200_000)
        val store = NoteImageStore(folder.root, cipher)
        val name = store.importStream(picture.inputStream(), "jpg")
        assertFalse(store.resolve(name)!!.readBytes().contentEquals(picture))
        assertArrayEquals(picture, store.read(name))
    }

    @Test fun oldPicturesAreConvertedOnceAndKeepTheirDate() {
        val picture = Random(3).nextBytes(150_000)
        val name = NoteImageStore(folder.root).importStream(picture.inputStream(), "png")
        val store = NoteImageStore(folder.root, cipher)
        val file = store.resolve(name)!!.also { it.setLastModified(1_700_000_000_000) }
        assertArrayEquals("plain pictures stay readable", picture, store.read(name))
        assertEquals(0, store.encryptPlain())
        val sealed = file.readBytes()
        assertFalse(sealed.contentEquals(picture))
        assertArrayEquals(picture, store.read(name))
        assertEquals(1_700_000_000_000, file.lastModified())
        store.encryptPlain()
        assertArrayEquals("not encrypted twice", sealed, file.readBytes())
        assertEquals(listOf(name), store.directory.list()!!.toList())
    }
}
