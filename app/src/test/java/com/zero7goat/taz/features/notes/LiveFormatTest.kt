package com.zero7goat.taz.features.notes

import com.zero7goat.taz.features.notes.domain.ListTyping
import com.zero7goat.taz.features.notes.domain.LiveFormat
import com.zero7goat.taz.features.notes.domain.LiveMark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveFormatTest {

    private fun shown(text: String, cursor: Int = -1): String {
        val out = StringBuilder(text)
        LiveFormat.of(text, cursor).swaps.reversed().forEach { out.replace(it.start, it.end, it.text) }
        return out.toString()
    }

    private fun marked(text: String, mark: LiveMark, cursor: Int = -1): List<String> {
        val result = shown(text, cursor)
        return LiveFormat.of(text, cursor).spans.filter { it.mark == mark }.map { result.substring(it.start, it.end) }
    }

    @Test
    fun marksAreHiddenAwayFromTheCursor() {
        assertEquals("Trip\nbold and slanted and yellow", shown("## Trip\n**bold** and *slanted* and ==yellow=="))
        assertEquals(listOf("Trip"), marked("## Trip\n**bold**", LiveMark.HEADING_2))
        assertEquals(listOf("bold"), marked("## Trip\n**bold**", LiveMark.BOLD))
        assertEquals(listOf("yellow"), marked("a ==yellow==", LiveMark.HIGHLIGHT))
    }

    @Test
    fun theLineBeingWrittenShowsItsMarks() {
        val text = "**one**\n**two**"
        assertEquals("**one**\ntwo", shown(text, cursor = 3))
        assertEquals(listOf("one", "two"), marked(text, LiveMark.BOLD, cursor = 3))
    }

    @Test
    fun checklistsAlwaysShowBoxes() {
        val text = "Shop\n- [ ] milk\n- [x] eggs"
        assertEquals("Shop\n☐ milk\n☑ eggs", shown(text))
        assertEquals("Shop\n☐ milk\n☑ eggs", shown(text, cursor = 12))
        val plan = LiveFormat.of(text)
        assertEquals(listOf(5, 12), plan.boxes.map { it.shownAt })
        assertEquals(listOf(' ', 'x'), plan.boxes.map { text[it.tickAt] })
        assertEquals(listOf("eggs"), marked(text, LiveMark.DONE))
    }

    @Test
    fun bulletsLinksAndPictures() {
        assertEquals("• one", shown("- one"))
        assertEquals("see TAZ now", shown("see [TAZ](https://example.org) now"))
        assertEquals("↗ Shopping", shown("[Shopping](note:12345678-1234)"))
        assertEquals(" Picture ", shown("![image](taz-image:abc.jpg)"))
        // Not a link TAZ opens: left as written.
        assertEquals("[a](b)", shown("[a](b)"))
    }

    @Test
    fun codeIsLeftAlone() {
        val text = "```\n- [ ] **x**\n```\n**y**"
        assertEquals("```\n- [ ] **x**\n```\ny", shown(text))
    }

    @Test
    fun unfinishedMarksStayAsTyped() {
        listOf("**bold", "a * b * c", "#tag", "####### x", "- ", "-", "[x](", "==", "****", "*", "![", "- [ ", "").forEach { text ->
            val plan = LiveFormat.of(text)
            assertTrue(text, plan.spans.all { it.start < it.end && it.end <= shown(text).length })
        }
        assertEquals("#tag", shown("#tag"))
        assertEquals("a * b * c", shown("a * b * c"))
    }

    @Test
    fun everythingStaysInRangeForAnyTextAndCursor() {
        val pieces = listOf("**", "*", "==", "- [ ] ", "- ", "# ", "> ", "[", "](https://a.b)", "![", "```", "\n", "word", " ", "x")
        val random = java.util.Random(8)
        repeat(3_000) {
            val text = (0 until random.nextInt(14)).joinToString("") { pieces[random.nextInt(pieces.size)] }
            val cursor = random.nextInt(text.length + 2) - 1
            val plan = LiveFormat.of(text, cursor)
            plan.swaps.zipWithNext().forEach { (a, b) -> assertTrue("overlap in $text", a.end <= b.start) }
            val length = shown(text, cursor).length
            assertTrue(text, plan.spans.all { it.start in 0 until it.end && it.end <= length })
            assertTrue(text, plan.boxes.all { shown(text, cursor)[it.shownAt] in "☐☑" })
        }
    }

    private fun type(before: String, after: String, cursor: Int): String {
        val edit = ListTyping.after(before, after, cursor) ?: return after
        return after.replaceRange(edit.start, edit.end, edit.text)
    }

    private fun enter(text: String) = type(text, text + "\n", text.length + 1)

    @Test
    fun enterGoesOnWithTheList() {
        assertEquals("- [x] milk\n- [ ] ", enter("- [x] milk"))
        assertEquals("  - one\n  - ", enter("  - one"))
        assertEquals("9. nine\n10. ", enter("9. nine"))
        assertEquals("plain\n", enter("plain"))
    }

    @Test
    fun enterOnAnEmptyItemEndsTheList() {
        assertEquals("- [ ] milk\n", enter("- [ ] milk\n- [ ] "))
        assertEquals("", enter("- "))
    }

    @Test
    fun backspaceTakesTheWholeBox() {
        assertEquals("milk", type("- [ ] milk", "- [ ]milk", 5))
        assertEquals("one", type("- one", "-one", 1))
        // In the middle of a word nothing special happens.
        assertNull(ListTyping.after("- [ ] milk", "- [ ] mlk", 7))
    }
}
