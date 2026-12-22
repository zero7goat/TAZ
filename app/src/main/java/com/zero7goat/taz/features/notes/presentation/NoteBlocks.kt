package com.zero7goat.taz.features.notes.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zero7goat.taz.core.ui.TazIcons
import com.zero7goat.taz.features.files.presentation.ToolFrame
import com.zero7goat.taz.features.notes.domain.NoteHeading
import com.zero7goat.taz.features.notes.domain.NoteTables

/** A heading in a note. Tapping it folds everything up to the next heading of its size away. */
@Composable
internal fun HeadingRow(
    heading: NoteHeading,
    text: AnnotatedString,
    folded: Boolean,
    onToggle: () -> Unit,
    jump: Boolean,
    onJumped: () -> Unit
) {
    val requester = remember { BringIntoViewRequester() }
    val density = LocalDensity.current
    val screen = LocalConfiguration.current.screenHeightDp.dp
    LaunchedEffect(jump) {
        if (jump) {
            // Asking for some of what follows as well puts the heading near the top of the screen.
            requester.bringIntoView(Rect(0f, 0f, 1f, with(density) { (screen * 0.6f).toPx() }))
            onJumped()
        }
    }
    val typography = MaterialTheme.typography
    val style = when (heading.level) {
        1 -> typography.titleLarge.copy(fontWeight = FontWeight.SemiBold)
        2 -> typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
        else -> typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
    }
    Row(
        Modifier
            .bringIntoViewRequester(requester)
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClickLabel = if (folded) "Show this section" else "Fold this section", onClick = onToggle)
            .semantics { heading(); stateDescription = if (folded) "Folded" else "Open" }
            .padding(top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, style = style, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        Icon(
            if (folded) TazIcons.ChevronRight else TazIcons.ChevronDown,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (folded) 1f else 0.45f)
        )
    }
}

/** A table, wider than the screen if it needs to be. Tapping it opens it for editing. */
@Composable
internal fun NoteTable(rows: List<List<String>>, onEdit: (() -> Unit)?, render: @Composable (String) -> AnnotatedString) {
    val line = MaterialTheme.colorScheme.outlineVariant
    val shape = RoundedCornerShape(10.dp)
    Box(Modifier.padding(vertical = 4.dp).horizontalScroll(rememberScrollState())) {
        Column(
            Modifier
                .clip(shape)
                .border(BorderStroke(1.dp, line), shape)
                .then(if (onEdit != null) Modifier.clickable(onClickLabel = "Edit table", onClick = onEdit) else Modifier)
        ) {
            val widths = columnWidths(rows)
            rows.forEachIndexed { r, row ->
                if (r > 0) Box(Modifier.width(widths.sum().dp).height(1.dp).background(line))
                Row(
                    Modifier
                        .height(IntrinsicSize.Min)
                        .then(if (r == 0) Modifier.background(MaterialTheme.colorScheme.surfaceVariant) else Modifier)
                ) {
                    row.forEachIndexed { c, cell ->
                        Box(
                            Modifier
                                .width(widths[c].dp)
                                .fillMaxHeight()
                                .border(0.5.dp, line.copy(alpha = 0.5f))
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Text(
                                render(cell),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (r == 0) FontWeight.SemiBold else null,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Column widths (dp) that fit what is in them, within reason. Cells wrap beyond that. */
private fun columnWidths(rows: List<List<String>>): List<Int> =
    (0 until (rows.firstOrNull()?.size ?: 0)).map { c ->
        (rows.maxOf { it.getOrElse(c) { "" }.length } * 8 + 28).coerceIn(72, 220)
    }

/** Code exactly as typed, in a fixed-width font, with a Copy button. */
@Composable
internal fun CodeBlock(text: String, onCopy: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(12.dp)).background(scheme.surfaceVariant)) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Code", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            TextButton(onClick = onCopy) { Text("Copy") }
        }
        Text(
            text,
            modifier = Modifier.horizontalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            color = scheme.onSurface,
            softWrap = false
        )
    }
}

/** Edits a table as a grid of boxes. [onSave] gets the table's text, or null when it is empty. */
@Composable
internal fun TableEditorScreen(initial: List<List<String>>?, onSave: (String?) -> Unit, onDismiss: () -> Unit) {
    val cells = remember {
        val start = initial ?: List(3) { List(2) { "" } }
        mutableStateListOf<List<String>>().apply { addAll(start) }
    }
    val columns = cells.firstOrNull()?.size ?: 0
    val scheme = MaterialTheme.colorScheme
    ToolFrame(
        title = if (initial == null) "New table" else "Edit table",
        doneLabel = "Done", doneEnabled = true, busy = false,
        onClose = onDismiss,
        onDone = { onSave(NoteTables.format(cells)) }
    ) {
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .horizontalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            cells.forEachIndexed { r, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEachIndexed { c, cell ->
                        BasicTextField(
                            value = cell,
                            onValueChange = { typed -> cells[r] = cells[r].toMutableList().also { it[c] = typed.take(1000) } },
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = scheme.onSurface,
                                fontWeight = if (r == 0) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            cursorBrush = SolidColor(scheme.primary),
                            modifier = Modifier
                                .width(140.dp)
                                .heightIn(min = 44.dp)
                                .background(if (r == 0) scheme.surfaceContainerHighest else scheme.surface, RoundedCornerShape(8.dp))
                                .border(1.dp, scheme.outlineVariant, RoundedCornerShape(8.dp))
                                .semantics { contentDescription = (if (r == 0) "Heading" else "Row $r") + ", column ${c + 1}" }
                                .padding(10.dp)
                        )
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            TextButton(onClick = { cells += List(columns) { "" } }, enabled = cells.size < NoteTables.MAX_ROWS) { Text("Add row") }
            TextButton(
                onClick = { cells.indices.forEach { cells[it] = cells[it] + "" } },
                enabled = columns < NoteTables.MAX_COLUMNS
            ) { Text("Add column") }
        }
        Text(
            "Empty rows and columns are left out.",
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 12.dp),
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant
        )
    }
}
