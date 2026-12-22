package com.zero7goat.taz.features.notes.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.zero7goat.taz.core.ui.LocalSnackbar
import com.zero7goat.taz.core.ui.TazIcons
import com.zero7goat.taz.core.ui.showUndo
import com.zero7goat.taz.features.notes.data.NoteImageStore
import com.zero7goat.taz.features.notes.domain.Checklists
import com.zero7goat.taz.features.notes.domain.NoteHeading
import com.zero7goat.taz.features.notes.domain.NoteLinks
import com.zero7goat.taz.features.notes.domain.NoteStructure
import com.zero7goat.taz.features.notes.domain.NoteTables
import com.zero7goat.taz.features.notes.domain.Sketches

// Supported syntax (stored as plain text in the note body):
//   **bold**   *italic*   ==highlight==   [text](https://address)   [title](note:<id>)
//   > quote    - [ ] task    - [x] done task
//   ![image](note-image:<generated name>)   on a line of its own: an image stored in TAZ
//   # heading (also ## and ###), tables of `| a | b |` lines, and code between ``` lines
// This is a small, deliberate subset, not a full Markdown implementation.

internal sealed interface Block {
    data class Paragraph(val text: String) : Block
    data class Quote(val text: String) : Block
    data class Task(val lineIndex: Int, val checked: Boolean, val text: String) : Block
    /** Task lines next to each other: one checklist. */
    data class Tasks(val items: List<Task>) : Block
    data class Image(val lineIndex: Int, val name: String) : Block
    data class Sketch(val lineIndex: Int, val ref: Sketches.Ref) : Block
    data object Blank : Block
    data class Heading(val heading: NoteHeading) : Block
    /** Lines [first]..[last] of the note, and the cells in them (header first). */
    data class Table(val first: Int, val last: Int, val rows: List<List<String>>) : Block
    data class Code(val text: String) : Block
}

/** Another note a link points to, as the reader may see it. */
data class NoteLinkTarget(val title: String, val hidden: Boolean)

private val TaskPattern = Regex("^\\s*[-*] \\[([ xX])\\] ?(.*)$")
private val QuotePattern = Regex("^>\\s?(.*)$")
private val SafeUrlPattern = Regex("^https?://[^\\s/?#]+\\.[^\\s/?#]+\\S*$", RegexOption.IGNORE_CASE)

internal fun parseBlocks(source: String): List<Block> {
    val raw = source.split('\n')
    val lines = ArrayList<Block>(raw.size)
    var next = 0
    while (next < raw.size) {
        val index = next++
        val line = raw[index].trimEnd('\r')
        val codeEnd = NoteStructure.codeEnd(raw, index)
        if (codeEnd != null) {
            lines += Block.Code(raw.subList(index + 1, codeEnd).joinToString("\n"))
            next = codeEnd + 1
            continue
        }
        val tableEnd = NoteStructure.tableEnd(raw, index)
        if (tableEnd != null) {
            lines += Block.Table(index, tableEnd, NoteTables.parse(raw.subList(index, tableEnd + 1)))
            next = tableEnd + 1
            continue
        }
        val heading = NoteStructure.heading(line)
        val task = TaskPattern.matchEntire(line)
        val quote = QuotePattern.matchEntire(line)
        val sketch = Sketches.parse(line)
        val imageName = NoteImageStore.imageNameInLine(line)
        lines += when {
            line.isBlank() -> Block.Blank
            heading != null -> Block.Heading(NoteHeading(index, heading.first, heading.second))
            sketch != null -> Block.Sketch(index, sketch)
            imageName != null -> Block.Image(index, imageName)
            task != null -> Block.Task(
                lineIndex = index,
                checked = task.groupValues[1].isNotBlank(),
                text = task.groupValues[2]
            )
            quote != null -> Block.Quote(quote.groupValues[1])
            else -> Block.Paragraph(line)
        }
    }
    // Group neighbouring tasks into checklists.
    val out = ArrayList<Block>()
    var run = ArrayList<Block.Task>()
    fun flush() {
        if (run.isNotEmpty()) out += Block.Tasks(run)
        run = ArrayList()
    }
    lines.forEach { block ->
        if (block is Block.Task) run += block else {
            flush()
            out += block
        }
    }
    flush()
    return out
}

/**
 * Renders [source] in read-only form. Tapping a task's box calls [onSourceChange] with the
 * updated text; checklist items can also be dragged by their handle or swiped away. Web links
 * open in the browser; links to other notes call [onOpenNote].
 */
