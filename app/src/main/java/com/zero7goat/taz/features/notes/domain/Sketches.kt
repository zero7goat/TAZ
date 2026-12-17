package com.zero7goat.taz.features.notes.domain

import com.zero7goat.taz.features.notes.data.NoteImageStore

/**
 * Hand-drawn sketches in notes. A sketch is a transparent PNG with only the ink, stored like any
 * note image; its line in the note says it is a sketch and which paper it sits on:
 * `![sketch:grid](note-image:<name>.png)`. The paper is drawn when the note is shown, so it stays
 * crisp, and older versions of TAZ simply show the ink as an image.
 *
 * Since 2.6 a sketch can also be drawn on top of a photo in the note. The photo is kept as it was
 * and named in the line: `![sketch:plain note-image:<photo>](note-image:<ink>.png)`.
 */
object Sketches {

    /** Every sketch is this wide; a new one starts this tall (portrait 3:4). */
    const val WIDTH = 1200
    const val HEIGHT = 1600

    /** A paper sketch grows by [GROW_STEP] when you write near its bottom, up to [MAX_HEIGHT]. */
    const val GROW_STEP = 800
    const val MAX_HEIGHT = 4800
    /** Writing this close to the bottom (in sketch pixels) adds more paper. */
    const val GROW_MARGIN = 360f

    /** Distance between paper lines, grid lines and dots, in sketch pixels. */
    const val PAPER_SPACING = 60f

    enum class Paper(val key: String, val label: String) {
        PLAIN("plain", "Plain"), LINES("lines", "Lines"), GRID("grid", "Grid"), DOTS("dots", "Dots");

        companion object {
            fun fromKey(key: String?): Paper = entries.firstOrNull { it.key == key } ?: PLAIN
        }
    }

    /** A sketch: its ink image, its paper, and the note photo it is drawn on (if any). */
    data class Ref(val name: String, val paper: Paper, val background: String? = null)

    private val SCHEME = Regex.escape(NoteImageStore.URI_SCHEME)
    private val LINE = Regex("^!\\[sketch(?::([a-z]+))?(?: $SCHEME([^\\]\\s]+))?\\]\\($SCHEME([^)\\s]+)\\)$")

    fun markdownFor(name: String, paper: Paper, background: String? = null): String =
        if (background == null) "![sketch:${paper.key}](${NoteImageStore.URI_SCHEME}$name)"
        else "![sketch:${Paper.PLAIN.key} ${NoteImageStore.URI_SCHEME}$background](${NoteImageStore.URI_SCHEME}$name)"

    /** The sketch on [line] (a line of its own), or null if the line is not a valid sketch reference. */
    fun parse(line: String): Ref? {
        val match = LINE.matchEntire(line.trim()) ?: return null
        val name = match.groupValues[3].takeIf { NoteImageStore.isValidName(it) && it.endsWith(".png") } ?: return null
        val background = match.groupValues[2].ifEmpty { null }
        if (background != null && !NoteImageStore.isValidName(background)) return null
        return Ref(name, Paper.fromKey(match.groupValues[1].ifEmpty { null }), background)
    }

    /**
     * [body] with line [lineIndex] replaced by [newLine], if that line still shows [oldName] (as a
     * sketch or as a plain image); otherwise [newLine] is added at the end so nothing is lost.
     */
    fun replaceLine(body: String, lineIndex: Int, oldName: String, newLine: String): String {
        val lines = body.split('\n').toMutableList()
        val current = lines.getOrNull(lineIndex)
        val matches = current != null &&
            (parse(current)?.name == oldName || NoteImageStore.imageNameInLine(current) == oldName)
        return if (matches) {
            lines[lineIndex] = newLine
            lines.joinToString("\n")
        } else {
            if (body.isEmpty()) newLine else body.trimEnd('\n') + "\n" + newLine
        }
    }

    /** The height a photo of [photoWidth] x [photoHeight] gets when drawn on (width is always [WIDTH]). */
    fun heightForPhoto(photoWidth: Int, photoHeight: Int): Int {
        if (photoWidth <= 0 || photoHeight <= 0) return HEIGHT
        return (WIDTH.toLong() * photoHeight / photoWidth).toInt().coerceIn(WIDTH / 4, MAX_HEIGHT)
    }
}
