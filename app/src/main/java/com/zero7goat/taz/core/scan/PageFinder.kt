package com.zero7goat.taz.core.scan

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A point on a picture, 0..1 from its left and top edges. */
data class ScanPoint(val x: Float, val y: Float)

/** The four corners of a page on a picture. */
data class PageCorners(val topLeft: ScanPoint, val topRight: ScanPoint, val bottomRight: ScanPoint, val bottomLeft: ScanPoint) {
    val points: List<ScanPoint> get() = listOf(topLeft, topRight, bottomRight, bottomLeft)

    /** With corner [index] (clockwise from the top left) moved to [to]. */
    fun moved(index: Int, to: ScanPoint): PageCorners {
        val at = ScanPoint(to.x.coerceIn(0f, 1f), to.y.coerceIn(0f, 1f))
        return when (index) {
            0 -> copy(topLeft = at)
            1 -> copy(topRight = at)
            2 -> copy(bottomRight = at)
            else -> copy(bottomLeft = at)
        }
    }

    /** False when the corners were dragged over each other, which can't be straightened. */
    val isUsable: Boolean
        get() {
            val p = points
            return p.indices.all { i ->
                val a = p[i]
                val b = p[(i + 1) % 4]
                val c = p[(i + 2) % 4]
                (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x) > 0.002f
            }
        }

    companion object {
        val WHOLE = inset(0f)

        /** A starting point for setting the corners by hand. */
        val GUESS = inset(0.08f)

        private fun inset(m: Float) = PageCorners(ScanPoint(m, m), ScanPoint(1 - m, m), ScanPoint(1 - m, 1 - m), ScanPoint(m, 1 - m))
    }
}

/**
 * Finds a sheet of paper on a photo, on the phone and without any model or download. It looks for
 * the page two ways, as a bright area and as an area closed in by edges, turns each find into four
 * corners, and keeps the best one whose sides are all real edges. Pure Kotlin, unit tested.
 */
object PageFinder {
    /** Pictures are made this small (longest side) before looking. */
    const val WORK_SIZE = 256

    private const val MIN_AREA = 0.12
    private const val MIN_SUPPORT = 0.72
    private const val MIN_SIDE_SUPPORT = 0.55
    private const val MIN_CONTRAST = 7
    private const val BLOBS = 4

    /** How far inside and outside a side is looked at, in pixels. */
    private const val REACH = 4

    /** [gray] is [width] x [height] brightness, 0..255. Null when no page stands out. */
    fun find(gray: IntArray, width: Int, height: Int): PageCorners? {
        require(gray.size >= width * height)
        if (width < 32 || height < 32) return null
        val smooth = blur(blur(gray, width, height), width, height)
        val edges = gradient(smooth, width, height)
        val mean = edges.average()
        val spread = sqrt(edges.sumOf { (it - mean) * (it - mean) } / edges.size)

        val masks = buildList {
            // Lighter than the rest, and the lightest of that: paper on something light.
            val level = otsu(smooth, width * height)
            add(BooleanArray(width * height) { smooth[it] > level })
            val light = smooth.filter { it > level }.toIntArray()
            if (light.isNotEmpty()) otsu(light, light.size).let { higher -> add(BooleanArray(width * height) { smooth[it] > higher }) }
            for (factor in floatArrayOf(0.3f, 0.8f, 1.6f)) add(closedIn(edges, max(10.0, mean + spread * factor), width, height))
        }
        var best: List<IntArray>? = null
        var bestScore = 0.0
        for (mask in masks) for (blob in largestBlobs(mask, width, height)) {
            val hull = hull(blob, width)
            val quad = largestQuad(hull) ?: continue
            val area = area(quad)
            if (area < MIN_AREA * width * height) continue
            // A page fills its four corners: a round or ragged shape does not.
            val fit = area / area(hull).coerceAtLeast(1.0)
            if (fit < 0.82 || !cornersLookSquare(quad) || isWholePicture(quad, width, height)) continue
            val sides = sideSupport(quad, smooth, width, height)
            if (sides.min() < MIN_SIDE_SUPPORT || sides.average() < MIN_SUPPORT) continue
            // Between good finds, the bigger one: the page, not a picture on it.
            val score = sides.average() * fit * (0.6 + area / (width * height))
            if (score > bestScore) {
                bestScore = score
                best = quad
            }
        }
        return best?.let { ordered(it, width, height) }
    }

