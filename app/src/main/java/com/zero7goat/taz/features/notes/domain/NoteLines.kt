package com.zero7goat.taz.features.notes.domain

/**
 * Line edits for checklists in a note body (`- [ ] to do`, `- [x] done`). A checklist is a run of
 * task lines next to each other; moves never leave it. Everything returns the new body.
 */
object Checklists {

    private val TASK = Regex("^\\s*[-*] \\[([ xX])\\] ?(.*)$")

    fun isTask(line: String): Boolean = TASK.matches(line.trimEnd('\r'))
    private fun isDone(line: String): Boolean = TASK.matchEntire(line.trimEnd('\r'))?.groupValues?.get(1)?.isNotBlank() == true

    /** The first and last line of the checklist that line [index] belongs to. */
    fun runAround(lines: List<String>, index: Int): IntRange {
        if (index !in lines.indices || !isTask(lines[index])) return index..index
        var start = index
        while (start > 0 && isTask(lines[start - 1])) start--
        var end = index
        while (end < lines.lastIndex && isTask(lines[end + 1])) end++
        return start..end
    }

    /**
     * Ticks or unticks the task on line [index]. With [moveDone], a ticked item moves below the
     * ones still to do, and an unticked one moves up to join them.
     */
    fun toggle(body: String, index: Int, moveDone: Boolean): String {
        val lines = body.split('\n').toMutableList()
        val line = lines.getOrNull(index) ?: return body
        if (!isTask(line)) return body
        val nowDone = !isDone(line)
        lines[index] = if (nowDone) line.replaceFirst("[ ]", "[x]") else line.replaceFirst(Regex("\\[[xX]\\]"), "[ ]")
        if (!moveDone) return lines.joinToString("\n")
        // Open items first, then ticked ones, each keeping its order. A newly ticked item tops the
        // ticked ones; a newly unticked one ends the open ones.
        val run = runAround(lines, index)
        val item = lines[index]
        val others = run.filter { it != index }.map { lines[it] }
        val open = others.filter { !isDone(it) }
        val done = others.filter { isDone(it) }
        val sorted = open + item + done
        sorted.forEachIndexed { i, l -> lines[run.first + i] = l }
        return lines.joinToString("\n")
    }

    /** Moves line [from] to where line [to] is, within the same checklist. */
    fun move(body: String, from: Int, to: Int): String {
        val lines = body.split('\n').toMutableList()
        if (from !in lines.indices || to !in lines.indices || from == to) return body
        val run = runAround(lines, from)
        if (to !in run) return body
        val item = lines.removeAt(from)
        lines.add(to, item)
        return lines.joinToString("\n")
    }

    /** Removes line [index]. */
    fun remove(body: String, index: Int): String {
        val lines = body.split('\n').toMutableList()
        if (index !in lines.indices) return body
        lines.removeAt(index)
        return lines.joinToString("\n")
    }
}

/**
 * Links from one note to another: `[Shopping list](note:<id>)`. The id keeps the link working
 * when the other note is renamed; the label is what was typed (or the title at the time).
 */
object NoteLinks {

    const val SCHEME = "note:"
    private val ID = Regex("^[0-9a-fA-F-]{8,64}$")
    private val LINK = Regex("\\[([^\\]\\n]*)\\]\\(" + Regex.escape(SCHEME) + "([0-9a-fA-F-]{8,64})\\)")

    fun isNoteLink(url: String): Boolean = url.startsWith(SCHEME) && ID.matches(url.removePrefix(SCHEME))
    fun idOf(url: String): String? = url.takeIf { isNoteLink(it) }?.removePrefix(SCHEME)

    /** The Markdown for a link to note [id] showing [title]. Brackets in titles are dropped. */
    fun markdownFor(id: String, title: String): String {
        val label = title.replace("[", "").replace("]", "").replace("\n", " ").trim().ifEmpty { "Untitled" }
        return "[$label]($SCHEME$id)"
    }

    /** Ids of the notes [body] links to. */
    fun linkedIds(body: String): Set<String> = LINK.findAll(body).map { it.groupValues[2].lowercase() }.toSet()

    /**
     * If the text just before [cursor] is an unfinished `[[query`, the start of `[[` and the query;
     * otherwise null. The query can't span lines or contain brackets.
     */
    fun pendingQuery(text: String, cursor: Int): Pair<Int, String>? {
        if (cursor < 2 || cursor > text.length) return null
        val lineStart = text.lastIndexOf('\n', cursor - 1) + 1
        val open = text.lastIndexOf("[[", cursor - 1)
        if (open < lineStart) return null
        val query = text.substring(open + 2, cursor)
        if (query.length > 60 || query.any { it == '[' || it == ']' }) return null
        return open to query
    }
}
