package com.zero7goat.taz.features.notes.domain

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** The points of straight lines and arrows (x, y, x, y, ...), in sketch pixels. */
object SketchLines {
    private const val SNAP_DEGREES = 4.0

    /** A line that is nearly level or upright becomes exactly so. */
    fun line(x1: Float, y1: Float, x2: Float, y2: Float): FloatArray {
        val angle = abs(Math.toDegrees(atan2((y2 - y1).toDouble(), (x2 - x1).toDouble())))
        return when {
            angle < SNAP_DEGREES || angle > 180 - SNAP_DEGREES -> floatArrayOf(x1, y1, x2, y1)
            abs(angle - 90) < SNAP_DEGREES -> floatArrayOf(x1, y1, x1, y2)
            else -> floatArrayOf(x1, y1, x2, y2)
        }
    }

    /** [line] with an arrowhead at its end, drawn in one go; the head fits the pen's [width]. */
    fun arrow(x1: Float, y1: Float, x2: Float, y2: Float, width: Float): FloatArray {
        val p = line(x1, y1, x2, y2)
        val length = hypot(p[2] - p[0], p[3] - p[1])
        if (length < 1f) return p
        val head = (22f + width * 3f).coerceAtMost(length * 0.6f)
        val back = atan2((p[1] - p[3]).toDouble(), (p[0] - p[2]).toDouble())
        fun side(turn: Double) = floatArrayOf((p[2] + head * cos(back + turn)).toFloat(), (p[3] + head * sin(back + turn)).toFloat())
        val left = side(PI / 6)
        val right = side(-PI / 6)
        return p + left + floatArrayOf(p[2], p[3]) + right
    }
}
