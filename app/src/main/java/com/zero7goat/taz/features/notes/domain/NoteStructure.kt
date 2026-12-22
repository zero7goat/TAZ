package com.zero7goat.taz.features.notes.domain

import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.util.UUID

/** A heading line (`# Title`, `## Title`, `### Title`) on line [line] of a note. */
data class NoteHeading(val line: Int, val level: Int, val title: String) {
    /** Names the section for folding; survives edits elsewhere in the note. */
    val foldKey: String get() = "$level|$title"
}

/** Headings, tables and code blocks in the note text. Pure Kotlin, unit tested. */
object NoteStructure {

    private val HEADING = Regex("^(#{1,3}) +(\\S.*?)\\s*#*$")
    private val FENCE = Regex("^```\\s*\\S*\\s*$")
    private val TABLE_ROW = Regex("^\\s*\\|.*\\|\\s*$")
    private val TABLE_RULE = Regex("^\\s*\\|(\\s*:?-{2,}:?\\s*\\|)+\\s*$")

    fun heading(line: String): Pair<Int, String>? =
        HEADING.matchEntire(line.trimEnd('\r', ' '))?.let { it.groupValues[1].length to it.groupValues[2] }

    fun isFence(line: String): Boolean = FENCE.matches(line.trimEnd('\r'))

    /** The last line of the code block that opens on line [start], or null if it is never closed. */
    fun codeEnd(lines: List<String>, start: Int): Int? {
        if (!isFence(lines[start])) return null
        return (start + 1..lines.lastIndex).firstOrNull { lines[it].trim() == "```" }
    }

    /** The last line of the table whose header is line [start], or null if there is no table there. */
    fun tableEnd(lines: List<String>, start: Int): Int? {
        if (!TABLE_ROW.matches(lines[start]) || !TABLE_RULE.matches(lines.getOrElse(start + 1) { "" })) return null
        var end = start + 1
        while (end < lines.lastIndex && TABLE_ROW.matches(lines[end + 1])) end++
        return end
    }

    /** Every heading outside code blocks, in order. */
    fun outline(body: String): List<NoteHeading> {
        val lines = body.split('\n')
        val found = ArrayList<NoteHeading>()
        var i = 0
        while (i < lines.size) {
            val code = codeEnd(lines, i)
            if (code != null) { i = code + 1; continue }
            heading(lines[i])?.let { (level, title) -> found += NoteHeading(i, level, title) }
            i++
        }
        return found
    }
}

/** Tables in a note: `| a | b |` lines with a `| --- |` line under the first. */
object NoteTables {
    const val MAX_ROWS = 100
    const val MAX_COLUMNS = 12

    /** The cells of table lines (header first, without the rule), all rows equally long. */
    fun parse(lines: List<String>): List<List<String>> {
        val rows = lines.filterIndexed { i, _ -> i != 1 }.map(::cells)
        val width = rows.maxOfOrNull { it.size } ?: 0
        return rows.map { row -> row + List(width - row.size) { "" } }
    }

    private fun cells(line: String): List<String> {
        val inner = line.trim().removePrefix("|").removeSuffix("|")
        val out = ArrayList<String>()
        val cell = StringBuilder()
        var i = 0
        while (i < inner.length) {
            val c = inner[i]
            when {
                c == '\\' && inner.getOrNull(i + 1) == '|' -> { cell.append('|'); i++ }
                c == '|' -> { out += cell.toString().trim(); cell.clear() }
                else -> cell.append(c)
            }
            i++
        }
        out += cell.toString().trim()
        return out
    }

    /** The lines for [rows]. Rows and columns with nothing in them are left out; null if all are empty. */
    fun format(rows: List<List<String>>): String? {
        val width = rows.maxOfOrNull { it.size } ?: return null
        val columns = (0 until width).filter { c -> rows.any { !it.getOrNull(c).isNullOrBlank() } }
        if (columns.isEmpty()) return null
        // An empty first row stays: it is the header.
        val kept = rows.filterIndexed { i, row -> i == 0 || row.any { it.isNotBlank() } }
        fun line(row: List<String>) = columns.joinToString(" | ", "| ", " |") { c ->
            row.getOrElse(c) { "" }.replace(Regex("\\s*\\n\\s*"), " ").replace("|", "\\|").trim()
        }
        return (listOf(line(kept.first()), columns.joinToString(" | ", "| ", " |") { "---" }) + kept.drop(1).map(::line)).joinToString("\n")
    }

