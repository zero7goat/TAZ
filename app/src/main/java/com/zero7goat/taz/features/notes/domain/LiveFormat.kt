package com.zero7goat.taz.features.notes.domain

/** How a stretch of a note looks while it is being written. */
enum class LiveMark { HEADING_1, HEADING_2, HEADING_3, BOLD, ITALIC, HIGHLIGHT, CODE, QUOTE, LINK, PICTURE, DONE, BOX, FAINT }

/** [mark] on the shown text from [start] until [end]. */
data class LiveSpan(val start: Int, val end: Int, val mark: LiveMark)

/** The stored text from [start] until [end] is shown as [text]. */
data class LiveSwap(val start: Int, val end: Int, val text: String)

/** A checkbox: where its box is in the shown text, and where its " " or "x" is in the stored text. */
data class LiveBox(val shownAt: Int, val tickAt: Int, val done: Boolean)

/** What to change so a note's stored text shows as formatted text. Swaps are in order and never overlap. */
class LivePlan(val swaps: List<LiveSwap>, val spans: List<LiveSpan>, val boxes: List<LiveBox>) {
    companion object {
        val NONE = LivePlan(emptyList(), emptyList(), emptyList())
    }
}

/**
 * Shows a note formatted while it is being edited: boxes for checklists, large headings, real bold
 * and so on. The stored text never changes. The marks themselves ("**", "#") are hidden, except on
 * the line being written, where they are faint, so they can still be changed.
 */
object LiveFormat {

    /** Longer notes are shown as they are stored, so typing stays quick. */
    const val MAX_LENGTH = 60_000

    const val OPEN_BOX = "☐"
    const val DONE_BOX = "☑"
    private const val MAX_NESTING = 3

    private class Builder(val text: String) {
        val swaps = ArrayList<LiveSwap>()
        val marks = ArrayList<LiveSpan>() // positions in the stored text until [build]
        val boxes = ArrayList<LiveBox>()

        fun mark(start: Int, end: Int, mark: LiveMark) {
            if (end > start) marks += LiveSpan(start, end, mark)
        }

        /** A formatting mark: hidden, or faint on the line being written. */
        fun sign(start: Int, end: Int, active: Boolean, shownAs: String = "") {
            if (active) mark(start, end, LiveMark.FAINT) else swaps += LiveSwap(start, end, shownAs)
        }

        fun build(): LivePlan {
            swaps.sortBy { it.start }
            // How far the shown text has moved after each swap.
            val moved = IntArray(swaps.size)
            var total = 0
            swaps.forEachIndexed { i, s ->
                total += s.text.length - (s.end - s.start)
                moved[i] = total
            }
            fun shown(at: Int): Int {
                // The last swap that starts before [at].
                var low = 0
                var high = swaps.size
                while (low < high) {
                    val mid = (low + high) / 2
                    if (swaps[mid].start < at) low = mid + 1 else high = mid
                }
                val i = low - 1
                if (i < 0) return at
                val swap = swaps[i]
                val before = if (i > 0) moved[i - 1] else 0
                return if (at >= swap.end) at + moved[i] else swap.start + before + swap.text.length
            }
            val spans = marks.mapNotNull { m ->
                val start = shown(m.start)
                val end = shown(m.end)
                if (end > start) LiveSpan(start, end, m.mark) else null
            }
            return LivePlan(swaps, spans, boxes.map { it.copy(shownAt = shown(it.shownAt)) })
        }
    }

    /** [from] and [to] are the selection, or -1 when the note isn't being written in. */
    fun of(text: String, from: Int = -1, to: Int = from): LivePlan {
        if (text.isEmpty() || text.length > MAX_LENGTH) return LivePlan.NONE
        val out = Builder(text)
        var inCode = false
        var start = 0
        while (start <= text.length) {
            var end = text.indexOf('\n', start)
            if (end < 0) end = text.length
            val active = from >= 0 && from <= end && to >= start
            if (text.startsWith("```", start)) {
                out.mark(start, end, LiveMark.FAINT)
                inCode = !inCode
            } else if (inCode) {
                out.mark(start, end, LiveMark.CODE)
            } else {
                line(out, start, end, active)
            }
            start = end + 1
        }
        return out.build()
    }

