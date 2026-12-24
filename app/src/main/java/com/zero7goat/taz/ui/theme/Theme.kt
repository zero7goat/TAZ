package com.zero7goat.taz.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import com.zero7goat.taz.core.settings.ThemeMode

private val LightColorScheme = lightColorScheme(
    primary = Ink,
    onPrimary = White,
    primaryContainer = Gray150,
    onPrimaryContainer = Ink,
    inversePrimary = Gray100,
    secondary = Gray600,
    onSecondary = White,
    secondaryContainer = Gray200,
    onSecondaryContainer = Ink,
    tertiary = Gray500,
    onTertiary = White,
    tertiaryContainer = Gray100,
    onTertiaryContainer = Ink,
    background = PageLight,
    onBackground = Ink,
    surface = White,
    onSurface = Ink,
    surfaceVariant = FillLight,
    onSurfaceVariant = MutedLight,
    surfaceTint = Ink,
    inverseSurface = Gray800,
    inverseOnSurface = Gray100,
    error = ErrorLight,
    onError = White,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
    outline = Gray400,
    outlineVariant = LineLight,
    scrim = Black,
    surfaceBright = White,
    surfaceDim = Gray200,
    surfaceContainerLowest = White,
    surfaceContainerLow = White,
    surfaceContainer = White,
    surfaceContainerHigh = White,
    surfaceContainerHighest = FillLight
)

private val DarkColorScheme = darkColorScheme(
    primary = Gray100,
    onPrimary = Gray900,
    primaryContainer = Gray700,
    onPrimaryContainer = Gray100,
    inversePrimary = Ink,
    secondary = Gray300,
    onSecondary = Gray900,
    secondaryContainer = Gray700,
    onSecondaryContainer = Gray100,
    tertiary = Gray350,
    onTertiary = Gray900,
    tertiaryContainer = Gray750,
    onTertiaryContainer = Gray100,
    background = PageDark,
    onBackground = Gray100,
    surface = CardDark,
    onSurface = Gray100,
    surfaceVariant = FillDark,
    onSurfaceVariant = MutedDark,
    surfaceTint = Gray100,
    inverseSurface = Gray100,
    inverseOnSurface = Gray800,
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
    outline = Gray450,
    outlineVariant = LineDark,
    scrim = Black,
    surfaceBright = Gray700,
    surfaceDim = PageDark,
    surfaceContainerLowest = Gray950,
    surfaceContainerLow = CardDark,
    surfaceContainer = RaisedDark,
    surfaceContainerHigh = RaisedDark,
    surfaceContainerHighest = FillDark
)

// AMOLED = the dark scheme with true black backgrounds and slightly deeper surfaces.
private val AmoledColorScheme = DarkColorScheme.copy(
    primaryContainer = AmoledSurfaceHighest,
    secondaryContainer = AmoledSurfaceHighest,
    tertiaryContainer = AmoledSurfaceHigh,
    background = Black,
    surface = AmoledSurfaceContainer,
    surfaceVariant = AmoledSurfaceHighest,
    outlineVariant = AmoledOutlineVariant,
    surfaceBright = AmoledSurfaceBright,
    surfaceDim = Black,
    surfaceContainerLowest = Black,
    surfaceContainerLow = AmoledSurfaceContainer,
    surfaceContainer = AmoledSurfaceHigh,
    surfaceContainerHigh = AmoledSurfaceHigh,
    surfaceContainerHighest = AmoledSurfaceHighest
)

/**
 * Whether this theme mode is drawn dark. [systemDark] is the device setting and only matters for
 * [ThemeMode.SYSTEM]. AMOLED is a dark theme with true black backgrounds.
 */
fun ThemeMode.isDark(systemDark: Boolean): Boolean = when (this) {
    ThemeMode.SYSTEM -> systemDark
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
    ThemeMode.AMOLED -> true
}

/** True while the theme in effect is dark: Dark, AMOLED, or System on a device that is currently dark. */
val LocalDarkTheme = staticCompositionLocalOf { false }

/**
 * Wallpaper colours in the same roles as TAZ's own palettes: `background` is the soft page behind
 * everything, `surface` is the card on it.
 */
private fun ColorScheme.grouped(dark: Boolean): ColorScheme = if (dark) {
    copy(background = surfaceContainerLowest, surface = surfaceContainer, surfaceContainerLow = surfaceContainer, surfaceContainer = surfaceContainerHigh, surfaceVariant = surfaceContainerHighest)
} else {
    copy(
        background = surfaceContainer, surface = surfaceContainerLowest, surfaceContainerLow = surfaceContainerLowest,
        surfaceContainer = surfaceContainerLowest, surfaceContainerHigh = surfaceContainerLowest, surfaceVariant = surfaceContainerHigh
    )
}

/**
 * TAZ theme. Uses the app's own palettes, or (when [dynamicColor] is on, Android 12+) the colours
 * Android derives from the wallpaper. AMOLED keeps its true-black background either way.
 *
 * @param themeMode the saved appearance setting. Defaults to following the system.
 * @param accent the key of the chosen [Accent]; wallpaper colours win over it.
 * @param fontFamily the saved font, applied across the whole type scale. Defaults to the system font.
 */
@Composable
fun TAZTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    fontFamily: FontFamily = FontFamily.Default,
    dynamicColor: Boolean = false,
    accent: String = Accent.DEFAULT.key,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val isDark = themeMode.isDark(systemDark)
    val context = androidx.compose.ui.platform.LocalContext.current
    // Built once per setting. A new scheme object redraws every screen, so it must not be made again
    // on each pass, and it is swapped in one step instead of fading colour by colour.
    val colorScheme = remember(themeMode, systemDark, dynamicColor, accent, context) {
        if (dynamicColor && android.os.Build.VERSION.SDK_INT >= 31) {
            when {
                themeMode == ThemeMode.AMOLED -> androidx.compose.material3.dynamicDarkColorScheme(context).grouped(dark = true)
                    .copy(background = Black, surface = AmoledColorScheme.surface)
                isDark -> androidx.compose.material3.dynamicDarkColorScheme(context).grouped(dark = true)
                else -> androidx.compose.material3.dynamicLightColorScheme(context).grouped(dark = false)
            }
        } else {
            val base = when {
                themeMode == ThemeMode.AMOLED -> AmoledColorScheme
                isDark -> DarkColorScheme
                else -> LightColorScheme
            }
            base.withAccent(Accent.fromKey(accent), isDark)
        }
    }
    val typography = remember(fontFamily) { tazTypography(fontFamily) }

    val brush = if (dynamicColor && android.os.Build.VERSION.SDK_INT >= 31) null else Accent.fromKey(accent)?.brush
    CompositionLocalProvider(LocalDarkTheme provides isDark, LocalAccentBrush provides brush) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            content = content
        )
    }
}
