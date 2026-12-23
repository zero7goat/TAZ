package com.zero7goat.taz.features.notes.presentation

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.zero7goat.taz.core.ui.AppFonts
import com.zero7goat.taz.features.notes.domain.ListTyping
import com.zero7goat.taz.features.notes.domain.LiveBox
import com.zero7goat.taz.features.notes.domain.LiveFormat
import com.zero7goat.taz.features.notes.domain.LiveMark

/** Shows the note formatted while it is written. [writing]: the cursor is in it, so its line shows its marks. */
@Composable
internal fun rememberLiveFormatting(writing: Boolean, highlight: Color): OutputTransformation {
    val scheme = MaterialTheme.colorScheme
    return remember(writing, scheme, highlight) {
        val styles = mapOf(
            LiveMark.HEADING_1 to SpanStyle(fontSize = 1.45.em, fontWeight = FontWeight.SemiBold),
            LiveMark.HEADING_2 to SpanStyle(fontSize = 1.25.em, fontWeight = FontWeight.SemiBold),
            LiveMark.HEADING_3 to SpanStyle(fontSize = 1.1.em, fontWeight = FontWeight.SemiBold),
            LiveMark.BOLD to SpanStyle(fontWeight = FontWeight.Bold),
            LiveMark.ITALIC to SpanStyle(fontStyle = FontStyle.Italic),
            LiveMark.HIGHLIGHT to SpanStyle(background = highlight),
            LiveMark.CODE to SpanStyle(fontFamily = AppFonts.monospace, background = scheme.onSurface.copy(alpha = 0.06f)),
            LiveMark.QUOTE to SpanStyle(color = scheme.onSurfaceVariant, fontStyle = FontStyle.Italic),
            LiveMark.LINK to SpanStyle(color = scheme.primary, textDecoration = TextDecoration.Underline),
            LiveMark.PICTURE to SpanStyle(color = scheme.onSecondaryContainer, background = scheme.secondaryContainer),
            LiveMark.DONE to SpanStyle(color = scheme.onSurfaceVariant, textDecoration = TextDecoration.LineThrough),
            LiveMark.BOX to SpanStyle(color = scheme.primary, fontSize = 1.25.em),
            LiveMark.FAINT to SpanStyle(color = scheme.onSurfaceVariant.copy(alpha = 0.55f))
        )
        OutputTransformation {
            val plan = LiveFormat.of(
                asCharSequence().toString(),
                if (writing) selection.min else -1,
                if (writing) selection.max else -1
            )
            // From the end, so the places still to come don't move.
            for (i in plan.swaps.indices.reversed()) {
                val swap = plan.swaps[i]
                replace(swap.start, swap.end, swap.text)
            }
            plan.spans.forEach { span -> styles[span.mark]?.let { addStyle(it, span.start, span.end) } }
        }
    }
}

/** Goes on with lists on Enter, and takes a whole box or dot away with one Backspace. */
internal val ListTypingTransformation = InputTransformation {
    if (!selection.collapsed) return@InputTransformation
    val edit = ListTyping.after(originalText.toString(), asCharSequence().toString(), selection.start) ?: return@InputTransformation
    replace(edit.start, edit.end, edit.text)
    selection = TextRange(edit.cursor)
}

/** Ticks a checklist item when its box is tapped, without moving the cursor or opening the keyboard. */
internal fun Modifier.tickBoxes(state: TextFieldState, writing: () -> Boolean, layout: () -> TextLayoutResult?): Modifier =
    pointerInput(state) {
        val slop = 10.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val box = boxAt(state, writing(), layout(), down.position.x, down.position.y, slop) ?: return@awaitEachGesture
            down.consume()
            val up = waitForUpOrCancellation(PointerEventPass.Initial) ?: return@awaitEachGesture
            up.consume()
            state.edit {
                if (box.tickAt < length) replace(box.tickAt, box.tickAt + 1, if (box.done) " " else "x")
            }
        }
    }

private fun boxAt(state: TextFieldState, writing: Boolean, layout: TextLayoutResult?, x: Float, y: Float, slop: Float): LiveBox? {
    if (layout == null) return null
    val selection = state.selection
    val plan = LiveFormat.of(state.text.toString(), if (writing) selection.min else -1, if (writing) selection.max else -1)
    val shown = layout.layoutInput.text
    return plan.boxes.firstOrNull { box ->
        // The layout can be one key behind the text: only a place that really shows a box counts.
        box.shownAt < shown.length && shown[box.shownAt].toString() in listOf(LiveFormat.OPEN_BOX, LiveFormat.DONE_BOX) &&
            layout.getBoundingBox(box.shownAt).let { Rect(it.left - slop, it.top - slop / 3, it.right + slop, it.bottom + slop / 3) }
                .contains(androidx.compose.ui.geometry.Offset(x, y))
    }
}
