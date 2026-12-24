package com.zero7goat.taz.features.passkeys

import com.zero7goat.taz.core.security.KnownBrowsers
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PasskeyCallerTest {
    private val hash = ByteArray(32) { it.toByte() }

    @Test fun anAppCanNotHaveItsOwnHashSigned() {
        val caller = PasskeyCaller.of(claimsWebsite = false, website = null, app = "android:apk-key-hash:x", clientDataHash = hash)
        assertNull(caller.clientDataHash)
        assertEquals("android:apk-key-hash:x", caller.origin)
    }

    @Test fun aKnownBrowserSpeaksForItsSite() {
        val caller = PasskeyCaller.of(true, "https://site.example/", "app", hash)
        assertEquals("https://site.example", caller.origin)
        assertArrayEquals(hash, caller.clientDataHash)
    }

    @Test fun anUnknownBrowserIsRefused() {
        assertThrows(PasskeyException::class.java) { PasskeyCaller.of(true, null, "app", hash) }
    }

    @Test fun aBrowserIsKnownByItsSignature() {
        val chrome = KnownBrowsers.signers.getValue("com.android.chrome")
        assertTrue(KnownBrowsers.matches("com.android.chrome", chrome))
        assertFalse(KnownBrowsers.matches("com.android.chrome", setOf("00".repeat(32))))
        assertFalse(KnownBrowsers.matches("com.android.chrome", chrome + "00".repeat(32)))
        assertFalse(KnownBrowsers.matches("com.android.chrome", emptySet()))
        assertFalse(KnownBrowsers.matches("com.fake.chrome", chrome))
    }

    @Test fun everyFingerprintIsWellFormed() {
        KnownBrowsers.signers.values.flatten().forEach { assertTrue(it, Regex("[0-9a-f]{64}").matches(it)) }
        val apps = org.json.JSONObject(KnownBrowsers.credentialsJson).getJSONArray("apps")
        assertEquals(KnownBrowsers.signers.size, apps.length())
        val print = apps.getJSONObject(0).getJSONObject("info").getJSONArray("signatures").getJSONObject(0).getString("cert_fingerprint_sha256")
        assertEquals(95, print.length)
    }
}
