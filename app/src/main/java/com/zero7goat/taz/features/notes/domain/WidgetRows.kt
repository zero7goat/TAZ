package com.zero7goat.taz.features.notes.domain

/** One line of a note as the home-screen widget shows it. [line] is its position in the note text. */
data class WidgetRow(val line: Int, val kind: Kind, val text: String, val source: String) {
    enum class Kind { TEXT, HEADING, OPEN_TASK, DONE_TASK }
}

/** Turns note text into the plain lines of the widget: a home screen can't draw formatting. */
object WidgetRows {
    const val MAX_ROWS = 150
    private const val MAX_TEXT = 400

    private val TASK = Regex("^\\s*[-*] \\[([ xX])\\] ?(.*)$")
    private val IMAGE = Regex("!\\[[^\\]]*]\\([^)]*\\)")
    private val LINK = Regex("\\[([^\\]]*)]\\([^)]*\\)")
    private val MARKS = Regex("\\*\\*|~~|==|\\+\\+|`")
    private val BULLET = Regex("^(\\s*)[-*] ")

    fun of(body: String): List<WidgetRow> {
        val lines = body.split('\n')
        val rows = ArrayList<WidgetRow>()
        var i = 0
        while (i < lines.size && rows.size < MAX_ROWS) {
            val source = lines[i]
            val line = source.trimEnd('\r')
            val tableEnd = NoteStructure.tableEnd(lines, i)
            if (tableEnd != null) {
                NoteTables.parse(lines.subList(i, tableEnd + 1)).forEach { cells ->
                    rows += WidgetRow(i, WidgetRow.Kind.TEXT, plain(cells.filter { it.isNotBlank() }.joinToString("  ·  ")), source)
                }
                i = tableEnd + 1
                continue
            }
            val task = TASK.matchEntire(line)
            val heading = NoteStructure.heading(line)
            when {
                NoteStructure.isFence(line) || line.isBlank() -> Unit
                task != null -> {
                    val done = task.groupValues[1].isNotBlank()
                    rows += WidgetRow(i, if (done) WidgetRow.Kind.DONE_TASK else WidgetRow.Kind.OPEN_TASK, plain(task.groupValues[2]), source)
                }
                heading != null -> rows += WidgetRow(i, WidgetRow.Kind.HEADING, plain(heading.second), source)
                else -> plain(line.replace(BULLET, "$1•  ")).takeIf { it.isNotBlank() }?.let { rows += WidgetRow(i, WidgetRow.Kind.TEXT, it, source) }
            }
            i++
        }
        return rows.take(MAX_ROWS)
    }

    private fun plain(text: String): String =
        text.replace(IMAGE, "[picture]").replace(LINK, "$1").replace(MARKS, "").trimEnd().take(MAX_TEXT)
}
