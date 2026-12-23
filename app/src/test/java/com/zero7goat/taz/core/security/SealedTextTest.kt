package com.zero7goat.taz.core.security

import com.zero7goat.taz.core.database.VaultKeyDao
import com.zero7goat.taz.core.database.VaultKeyEntity
import com.zero7goat.taz.core.database.VaultText
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SealedTextTest {
    private fun key(n: Int): SecretKey = SecretKeySpec(ByteArray(32) { (it * n + n).toByte() }, "AES")

    private val texts = listOf("a", "Grocery list ✓ héé 漢字 🎉", "\u0001odd", "line\n".repeat(20_000), "x".repeat(511), "y".repeat(512))

    @Test fun roundTrip() {
        for (text in texts) {
            val stored = SealedText.seal(text, "k1", key(1), "note|1")
            assertTrue(SealedText.isSealed(stored))
            assertEquals("k1", SealedText.keyId(stored))
            assertFalse(stored.contains(text.take(20)) && text.length > 3)
            assertEquals(text, SealedText.open(stored, key(1), "note|1"))
        }
        assertEquals("", SealedText.seal("", "k1", key(1), "note|1"))
    }

    @Test fun sameTextNeverLooksTheSame() =
        assertNotEquals(SealedText.seal("hello", "k", key(1), "a"), SealedText.seal("hello", "k", key(1), "a"))

    @Test fun longTextGetsSmaller() {
        val text = "Repeated words in a long note. ".repeat(5_000)
        assertTrue(SealedText.seal(text, "k", key(1), "a").length < text.length / 4)
    }

    @Test fun wrongKeyPlaceOrChangedTextIsRefused() {
        val stored = SealedText.seal("secret text", "k", key(1), "note|1|body")
        assertThrows(FieldCipherException::class.java) { SealedText.open(stored, key(2), "note|1|body") }
        assertThrows(FieldCipherException::class.java) { SealedText.open(stored, key(1), "note|2|body") }
        val at = stored.length - 5
        val changed = stored.replaceRange(at, at + 1, if (stored[at] == 'A') "B" else "A")
        assertThrows(FieldCipherException::class.java) { SealedText.open(changed, key(1), "note|1|body") }
        assertThrows(FieldCipherException::class.java) { SealedText.open(SealedText.MARK + "k:", key(1), "x") }
    }

    private class FakeKeys : VaultKeyDao {
        val rows = ArrayList<VaultKeyEntity>()
        override suspend fun all() = rows.toList()
        override suspend fun byId(id: String) = rows.firstOrNull { it.id == id }
        override suspend fun insert(key: VaultKeyEntity) { rows += key }
    }

    /** Stands in for the Keystore; [lost] is what a wiped Keystore does. */
    private class FakeWrapper(val secret: SecretKey) : FieldCipher by AesGcmFieldCipher({ secret })

    @Test fun oneKeyIsKeptAndReused() = runBlocking {
        val keys = FakeKeys()
        val text = VaultText(keys, FakeWrapper(key(3)))
        val stored = text.seal("hi", text.current(), "a")
        assertEquals(text.current().id, text.current().id)
        assertEquals(1, keys.rows.size)
        // After a restart the key is opened again from its row.
        assertEquals("hi", VaultText(keys, FakeWrapper(key(3))).open(stored, "a"))
        assertEquals("written before 2.9", text.open("written before 2.9", "a"))
    }

    @Test fun aKeyThatWasRolledBackIsNotUsedAgain() = runBlocking {
        val keys = FakeKeys()
        val text = VaultText(keys, FakeWrapper(key(3)))
        val gone = text.current().id
        keys.rows.clear() // the transaction that added it was undone
        val next = text.current().id
        assertNotEquals(gone, next)
        assertEquals(listOf(next), keys.rows.map { it.id })
    }

    @Test fun aLostKeystoreKeyGivesNullAndANewKey() = runBlocking {
        val keys = FakeKeys()
        val before = VaultText(keys, FakeWrapper(key(3)))
        val stored = before.seal("hi", before.current(), "a")
        val after = VaultText(keys, FakeWrapper(key(4)))
        assertNull(after.open(stored, "a"))
        val new = after.seal("new", after.current(), "a")
        assertEquals("new", after.open(new, "a"))
        assertEquals(2, keys.rows.size) // the old one stays
    }
}
