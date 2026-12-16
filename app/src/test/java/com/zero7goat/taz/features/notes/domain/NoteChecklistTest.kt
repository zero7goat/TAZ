package com.zero7goat.taz.features.notes.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NoteChecklistTest {

    @Test
    fun countsCheckedAndOpenBoxes() {
        val body = "Groceries\n- [x] Milk\n- [ ] Bread\n  - [X] Eggs\n* [ ] Rice\nplain line"
        assertEquals(ChecklistProgress(done = 2, total = 4), NoteChecklist.progress(body))
        assertEquals("2/4 done", NoteChecklist.progress(body)?.label)
    }

    @Test
    fun noBoxesMeansNoProgress() {
        assertNull(NoteChecklist.progress("Just text\n- a normal list item\n[ ] not a box"))
        assertNull(NoteChecklist.progress(""))
    }
}