    /** [body] with lines [range] replaced by [table]; null removes them. */
    fun replace(body: String, range: IntRange, table: String?): String {
        val lines = body.split('\n')
        if (range.first !in lines.indices || range.last !in lines.indices) return body
        return (lines.subList(0, range.first) + listOfNotNull(table) + lines.subList(range.last + 1, lines.size)).joinToString("\n")
    }
}

/** Finding and replacing plain text, ignoring upper and lower case. */
object NoteFind {
    fun matches(text: String, query: String): List<IntRange> {
        if (query.isEmpty()) return emptyList()
        val found = ArrayList<IntRange>()
        var at = text.indexOf(query, 0, ignoreCase = true)
        while (at >= 0) {
            found += at until at + query.length
            at = text.indexOf(query, at + query.length, ignoreCase = true)
        }
        return found
    }

    fun replaceAll(text: String, query: String, replacement: String): String {
        val out = StringBuilder()
        var from = 0
        matches(text, query).forEach { range ->
            out.append(text, from, range.first).append(replacement)
            from = range.last + 1
        }
        return out.append(text, from, text.length).toString()
    }
}

data class NoteStats(val words: Int, val minutes: Int) {
    val label: String
        get() = when (words) {
            0 -> "No words yet"
            1 -> "1 word"
            else -> "$words words" + if (minutes >= 1) " · $minutes min read" else ""
        }

    companion object {
        private val IMAGE = Regex("!\\[[^\\]]*]\\([^)]*\\)")
        private val LINK_TARGET = Regex("]\\([^)]*\\)")
        private val WORD = Regex("[\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N}'’.-]*")
        private const val WORDS_PER_MINUTE = 200

        fun of(body: String): NoteStats {
            val words = WORD.findAll(body.replace(IMAGE, " ").replace(LINK_TARGET, " ")).count()
            return NoteStats(words, if (words < 100) 0 else (words + WORDS_PER_MINUTE / 2) / WORDS_PER_MINUTE)
        }
    }
}

/** Joining several notes into one, and cutting one in two. */
object NoteJoin {
    /** One body from (title, body) pairs: each note becomes a section under its own title. */
    fun merge(notes: List<Pair<String, String>>): String = notes.joinToString("\n\n") { (title, body) ->
        "## " + title.replace('\n', ' ').trim().ifEmpty { "Untitled" } + "\n" + body.trim('\n')
    }.trimEnd()

    /** The part of [body] after [cursor] as a new note: (what stays, new title, new body). Null when nothing follows. */
    fun split(body: String, cursor: Int): Triple<String, String, String>? {
        val at = cursor.coerceIn(0, body.length)
        val rest = body.substring(at).trim('\n')
        if (rest.isBlank() || body.substring(0, at).isBlank()) return null
        val first = rest.lineSequence().first { it.isNotBlank() }
        val heading = NoteStructure.heading(first)
        val title = (heading?.second ?: first.trim().trimStart('-', '*', '>', ' ').removePrefix("[ ] ").removePrefix("[x] "))
            .replace(Regex("[*=\\[\\]]"), "").take(60).trim()
        // A heading becomes the title, so it is not repeated in the text.
        val text = if (heading != null) rest.substringAfter('\n', "").trim('\n') else rest
        return Triple(body.substring(0, at).trimEnd('\n', ' '), title, text)
    }
}

/** Daily journal notes: one note a day, found by an id made from the date. */
object Journal {
    const val FOLDER = "Journal"

    // DO NOT CHANGE: entries already written are found by this exact id.
    fun idFor(day: LocalDate): String = UUID.nameUUIDFromBytes("taz-journal:$day".toByteArray(StandardCharsets.UTF_8)).toString()
}
