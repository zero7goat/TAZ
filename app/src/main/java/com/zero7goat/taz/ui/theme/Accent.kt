package com.zero7goat.taz.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color

/**
 * An accent colour: the colour of buttons, switches and selected things. [key] is stored and must
 * never change. Everything else keeps TAZ's neutral greys.
 */
enum class Accent(val key: String, val label: String, val onLight: Color, val onDark: Color) {
    BLUE("blue", "Blue", Color(0xFF1F5FBF), Color(0xFFA9C7FF)),
    TEAL("teal", "Teal", Color(0xFF00696B), Color(0xFF80D5D6)),
    GREEN("green", "Green", Color(0xFF2B6B2F), Color(0xFF9BD598)),
    ORANGE("orange", "Orange", Color(0xFF9A4600), Color(0xFFFFB68A)),
    RED("red", "Red", Color(0xFFA83246), Color(0xFFFFB2BA)),
    PINK("pink", "Pink", Color(0xFF99386F), Color(0xFFFFAEDA)),
    PURPLE("purple", "Purple", Color(0xFF6A4BA8), Color(0xFFD1BCFF));

    companion object {
        /** What TAZ uses until another one, or black and white, is chosen. */
        val DEFAULT = BLUE

        /** The accent for a stored key, or null for black and white (an empty key). */
        fun fromKey(key: String): Accent? = entries.firstOrNull { it.key == key }
    }
}

internal fun ColorScheme.withAccent(accent: Accent?, dark: Boolean): ColorScheme {
    if (accent == null) return this
    val main = if (dark) accent.onDark else accent.onLight
    // The container is a tint of the page itself, so text on it stays as readable as on the page.
    val container = androidx.compose.ui.graphics.lerp(surface, main, if (dark) 0.24f else 0.16f)
    return copy(
        primary = main,
        onPrimary = if (dark) Gray900 else White,
        primaryContainer = container,
        onPrimaryContainer = onSurface,
        secondaryContainer = container,
        onSecondaryContainer = onSurface,
        surfaceTint = main,
        inversePrimary = if (dark) accent.onLight else accent.onDark
    )
}
