package com.zero7goat.taz.features.passwords.domain

import com.zero7goat.taz.core.fields.CustomField
import com.zero7goat.taz.core.fields.CustomFields
import com.zero7goat.taz.core.fields.FieldType
import com.zero7goat.taz.core.fields.RecoveryCode
import com.zero7goat.taz.core.fields.RecoveryCodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginExtrasTest {

    @Test
    fun recoveryCodesReadPastedLists() {
        val codes = RecoveryCodes.parse("1. aaaa-1111\n\n2) bbbb-2222\n- cccc 3333\n12345678")
        assertEquals(listOf("aaaa-1111", "bbbb-2222", "cccc 3333", "12345678"), codes.map { it.code })
        assertTrue(codes.none { it.used })
    }

    @Test
    fun tickingACodeCanBeUndone() {
        val once = RecoveryCodes.toggle("aaa\nbbb", 1)
        assertEquals(listOf(RecoveryCode("aaa", false), RecoveryCode("bbb", true)), RecoveryCodes.parse(once))
        assertEquals("1 of 2 left", RecoveryCodes.left(once))
        assertEquals("aaa\nbbb", RecoveryCodes.toggle(once, 1))
        assertEquals("aaa\nbbb", RecoveryCodes.toggle("aaa\nbbb", 9))
    }

    @Test
    fun recoveryCodesAreHiddenAndSurviveStorage() {
        val field = CustomField("f1", "Recovery codes", FieldType.RECOVERY, RecoveryCodes.toggle("aaa\nbbb", 0))
        assertTrue(field.isHidden)
        assertEquals(listOf(field), CustomFields.decode(CustomFields.encode(listOf(field))))
    }

    @Test
    fun wifiCodesEscapeSpecialCharacters() {
        assertEquals("WIFI:T:WPA;S:My\\;Net;P:a\\:b\\\\c\\\"\\,;;", WifiQr.text("My;Net", "a:b\\c\",", "WPA2"))
        assertEquals("WIFI:T:WEP;S:Old;P:12345;;", WifiQr.text("Old", "12345", "WEP"))
        assertEquals("WIFI:T:nopass;S:Cafe;;", WifiQr.text("Cafe", "", ""))
        assertNull(WifiQr.text(" ", "x", ""))
    }

    @Test
    fun wifiCodesUseTheEntrysFields() {
        val fields = listOf(
            CustomField("1", "Network name", FieldType.TEXT, "HomeNet"),
            CustomField("2", "Password", FieldType.SECRET, "synthetic1"),
            CustomField("3", "Security", FieldType.TEXT, "WPA2")
        )
        assertEquals("WIFI:T:WPA;S:HomeNet;P:synthetic1;;", WifiQr.textFor("Home", "", fields))
        assertNull("no password yet", WifiQr.textFor("Home", "", emptyList()))
        val open = listOf(CustomField("3", "Security", FieldType.TEXT, "None"))
        assertEquals("WIFI:T:nopass;S:Home;;", WifiQr.textFor("Home", "", open))
    }

    @Test
    fun easyToSayPasswordsKeepTheirLengthAndSets() {
        for (length in 8..64) {
            val password = PasswordGenerator.generate(GeneratorOptions(length = length, speakable = true))
            assertEquals(length, password.length)
            assertTrue(password.first().isUpperCase())
            assertEquals(2, password.count { it.isDigit() })
            assertEquals(1, password.count { !it.isLetterOrDigit() })
        }
        val plain = PasswordGenerator.generate(GeneratorOptions(length = 20, uppercase = false, digits = false, symbols = false, speakable = true))
        assertTrue(plain.all { it in 'a'..'z' })
        assertTrue(plain.filterIndexed { i, _ -> i % 2 == 1 }.all { it in "aeiou" })
    }

    @Test
    fun easyToSayPasswordsAreReportedAsWeakerAtTheSameLength() {
        val normal = PasswordGenerator.entropyBits(GeneratorOptions(length = 16))
        val speakable = PasswordGenerator.entropyBits(GeneratorOptions(length = 16, speakable = true))
        assertTrue("$speakable < $normal", speakable in 40 until normal)
    }
}
