package com.zero7goat.taz.core.security

import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.Inflater
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypted text that is kept in an ordinary text column (notes, since TAZ 2.9). Pure JVM.
 *
 *     MARK | key id | ":" | Base64( 12-byte nonce | AES-256-GCM( 1 flag byte | text ) )
 *
 * The flag says whether the text was compressed first, which keeps long notes from growing past
 * what SQLite can read in one row. Text without the mark was stored before 2.9 and is read as it
 * is. Empty text stays empty.
 */
object SealedText {
    // DO NOT CHANGE: stored notes depend on these exact values.
    const val MARK = "\u0001taz1:"
    private const val PLAIN: Byte = 0
    private const val DEFLATED: Byte = 1
    private const val NONCE = 12
    private const val COMPRESS_FROM = 512

    fun isSealed(stored: String): Boolean = stored.startsWith(MARK)

    /** The id of the key [stored] was sealed with, or null if it is not sealed. */
    fun keyId(stored: String): String? =
        if (!isSealed(stored)) null else stored.substring(MARK.length).substringBefore(':', "").ifEmpty { null }

    fun seal(text: String, keyId: String, key: SecretKey, associatedData: String): String {
        if (text.isEmpty()) return ""
        val bytes = text.toByteArray(Charsets.UTF_8)
        val packed = if (bytes.size >= COMPRESS_FROM) deflate(bytes) else null
        val body = if (packed != null && packed.size < bytes.size) byteArrayOf(DEFLATED) + packed else byteArrayOf(PLAIN) + bytes
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key) // a fresh random nonce every time
            cipher.updateAAD(associatedData.toByteArray(Charsets.UTF_8))
            val sealed = cipher.iv + cipher.doFinal(body)
            return MARK + keyId + ":" + Base64.getEncoder().withoutPadding().encodeToString(sealed)
        } catch (e: Exception) {
            throw FieldCipherException("Encryption failed")
        } finally {
            bytes.fill(0)
            body.fill(0)
        }
    }

    /** The text of [stored], which must be sealed. Throws if the key is wrong or the text was changed. */
    fun open(stored: String, key: SecretKey, associatedData: String): String {
        try {
            val sealed = Base64.getDecoder().decode(stored.substring(MARK.length).substringAfter(':'))
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, sealed, 0, NONCE))
            cipher.updateAAD(associatedData.toByteArray(Charsets.UTF_8))
            val body = cipher.doFinal(sealed, NONCE, sealed.size - NONCE)
            return if (body[0] == DEFLATED) String(inflate(body), Charsets.UTF_8) else String(body, 1, body.size - 1, Charsets.UTF_8)
        } catch (e: Exception) {
            throw FieldCipherException("Decryption failed")
        }
    }

    private fun deflate(bytes: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_SPEED)
        try {
            deflater.setInput(bytes)
            deflater.finish()
            val out = ByteArrayOutputStream(bytes.size / 2)
            val buffer = ByteArray(16 * 1024)
            while (!deflater.finished()) out.write(buffer, 0, deflater.deflate(buffer))
            return out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    private fun inflate(body: ByteArray): ByteArray {
        val inflater = Inflater()
        try {
            inflater.setInput(body, 1, body.size - 1)
            val out = ByteArrayOutputStream(body.size * 3)
            val buffer = ByteArray(16 * 1024)
            while (!inflater.finished()) {
                val n = inflater.inflate(buffer)
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) throw FieldCipherException("Malformed data")
                out.write(buffer, 0, n)
            }
            return out.toByteArray()
        } finally {
            inflater.end()
        }
    }
}
