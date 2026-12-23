package com.zero7goat.taz.core.scan

import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanTest {
    private val w = 192
    private val h = 256

    /** A page (with some lines of text) on a desk, with noise. */
    private fun photo(corners: List<Pair<Int, Int>>, desk: Int, paper: Int, shade: Int = 0): IntArray {
        val random = Random(7)
        return IntArray(w * h) { i ->
            val x = i % w
            val y = i / w
            val inside = corners.indices.all { k ->
                val (ax, ay) = corners[k]
                val (bx, by) = corners[(k + 1) % 4]
                (bx - ax) * (y - ay) - (by - ay) * (x - ax) >= 0
            }
            val base = if (!inside) desk else if (y % 12 < 2 && x % 9 < 6 && x in 60..130 && y in 70..180) 50 else paper
            (base - shade * x / w + random.nextInt(-6, 7)).coerceIn(0, 255)
        }
    }

    private fun assertFound(corners: List<Pair<Int, Int>>, found: PageCorners?) {
        assertNotNull("no page found", found)
        found!!.points.zip(corners).forEach { (p, c) ->
            assertTrue("$p should be near $c", abs(p.x * (w - 1) - c.first) <= 6 && abs(p.y * (h - 1) - c.second) <= 6)
        }
        assertTrue(found.isUsable)
    }

    @Test fun findsAPageOnADarkDesk() {
        val c = listOf(30 to 35, 160 to 30, 165 to 220, 25 to 215)
        assertFound(c, PageFinder.find(photo(c, desk = 70, paper = 220), w, h))
    }

    @Test fun findsATiltedPageInUnevenLight() {
        val c = listOf(50 to 25, 170 to 60, 140 to 230, 18 to 195)
        assertFound(c, PageFinder.find(photo(c, desk = 90, paper = 225, shade = 60), w, h))
    }

    @Test fun findsAPageOnALightDesk() {
        val c = listOf(35 to 40, 155 to 38, 160 to 215, 30 to 218)
        assertFound(c, PageFinder.find(photo(c, desk = 195, paper = 235), w, h))
    }

    @Test fun findsADarkPageOnALightDesk() {
        val c = listOf(35 to 40, 155 to 38, 160 to 215, 30 to 218)
        assertFound(c, PageFinder.find(photo(c, desk = 230, paper = 120), w, h))
    }

    @Test fun findsNothingWhereThereIsNoPage() {
        val random = Random(3)
        assertNull(PageFinder.find(IntArray(w * h) { 128 + random.nextInt(-8, 9) }, w, h))
        // A round plate is not a page.
        assertNull(PageFinder.find(IntArray(w * h) { i -> val x = i % w - 96; val y = i / w - 128; if (x * x + y * y < 70 * 70) 220 else 60 }, w, h))
    }

    @Test fun aBlockOfTextIsNotAPage() {
        // The camera is so close that only the text and white paper are in view.
        val random = Random(5)
        val close = IntArray(w * h) { i ->
            val x = i % w
            val y = i / w
            (if (x in 40..150 && y in 50..210 && y % 9 < 4 && (x + y) % 5 < 3) 40 else 230) + random.nextInt(-4, 5)
        }
        assertNull(PageFinder.find(close, w, h))
    }

    @Test fun twoPagesInViewAreNotTakenForOne() {
        val one = listOf(20 to 20, 105 to 22, 104 to 135, 22 to 133)
        val two = listOf(95 to 140, 180 to 150, 172 to 245, 85 to 235)
        val a = photo(one, desk = 90, paper = 225)
        val b = photo(two, desk = 90, paper = 225)
        val found = PageFinder.find(IntArray(w * h) { maxOf(a[it], b[it]) }, w, h)
        assertNotNull(found)
        val near = { c: List<Pair<Int, Int>> -> found!!.points.zip(c).all { (p, at) -> abs(p.x * (w - 1) - at.first) <= 6 && abs(p.y * (h - 1) - at.second) <= 6 } }
        assertTrue("took a shape across both pages: ", near(one) || near(two))
    }

    @Test fun crossedCornersAreNotUsable() {
        assertTrue(PageCorners.GUESS.isUsable)
        assertFalse(PageCorners.GUESS.moved(0, ScanPoint(1f, 1f)).isUsable)
        assertEquals(ScanPoint(0f, 1f), PageCorners.GUESS.moved(3, ScanPoint(-3f, 4f)).bottomLeft)
    }

    @Test fun cleaningTurnsShadowedPaperWhiteAndKeepsWriting() {
        val size = 240
        val ink = { x: Int, y: Int -> y % 20 in 8..10 && x % 12 < 8 }
        for (look in PageLook.entries) {
            val pixels = IntArray(size * size) { i ->
                val x = i % size
                val light = 230 - 130 * x / size // a shadow across the page
                val v = if (ink(x, i / size)) light * 3 / 10 else light
                (0xFF shl 24) or (v shl 16) or (v shl 8) or (v * 8 / 10) // under a yellow lamp
            }
            PageCleaner.apply(pixels, size, size, look)
            for (y in 0 until size) for (x in 0 until size) {
                val g = pixels[y * size + x] shr 8 and 0xFF
                val b = pixels[y * size + x] and 0xFF
                if (ink(x, y)) assertTrue("$look ink at $x,$y is $g", g < 110) else assertTrue("$look paper at $x,$y is $g/$b", g > 225 && b > 215)
            }
        }
    }

    @Test fun pdfPointsToItsObjects() {
        val jpegs = List(3) { n -> ByteArray(50 + n) { (it * 7 + n).toByte() } }
        val bytes = ByteArrayOutputStream().also { out -> ScanPdf.write(out, 3) { ScanPageImage(jpegs[it], 1000, if (it == 1) 700 else 1414) } }.toByteArray()
        val text = String(bytes, Charsets.ISO_8859_1)
        val table = text.substringAfterLast("startxref\n").substringBefore("\n").toInt()
        assertTrue(text.startsWith("%PDF-1.4") && text.substring(table).startsWith("xref\n0 12\n"))
        val rows = text.substring(table).lines().drop(3).take(11)
        rows.forEachIndexed { i, row -> assertTrue(text.substring(row.take(10).toInt()).startsWith("${i + 1} 0 obj")) }
        assertTrue(text.contains("/MediaBox [0 0 595 841]") && text.contains("/MediaBox [0 0 850 595]"))
        jpegs.forEach { jpeg ->
            val at = text.indexOf(String(jpeg, Charsets.ISO_8859_1))
            assertArrayEquals(jpeg, bytes.copyOfRange(at, at + jpeg.size))
        }
    }
}
