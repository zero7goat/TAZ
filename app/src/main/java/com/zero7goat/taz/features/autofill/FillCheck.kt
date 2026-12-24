package com.zero7goat.taz.features.autofill

/** Something the user should know before a login is handed over. */
enum class FillWarning { OTHER_SITE, NEW_APP, NOT_ENCRYPTED }

/**
 * Decides whether to ask before filling. In a browser, on the site the login is for, it never asks.
 * In an app it asks once per login: any app can look like, or claim to show, somebody else's site.
 */
object FillCheck {
    fun warning(
        loginDomain: String,
        webDomain: String?,
        webScheme: String?,
        /** The app asking is a browser TAZ knows, so [webDomain] can be believed. */
        isBrowser: Boolean,
        /** This login was filled in this app before. */
        usedHere: Boolean,
        codeOnly: Boolean = false
    ): FillWarning? = when {
        !webDomain.isNullOrBlank() && loginDomain.isNotBlank() && !AutofillMatcher.sameSite(loginDomain, webDomain) -> FillWarning.OTHER_SITE
        !isBrowser && !usedHere -> FillWarning.NEW_APP
        !codeOnly && webScheme.equals("http", ignoreCase = true) && !isLocal(webDomain.orEmpty()) -> FillWarning.NOT_ENCRYPTED
        else -> null
    }

    /** Routers and other devices at home rarely offer an encrypted page. */
    fun isLocal(host: String): Boolean {
        val name = host.substringBefore(':').lowercase()
        if (name.isEmpty() || '.' !in name || name.endsWith(".local") || name.endsWith(".lan") || name.endsWith(".home.arpa")) return true
        val parts = name.split('.').map { it.toIntOrNull() ?: return false }
        if (parts.size != 4) return false
        return parts[0] == 10 || parts[0] == 127 || (parts[0] == 192 && parts[1] == 168) ||
            (parts[0] == 172 && parts[1] in 16..31) || (parts[0] == 169 && parts[1] == 254)
    }
}
