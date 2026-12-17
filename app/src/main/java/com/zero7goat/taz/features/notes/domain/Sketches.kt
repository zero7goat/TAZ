package com.zero7goat.taz.features.notes.domain

import com.zero7goat.taz.features.notes.data.NoteImageStore

/**
 * Hand-drawn sketches in notes (TAZ 2.5). A sketch is a transparent PNG with only the ink, stored
 * like any note image; its line in the note says it is a sketch and which paper it sits on:
 * `![sketch:grid](note-image:<name>.png)`. The paper is drawn when the note is shown, so it stays
 * crisp, and older versions of TAZ simply show the ink as an image.
 */
object Sketches {

    /** The size every sketch is drawn and stored at (portrait 3:4). */
    const val WIDTH = 1200
    const val HEIGHT = 1600

    /** Distance between paper lines, grid lines and dots, in sketch pixels. */
    const val PAPER_SPACING = 60f

    enum class Paper(val key: String, val label: String) {
        PLAIN("plain", "Plain"), LINES("lines", "Lines"), GRID("grid", "Grid"), DOTS("dots", "Dots");

        companion object {
            fun fromKey(key: String?): Paper = entries.firstOrNull { it.key == key } ?: PLAIN
        }
    }

    data class Ref(val name: String, val paper: Paper)

    private val LINE = Regex("^!\\[sketch(?::([a-z]+))?\\]\\(" + Regex.escape(NoteImageStore.URI_SCHEME) + "([^)\\s]+)\\)$")

    fun markdownFor(name: String, paper: Paper): String = "![sketch:${paper.key}](${NoteImageStore.URI_SCHEME}$name)"

    /** The sketch on [line] (a line of its own), or null if the line is not a valid sketch reference. */
    fun parse(line: String): Ref? {
        val match = LINE.matchEntire(line.trim()) ?: return null
        val name = match.groupValues[2].takeIf { NoteImageStore.isValidName(it) && it.endsWith(".png") } ?: return null
        return Ref(name, Paper.fromKey(match.groupValues[1].ifEmpty { null }))
    }

    /**
     * [body] with the sketch on line [lineIndex] replaced by [newLine], if that line still shows
     * [oldName]; otherwise [newLine] is added at the end so a sketch is never lost.
     */
    fun replaceLine(body: String, lineIndex: Int, oldName: String, newLine: String): String {
        val lines = body.split('\n').toMutableList()
        val current = lines.getOrNull(lineIndex)
        return if (current != null && parse(current)?.name == oldName) {
            lines[lineIndex] = newLine
            lines.joinToString("\n")
        } else {
            if (body.isEmpty()) newLine else body.trimEnd('\n') + "\n" + newLine
        }
    }
}
