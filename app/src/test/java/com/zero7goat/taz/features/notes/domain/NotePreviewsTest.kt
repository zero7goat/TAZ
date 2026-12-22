package com.zero7goat.taz.features.notes.domain

import com.zero7goat.taz.features.notes.data.NoteEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class NotePreviewsTest {

    private fun note(body: String, description: String = "", locked: Boolean = false, id: String = "a") = NoteEntity(
        id = id, folderId = null, title = "Title", description = description, body = body,
        createdAt = 1, updatedAt = 1, isFavorite = false, isPinned = false, colorIndex = 0, isLocked = locked
    )

    @Test
    fun `the description comes first`() =
        assertEquals("About this", NotePreviews.firstLine("About this", "Body"))

    @Test
    fun `formatting signs are left out`() {
        assertEquals("Heading", NotePreviews.firstLine("", "\n\n## Heading\ntext"))
        assertEquals("Milk", NotePreviews.firstLine("", "- [ ] Milk\n- [x] Bread"))
        assertEquals("bold and link", NotePreviews.firstLine("", "**bold** and [link](https://example.com)"))
        assertEquals("snake_case_name stays", NotePreviews.firstLine("", "snake_case_name stays"))
    }

    @Test
    fun `lines without words are skipped`() {
        assertEquals("Words", NotePreviews.firstLine("", "---\n![photo](x.jpg)\n```\nWords"))
        assertNull(NotePreviews.firstLine("", "\n---\n"))
    }

    @Test
    fun `a very long line is cut`() =
        assertEquals(140, NotePreviews.firstLine("", "a".repeat(500_000))!!.length)

    @Test
    fun `a locked note never shows its text`() {
        val previews = NotePreviews()
        val shown = previews.of(listOf(note("secret words", locked = true)), "secret").getValue("a")
        assertFalse(shown.text.orEmpty().contains("secret"))
        // Unlocking and locking again must not bring back what was remembered.
        assertEquals("secret words", previews.of(listOf(note("secret words")), "").getValue("a").text)
        assertFalse(previews.of(listOf(note("secret words", locked = true)), "").getValue("a").text.orEmpty().contains("secret"))
    }

    @Test
    fun `an edited note gets a new preview`() {
        val previews = NotePreviews()
        previews.of(listOf(note("one")), "")
        assertEquals("two", previews.of(listOf(note("two")), "").getValue("a").text)
    }
}
