package com.zero7goat.taz.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccentTest {
    private fun contrast(a: Color, b: Color): Float {
        val (light, dark) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (light + 0.05f) / (dark + 0.05f)
    }

    @Test fun keysAreUniqueAndStable() {
        assertEquals(Accent.entries.size, Accent.entries.map { it.key }.toSet().size)
        assertEquals(
            listOf("blue", "teal", "green", "orange", "red", "pink", "purple", "ocean", "aurora", "sunset", "berry", "ember", "midnight"),
            Accent.entries.map { it.key }
        )
    }

    @Test fun whiteIsReadableOnEveryPartOfAGradient() {
        Accent.entries.forEach { accent ->
            val (from, to) = accent.gradient ?: return@forEach
            (0..20).forEach { step ->
                // Both ways a gradient may be blended: by plain colour values and by perceived colour.
                val t = step / 20f
                val srgb = Color(from.red + (to.red - from.red) * t, from.green + (to.green - from.green) * t, from.blue + (to.blue - from.blue) * t)
                listOf(srgb, lerp(from, to, t)).forEach {
                    assertTrue("${accent.label} at $t: ${contrast(it, Color.White)}", contrast(it, Color.White) >= 4.5f)
                }
            }
        }
    }

    @Test fun textInTheAccentColourIsReadableOnCards() {
        Accent.entries.forEach {
            assertTrue(it.label, contrast(it.onLight, PageLight) >= 4.5f)
            assertTrue(it.label, contrast(it.onDark, FillDark) >= 4.5f)
        }
    }
}
