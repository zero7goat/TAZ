package com.zero7goat.taz.features.autofill

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NewPasswordTest {

    private fun box(name: String = "", autocomplete: String = "", hint: String = "") =
        FieldTraits(htmlTag = "input", htmlType = "password", htmlName = name, htmlAutocomplete = autocomplete, hint = hint)

    private fun roles(vararg boxes: FieldTraits) = FieldClassifier.newPasswordBoxes(boxes.toList())

    @Test
    fun aSignInHasNoNewPassword() {
        assertEquals(listOf(false), roles(box("password")))
        assertEquals(listOf(false), roles(box("pass", autocomplete = "current-password")))
        assertEquals(emptyList<Boolean>(), roles())
    }

    @Test
    fun aSignUpAsksForANewOne() {
        assertEquals(listOf(true), roles(box("pw", autocomplete = "new-password")))
        assertEquals(listOf(true, true), roles(box("password"), box("password2")))
    }

    @Test
    fun changingAPasswordLeavesTheOldBoxAlone() {
        assertEquals(listOf(false, true, true), roles(box("a"), box("b"), box("c")))
        assertEquals(listOf(false, true, true), roles(box("old_password"), box("new_password"), box("confirm_password")))
        assertEquals(listOf(false, true), roles(box("p1", autocomplete = "current-password"), box("p2")))
    }

    @Test
    fun sharedHostsAreSeparateSites() {
        assertFalse(AutofillMatcher.sameSite("alice.github.io", "bob.github.io"))
        assertTrue(AutofillMatcher.sameSite("alice.github.io", "www.alice.github.io"))
        assertFalse(AutofillMatcher.sameSite("192.168.1.1", "10.0.1.1"))
        assertTrue(AutofillMatcher.sameSite("accounts.google.com", "mail.google.com"))
    }

    @Test
    fun savedLoginsGetAReadableName() {
        assertEquals("Github", AutofillMatcher.nameForSite("github.com"))
        assertEquals("Bbc", AutofillMatcher.nameForSite("news.bbc.co.uk"))
        assertEquals("192.168.1.1", AutofillMatcher.nameForSite("192.168.1.1"))
        assertEquals("X.com", AutofillMatcher.nameForSite("x.com").replaceFirstChar { it.uppercase() })
    }
}
