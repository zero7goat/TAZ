package com.zero7goat.taz.features.notes.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SketchesTest {

    private val name = "0f8fad5b-d9cb-469f-a165-70867728950e.png"

    @Test
    fun markdownRoundTripsForEveryPaper() {
        Sketches.Paper.entries.forEach { paper ->
            assertEquals(Sketches.Ref(name, paper), Sketches.parse(Sketches.markdownFor(name, paper)))
        }
    }

    @Test
    fun plainSketchTagAndSurroundingSpacesAreAccepted() {
        assertEquals(Sketches.Ref(name, Sketches.Paper.PLAIN), Sketches.parse("  ![sketch](note-image:$name)  "))
        assertEquals(Sketches.Paper.PLAIN, Sketches.parse("![sketch:nonsense](note-image:$name)")?.paper)
    }

    @Test
    fun ordinaryImagesAndBadNamesAreNotSketches() {
        assertNull(Sketches.parse("![photo](note-image:$name)"))
        assertNull(Sketches.parse("![sketch](note-image:${name.replace(".png", ".jpg")})"))
        assertNull(Sketches.parse("![sketch](note-image:../../secret.png)"))
        assertNull(Sketches.parse("text ![sketch](note-image:$name)"))
    }

    @Test
    fun replaceLineSwapsTheMatchingLine() {
        val old = Sketches.markdownFor(name, Sketches.Paper.PLAIN)
        val new = Sketches.markdownFor(name, Sketches.Paper.GRID)
        assertEquals("Top\n$new\nEnd", Sketches.replaceLine("Top\n$old\nEnd", 1, name, new))
    }

    @Test
    fun replaceLineAppendsWhenTheNoteChangedMeanwhile() {
        val old = Sketches.markdownFor(name, Sketches.Paper.PLAIN)
        val new = Sketches.markdownFor(name, Sketches.Paper.LINES)
        assertEquals("Edited\n$old\n$new", Sketches.replaceLine("Edited\n$old\n", 0, name, new))
        assertEquals(new, Sketches.replaceLine("", 3, name, new))
    }

    @Test
    fun photoDrawingsKeepTheirPhoto() {
        val photo = "1b4e28ba-2fa1-11d2-883f-0016d3cca427.jpg"
        val line = Sketches.markdownFor(name, Sketches.Paper.GRID, background = photo)
        assertEquals(Sketches.Ref(name, Sketches.Paper.PLAIN, photo), Sketches.parse(line))
        assertEquals(setOf(name, photo), com.zero7goat.taz.features.notes.data.NoteImageStore.referencedImageNames("x\n$line"))
        assertNull(Sketches.parse("![sketch:plain note-image:../x.jpg](note-image:$name)"))
    }

    @Test
    fun replacingAPhotoLineSwapsItForTheDrawing() {
        val photo = "1b4e28ba-2fa1-11d2-883f-0016d3cca427.jpg"
        val body = "Top\n![image](note-image:$photo)\nEnd"
        val drawn = Sketches.markdownFor(name, Sketches.Paper.PLAIN, background = photo)
        assertEquals("Top\n$drawn\nEnd", Sketches.replaceLine(body, 1, photo, drawn))
    }
}
