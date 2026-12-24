package com.zero7goat.taz.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics

/**
 * The gradient of the chosen accent, or null while a plain colour is used. White text and icons
 * are readable on every part of it (AccentTest checks that).
 */
val LocalAccentBrush = staticCompositionLocalOf<Brush?> { null }

/** The main button of a page or sheet: filled with the accent, plain or gradient. */
@Composable
fun AccentButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.shape,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit
) {
    val brush = LocalAccentBrush.current
    if (brush == null || !enabled) {
        Button(onClick = onClick, modifier = modifier, enabled = enabled, shape = shape, contentPadding = contentPadding, content = content)
        return
    }
    Surface(onClick = onClick, modifier = modifier.semantics { role = Role.Button }, shape = shape, color = Color.Transparent, contentColor = White) {
        ProvideTextStyle(MaterialTheme.typography.labelLarge) {
            Row(
                Modifier.background(brush).defaultMinSize(ButtonDefaults.MinWidth, ButtonDefaults.MinHeight).padding(contentPadding),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
        }
    }
}
