package com.zero7goat.taz.features.files.domain

import kotlin.math.sqrt

/** How loud a recording is, as bars from 0 (silence) to 1. */
object VoiceLevels {

    const val STEP_MS = 80L
    private const val LOUDEST = 32_767f

    /** A bar for [amplitude] (0 to 32767). Quiet speech still shows. */
    fun level(amplitude: Int): Float = sqrt((amplitude / LOUDEST).coerceIn(0f, 1f)).coerceIn(0.02f, 1f)

    /** The whole recording in [count] bars: each is the loudest moment of its part. */
    fun overview(levels: List<Float>, count: Int): List<Float> {
        if (levels.size <= count) return levels.toList()
        return List(count) { i ->
            val from = (i.toLong() * levels.size / count).toInt()
            val to = ((i + 1L) * levels.size / count).toInt().coerceAtLeast(from + 1)
            levels.subList(from, to).max()
        }
    }
}