@Composable
internal fun MarkdownText(
    source: String,
    onSourceChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** Opens a sketch to keep drawing (line index and sketch); null makes sketches read-only. */
    onEditSketch: ((Int, Sketches.Ref) -> Unit)? = null,
    /** Starts drawing on a photo (line index and image name); null hides the Draw button. */
    onDrawOnPhoto: ((Int, String) -> Unit)? = null,
    /** Notes that links can point to, by id. */
    noteLinks: Map<String, NoteLinkTarget> = emptyMap(),
    onOpenNote: ((String) -> Unit)? = null,
    tickedToBottom: Boolean = true,
    /** Headings whose sections are folded away (see [NoteHeading.foldKey]). */
    folded: Set<String> = emptySet(),
    onToggleFold: (NoteHeading) -> Unit = {},
    /** The line of the heading to scroll to, or null. */
    jumpToLine: Int? = null,
    onJumped: () -> Unit = {},
    onEditTable: ((Block.Table) -> Unit)? = null,
    onCopyCode: (String) -> Unit = {}
) {
    val uriHandler = LocalUriHandler.current
    val openLink: (String) -> Unit = { url ->
        try {
            uriHandler.openUri(url)
        } catch (_: Exception) {
            // No app can open it; ignore rather than crash.
        }
    }
    val noteColor = MaterialTheme.colorScheme.primary
    val links = remember(noteLinks, onOpenNote, noteColor) { InlineLinks(openLink, onOpenNote ?: {}, noteLinks, noteColor) }
    val highlightColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.28f)
    val blocks = remember(source) { parseBlocks(source) }
    // Outlives a checklist that disappears when its last item is deleted, so Undo still shows.
    val undoScope = rememberCoroutineScope()

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        var hiddenUnder = 0 // level of the folded heading whose section is being skipped, or 0
        blocks.forEach { block ->
            if (hiddenUnder > 0 && !(block is Block.Heading && block.heading.level <= hiddenUnder)) return@forEach
            hiddenUnder = 0
            when (block) {
                is Block.Heading -> {
                    val isFolded = block.heading.foldKey in folded
                    if (isFolded) hiddenUnder = block.heading.level
                    HeadingRow(
                        heading = block.heading,
                        text = remember(block.heading.title, highlightColor, links) { inlineText(block.heading.title, highlightColor, links) },
                        folded = isFolded,
                        onToggle = { onToggleFold(block.heading) },
                        jump = jumpToLine == block.heading.line,
                        onJumped = onJumped
                    )
                }

                is Block.Table -> NoteTable(
                    rows = block.rows,
                    onEdit = onEditTable?.let { edit -> { edit(block) } },
                    render = { remember(it, highlightColor, links) { inlineText(it, highlightColor, links) } }
                )

                is Block.Code -> CodeBlock(block.text, onCopy = { onCopyCode(block.text) })

                Block.Blank -> Spacer(Modifier.height(8.dp))

                is Block.Image -> Box(Modifier.padding(vertical = 4.dp)) {
                    NoteImage(name = block.name)
                    if (onDrawOnPhoto != null) {
                        DrawOnPhotoButton(
                            onClick = { onDrawOnPhoto(block.lineIndex, block.name) },
                            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)
                        )
                    }
                }

                is Block.Sketch -> NoteSketch(
                    ref = block.ref,
                    onEdit = onEditSketch?.let { edit -> { edit(block.lineIndex, block.ref) } },
                    modifier = Modifier.padding(vertical = 4.dp)
                )

                is Block.Paragraph -> Text(
                    text = remember(block.text, highlightColor, links) { inlineText(block.text, highlightColor, links) },
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodyLarge
                )

                is Block.Quote -> Row(modifier = Modifier.height(IntrinsicSize.Min)) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.outline, RoundedCornerShape(2.dp))
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = remember(block.text, highlightColor, links) { inlineText(block.text, highlightColor, links) },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyLarge
                    )
                }

                is Block.Tasks -> Checklist(
                    tasks = block.items,
                    source = source,
                    onSourceChange = onSourceChange,
                    tickedToBottom = tickedToBottom,
                    undoScope = undoScope,
                    render = { remember(it.text, highlightColor, links) { inlineText(it.text, highlightColor, links) } }
                )

                is Block.Task -> Unit // always inside a checklist
            }
        }
    }
}

