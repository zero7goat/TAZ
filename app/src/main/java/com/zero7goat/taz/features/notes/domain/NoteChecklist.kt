package com.zero7goat.taz.features.notes.domain

/** How far along the checkboxes ("- [ ] " and "- [x] " lines) of a note are. */
data class ChecklistProgress(val done: Int, val total: Int) {
    val label: String get() = "$done/$total done"
}

object NoteChecklist {
    private val box = Regex("""^\s*[-*+]\s\[([ xX])\]\s""")

    /** The progress of the checkboxes in [body], or null when it has none. */
    fun progress(body: String): ChecklistProgress? {
        var done = 0
        var total = 0
        body.lineSequence().forEach { line ->
            val match = box.find(line) ?: return@forEach
            total++
            if (match.groupValues[1] != " ") done++
        }
        return if (total == 0) null else ChecklistProgress(done, total)
    }
}
