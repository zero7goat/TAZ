package com.zero7goat.taz.features.autofill

/*
 * The decisions behind autofill, as pure Kotlin so they are unit tested: which input fields are
 * usernames or passwords, and which saved logins fit the website or app asking.
 */

enum class FieldKind { USERNAME, PASSWORD, OTP, OTHER }

/** What a form field tells about itself, gathered from Android's view structure. */
data class FieldTraits(
    val autofillHints: List<String> = emptyList(),
    /** android.text.InputType bits. */
    val inputType: Int = 0,
    val htmlTag: String = "",
    val htmlType: String = "",
    val htmlAutocomplete: String = "",
    val htmlName: String = "",
    /** The view id name, like "login_email". */
    val idEntry: String = "",
    /** The placeholder / hint text shown in the field. */
    val hint: String = ""
)

object FieldClassifier {

    // android.text.InputType values, copied so this stays pure Kotlin.
    private const val TYPE_MASK_CLASS = 0x0000000f
    private const val TYPE_MASK_VARIATION = 0x00000ff0
    private const val TYPE_CLASS_TEXT = 0x00000001
    private const val TYPE_CLASS_NUMBER = 0x00000002
    private const val TEXT_VARIATION_EMAIL_ADDRESS = 0x00000020
    private const val TEXT_VARIATION_PASSWORD = 0x00000080
    private const val TEXT_VARIATION_VISIBLE_PASSWORD = 0x00000090
    private const val TEXT_VARIATION_WEB_EMAIL_ADDRESS = 0x000000d0
    private const val TEXT_VARIATION_WEB_PASSWORD = 0x000000e0
    private const val NUMBER_VARIATION_PASSWORD = 0x00000010

    private val passwordWords = listOf("password", "passwd", "passcode", "pwd")
    private val usernameWords = listOf("user", "email", "e-mail", "login", "account", "identifier", "phone", "mobile")
    private val otpWords = listOf("otp", "one-time", "onetime", "2fa", "totp", "verification", "authcode", "auth_code")
    private val ignoreWords = listOf("search", "captcha", "promo", "coupon", "zip", "postal", "address", "city", "comment", "message")

    fun classify(t: FieldTraits): FieldKind {
        val hints = t.autofillHints.map { it.lowercase() }
        // 1. Explicit hints from the app or page win.
        if (hints.any { it == "password" || it == "current-password" || it == "new-password" || it == "passwordauto" }) return FieldKind.PASSWORD
        if (hints.any { it.contains("otp") || it == "one-time-code" }) return FieldKind.OTP
        if (hints.any { it == "username" || it == "emailaddress" || it == "email" || it == "phone" || it == "phonenumber" }) return FieldKind.USERNAME
        val autocomplete = t.htmlAutocomplete.lowercase()
        if (autocomplete.contains("password")) return FieldKind.PASSWORD
        if (autocomplete.contains("one-time-code")) return FieldKind.OTP
        if (autocomplete.contains("username") || autocomplete.contains("email")) return FieldKind.USERNAME

        // 2. HTML input types.
        val htmlType = t.htmlType.lowercase()
        if (htmlType == "password") return FieldKind.PASSWORD
        if (htmlType == "email") return FieldKind.USERNAME
        if (t.htmlTag.isNotEmpty() && t.htmlTag.lowercase() != "input") return FieldKind.OTHER
        if (htmlType in setOf("hidden", "submit", "button", "checkbox", "radio", "search", "file", "image", "reset")) return FieldKind.OTHER

        // 3. Android input types.
        val cls = t.inputType and TYPE_MASK_CLASS
        val variation = t.inputType and TYPE_MASK_VARIATION
        if (cls == TYPE_CLASS_TEXT && variation in setOf(TEXT_VARIATION_PASSWORD, TEXT_VARIATION_VISIBLE_PASSWORD, TEXT_VARIATION_WEB_PASSWORD)) {
            return FieldKind.PASSWORD
        }
        if (cls == TYPE_CLASS_NUMBER && variation == NUMBER_VARIATION_PASSWORD) return FieldKind.PASSWORD
        if (cls == TYPE_CLASS_TEXT && (variation == TEXT_VARIATION_EMAIL_ADDRESS || variation == TEXT_VARIATION_WEB_EMAIL_ADDRESS)) {
            return FieldKind.USERNAME
        }

        // 4. Words in the field's id, name or placeholder.
        val words = listOf(t.idEntry, t.htmlName, t.hint).joinToString(" ").lowercase()
        if (words.isBlank() || ignoreWords.any { words.contains(it) }) return FieldKind.OTHER
        if (otpWords.any { words.contains(it) }) return FieldKind.OTP
        if (passwordWords.any { words.contains(it) }) return FieldKind.PASSWORD
        if (usernameWords.any { words.contains(it) }) return FieldKind.USERNAME
        return FieldKind.OTHER
    }

    private val newWords = listOf("new", "confirm", "repeat", "again", "retype", "reenter", "re-enter", "verify", "signup", "sign-up", "register", "create")
    private val currentWords = listOf("current", "old", "existing")