    private fun line(out: Builder, start: Int, end: Int, active: Boolean) {
        val text = out.text
        var i = start
        while (i < end && (text[i] == ' ' || text[i] == '\t')) i++
        if (i == end) return
        when (text[i]) {
            '#' -> {
                var level = 0
                while (i + level < end && text[i + level] == '#') level++
                var content = i + level
                while (content < end && text[content] == ' ') content++
                // Headings start the line, have one to three signs, a space and some words.
                if (i == start && level <= 3 && content > i + level) {
                    out.mark(content, end, listOf(LiveMark.HEADING_1, LiveMark.HEADING_2, LiveMark.HEADING_3)[level - 1])
                    if (content < end) out.sign(i, content, active) else out.mark(i, content, LiveMark.FAINT)
                    inline(out, content, end, active, 0)
                    return
                }
            }
            // The line under a table's first row says nothing.
            '|' -> if ((i until end).all { text[it] in "|-: " }) {
                out.mark(i, end, LiveMark.FAINT)
                return
            }
            '>' -> if (i == start) {
                val content = if (i + 1 < end && text[i + 1] == ' ') i + 2 else i + 1
                out.sign(i, i + 1, active, "│")
                out.mark(content, end, LiveMark.QUOTE)
                inline(out, content, end, active, 0)
                return
            }
            '-', '*' -> if (i + 1 < end && text[i + 1] == ' ') {
                val isBox = i + 4 < end && text[i + 2] == '[' && text[i + 4] == ']' && text[i + 3] in " xX"
                if (isBox) {
                    val done = text[i + 3] != ' '
                    out.boxes += LiveBox(i, i + 3, done)
                    out.swaps += LiveSwap(i, i + 5, if (done) DONE_BOX else OPEN_BOX)
                    out.mark(i, i + 5, LiveMark.BOX)
                    if (done) out.mark(if (i + 5 < end && text[i + 5] == ' ') i + 6 else i + 5, end, LiveMark.DONE)
                    inline(out, i + 5, end, active, 0)
                } else {
                    out.swaps += LiveSwap(i, i + 1, "•")
                    inline(out, i + 2, end, active, 0)
                }
                return
            }
        }
        inline(out, i, end, active, 0)
    }

    private fun find(text: String, what: String, from: Int, end: Int): Int {
        val at = text.indexOf(what, from)
        return if (at < 0 || at + what.length > end) -1 else at
    }

    private fun inline(out: Builder, start: Int, end: Int, active: Boolean, depth: Int) {
        val text = out.text
        var i = start
        while (i < end) {
            val c = text[i]
            if (c == '!' && i + 1 < end && text[i + 1] == '[') {
                val close = pictureEnd(text, i, end)
                if (close > 0) {
                    val label = if (text.startsWith("![sketch", i)) " Sketch " else " Picture "
                    if (active) {
                        out.mark(i, close, LiveMark.FAINT)
                    } else {
                        out.swaps += LiveSwap(i, close, label)
                        out.mark(i, close, LiveMark.PICTURE)
                    }
                    i = close
                    continue
                }
            }
            if (depth < MAX_NESTING) {
                val pair = if (c == '*' && text.startsWith("**", i)) LiveMark.BOLD else if (c == '=' && text.startsWith("==", i)) LiveMark.HIGHLIGHT else null
                if (pair != null) {
                    val close = find(text, text.substring(i, minOf(i + 2, end)), i + 2, end)
                    if (close > i + 2) {
                        out.sign(i, i + 2, active)
                        out.mark(i + 2, close, pair)
                        inline(out, i + 2, close, active, depth + 1)
                        out.sign(close, close + 2, active)
                        i = close + 2
                        continue
                    }
                }
                if (c == '*' && i + 1 < end && !text[i + 1].isWhitespace() && text[i + 1] != '*') {
                    val close = italicEnd(text, i + 1, end)
                    if (close > i + 1) {
                        out.sign(i, i + 1, active)
                        out.mark(i + 1, close, LiveMark.ITALIC)
                        inline(out, i + 1, close, active, depth + 1)
                        out.sign(close, close + 1, active)
                        i = close + 1
                        continue
                    }
                }
                if (c == '[') {
                    val middle = find(text, "](", i + 1, end)
                    val close = if (middle > i + 1) find(text, ")", middle + 2, end) else -1
                    if (close > middle + 2) {
                        val toNote = NoteLinks.isNoteLink(text.substring(middle + 2, close).trim())
                        if (toNote || text.startsWith("http", middle + 2, ignoreCase = true)) {
                            out.sign(i, i + 1, active, if (toNote) "↗ " else "")
                            out.mark(i + 1, middle, LiveMark.LINK)
                            out.sign(middle, close + 1, active)
                            i = close + 1
                            continue
                        }
                    }
                }
            }
            i++
        }
    }

