@file:OptIn(ExperimentalTextApi::class)

package com.zero7goat.taz.core.ui

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.zero7goat.taz.R
import com.zero7goat.taz.core.settings.DEFAULT_FONT_KEY

/**
 * The fonts TAZ can use. Every font file is bundled in the app (res/font), so nothing is ever
 * downloaded. Licenses are in assets/licenses/fonts.txt. Adding a font means adding its files to
 * res/font and one entry here. A stored key that is no longer offered falls back to the system font.
 */
object AppFonts {

    class Option(val key: String, val label: String, val family: FontFamily)

    private val poppins = FontFamily(
        Font(R.font.poppins_regular, FontWeight.Normal),
        Font(R.font.poppins_bold, FontWeight.Bold),
        Font(R.font.poppins_italic, FontWeight.Normal, FontStyle.Italic)
    )

    /** One file holds every weight of these fonts. */
    private fun variable(upright: Int, italic: Int): FontFamily {
        fun font(file: Int, weight: FontWeight, style: FontStyle) =
            Font(file, weight, style, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))
        return FontFamily(
            listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { font(upright, it, FontStyle.Normal) } +
                listOf(FontWeight.Normal, FontWeight.Bold).map { font(italic, it, FontStyle.Italic) }
        )
    }

    val options: List<Option> = listOf(
        Option(DEFAULT_FONT_KEY, "System default", FontFamily.Default),
        Option("figtree", "Figtree", variable(R.font.figtree, R.font.figtree_italic)),
        Option("nunito", "Nunito", variable(R.font.nunito, R.font.nunito_italic)),
        Option("poppins", "Poppins", poppins),
        Option("lora", "Lora", variable(R.font.lora, R.font.lora_italic))
    )

    /** For code, text files and passwords, whatever the app font is. */
    val monospace: FontFamily get() = FontFamily.Monospace

    fun familyFor(key: String): FontFamily = options.firstOrNull { it.key == key }?.family ?: FontFamily.Default

    fun labelFor(key: String): String = options.firstOrNull { it.key == key }?.label ?: options.first().label
}
