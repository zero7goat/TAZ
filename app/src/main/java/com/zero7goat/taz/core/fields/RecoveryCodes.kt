package com.zero7goat.taz.core.fields

/** One recovery code of a login, and whether it was used up. */
data class RecoveryCode(val code: String, val used: Boolean)

/**
 * The recovery codes a website gives out for when the second factor is lost. Stored as plain lines
 * (inside the encrypted field), a used one starting with [USED], so they stay readable everywhere.
 */
object RecoveryCodes {
    // DO NOT CHANGE: stored with every used code.
    private const val USED = "✓ "
    private val LIST_MARK = Regex("^(?:\\d{1,2}[.)]|[-*•])\\s+")

    fun parse(value: String): List<RecoveryCode> = value.lines().mapNotNull { raw ->
        val line = raw.trim()
        val used = line.startsWith(USED.trim())
        // Codes are often pasted as a numbered or bulleted list.
        val code = (if (used) line.removePrefix(USED.trim()) else line).trim().replace(LIST_MARK, "")
        if (code.isEmpty()) null else RecoveryCode(code, used)
    }

    fun format(codes: List<RecoveryCode>): String = codes.joinToString("\n") { (if (it.used) USED else "") + it.code }

    /** [value] with the code at [index] marked used, or unused again. */
    fun toggle(value: String, index: Int): String =
        format(parse(value).mapIndexed { i, code -> if (i == index) code.copy(used = !code.used) else code })

    fun left(value: String): String {
        val codes = parse(value)
        return "${codes.count { !it.used }} of ${codes.size} left"
    }
}