    private fun pictureEnd(text: String, start: Int, end: Int): Int {
        val middle = find(text, "](", start + 2, end)
        if (middle < 0) return -1
        val close = find(text, ")", middle + 2, end)
        return if (close < 0) -1 else close + 1
    }

    /** The single `*` that closes an italic run, skipping `**` pairs. */
    private fun italicEnd(text: String, from: Int, end: Int): Int {
        for (j in from until end) {
            if (text[j] != '*') continue
            val pair = (j + 1 < end && text[j + 1] == '*') || text[j - 1] == '*'
            if (!pair && !text[j - 1].isWhitespace()) return j
        }
        return -1
    }
}

/** One more change to make after a key was typed in a list. */
data class ListEdit(val start: Int, val end: Int, val text: String, val cursor: Int)

/** Enter goes on with a list, Enter on an empty item ends it, and Backspace takes a whole mark away. */
object ListTyping {

    private val MARKER = Regex("^(\\s*)(?:([-*]) (\\[[ xX]\\] ?)?|(\\d{1,4})([.)]) |> )")

    /** What to do after [old] became [new] by one key, with the cursor now at [cursor]; null for nothing. */
    fun after(old: String, new: String, cursor: Int): ListEdit? = when (new.length - old.length) {
        1 -> if (cursor in 1..new.length && new[cursor - 1] == '\n') enter(new, cursor) else null
        -1 -> backspace(old, new, cursor)
        else -> null
    }

    private fun enter(text: String, cursor: Int): ListEdit? {
        val lineStart = text.lastIndexOf('\n', cursor - 2) + 1
        if (cursor - 1 <= lineStart) return null
        val line = text.substring(lineStart, cursor - 1)
        val match = MARKER.find(line) ?: return null
        if (line.length <= match.value.length && line.isNotBlank()) {
            // Nothing was written in this item: Enter ends the list. A line broken right after its mark keeps it.
            val rest = text.substring(cursor, text.indexOf('\n', cursor).let { if (it < 0) text.length else it })
            if (rest.isNotBlank()) return null
            return ListEdit(lineStart, cursor, "", lineStart)
        }
        val (indent, bullet, box, number, dot) = match.destructured
        val next = when {
            number.isNotEmpty() -> "$indent${number.toInt() + 1}$dot "
            box.isNotEmpty() -> "$indent$bullet [ ] "
            bullet.isNotEmpty() -> "$indent$bullet "
            else -> "> "
        }
        return ListEdit(cursor, cursor, next, cursor + next.length)
    }

    private fun backspace(old: String, new: String, cursor: Int): ListEdit? {
        if (cursor < 0 || cursor >= old.length || cursor > new.length) return null
        // Exactly the character after the cursor went away.
        if (!old.regionMatches(cursor + 1, new, cursor, new.length - cursor)) return null
        val lineStart = if (cursor == 0) 0 else old.lastIndexOf('\n', cursor - 1) + 1
        val lineEnd = old.indexOf('\n', lineStart).let { if (it < 0) old.length else it }
        if (cursor >= lineEnd) return null
        val match = MARKER.find(old.substring(lineStart, lineEnd)) ?: return null
        if (cursor + 1 != lineStart + match.value.length) return null
        // Only marks that are shown as one sign: a box or a dot.
        if (match.groupValues[2].isEmpty()) return null
        val from = lineStart + match.groupValues[1].length
        return ListEdit(from, cursor, "", from)
    }
}
