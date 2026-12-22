package com.zero7goat.taz.core.security

/** One use of TAZ's lock screen. */
data class UnlockEvent(val kind: Kind, val at: Long) {
    // DO NOT CHANGE the codes: they are stored.
    enum class Kind(val code: Char, val label: String) {
        PASSCODE('P', "Unlocked with the passcode"),
        BIOMETRIC('B', "Unlocked with fingerprint or face"),
        WRONG('W', "Wrong passcode"),
        DECOY('D', "Decoy vault opened")
    }
}

/** The last times TAZ was unlocked, kept only on this phone. Times and kinds; never what was typed. */
object UnlockHistory {
    const val MAX_EVENTS = 60

    fun parse(stored: String): List<UnlockEvent> = stored.split(',').mapNotNull { entry ->
        val kind = UnlockEvent.Kind.entries.firstOrNull { it.code == entry.firstOrNull() } ?: return@mapNotNull null
        entry.drop(1).toLongOrNull()?.let { UnlockEvent(kind, it) }
    }

    /** [stored] with [event] added, keeping the newest [MAX_EVENTS]. */
    fun append(stored: String, event: UnlockEvent): String =
        (parse(stored) + event).takeLast(MAX_EVENTS).joinToString(",") { "${it.kind.code}${it.at}" }
}
