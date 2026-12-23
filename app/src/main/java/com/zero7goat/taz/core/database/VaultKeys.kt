package com.zero7goat.taz.core.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import com.zero7goat.taz.core.security.FieldCipher
import com.zero7goat.taz.core.security.FieldCipherException
import com.zero7goat.taz.core.security.SealedText
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/**
 * A random key that note text is encrypted with, itself encrypted with the Keystore key. It lives
 * in the same database as the notes, so the two are always written, kept or lost together.
 */
@Entity(tableName = "vault_keys")
class VaultKeyEntity(
    @PrimaryKey val id: String,
    val wrapped: ByteArray,
    val createdAt: Long
)

@Dao
interface VaultKeyDao {
    @Query("SELECT * FROM vault_keys ORDER BY createdAt DESC, id")
    suspend fun all(): List<VaultKeyEntity>

    @Query("SELECT * FROM vault_keys WHERE id = :id")
    suspend fun byId(id: String): VaultKeyEntity?

    @Insert
    suspend fun insert(key: VaultKeyEntity)
}

/**
 * Seals and opens text with the vault's key. The Keystore is asked once per key, not per note, so
 * long lists stay fast.
 */
class VaultText(private val keys: VaultKeyDao, private val wrapper: FieldCipher) {
    private val unwrapped = ConcurrentHashMap<String, SecretKey>()

    class Key(val id: String, val secret: SecretKey)

    /**
     * The key for new text. Its row is read every time: a key made inside a transaction that was
     * undone must never be used again. If no key can be opened (the Keystore key was lost) a new
     * one is added; the old ones stay, in case they can be opened again.
     */
    suspend fun current(): Key {
        keys.all().forEach { row -> unwrap(row)?.let { return Key(row.id, it) } }
        val raw = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val id = UUID.randomUUID().toString().take(8)
        try {
            keys.insert(VaultKeyEntity(id, wrapper.encrypt(Base64.getEncoder().encodeToString(raw), aad(id)), System.currentTimeMillis()))
            return Key(id, SecretKeySpec(raw, "AES")).also { unwrapped[id] = it.secret }
        } finally {
            raw.fill(0)
        }
    }

    fun seal(text: String, key: Key, associatedData: String): String = SealedText.seal(text, key.id, key.secret, associatedData)

    /** The readable text, or null if it can't be decrypted on this phone. */
    suspend fun open(stored: String, associatedData: String): String? {
        if (!SealedText.isSealed(stored)) return stored
        val id = SealedText.keyId(stored) ?: return null
        val secret = unwrapped[id] ?: keys.byId(id)?.let { unwrap(it) } ?: return null
        return try {
            SealedText.open(stored, secret, associatedData)
        } catch (e: FieldCipherException) {
            null
        }
    }

    private fun unwrap(row: VaultKeyEntity): SecretKey? = unwrapped[row.id] ?: try {
        val raw = Base64.getDecoder().decode(wrapper.decrypt(row.wrapped, aad(row.id)))
        SecretKeySpec(raw, "AES").also { raw.fill(0); unwrapped[row.id] = it }
    } catch (e: FieldCipherException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }

    companion object {
        // DO NOT CHANGE: stored keys depend on this exact value.
        fun aad(id: String) = "taz.vaultkey.v1|$id"
    }
}
