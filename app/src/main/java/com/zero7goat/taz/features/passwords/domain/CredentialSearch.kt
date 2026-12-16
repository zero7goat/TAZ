package com.zero7goat.taz.features.passwords.domain

/**
 * Whether a saved login matches the quick search on the Passwords page.
 *
 * Every word of [needle] must appear in the name, website address, domain, username or a tag.
 * Passwords and notes are never passed in, so they cannot be matched. The username of a login
 * with its own lock must be passed as "" (it is not shown, so it must not be findable either).
 * [needle] must already be trimmed and non-empty.
 */
fun matchesCredentialSearch(
    serviceName: String,
    websiteUrl: String,
    domain: String,
    username: String,
    tagNames: List<String>,
    needle: String
): Boolean {
    val words = needle.split(' ', '\t', '\n').filter { it.isNotEmpty() }
    if (words.isEmpty()) return true
    return words.all { word ->
        serviceName.contains(word, ignoreCase = true) ||
            websiteUrl.contains(word, ignoreCase = true) ||
            domain.contains(word, ignoreCase = true) ||
            username.contains(word, ignoreCase = true) ||
            tagNames.any { it.contains(word, ignoreCase = true) }
    }
}
