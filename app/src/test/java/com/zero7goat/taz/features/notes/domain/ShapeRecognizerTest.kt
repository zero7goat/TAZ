package com.zero7goat.taz.features.notes.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class ShapeRecognizerTest {

    private fun points(vararg xy: Pair<Float, Float>) = FloatArray(xy.size * 2).also { a ->
        xy.forEachIndexed { i, (x, y) -> a[i * 2] = x; a[i * 2 + 1] = y }
    }

    @Test
    fun aSlightlyWobblyStrokeBecomesALine() {
        val p = points(*(0..40).map { i -> i * 10f to (if (i % 2 == 0) 3f else -3f) }.toTypedArray())
        assertEquals(ShapeRecognizer.Kind.LINE, ShapeRecognizer.recognize(p, p.size / 2)?.kind)
    }

    @Test
    fun aRoughLoopBecomesAnEllipse() {
        val p = points(*(0..64).map { i ->
            val a = i * 2 * Math.PI / 60
            (300 + 200 * cos(a)).toFloat() to (300 + 120 * sin(a)).toFloat()
        }.toTypedArray())
        assertEquals(ShapeRecognizer.Kind.ELLIPSE, ShapeRecognizer.recognize(p, p.size / 2)?.kind)
    }

    @Test
    fun aBoxBecomesARectangle() {
        val corners = listOf(0f to 0f, 300f to 0f, 300f to 200f, 0f to 200f, 0f to 0f)
        val path = corners.zipWithNext().flatMap { (a, b) ->
            (0 until 20).map { t -> a.first + (b.first - a.first) * t / 20f to a.second + (b.second - a.second) * t / 20f }
        } + corners.last()
        val p = points(*path.toTypedArray())
        assertEquals(ShapeRecognizer.Kind.RECTANGLE, ShapeRecognizer.recognize(p, p.size / 2)?.kind)
    }

    @Test
    fun scribblesAndTinyStrokesStayAsDrawn() {
        val zigzag = points(*(0..30).map { i -> i * 10f to (if (i % 2 == 0) 0f else 80f) }.toTypedArray())
        assertNull(ShapeRecognizer.recognize(zigzag, zigzag.size / 2))
        val tiny = points(0f to 0f, 5f to 1f, 10f to 0f)
        assertNull(ShapeRecognizer.recognize(tiny, 3))
    }
}