/**
 * One checklist. Each item can be ticked, dragged up or down by its handle, or swiped left to
 * delete (with Undo). Moves stay inside this checklist.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Checklist(
    tasks: List<Block.Task>,
    source: String,
    onSourceChange: (String) -> Unit,
    tickedToBottom: Boolean,
    undoScope: kotlinx.coroutines.CoroutineScope,
    render: @Composable (Block.Task) -> AnnotatedString
) {
    val snackbar = LocalSnackbar.current
    val haptics = LocalHapticFeedback.current
    val spacingPx = with(LocalDensity.current) { 2.dp.toPx() }
    val heights = remember { mutableStateMapOf<Int, Int>() }
    var dragging by remember(tasks) { mutableIntStateOf(-1) }
    var dragOffset by remember(tasks) { mutableFloatStateOf(0f) }
    val currentSource by rememberUpdatedState(source)

    fun heightOf(i: Int) = (heights[i] ?: 0) + spacingPx
    fun topOf(i: Int): Float = (0 until i).sumOf { heightOf(it).toDouble() }.toFloat()
    /** Where the dragged item would land now. */
    fun targetIndex(): Int {
        if (dragging < 0) return -1
        val center = topOf(dragging) + dragOffset + heightOf(dragging) / 2f
        var top = 0f
        tasks.indices.forEach { i ->
            val bottom = top + heightOf(i)
            if (center < bottom) return i
            top = bottom
        }
        return tasks.lastIndex
    }

    fun delete(task: Block.Task) {
        val before = currentSource
        onSourceChange(Checklists.remove(before, task.lineIndex))
        undoScope.showUndo(snackbar, "Item deleted") { onSourceChange(before) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        tasks.forEachIndexed { i, task ->
            key(task.lineIndex, task.text, task.checked) {
                val target = targetIndex()
                val shift = when {
                    dragging < 0 || i == dragging -> 0f
                    dragging < target && i in (dragging + 1)..target -> -heightOf(dragging)
                    dragging > target && i in target until dragging -> heightOf(dragging)
                    else -> 0f
                }
                val dismiss = rememberSwipeToDismissBoxState(
                    confirmValueChange = { value ->
                        if (value == SwipeToDismissBoxValue.EndToStart) {
                            delete(task)
                            true
                        } else {
                            false
                        }
                    }
                )
                SwipeToDismissBox(
                    state = dismiss,
                    enableDismissFromStartToEnd = false,
                    gesturesEnabled = dragging < 0,
                    backgroundContent = {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.errorContainer)
                                .padding(end = 16.dp),
                            contentAlignment = Alignment.CenterEnd
                        ) {
                            Icon(TazIcons.Trash, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
                        }
                    },
                    modifier = Modifier
                        .onSizeChanged { heights[i] = it.height }
                        .zIndex(if (i == dragging) 1f else 0f)
                        .graphicsLayer {
                            translationY = if (i == dragging) dragOffset else shift
                            if (i == dragging) {
                                scaleX = 1.02f
                                scaleY = 1.02f
                                shadowElevation = 12f
                            }
                        }
                ) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(vertical = 4.dp)
                            .semantics {
                                customActions = listOfNotNull(
                                    CustomAccessibilityAction("Delete item") { delete(task); true },
                                    if (i > 0) CustomAccessibilityAction("Move up") {
                                        onSourceChange(Checklists.move(currentSource, task.lineIndex, tasks[i - 1].lineIndex)); true
                                    } else null,
                                    if (i < tasks.lastIndex) CustomAccessibilityAction("Move down") {
                                        onSourceChange(Checklists.move(currentSource, task.lineIndex, tasks[i + 1].lineIndex)); true
                                    } else null
                                )
                            }
                    ) {
                        Icon(
                            imageVector = if (task.checked) TazIcons.CheckboxChecked else TazIcons.Checkbox,
                            contentDescription = if (task.checked) "Done" else "Not done",
                            modifier = Modifier
                                .padding(top = 1.dp)
                                .size(24.dp)
                                .clickable { onSourceChange(Checklists.toggle(currentSource, task.lineIndex, tickedToBottom)) },
                            tint = if (task.checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = render(task),
                            color = if (task.checked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                            textDecoration = if (task.checked) TextDecoration.LineThrough else null,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f)
                        )
                        if (tasks.size > 1) {
                            Icon(
                                TazIcons.Grip,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier
                                    .size(24.dp)
                                    .pointerInput(tasks, i) {
                                        detectDragGestures(
                                            onDragStart = {
                                                dragging = i
                                                dragOffset = 0f
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            },
                                            onDrag = { change, amount ->
                                                change.consume()
                                                // Not past the ends of the checklist.
                                                val min = -topOf(i)
                                                val max = topOf(tasks.size) - topOf(i) - heightOf(i)
                                                dragOffset = (dragOffset + amount.y).coerceIn(min, max)
                                            },
                                            onDragEnd = {
                                                val to = targetIndex()
                                                val from = dragging
                                                dragging = -1
                                                dragOffset = 0f
                                                if (from >= 0 && to >= 0 && to != from) {
                                                    onSourceChange(Checklists.move(currentSource, tasks[from].lineIndex, tasks[to].lineIndex))
                                                }
                                            },
                                            onDragCancel = {
                                                dragging = -1
                                                dragOffset = 0f
                                            }
                                        )
                                    }
                            )
                        }
                    }
                }
            }
        }
    }
}

/** How inline links behave: web links, and links to other notes. */
private data class InlineLinks(
    val openUrl: (String) -> Unit,
    val openNote: (String) -> Unit,
    val notes: Map<String, NoteLinkTarget>,
    val noteColor: Color
)

