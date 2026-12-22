package com.zero7goat.taz.features.files

import com.zero7goat.taz.core.reminders.ExpiringFile
import com.zero7goat.taz.core.reminders.ReminderRules
import com.zero7goat.taz.core.reminders.expiringFiles
import com.zero7goat.taz.features.files.data.ZipTools
import com.zero7goat.taz.features.files.data.tidyFileText
import com.zero7goat.taz.features.files.domain.SignaturePlacement
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FileFeaturesTest {

    @Test
    fun readTextIsTidiedAndLimited() {
        assertEquals("a b\nc\n\nd", tidyFileText("  a \t b \r\n c\n\n\n\n d "))
        assertNull(tidyFileText(" \n.-_ "))
        assertEquals(100_000, tidyFileText("x".repeat(200_000))!!.length)
    }

    @Test
    fun namesInAZipAreUniqueWhateverTheirCase() {
        val used = mutableSetOf<String>()
        assertEquals(listOf("a.txt", "A (2).txt", "a (3).txt", "none", "none (2)", ".hid", ".hid (2)"),
            listOf("a.txt", "A.txt", "a.txt", "none", "none", ".hid", ".hid").map { ZipTools.freeName(it, used) })
    }

    /** Where the middle of the signature lands, as fractions of the page as viewers show it. */
    private fun shownCentre(rotation: Int): Pair<Float, Float> {
        val w = 600f
        val h = 800f
        val s = SignaturePlacement(0, 0.75f, 0.9f, 0.2f).onPage(w, h, rotation, 0.5f)
        val cx = s.x + s.width / 2
        val cy = s.y + s.height / 2
        val m = s.matrix
        val px = m[0] * cx + m[2] * cy + m[4]
        val py = m[1] * cx + m[3] * cy + m[5]
        assertTrue("on the page", px in 0f..w && py in 0f..h)
        // Turn the page clockwise the way a viewer does; fractions from the top left.
        return when (rotation) {
            90 -> py / h to px / w
            180 -> 1 - px / w to py / h
            270 -> 1 - py / h to 1 - px / w
            else -> px / w to 1 - py / h
        }
    }

    @Test
    fun aSignatureLandsWhereItWasPutOnTurnedPages() {
        for (rotation in listOf(0, 90, 180, 270)) {
            val (x, y) = shownCentre(rotation)
            assertEquals("x at $rotation", 0.75f, x, 0.001f)
            assertEquals("y at $rotation", 0.9f, y, 0.001f)
        }
    }

    private fun at(day: LocalDate) = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    @Test
    fun expiringFilesAreAnnouncedInTimeAndPrivateOnesNotNamed() {
        val today = LocalDate.of(2026, 12, 23)
        val files = listOf(
            ExpiringFile("a", "Passport", at(today.plusDays(10)), false),
            ExpiringFile("b", "Secret", at(today), true),
            ExpiringFile("c", "Later", at(today.plusDays(31)), false),
            ExpiringFile("d", "Past", at(today.minusDays(1)), false)
        )
        val due = ReminderRules.expiringFiles(files, at(today), 30, ZoneOffset.UTC)
        assertEquals(listOf("A locked file", "Passport"), due.map { it.name })
        assertEquals("today", due.first().whenText)
        assertTrue(ReminderRules.expiringFiles(files, at(today), 0, ZoneOffset.UTC).isEmpty())
    }
}