    private fun blur(src: IntArray, w: Int, h: Int): IntArray {
        val out = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var sum = 0
            var n = 0
            for (dy in -1..1) for (dx in -1..1) {
                val xx = x + dx
                val yy = y + dy
                if (xx in 0 until w && yy in 0 until h) {
                    sum += src[yy * w + xx]
                    n++
                }
            }
            out[y * w + x] = sum / n
        }
        return out
    }

    private fun gradient(src: IntArray, w: Int, h: Int): DoubleArray {
        val out = DoubleArray(w * h)
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            val gx = src[i - w + 1] + 2 * src[i + 1] + src[i + w + 1] - src[i - w - 1] - 2 * src[i - 1] - src[i + w - 1]
            val gy = src[i + w - 1] + 2 * src[i + w] + src[i + w + 1] - src[i - w - 1] - 2 * src[i - w] - src[i - w + 1]
            out[i] = hypot(gx.toDouble(), gy.toDouble()) / 4
        }
        return out
    }

    /** The brightness that best splits the picture into light and dark. */
    private fun otsu(src: IntArray, n: Int): Int {
        val counts = IntArray(256)
        for (i in 0 until n) counts[src[i].coerceIn(0, 255)]++
        var total = 0.0
        for (i in 0..255) total += i * counts[i].toDouble()
        var below = 0
        var sumBelow = 0.0
        var best = 127
        var bestGap = -1.0
        for (level in 0..255) {
            below += counts[level]
            if (below == 0) continue
            val above = n - below
            if (above == 0) break
            sumBelow += level * counts[level].toDouble()
            val gap = sumBelow / below - (total - sumBelow) / above
            val score = below.toDouble() * above * gap * gap
            if (score > bestGap) {
                bestGap = score
                best = level
            }
        }
        return best
    }

    /** Everything that can't be reached from the picture's border without crossing an edge. */
    private fun closedIn(edges: DoubleArray, level: Double, w: Int, h: Int): BooleanArray {
        val wall = BooleanArray(w * h)
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            if (edges[y * w + x] < level) continue
            for (dy in -1..1) for (dx in -1..1) wall[(y + dy) * w + x + dx] = true // closes small gaps
        }
        val outside = BooleanArray(w * h)
        val queue = IntArray(w * h)
        var end = 0
        fun visit(i: Int) {
            if (!outside[i] && !wall[i]) {
                outside[i] = true
                queue[end++] = i
            }
        }
        for (x in 0 until w) { visit(x); visit((h - 1) * w + x) }
        for (y in 0 until h) { visit(y * w); visit(y * w + w - 1) }
        var start = 0
        while (start < end) {
            val i = queue[start++]
            val x = i % w
            if (x > 0) visit(i - 1)
            if (x < w - 1) visit(i + 1)
            if (i >= w) visit(i - w)
            if (i < w * (h - 1)) visit(i + w)
        }
        // Take back the two pixels the thick walls added.
        var inside = BooleanArray(w * h) { !outside[it] }
        repeat(2) {
            val from = inside
            inside = BooleanArray(w * h) { i ->
                val x = i % w
                from[i] && x > 0 && x < w - 1 && i >= w && i < w * (h - 1) && from[i - 1] && from[i + 1] && from[i - w] && from[i + w]
            }
        }
        return inside
    }

    /** The pixels of the biggest connected areas of [mask]. */
    private fun largestBlobs(mask: BooleanArray, w: Int, h: Int): List<IntArray> {
        val seen = BooleanArray(w * h)
        val queue = IntArray(w * h)
        val found = ArrayList<IntArray>()
        for (from in 0 until w * h) {
            if (!mask[from] || seen[from]) continue
            var start = 0
            var end = 0
            seen[from] = true
            queue[end++] = from
            while (start < end) {
                val i = queue[start++]
                val x = i % w
                fun visit(j: Int) {
                    if (mask[j] && !seen[j]) {
                        seen[j] = true
                        queue[end++] = j
                    }
                }
                if (x > 0) visit(i - 1)
                if (x < w - 1) visit(i + 1)
                if (i >= w) visit(i - w)
                if (i < w * (h - 1)) visit(i + w)
            }
            if (end > w * h / 40) found += queue.copyOf(end)
        }
        return found.sortedByDescending { it.size }.take(BLOBS)
    }

    /** The convex outline of [pixels] (only the first and last of each row can be on it). */
    private fun hull(pixels: IntArray, w: Int): List<IntArray> {
        val first = HashMap<Int, Int>()
        val last = HashMap<Int, Int>()
        for (i in pixels) {
            val y = i / w
            val x = i % w
            if (x < (first[y] ?: Int.MAX_VALUE)) first[y] = x
            if (x > (last[y] ?: -1)) last[y] = x
        }
        val points = first.keys.flatMap { y -> listOf(intArrayOf(first.getValue(y), y), intArrayOf(last.getValue(y), y)) }
            .sortedWith(compareBy({ it[0] }, { it[1] }))
        fun half(list: List<IntArray>): List<IntArray> {
            val out = ArrayList<IntArray>()
            for (p in list) {
                while (out.size >= 2 && cross(out[out.size - 2], out[out.size - 1], p) <= 0) out.removeAt(out.size - 1)
                out += p
            }
            return out.dropLast(1)
        }
        return half(points) + half(points.reversed())
    }

    private fun cross(a: IntArray, b: IntArray, c: IntArray): Long =
        (b[0] - a[0]).toLong() * (c[1] - a[1]) - (b[1] - a[1]).toLong() * (c[0] - a[0])

    private fun area(p: List<IntArray>): Double {
        var sum = 0L
        for (i in p.indices) {
            val b = p[(i + 1) % p.size]
            sum += p[i][0].toLong() * b[1] - b[0].toLong() * p[i][1]
        }
        return abs(sum) / 2.0
    }

    /** The biggest four-sided shape with its corners on [hull]. */
    private fun largestQuad(hull: List<IntArray>): List<IntArray>? {
        val n = hull.size
        if (n < 4) return null
        var best = 0L
        var found: List<IntArray>? = null
        for (i in 0 until n - 2) for (k in i + 2 until n) {
            // The farthest corner on each side of the line i-k.
            var one = 0L
            var j = -1
            for (m in i + 1 until k) abs(cross(hull[i], hull[k], hull[m])).let { if (it > one) { one = it; j = m } }
            var two = 0L
            var l = -1
            for (m in k + 1 until n + i) abs(cross(hull[i], hull[k], hull[m % n])).let { if (it > two) { two = it; l = m % n } }
            if (j >= 0 && l >= 0 && one + two > best) {
                best = one + two
                found = listOf(hull[i], hull[j], hull[k], hull[l])
            }
        }
        return found
    }

    /** No corner sharper than 40 degrees or flatter than 140, and no very short side. */
    private fun cornersLookSquare(q: List<IntArray>): Boolean {
        val sides = q.indices.map { hypot((q[(it + 1) % 4][0] - q[it][0]).toDouble(), (q[(it + 1) % 4][1] - q[it][1]).toDouble()) }
        if (sides.min() < sides.max() * 0.12) return false
        return q.indices.all { i ->
            val a = q[(i + 3) % 4]
            val b = q[i]
            val c = q[(i + 1) % 4]
            val dot = (a[0] - b[0]).toDouble() * (c[0] - b[0]) + (a[1] - b[1]).toDouble() * (c[1] - b[1])
            abs(dot / (sides[(i + 3) % 4] * sides[i])) < 0.766
        }
    }

    private fun isWholePicture(q: List<IntArray>, w: Int, h: Int): Boolean {
        val m = max(w, h) * 0.02
        return q.count { (it[0] <= m || it[0] >= w - 1 - m) && (it[1] <= m || it[1] >= h - 1 - m) } >= 3
    }

    /**
     * How much of each side is a real boundary, 0..1: just inside must differ from just outside,
     * and in the same direction all along. The ends of text lines, or a line drawn across a wall, are not.
     */
    private fun sideSupport(q: List<IntArray>, gray: IntArray, w: Int, h: Int): List<Double> {
        val midX = q.sumOf { it[0] } / 4.0
        val midY = q.sumOf { it[1] } / 4.0
        return q.indices.map { i ->
            val a = q[i]
            val b = q[(i + 1) % 4]
            val dx = (b[0] - a[0]).toDouble()
            val dy = (b[1] - a[1]).toDouble()
            val length = hypot(dx, dy).coerceAtLeast(1.0)
            // The direction out of the page.
            var nx = dy / length
            var ny = -dx / length
            if ((a[0] - midX) * nx + (a[1] - midY) * ny < 0) {
                nx = -nx
                ny = -ny
            }
            var lighter = 0
            val darker = ArrayList<Int>()
            var border = 0
            var total = 0
            val steps = length.toInt().coerceAtLeast(1)
            // The very corners may be rounded or bent.
            for (s in steps / 16..steps - steps / 16) {
                val x = a[0] + dx * s / steps
                val y = a[1] + dy * s / steps
                total++
                val ox = (x + nx * REACH).roundToInt()
                val oy = (y + ny * REACH).roundToInt()
                if (ox !in 0 until w || oy !in 0 until h) {
                    border++
                    continue
                }
                val ix = (x - nx * REACH).roundToInt().coerceIn(0, w - 1)
                val iy = (y - ny * REACH).roundToInt().coerceIn(0, h - 1)
                val difference = gray[iy * w + ix] - gray[oy * w + ox]
                if (difference >= MIN_CONTRAST) lighter++ else if (difference <= -MIN_CONTRAST) darker += -difference
            }
            // A page that runs out of the picture ends at its border: allowed, but worth less.
            // Something darker than around it is only taken for a sheet when it is evenly dark along
            // the whole side: a block of text gets light again between its lines.
            val usual = if (darker.isEmpty()) 0 else darker.sorted()[darker.size * 4 / 5]
            val even = darker.count { it >= usual * 0.6 }
            val dark = if (even >= (total - border) * 0.85) even else 0
            (max(lighter, dark) + border * 0.6) / total
        }
    }

    /** Puts the corners clockwise from the one nearest the top left. */
    private fun ordered(q: List<IntArray>, w: Int, h: Int): PageCorners {
        val clockwise = if (cross(q[0], q[1], q[2]) > 0) q else q.reversed()
        val start = clockwise.indices.minBy { clockwise[it][0].toDouble() / w + clockwise[it][1].toDouble() / h }
        val p = (0..3).map { clockwise[(start + it) % 4] }.map { ScanPoint(it[0].toFloat() / (w - 1), it[1].toFloat() / (h - 1)) }
        return PageCorners(p[0], p[1], p[2], p[3])
    }
}
