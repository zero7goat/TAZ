package com.zero7goat.taz.features.notes.domain

import com.zero7goat.taz.features.notes.data.NoteEntity

/** What a note's row shows under its title. */
data class NotePreview(val text: String?, val checklist: String?)

/**
 * Works out the line under each note's title. Reading long notes on every scroll step would make
 * the list stutter, so this runs in the background and remembers what it found until a note changes.
 */
class NotePreviews {
    private class Known(val description: String, val body: String, val query: String, val preview: NotePreview)

    private var known: Map<String, Known> = emptyMap()

    @Synchronized
    fun of(notes: List<NoteEntity>, query: String): Map<String, NotePreview> {
        val next = HashMap<String, Known>(notes.size * 2)
        for (note in notes) {
            // A locked note shows nothing of its text.
            if (note.isLocked) {
                next[note.id] = Known("", "", query, LOCKED)
                continue
            }
            val before = known[note.id]
            next[note.id] = if (before != null && before.preview !== LOCKED && before.query == query &&
                before.description == note.description && before.body == note.body
            ) {
                before
            } else {
                val text = (if (query.isBlank()) null else NoteSearch.snippet(note.description, note.body, query))
                    ?: firstLine(note.description, note.body)
                Known(note.description, note.body, query, NotePreview(text, NoteChecklist.progress(note.body)?.label))
            }
        }
        known = next
        return next.mapValues { it.value.preview }
    }

    companion object {
        private val LOCKED = NotePreview("Locked note", null)
        private const val MAX = 140
        private val lineStart = Regex("""^\s*(?:#{1,6}\s+|>\s?|[-*+]\s+(?:\[[ xX]]\s+)?|\d{1,9}[.)]\s+)""")
        private val link = Regex("""\[([^\]]*)]\([^)]*\)""")
        private val picture = Regex("""!\[[^\]]*]\([^)]*\)""")
        private val marks = Regex("""\*\*|__|~~|==|`|(?<!\w)[*_](?=\S)|(?<=\S)[*_](?!\w)""")
        private val rule = Regex("""^[\s|:\-=*_`]*$""")

        /** The description, or else the first line of [body] that has words in it, without its formatting signs. */
        fun firstLine(description: String, body: String): String? {
            if (description.isNotBlank()) return description.trim().replace('\n', ' ').take(MAX)
            for (raw in body.lineSequence()) {
                if (raw.isBlank()) continue
                // A very long line is cut first: only its start is ever shown.
                val line = raw.take(MAX * 3)
                if (rule.matches(line) || line.trimStart().startsWith("```")) continue
                val plain = marks.replace(link.replace(picture.replace(lineStart.replace(line, ""), ""), "$1"), "")
                    .replace('|', ' ').trim()
                if (plain.isNotEmpty()) return plain.take(MAX)
            }
            return null
        }
    }
}
