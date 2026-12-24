package com.zero7goat.taz.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * The Sort and view panel of a list page, the same on all three: how the list looks, its order,
 * then a card of filters. Every choice applies at once, so there is no Done button. [onReset] turns
 * all filters off; it is null, and Reset hidden, while none is on.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SortViewSheet(onDismiss: () -> Unit, onReset: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background
    ) {
        Column(Modifier.navigationBarsPadding().verticalScroll(rememberScrollState()).padding(bottom = 20.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = PageSpacing.edge + 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Sort and view",
                    modifier = Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (onReset != null) TextButton(onClick = onReset) { Text("Reset filters") }
            }
            content()
        }
    }
}

/** One of a few choices, side by side. */
class Segment<T>(val value: T, val label: String, val icon: ImageVector? = null)

@Composable
fun <T> SegmentRow(options: List<Segment<T>>, selected: T, onSelect: (T) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = PageSpacing.edge).clip(RoundedCornerShape(16.dp)).background(scheme.surface).padding(4.dp).selectableGroup()
    ) {
        options.forEach { option ->
            val on = option.value == selected
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(if (on) scheme.primaryContainer else scheme.surface)
                    .selectable(selected = on, role = Role.RadioButton) { onSelect(option.value) }.heightIn(min = 48.dp).padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center
            ) {
                val color = if (on) scheme.onSurface else scheme.onSurfaceVariant
                if (option.icon != null) {
                    Icon(option.icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = color)
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    option.label, maxLines = 1, overflow = TextOverflow.Ellipsis, color = color,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium)
                )
            }
        }
    }
}

/** List or grid. */
@Composable
fun LayoutSegments(grid: Boolean, onChange: (Boolean) -> Unit) =
    SegmentRow(listOf(Segment(false, "List", TazIcons.Rows), Segment(true, "Grid", TazIcons.Grid)), grid, onChange)

/** A row of the panel that is on or off. */
@Composable
fun PanelSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange).heightIn(min = 56.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** A row of the panel that shows the current choice and opens a menu with the others. */
@Composable
fun <T> PanelPick(label: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.DropdownList) { open = true }.heightIn(min = 56.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
            Text(
                options.firstOrNull { it.first == selected }?.second.orEmpty(),
                Modifier.padding(start = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium, color = if (selected == options.first().first) scheme.onSurfaceVariant else scheme.primary
            )
            Icon(TazIcons.ChevronDown, contentDescription = null, modifier = Modifier.padding(start = 8.dp).size(16.dp), tint = scheme.outline)
        }
        Box(Modifier.align(Alignment.BottomEnd).padding(end = 12.dp)) {
            TazMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { (value, name) ->
                    DropdownMenuItem(
                        text = { Text(name) },
                        trailingIcon = if (value == selected) { { Icon(TazIcons.Check, contentDescription = "Selected", modifier = Modifier.size(20.dp)) } } else null,
                        onClick = { open = false; onSelect(value) }
                    )
                }
            }
        }
    }
}