private fun inlineText(text: String, highlightColor: Color, links: InlineLinks): AnnotatedString =
    buildAnnotatedString { appendInline(text, highlightColor, links, depth = 0) }

private const val MaxNesting = 3

private fun AnnotatedString.Builder.appendInline(
    text: String,
    highlightColor: Color,
    links: InlineLinks,
    depth: Int
) {
    val plain = StringBuilder()
    fun flush() {
        if (plain.isNotEmpty()) {
            append(plain.toString())
            plain.clear()
        }
    }

    var i = 0
    while (i < text.length) {
        if (depth < MaxNesting) {
            // **bold**
            if (text.startsWith("**", i)) {
                val close = text.indexOf("**", i + 2)
                if (close > i + 2) {
                    flush()
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        appendInline(text.substring(i + 2, close), highlightColor, links, depth + 1)
                    }
                    i = close + 2
                    continue
                }
            }
            // ==highlight==
            if (text.startsWith("==", i)) {
                val close = text.indexOf("==", i + 2)
                if (close > i + 2) {
                    flush()
                    withStyle(SpanStyle(background = highlightColor)) {
                        appendInline(text.substring(i + 2, close), highlightColor, links, depth + 1)
                    }
                    i = close + 2
                    continue
                }
            }
            // *italic*  (the opening star must be followed, and the closing one preceded, by text)
            if (text[i] == '*' && i + 1 < text.length && !text[i + 1].isWhitespace() && text[i + 1] != '*') {
                val close = findItalicClose(text, i + 1)
                if (close > i + 1) {
                    flush()
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        appendInline(text.substring(i + 1, close), highlightColor, links, depth + 1)
                    }
                    i = close + 1
                    continue
                }
            }
            // [label](https://address)  or  [label](note:<id>)
            if (text[i] == '[') {
                val middle = text.indexOf("](", i + 1)
                if (middle > i + 1) {
                    val end = text.indexOf(')', middle + 2)
                    if (end > middle + 2) {
                        val label = text.substring(i + 1, middle)
                        val url = text.substring(middle + 2, end).trim()
                        val noteId = NoteLinks.idOf(url)
                        if (noteId != null) {
                            flush()
                            appendNoteLink(noteId, label, links)
                            i = end + 1
                            continue
                        }
                        if (SafeUrlPattern.matches(url)) {
                            flush()
                            val link = LinkAnnotation.Url(
                                url = url,
                                styles = TextLinkStyles(
                                    style = SpanStyle(textDecoration = TextDecoration.Underline)
                                ),
                                linkInteractionListener = LinkInteractionListener { links.openUrl(url) }
                            )
                            withLink(link) { append(label) }
                            i = end + 1
                            continue
                        }
                    }
                }
            }
        }
        plain.append(text[i])
        i++
    }
    flush()
}

/**
 * A link to another note: its current title (unless it is locked away, then the label as typed).
 * A link to a note that no longer exists is struck through and does nothing.
 */
private fun AnnotatedString.Builder.appendNoteLink(id: String, label: String, links: InlineLinks) {
    val target = links.notes[id.lowercase()]
    if (target == null) {
        withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { append(label.ifBlank { "Missing note" }) }
        return
    }
    val shown = if (target.hidden) label.ifBlank { "Linked note" } else target.title.ifBlank { "Untitled" }
    val link = LinkAnnotation.Clickable(
        tag = NoteLinks.SCHEME + id,
        styles = TextLinkStyles(style = SpanStyle(color = links.noteColor, fontWeight = FontWeight.Medium, textDecoration = TextDecoration.Underline)),
        linkInteractionListener = LinkInteractionListener { links.openNote(id) }
    )
    withLink(link) { append("↗ $shown") }
}

/** Finds the single `*` that closes an italic run starting at [from], skipping `**` pairs. */
private fun findItalicClose(text: String, from: Int): Int {
    var j = from
    while (j < text.length) {
        if (text[j] == '*') {
            val partOfPair = (j + 1 < text.length && text[j + 1] == '*') || (j > 0 && text[j - 1] == '*')
            if (!partOfPair && !text[j - 1].isWhitespace()) return j
        }
        j++
    }
    return -1
}

/** Marks highlighted text in [plainInline]. */
internal val ExportHighlight = Color(0xFFFFF0A8)

/** Inline text with its bold, italic and highlight, outside the app's own screens (sharing). */
internal fun plainInline(text: String): AnnotatedString {
    // Links to notes mean nothing outside TAZ: only their label is kept.
    val readable = NoteLinkPattern.replace(text) { it.groupValues[1] }
    return inlineText(readable, ExportHighlight, InlineLinks({}, {}, emptyMap(), Color.Black))
}

private val NoteLinkPattern = Regex("\\[([^\\]]*)]\\(note:[^)]*\\)")
