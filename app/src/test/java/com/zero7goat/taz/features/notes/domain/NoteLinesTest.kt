package com.zero7goat.taz.features.notes.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChecklistsTest {

    private val list = "Shopping\n- [ ] Milk\n- [ ] Bread\n- [x] Eggs\nAfter"

    @Test
    fun tickingMovesTheItemBelowTheOpenOnes() {
        assertEquals("Shopping\n- [ ] Bread\n- [x] Milk\n- [x] Eggs\nAfter", Checklists.toggle(list, 1, moveDone = true))
    }

    @Test
    fun untickingMovesTheItemUpToTheOpenOnes() {
        assertEquals("Shopping\n- [ ] Milk\n- [ ] Bread\n- [ ] Eggs\nAfter", Checklists.toggle(list, 3, moveDone = true))
        val done = "- [x] A\n- [x] B\n- [ ] C"
        assertEquals("- [ ] C\n- [ ] B\n- [x] A", Checklists.toggle(done, 1, moveDone = true))
    }

    @Test
    fun withoutMovingOnlyTheBoxChanges() {
        assertEquals("Shopping\n- [x] Milk\n- [ ] Bread\n- [x] Eggs\nAfter", Checklists.toggle(list, 1, moveDone = false))
        assertEquals(list, Checklists.toggle(list, 0, moveDone = true))
        assertEquals(list, Checklists.toggle(list, 99, moveDone = true))
    }

    @Test
    fun movesStayInsideTheChecklist() {
        assertEquals("Shopping\n- [ ] Bread\n- [x] Eggs\n- [ ] Milk\nAfter", Checklists.move(list, 1, 3))
        assertEquals(list, Checklists.move(list, 1, 4))
        assertEquals(list, Checklists.move(list, 1, 0))
    }

    @Test
    fun removeDropsOneLine() {
        assertEquals("Shopping\n- [ ] Milk\n- [x] Eggs\nAfter", Checklists.remove(list, 2))
        assertEquals(list, Checklists.remove(list, -1))
    }

    @Test
    fun runAroundFindsNeighbouringTasks() {
        val lines = list.split('\n')
        assertEquals(1..3, Checklists.runAround(lines, 2))
        assertEquals(0..0, Checklists.runAround(lines, 0))
    }
}

class NoteLinksTest {

    private val id = "0f8fad5b-d9cb-469f-a165-70867728950e"

    @Test
    fun markdownRoundTrips() {
        val link = NoteLinks.markdownFor(id, "Trip [plans]")
        assertEquals("[Trip plans](note:$id)", link)
        assertEquals(setOf(id), NoteLinks.linkedIds("See $link and more"))
        assertEquals("[Untitled](note:$id)", NoteLinks.markdownFor(id, "  "))
    }

    @Test
    fun onlyIdsCountAsNoteLinks() {
        assertTrue(NoteLinks.isNoteLink("note:$id"))
        assertFalse(NoteLinks.isNoteLink("note:../../etc"))
        assertFalse(NoteLinks.isNoteLink("https://example.com"))
        assertNull(NoteLinks.idOf("note:"))
        assertTrue(NoteLinks.linkedIds("[x](note:bad id)").isEmpty())
    }

    @Test
    fun pendingQueryFindsAnOpenDoubleBracket() {
        assertEquals(4 to "sho", NoteLinks.pendingQuery("Buy [[sho", 9))
        assertEquals(0 to "", NoteLinks.pendingQuery("[[", 2))
        assertNull(NoteLinks.pendingQuery("[[done]] text", 13))
        assertNull(NoteLinks.pendingQuery("[[abc\nnext", 10))
        assertNull(NoteLinks.pendingQuery("plain", 5))
    }
}
