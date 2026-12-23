package com.zero7goat.taz.features.files

import com.zero7goat.taz.features.files.domain.VoiceLevels
import com.zero7goat.taz.features.files.domain.keepExtension
import com.zero7goat.taz.features.files.domain.stemLength
import org.junit.Assert.assertEquals
import org.junit.Test

class FileNamingTest {

    @Test
    fun onlyTheNameIsSelected() {
        assertEquals(7, stemLength("Invoice.pdf"))
        assertEquals(6, stemLength("README"))
        assertEquals(7, stemLength(".hidden"))
    }

    @Test
    fun aRenamedFileKeepsItsEnding() {
        assertEquals("Bill.pdf", keepExtension("Invoice.pdf", " Bill "))
        assertEquals("Bill.PDF", keepExtension("Invoice.pdf", "Bill.PDF"))
        assertEquals("Notes v1.2.txt", keepExtension("a.txt", "Notes v1.2"))
        assertEquals("a.md", keepExtension("a.txt", "a.md"))
        assertEquals("LICENSE", keepExtension("README", "LICENSE"))
        assertEquals("a.txt", keepExtension("a.txt", "  "))
        assertEquals("a.txt", keepExtension("a.txt", "."))
    }

    @Test
    fun theOverviewKeepsTheLoudestMoments() {
        assertEquals(listOf(0.5f, 0.9f), VoiceLevels.overview(listOf(0.1f, 0.5f, 0.9f, 0.2f), 2))
        assertEquals(listOf(0.3f), VoiceLevels.overview(listOf(0.3f), 10))
        assertEquals(48, VoiceLevels.overview(List(1000) { 0.1f }, 48).size)
        assertEquals(1f, VoiceLevels.level(40_000), 0f)
    }
}
