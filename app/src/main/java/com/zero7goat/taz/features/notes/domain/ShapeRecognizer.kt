package com.zero7goat.taz.features.notes.domain

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Turns a rough hand-drawn stroke into a clean shape when the user holds still at its end:
 * a straight line, an ellipse (or circle) or a rectangle. Points are x,y pairs in sketch pixels.
 * Returns null when the stroke is not close enough to any shape, so it stays as drawn.
 */
object ShapeRecognizer {

    enum class Kind { LINE, ELLIPSE, RECTANGLE }

    /** A recognised shape, as the points to draw straight between (not smoothed). */
    class Shape(val kind: Kind, val points: FloatArray)

    /** Strokes shorter than this (in sketch pixels) are left alone: dots and ticks. */
    private const val MIN_SIZE = 40f
    private const val LINE_TOLERANCE = 0.07f
    private const val CLOSED_GAP = 0.3f
    private const val ELLIPSE_TOLERANCE = 0.13f
    private const val RECT_TOLERANCE = 0.09f

    fun recognize(points: FloatArray, count: Int = points.size / 2): Shape? {
        if (count < 3) return null
        val x0 = points[0]; val y0 = points[1]
        val xn = points[(count - 1) * 2]; val yn = points[(count - 1) * 2 + 1]
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        var length = 0f
        for (i in 0 until count) {
            val x = points[i * 2]; val y = points[i * 2 + 1]
            if (x < minX) minX = x; if (x > maxX) maxX = x
            if (y < minY) minY = y; if (y > maxY) maxY = y
            if (i > 0) length += hypot(x - points[(i - 1) * 2], y - points[(i - 1) * 2 + 1])
        }
        val w = maxX - minX
        val h = maxY - minY
        val diagonal = hypot(w, h)
        if (diagonal < MIN_SIZE) return null

        // A line: every point close to the segment from the first point to the last.
        val chord = hypot(xn - x0, yn - y0)
        if (chord >= MIN_SIZE && length < chord * 1.25f) {
            var worst = 0f
            for (i in 0 until count) {
                val d = distanceToLine(points[i * 2], points[i * 2 + 1], x0, y0, xn, yn)
                if (d > worst) worst = d
            }
            if (worst <= chord * LINE_TOLERANCE) return Shape(Kind.LINE, floatArrayOf(x0, y0, xn, yn))
        }

        // Closed shapes: the end comes back near the start, and the stroke goes around.
        if (chord > diagonal * CLOSED_GAP || length < diagonal * 2f) return null
        if (w < MIN_SIZE || h < MIN_SIZE) return null
        val cx = (minX + maxX) / 2f
        val cy = (minY + maxY) / 2f
        val rx = w / 2f
        val ry = h / 2f

        var ellipseError = 0f
        var rectError = 0f
        for (i in 0 until count) {
            val x = points[i * 2]; val y = points[i * 2 + 1]
            val nx = (x - cx) / rx
            val ny = (y - cy) / ry
            ellipseError += abs(sqrt(nx * nx + ny * ny) - 1f)
            // Distance to the nearest side of the bounding box, relative to the shorter side.
            val toSide = minOf(abs(x - minX), abs(x - maxX), abs(y - minY), abs(y - maxY))
            rectError += toSide / minOf(w, h)
        }
        ellipseError /= count
        rectError /= count

        val ellipseOk = ellipseError <= ELLIPSE_TOLERANCE
        val rectOk = rectError <= RECT_TOLERANCE
        return when {
            rectOk && (!ellipseOk || rectError * 1.4f < ellipseError) ->
                Shape(Kind.RECTANGLE, floatArrayOf(minX, minY, maxX, minY, maxX, maxY, minX, maxY, minX, minY))
            ellipseOk -> {
                // Nearly round: make it a true circle.
                val round = abs(w - h) <= maxOf(w, h) * 0.12f
                val rX = if (round) (rx + ry) / 2f else rx
                val rY = if (round) (rx + ry) / 2f else ry
                Shape(Kind.ELLIPSE, ellipse(cx, cy, rX, rY))
            }
            else -> null
        }
    }

    private fun ellipse(cx: Float, cy: Float, rx: Float, ry: Float): FloatArray {
        val steps = 96
        val out = FloatArray((steps + 1) * 2)
        for (i in 0..steps) {
            val a = (2.0 * Math.PI * i / steps)
            out[i * 2] = cx + (rx * cos(a)).toFloat()
            out[i * 2 + 1] = cy + (ry * sin(a)).toFloat()
        }
        return out
    }

    private fun distanceToLine(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax
        val dy = by - ay
        val len = hypot(dx, dy)
        if (len == 0f) return hypot(px - ax, py - ay)
        return abs(dy * px - dx * py + bx * ay - by * ax) / len
    }
}