    /** For the password boxes of one page, in order: which ones ask for a new password (signing up, changing it). */
    fun newPasswordBoxes(boxes: List<FieldTraits>): List<Boolean> {
        fun said(t: FieldTraits) = (t.autofillHints + t.htmlAutocomplete).joinToString(" ").lowercase()
        fun words(t: FieldTraits) = listOf(t.idEntry, t.htmlName, t.hint).joinToString(" ").lowercase()
        val current = boxes.map { t -> said(t).let { it.contains("current-password") } || currentWords.any { words(t).contains(it) } }
        val marked = boxes.mapIndexed { i, t ->
            !current[i] && (said(t).replace("-", "").contains("newpassword") || newWords.any { words(t).contains(it) })
        }
        return when {
            marked.any { it } -> marked
            // Two boxes and nothing said: a password and the same one again. Three: the old one first.
            boxes.size == 2 && current.none { it } -> listOf(true, true)
            boxes.size == 2 && current[0] -> listOf(false, true)
            boxes.size >= 3 -> boxes.indices.map { it > 0 && !current[it] }
            else -> boxes.map { false }
        }
    }

    /** True if a text field could be a username box sitting next to a password box. */
    fun isPlainTextInput(t: FieldTraits): Boolean {
        val htmlType = t.htmlType.lowercase()
        if (t.htmlTag.isNotEmpty()) return t.htmlTag.equals("input", ignoreCase = true) && htmlType in setOf("", "text", "email", "tel")
        val cls = t.inputType and TYPE_MASK_CLASS
        return cls == TYPE_CLASS_TEXT || cls == 3 /* phone */
    }
}

/** A saved login as matching sees it: only plain, non-secret columns. */
data class MatchCandidate(val id: String, val serviceName: String, val domain: String)

object AutofillMatcher {

    /** Package-name parts that say nothing about which service an app belongs to. */
    private val genericParts = setOf(
        "com", "org", "net", "io", "co", "app", "apps", "android", "mobile", "client", "www", "main", "prod",
        "release", "lite", "free", "pro", "beta", "official", "the", "google", "gms", "de", "uk", "in", "us"
    )

    private val secondLevelSuffixes = setOf("co", "com", "org", "net", "ac", "gov", "edu", "ne", "or", "go", "gob", "gouv", "nic", "gen", "ltd", "plc")

    /** Places where every subdomain is somebody else's site: a login for one never fits another. */
    private val sharedHosts = setOf(
        "github.io", "gitlab.io", "pages.dev", "workers.dev", "vercel.app", "netlify.app", "netlify.com", "herokuapp.com",
        "web.app", "firebaseapp.com", "appspot.com", "blogspot.com", "wordpress.com", "tumblr.com", "wixsite.com",
        "weebly.com", "squarespace.com", "myshopify.com", "azurewebsites.net", "cloudfront.net", "amazonaws.com",
        "onrender.com", "fly.dev", "surge.sh", "glitch.me", "repl.co", "replit.app", "ngrok.io", "duckdns.org"
    )

    /** "accounts.google.com" and "mail.google.com" both become "google.com"; "bbc.co.uk" stays. */
    fun baseDomain(host: String): String {
        val labels = host.lowercase().trim('.').removePrefix("www.").split('.').filter { it.isNotEmpty() }
        // A number address (a router, say) is one place, not a name with parts.
        if (labels.size == 4 && labels.all { part -> part.all(Char::isDigit) }) return labels.joinToString(".")
        if (labels.size <= 2) return labels.joinToString(".")
        if (labels.takeLast(2).joinToString(".") in sharedHosts) return labels.takeLast(3).joinToString(".")
        val take = if (labels.last().length == 2 && labels[labels.size - 2] in secondLevelSuffixes) 3 else 2
        return labels.takeLast(take).joinToString(".")
    }

    /** Same site: the same base domain. Never true for an empty domain. */
    fun sameSite(a: String, b: String): Boolean {
        if (a.isBlank() || b.isBlank()) return false
        return baseDomain(a) == baseDomain(b)
    }

    /** The meaningful words of an app's package name, like "instagram" for com.instagram.android. */
    fun packageWords(packageName: String): List<String> =
        packageName.lowercase().split('.', '_').filter { it.length >= 3 && it !in genericParts }

    /**
     * Logins that fit, best first: for a website, the same site (exact host first); for an app,
     * logins whose website or name contains a word of the app's package name. These are only
     * suggestions: the user always picks or confirms the login.
     */
    fun match(candidates: List<MatchCandidate>, webDomain: String?, packageName: String): List<MatchCandidate> {
        val domain = webDomain?.lowercase()?.removePrefix("www.").orEmpty()
        if (domain.isNotEmpty()) {
            return candidates
                .filter { sameSite(it.domain, domain) }
                .sortedWith(compareByDescending<MatchCandidate> { it.domain == domain }.thenBy { it.serviceName.lowercase() })
        }
        val words = packageWords(packageName)
        if (words.isEmpty()) return emptyList()
        return candidates.filter { candidate ->
            val siteWord = baseDomain(candidate.domain).substringBefore('.')
            val name = candidate.serviceName.lowercase().filter { it.isLetterOrDigit() }
            words.any { word -> (siteWord.isNotEmpty() && siteWord == word) || (name.isNotEmpty() && (name == word || name.contains(word))) }
        }.sortedBy { it.serviceName.lowercase() }
    }

    /** What to call a new login saved from a website: "Github" for github.com. An address of numbers stays as it is. */
    fun nameForSite(host: String): String {
        val base = baseDomain(host)
        val word = base.substringBefore('.')
        return if (word.length < 2 || word.all(Char::isDigit)) base else word.replaceFirstChar { it.uppercase() }
    }

    /** What to call a new login saved from an app with no website: "Instagram" for com.instagram.android. */
    fun nameForPackage(packageName: String): String =
        packageWords(packageName).firstOrNull()?.replaceFirstChar { it.uppercase() } ?: packageName
}
