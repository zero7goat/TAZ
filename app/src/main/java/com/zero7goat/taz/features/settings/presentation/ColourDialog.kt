@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.zero7goat.taz.features.settings.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.zero7goat.taz.core.ui.IconBadge
import com.zero7goat.taz.core.ui.TazIcons
import com.zero7goat.taz.ui.theme.Accent
import com.zero7goat.taz.ui.theme.AccentButton
import com.zero7goat.taz.ui.theme.LocalDarkTheme

/** Picks the app's colour. A tap applies it at once, so the preview and the page behind change with it. */
@Composable
internal fun ColourDialog(selected: String, onSelect: (String) -> Unit, onDismiss: () -> Unit) {
    val dark = LocalDarkTheme.current
    val current = Accent.fromKey(selected)?.key.orEmpty()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Colour") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Preview()
                Heading("Plain")
                Swatches {
                    Swatch("Black and white", SolidColor(if (dark) Color(0xFFF2F2F2) else Color(0xFF111111)), if (dark) Color.Black else Color.White, current.isEmpty()) { onSelect("") }
                    Accent.entries.filter { it.gradient == null }.forEach { accent ->
                        Swatch(accent.label, SolidColor(if (dark) accent.onDark else accent.onLight), if (dark) Color.Black else Color.White, accent.key == current) { onSelect(accent.key) }
                    }
                }
                Heading("Gradient")
                Swatches {
                    Accent.entries.forEach { accent ->
                        accent.brush?.let { Swatch(accent.label, it, Color.White, accent.key == current) { onSelect(accent.key) } }
                    }
                    // Empty places, so a short last row lines up with the ones above.
                    repeat((4 - Accent.entries.count { it.gradient != null } % 4) % 4) { Spacer(Modifier.width(66.dp)) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}

@Composable
private fun Heading(text: String) {
    Text(text, Modifier.padding(top = 16.dp, bottom = 8.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Swatches(content: @Composable () -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = 4) { content() }
}

@Composable
private fun Swatch(label: String, fill: Brush, mark: Color, selected: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.width(66.dp).clip(RoundedCornerShape(12.dp)).selectable(selected = selected, role = Role.RadioButton, onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.size(48.dp).then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier).padding(4.dp).background(fill, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (selected) Icon(TazIcons.Check, contentDescription = null, tint = mark, modifier = Modifier.size(20.dp))
        }
        Text(label, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurface)
    }
}

/** A few parts of the app in the chosen colour. Only for looking at. */
@Composable
private fun Preview() {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background, RoundedCornerShape(16.dp)).padding(16.dp).clearAndSetSemantics {},
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconBadge(TazIcons.Tag, size = 44.dp, accent = true)
        Switch(checked = true, onCheckedChange = null)
        AccentButton(onClick = {}) { Text("Save") }
    }
}
