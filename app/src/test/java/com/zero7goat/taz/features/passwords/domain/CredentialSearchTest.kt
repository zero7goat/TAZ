package com.zero7goat.taz.features.passwords.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CredentialSearchTest {

    private fun matches(needle: String, username: String = "alice@example.com") = matchesCredentialSearch(
        serviceName = "Work code host",
        websiteUrl = "https://github.com/login",
        domain = "github.com",
        username = username,
        tagNames = listOf("Dev"),
        needle = needle
    )

    @Test
    fun matchesTheWebsiteAddress() {
        assertTrue(matches("/login"))
        assertTrue(matches("HTTPS://GITHUB"))
    }

    @Test
    fun matchesTheDomain() {
        assertTrue(matches("github.com"))
        assertTrue(matches("hub"))
    }

    @Test
    fun matchesTheNameUsernameAndTags() {
        assertTrue(matches("work code"))
        assertTrue(matches("alice"))
        assertTrue(matches("dev"))
    }

    @Test
    fun everyWordMustMatchSomewhere() {
        assertTrue(matches("work github"))
        assertFalse(matches("work gitlab"))
    }

    @Test
    fun neverMatchesPasswordsOrNotesOrAHiddenUsername() {
        // Passwords and notes are never passed in, so they cannot match.
        assertFalse(matches("hunter2"))
        assertFalse(matches("recovery codes"))
        // A locked login passes no username.
        assertFalse(matches("alice", username = ""))
    }
}
