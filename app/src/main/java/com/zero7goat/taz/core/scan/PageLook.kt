package com.zero7goat.taz.core.scan

import kotlin.math.max
import kotlin.math.min

/** How a scanned page is finished. */
enum class PageLook(val label: String) {
    CLEAN("Black & white"),
    GREY("Grey"),
    COLOUR("Colour")
}

/**
 * Evens out the light on a photographed page: shadows and yellow lamps go, the paper turns white and
 * the writing stays. Works on ARGB pixels in place. Pure Kotlin, unit tested.
 */
object PageCleaner {
    private const val BLOCKS = 24

    fun apply(pixels: IntArray, width: Int, height: Int, look: PageLook) {
        val cell = max(8, max(width, height) / BLOCKS)
        val cols = (width + cell - 1) / cell
        val rows = (height + cell - 1) / cell
        // The paper's own brightness around each spot, per colour.
        val paper = Array(3) { channel -> paperLight(pixels, width, height, cell, cols, rows, 16 - channel * 8) }
        val left = IntArray(width)
        val part = FloatArray(width)
        for (x in 0 until width) {
            val at = ((x + 0.5f) / cell - 0.5f).coerceIn(0f, (cols - 1).toFloat())
            left[x] = min(at.toInt(), max(0, cols - 2))
            part[x] = at - left[x]
        }
        val line = Array(3) { FloatArray(cols) }
        for (y in 0 until height) {
            val at = ((y + 0.5f) / cell - 0.5f).coerceIn(0f, (rows - 1).toFloat())
            val top = min(at.toInt(), max(0, rows - 2))
            val down = at - top
            val below = min(top + 1, rows - 1)
            for (c in 0..2) for (i in 0 until cols) line[c][i] = paper[c][top * cols + i] * (1 - down) + paper[c][below * cols + i] * down
            for (x in 0 until width) {
                val i = y * width + x
                val p = pixels[i]
                val l = left[x]
                val r = min(l + 1, cols - 1)
                fun even(channel: Int, value: Int): Float {
                    val light = line[channel][l] * (1 - part[x]) + line[channel][r] * part[x]
                    return min(1f, value / max(light, 24f))
                }
                val red = even(0, p shr 16 and 0xFF)
                val green = even(1, p shr 8 and 0xFF)
                val blue = even(2, p and 0xFF)
                pixels[i] = if (look == PageLook.COLOUR) {
                    argb(tone(red, 0.05f, 0.95f), tone(green, 0.05f, 0.95f), tone(blue, 0.05f, 0.95f))
                } else {
                    val gray = red * 0.3f + green * 0.59f + blue * 0.11f
                    // Black and white keeps a narrow ramp, so letters have smooth edges.
                    val v = if (look == PageLook.CLEAN) tone(gray, 0.5f, 0.82f) else tone(gray, 0.1f, 0.94f)
                    argb(v, v, v)
                }
            }
        }
    }

    private fun tone(value: Float, black: Float, white: Float): Int = (((value - black) / (white - black)).coerceIn(0f, 1f) * 255f + 0.5f).toInt()

    private fun argb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    /** The bright part of each block, with blocks full of ink or pictures lifted by their neighbours. */
    private fun paperLight(pixels: IntArray, w: Int, h: Int, cell: Int, cols: Int, rows: Int, shift: Int): FloatArray {
        val raw = FloatArray(cols * rows)
        val counts = IntArray(256)
        for (row in 0 until rows) for (col in 0 until cols) {
            counts.fill(0)
            var n = 0
            for (y in row * cell until min(h, (row + 1) * cell) step 2) for (x in col * cell until min(w, (col + 1) * cell) step 2) {
                counts[pixels[y * w + x] shr shift and 0xFF]++
                n++
            }
            var above = n / 10 // the 90th percentile: paper, not a glint
            var level = 255
            while (level > 0 && above >= counts[level]) above -= counts[level--]
            raw[row * cols + col] = level.toFloat()
        }
        fun around(src: FloatArray, combine: (List<Float>) -> Float) = FloatArray(cols * rows) { i ->
            val row = i / cols
            val col = i % cols
            combine(buildList {
                for (r in max(0, row - 1)..min(rows - 1, row + 1)) for (c in max(0, col - 1)..min(cols - 1, col + 1)) add(src[r * cols + c])
            })
        }
        val lifted = around(raw) { near -> max(near[near.size / 2], near.max() * 0.85f) }.also { l -> for (i in l.indices) l[i] = max(l[i], raw[i]) }
        return around(lifted) { near -> near.sum() / near.size }
    }
}
