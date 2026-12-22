package com.zero7goat.taz.features.passwords.domain

import java.security.SecureRandom

data class GeneratorOptions(
    val length: Int = 20,
    val uppercase: Boolean = true,
    val lowercase: Boolean = true,
    val digits: Boolean = true,
    val symbols: Boolean = true,
    /** Made of syllables, so it can be read out loud or typed from memory. */
    val speakable: Boolean = false
) {
    val hasCharacterSet: Boolean
        get() = uppercase || lowercase || digits || symbols

    val isValid: Boolean
        get() = length in MIN_LENGTH..MAX_LENGTH && hasCharacterSet

    companion object {
        const val MIN_LENGTH = 8
        const val MAX_LENGTH = 64
    }
}

/** Generates random passwords with [SecureRandom]. */
object PasswordGenerator {

    private const val CONSONANTS = "bdfghjklmnprstvz"
    private const val VOWELS = "aeiou"

    /** Syllables like "Rovikatemu", then a symbol and two digits when those sets are on. */
    private fun speakable(options: GeneratorOptions, random: SecureRandom): String {
        fun pick(set: String) = set[random.nextInt(set.length)]
        val tail = (if (options.symbols) pick(SYMBOLS).toString() else "") +
            (if (options.digits) "${pick(DIGITS)}${pick(DIGITS)}" else "")
        val body = (0 until options.length - tail.length).map { i -> pick(if (i % 2 == 0) CONSONANTS else VOWELS) }.joinToString("")
        val cased = when {
            options.uppercase && options.lowercase -> body.replaceFirstChar(Char::uppercase)
            options.uppercase -> body.uppercase()
            else -> body
        }
        return cased + tail
    }

    /** Roughly how many bits of randomness a password made with [options] has. */
    fun entropyBits(options: GeneratorOptions): Int {
        fun log2(n: Int) = kotlin.math.ln(n.toDouble()) / kotlin.math.ln(2.0)
        if (options.speakable) {
            val tail = (if (options.symbols) 1 else 0) + (if (options.digits) 2 else 0)
            val letters = options.length - tail
            return ((letters + 1) / 2 * log2(CONSONANTS.length) + letters / 2 * log2(VOWELS.length) +
                (if (options.symbols) log2(SYMBOLS.length) else 0.0) + (if (options.digits) 2 * log2(10) else 0.0)).toInt()
        }
        val pool = (if (options.uppercase) 26 else 0) + (if (options.lowercase) 26 else 0) + (if (options.digits) 10 else 0) + (if (options.symbols) SYMBOLS.length else 0)
        return (options.length * log2(pool)).toInt()
    }

    private const val UPPERCASE = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private const val LOWERCASE = "abcdefghijklmnopqrstuvwxyz"
    private const val DIGITS = "0123456789"
    private const val SYMBOLS = "!@#$%^&*()-_=+[]{};:,.?"

    /**
     * Returns a password that contains at least one character from every selected set.
     * Throws [IllegalArgumentException] if [options] are invalid (no set selected, or a length
     * outside 8 to 64); the UI never allows that state.
     */
    fun generate(options: GeneratorOptions, random: SecureRandom = SecureRandom()): String {
        require(options.isValid) { "Invalid generator options" }
        if (options.speakable) return speakable(options, random)

        val sets = buildList {
            if (options.uppercase) add(UPPERCASE)
            if (options.lowercase) add(LOWERCASE)
            if (options.digits) add(DIGITS)
            if (options.symbols) add(SYMBOLS)
        }
        val pool = sets.joinToString("")
        val chars = CharArray(options.length)

        // One guaranteed character per selected set, the rest from the whole pool.
        sets.forEachIndexed { index, set -> chars[index] = set[random.nextInt(set.length)] }
        for (i in sets.size until chars.size) chars[i] = pool[random.nextInt(pool.length)]

        // Fisher-Yates shuffle so the guaranteed characters are not always first.
        for (i in chars.size - 1 downTo 1) {
            val j = random.nextInt(i + 1)
            val tmp = chars[i]
            chars[i] = chars[j]
            chars[j] = tmp
        }
        return String(chars).also { chars.fill('\u0000') }
    }
}
