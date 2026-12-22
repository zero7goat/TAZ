package com.zero7goat.taz.features.notes.domain

import java.time.LocalDate
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteStructureTest {

    @Test
    fun headingsAreFoundOutsideCodeOnly() {
        val body = "# One\ntext\n```\n# not a heading\n```\n### Three ###\n#nospace\n#### four"
        assertEquals(listOf(NoteHeading(0, 1, "One"), NoteHeading(5, 3, "Three")), NoteStructure.outline(body))
    }

    @Test
    fun anUnclosedCodeBlockIsJustText() {
        assertNull(NoteStructure.codeEnd(listOf("```", "a"), 0))
        assertEquals(2, NoteStructure.codeEnd(listOf("```", "a", "```"), 0))
    }

    @Test
    fun tablesRoundTripIncludingBars() {
        val rows = listOf(listOf("Name", "Note"), listOf("a|b", "two\nlines"), listOf("", ""), listOf("c", ""))
        val text = NoteTables.format(rows)!!
        val lines = text.split('\n')
        assertEquals(lines.lastIndex, NoteStructure.tableEnd(lines, 0))
        assertEquals(listOf(listOf("Name", "Note"), listOf("a|b", "two lines"), listOf("c", "")), NoteTables.parse(lines))
        assertNull(NoteTables.format(listOf(listOf("", " "))))
    }

    @Test
    fun replacingATableLeavesTheRestAlone() {
        assertEquals("a\nNEW\nd", NoteTables.replace("a\nb\nc\nd", 1..2, "NEW"))
        assertEquals("a\nd", NoteTables.replace("a\nb\nc\nd", 1..2, null))
        assertEquals("a", NoteTables.replace("a", 3..4, "x"))
    }

    @Test
    fun findIgnoresCaseAndReplaceIsPlainText() {
        assertEquals(listOf(0..1, 3..4), NoteFind.matches("Ab ab", "AB"))
        assertEquals("$1. $1.", NoteFind.replaceAll("x. X.", "x", "$1"))
        assertEquals("abc", NoteFind.replaceAll("abc", "", "z"))
    }

    @Test
    fun wordsInLinksCountButTargetsDoNot() {
        assertEquals(3, NoteStats.of("see [my site](https://example.com) ![x](image.png)").words)
        assertEquals("No words yet", NoteStats.of("--- **").label)
    }

    @Test
    fun mergeAndSplit() {
        assertEquals("## A\none\n\n## Untitled\ntwo", NoteJoin.merge(listOf("A" to "one\n", "" to "two")))
        assertEquals(Triple("one", "Next", "two"), NoteJoin.split("one\n\n## Next\ntwo", 4))
        assertNull(NoteJoin.split("one", 3))
        assertNull(NoteJoin.split("one", 0))
    }

    @Test
    fun journalIdsNeverChange() {
        // If this fails, entries people already wrote would no longer be found.
        val id = Journal.idFor(LocalDate.of(2026, 12, 23))
        assertEquals(java.util.UUID.nameUUIDFromBytes("taz-journal:2026-12-23".toByteArray()).toString(), id)
        assertNotEquals(id, Journal.idFor(LocalDate.of(2026, 12, 24)))
    }

    @Test
    fun widgetRowsPointAtTheirLines() {
        val body = "# Shop\n\n- [ ] **milk**\n- [x] [eggs](https://example.com)\n| a | b |\n| --- | --- |\n| 1 | 2 |\n- dot"
        val rows = WidgetRows.of(body)
        assertEquals(listOf("Shop", "milk", "eggs", "a  ·  b", "1  ·  2", "•  dot"), rows.map { it.text })
        assertEquals(WidgetRow.Kind.HEADING, rows[0].kind)
        assertEquals(WidgetRow(2, WidgetRow.Kind.OPEN_TASK, "milk", "- [ ] **milk**"), rows[1])
        assertEquals(WidgetRow.Kind.DONE_TASK, rows[2].kind)
        rows.filter { it.kind == WidgetRow.Kind.OPEN_TASK }.forEach { assertTrue(Checklists.isTask(body.split('\n')[it.line])) }
    }

    @Test
    fun widgetRowsAreLimited() {
        assertEquals(WidgetRows.MAX_ROWS, WidgetRows.of("a\n".repeat(1_000)).size)
        assertTrue(WidgetRows.of("").isEmpty())
    }

    @Test
    fun nearlyLevelLinesBecomeLevel() {
        assertArrayEquals(floatArrayOf(0f, 0f, 100f, 0f), SketchLines.line(0f, 0f, 100f, 3f), 0f)
        assertArrayEquals(floatArrayOf(0f, 0f, 0f, -100f), SketchLines.line(0f, 0f, 2f, -100f), 0f)
        assertArrayEquals(floatArrayOf(0f, 0f, 100f, 60f), SketchLines.line(0f, 0f, 100f, 60f), 0f)
    }

    @Test
    fun arrowHeadSitsBehindTheTip() {
        val p = SketchLines.arrow(0f, 0f, 200f, 0f, 8f)
        assertEquals(10, p.size)
        assertEquals(200f, p[2], 0f)
        assertTrue(p[4] < 200f && p[8] < 200f)
        assertEquals(-p[5], p[9], 0.01f)
        assertFalse(p.any { it.isNaN() })
        assertEquals(4, SketchLines.arrow(5f, 5f, 5f, 5f, 8f).size)
    }
}
