package com.zero7goat.taz.features.notes.presentation

import com.zero7goat.taz.core.ui.TazMenu
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zero7goat.taz.core.ui.countsAsUse
import com.zero7goat.taz.core.storage.VaultPaths
import com.zero7goat.taz.core.ui.TazIcons
import com.zero7goat.taz.features.notes.data.NoteImageStore
import com.zero7goat.taz.features.notes.domain.Sketches
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

/** Ink colours that read well on white paper and on photos. */
private val InkColors = listOf(
    Color(0xFF1B1B1F) to "Black",
    Color(0xFF1F4FD1) to "Blue",
    Color(0xFFD32F2F) to "Red",
    Color(0xFF2E7D32) to "Green",
    Color(0xFFEF6C00) to "Orange",
    Color(0xFF7B1FA2) to "Purple",
    Color(0xFFF9D33A) to "Yellow",
    Color(0xFFFFFFFF) to "White"
)
private const val RED = 2
private const val YELLOW = 6

/** The tools behind the "More tools" button, so the row stays short. */
private val ExtraTools = listOf(
    Triple(SketchView.Tool.LINE, "Straight line", TazIcons.LineTool),
    Triple(SketchView.Tool.ARROW, "Arrow", TazIcons.ArrowTool),
    Triple(SketchView.Tool.TEXT, "Text", TazIcons.TextTool),
    Triple(SketchView.Tool.MOVE, "Move and resize", TazIcons.MoveTool)
)

/** Unsaved ink, kept in memory only. */
class InterruptedSketch(val ink: Bitmap, val paper: Sketches.Paper)

/** What the editor draws on: an earlier ink layer, and the photo when drawing on one. */
private class SketchPage(val ink: Bitmap?, val photo: Bitmap?, val photoHeight: Int?)

/**
 * Full-screen sketch editor for notes. [existing] is the sketch being changed (null for a new
 * one). [photoName] starts drawing on that note photo instead of on paper. On Done the ink is
 * stored as a new note image and [onSaved] gets its name, paper and photo; an empty page gives a
 * null name (nothing to keep). Old images are cleaned up later once no note refers to them.
 */
@Composable
fun SketchEditorDialog(
    existing: Sketches.Ref?,
    onSaved: (name: String?, paper: Sketches.Paper, background: String?) -> Unit,
    onDismiss: () -> Unit,
    photoName: String? = null,
    /** A drawing that was cut off (TAZ locked, or the screen turned): carries on from there. */
    interrupted: InterruptedSketch? = null,
    onInterrupted: (Bitmap, Sketches.Paper) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val store = remember(context) { NoteImageStore(VaultPaths.root(context.applicationContext)) }
    val background = existing?.background ?: photoName

    // The earlier ink and the photo, decoded once.
    val page by produceState<SketchPage?>(null, existing?.name, background) {
        value = withContext(Dispatchers.IO) {
            val ink = interrupted?.ink ?: existing?.name?.let { name -> store.resolve(name)?.takeIf { it.isFile }?.let { decodeFull(it.path) } }
            val photo = background?.let { name -> store.resolve(name)?.let { decodeScaled(it) } }
            SketchPage(ink, photo, photo?.let { Sketches.heightForPhoto(it.width, it.height) })
        }
    }

    SketchEditorFrame(
        title = when {
            background != null && existing == null -> "Draw on photo"
            background != null -> "Edit drawing"
            existing == null -> "New sketch"
            else -> "Edit sketch"
        },
        page = page,
        initialPaper = if (background != null) null else interrupted?.paper ?: existing?.paper ?: Sketches.Paper.PLAIN,
        hasEarlierInk = existing != null,
        startChanged = interrupted != null,
        onInterrupted = onInterrupted,
        onSave = { ink, paper, changed ->
            if (!changed && existing != null) {
                // Nothing drawn (maybe the paper changed): keep the same ink file.
                onSaved(existing.name, paper, background)
                true
            } else {
                val name = if (ink == null) null else withContext(Dispatchers.IO) {
                    try {
                        val bytes = ByteArrayOutputStream().use { out ->
                            ink.compress(Bitmap.CompressFormat.PNG, 100, out)
                            out.toByteArray()
                        }
                        store.importStream(ByteArrayInputStream(bytes), "png")
                    } catch (e: Exception) {
                        null
                    }
                }
                // Storing failed: stay in the editor so nothing is lost.
                if (ink != null && name == null) {
                    false
                } else {
                    onSaved(name, paper, background)
                    true
                }
            }
        },
        onDismiss = onDismiss
    )
}

/**
 * Draws on a photo from Files. On Done, [onSave] gets the photo with the drawing on it (the
 * original file is not changed); it returns false to stay open (for example if saving failed).
 */
@Composable
fun PhotoMarkupDialog(photo: Bitmap, onSave: suspend (Bitmap) -> Boolean, onDismiss: () -> Unit) {
    val page = remember(photo) { SketchPage(null, photo, Sketches.heightForPhoto(photo.width, photo.height)) }
    SketchEditorFrame(
        title = "Draw on photo",
        page = page,
        initialPaper = null,
        hasEarlierInk = false,
        onSave = { ink, _, _ ->
            if (ink == null) {
                onDismiss()
                true
            } else {
                val flat = withContext(Dispatchers.Default) {
                    try {
                        flatten(photo, ink)
                    } catch (e: OutOfMemoryError) {
                        null
                    }
                }
                val saved = flat != null && onSave(flat)
                if (saved) onDismiss()
                saved
            }
        },
        onDismiss = onDismiss
    )
}

/** [photo] with [ink] (drawn over the whole photo) on top, at the photo's size. */
private fun flatten(photo: Bitmap, ink: Bitmap): Bitmap {
    val out = photo.copy(Bitmap.Config.ARGB_8888, true)
    Canvas(out).drawBitmap(ink, null, Rect(0, 0, out.width, out.height), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    return out
}

private fun decodeFull(path: String): Bitmap? = try {
    BitmapFactory.decodeFile(path)
} catch (e: Exception) {
    null
} catch (e: OutOfMemoryError) {
    null
}

/**
 * The editor itself. [initialPaper] null means drawing on a photo (no paper choice).
 * [onSave] gets the ink (null if the page is empty), the paper and whether anything was drawn;
 * it returns true when the editor can close.
 */
@Composable
private fun SketchEditorFrame(
    title: String,
    page: SketchPage?,
    initialPaper: Sketches.Paper?,
    hasEarlierInk: Boolean,
    onSave: suspend (ink: Bitmap?, paper: Sketches.Paper, changed: Boolean) -> Boolean,
    onDismiss: () -> Unit,
    startChanged: Boolean = false,
    /** Gets unsaved ink when the editor goes away without the user closing it. */
    onInterrupted: ((Bitmap, Sketches.Paper) -> Unit)? = null
) {
    val scope = rememberCoroutineScope()
    var view by remember { mutableStateOf<SketchView?>(null) }
    var tool by remember { mutableStateOf(SketchView.Tool.PEN) }
    var colorIndex by remember { mutableIntStateOf(if (initialPaper == null) RED else 0) }
    var size by remember { mutableIntStateOf(1) }
    var paper by remember { mutableStateOf(initialPaper ?: Sketches.Paper.PLAIN) }
    var canUndo by remember { mutableStateOf(false) }
    var canRedo by remember { mutableStateOf(false) }
    var changed by remember { mutableStateOf(startChanged) }
    var finished by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var paperMenu by remember { mutableStateOf(false) }
    var toolMenu by remember { mutableStateOf(false) }
    var selection by remember { mutableStateOf(false) }
    // The text being typed for the page (null: none). Empty for new text.
    var typing by remember { mutableStateOf<String?>(null) }
    val paperChanged = initialPaper != null && paper != initialPaper

    fun close() {
        if (changed || paperChanged) confirmDiscard = true else { finished = true; onDismiss() }
    }

    fun save() {
        val v = view ?: return
        if (saving) return
        saving = true
        // Unchanged earlier ink is kept as it is; anything new is exported.
        val ink = if (changed || !hasEarlierInk) v.exportInk() else null
        scope.launch {
            finished = true
            if (!onSave(ink, paper, changed)) finished = false
            saving = false
        }
    }

    fun pickTool(next: SketchView.Tool) {
        // A highlighter in black would just be grey: start it in yellow, and the pen back in black.
        if (next == SketchView.Tool.HIGHLIGHTER && tool != SketchView.Tool.HIGHLIGHTER && colorIndex == 0) colorIndex = YELLOW
        if (next == SketchView.Tool.PEN && tool == SketchView.Tool.HIGHLIGHTER && colorIndex == YELLOW && initialPaper != null) colorIndex = 0
        tool = next
    }

    DisposableEffect(Unit) {
        onDispose {
            val ink = if (onInterrupted != null && changed && !finished) {
                try { view?.exportInk() } catch (e: OutOfMemoryError) { null }
            } else null
            if (ink != null) onInterrupted?.invoke(ink, paper)
        }
    }

    Dialog(
        onDismissRequest = { close() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, decorFitsSystemWindows = false)
    ) {
        BackHandler { close() }
        Surface(modifier = Modifier.fillMaxSize().countsAsUse(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                // Top bar.
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { close() }) { Icon(TazIcons.Close, contentDescription = "Close") }
                    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    AnimatedVisibility(visible = zoom > 1.05f || zoom < 0.95f, enter = fadeIn(), exit = fadeOut()) {
                        TextButton(onClick = { view?.resetZoom() }) { Text("${(zoom * 100).roundToInt()}%") }
                    }
                    IconButton(onClick = { view?.undo() }, enabled = canUndo) { Icon(TazIcons.Undo, contentDescription = "Undo") }
                    IconButton(onClick = { view?.redo() }, enabled = canRedo) { Icon(TazIcons.Redo, contentDescription = "Redo") }
                    TextButton(onClick = { save() }, enabled = !saving && page != null) { Text(if (saving) "Saving…" else "Done") }
                }
                // The page.
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (page == null) {
                        CircularProgressIndicator(Modifier.align(Alignment.Center))
                    } else {
                        AndroidView(
                            factory = { ctx ->
                                SketchView(ctx).also { v ->
                                    v.onHistoryChanged = {
                                        canUndo = v.canUndo
                                        canRedo = v.canRedo
                                        changed = v.hasChanges || changed
                                    }
                                    v.onZoomChanged = { zoom = it }
                                    v.onTextTap = { typing = it.orEmpty() }
                                    v.onSelectionChanged = { selection = it }
                                    v.setPage(page.ink, page.photo, page.photoHeight)
                                    view = v
                                }
                            },
                            update = { v ->
                                v.tool = tool
                                v.inkColor = InkColors[colorIndex].first.toArgb()
                                v.sizeLevel = size
                                v.paper = paper
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    if (selection) {
                        androidx.compose.material3.FilledTonalButton(
                            onClick = { view?.deleteSelected() },
                            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp)
                        ) {
                            Icon(TazIcons.Trash, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text("Delete this")
                        }
                    }
                    val hint = when (tool) {
                        SketchView.Tool.TEXT -> "Tap where the text should go"
                        SketchView.Tool.MOVE -> if (canUndo) "Tap what you drew, then drag it · Pull the corner to resize" else "You can move what you draw from now on"
                        SketchView.Tool.LINE, SketchView.Tool.ARROW -> if (changed) null else "Drag from one end to the other"
                        SketchView.Tool.ERASER -> null
                        else -> if (changed) null else "Hold at the end of a stroke to straighten it · Two fingers to zoom"
                    }
                    // A short hint until the first stroke.
                    androidx.compose.animation.AnimatedVisibility(
                        visible = page != null && hint != null && !selection,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp)
                    ) {
                        Text(
                            hint.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f), RoundedCornerShape(50))
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }

                // Tools.
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        ToolButton(TazIcons.Pen, "Pen", tool == SketchView.Tool.PEN) { pickTool(SketchView.Tool.PEN) }
                        ToolButton(TazIcons.Highlight, "Marker", tool == SketchView.Tool.MARKER) { pickTool(SketchView.Tool.MARKER) }
                        ToolButton(TazIcons.Highlighter, "Highlighter", tool == SketchView.Tool.HIGHLIGHTER) { pickTool(SketchView.Tool.HIGHLIGHTER) }
                        ToolButton(TazIcons.Eraser, "Eraser", tool == SketchView.Tool.ERASER) { pickTool(SketchView.Tool.ERASER) }
                        Box {
                            val extra = ExtraTools.firstOrNull { it.first == tool }
                            ToolButton(extra?.third ?: TazIcons.More, extra?.second ?: "More tools", extra != null) { toolMenu = true }
                            TazMenu(expanded = toolMenu, onDismissRequest = { toolMenu = false }) {
                                ExtraTools.forEach { (option, label, icon) ->
                                    DropdownMenuItem(
                                        text = { Text(label) },
                                        leadingIcon = { Icon(icon, null) },
                                        trailingIcon = { if (option == tool) Icon(TazIcons.Check, null) },
                                        onClick = { pickTool(option); toolMenu = false }
                                    )
                                }
                                if (initialPaper != null) {
                                    androidx.compose.material3.HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text("Paper: ${paper.label}") },
                                        leadingIcon = { Icon(TazIcons.Grid, null) },
                                        onClick = { toolMenu = false; paperMenu = true }
                                    )
                                }
                            }
                            TazMenu(expanded = paperMenu, onDismissRequest = { paperMenu = false }) {
                                Sketches.Paper.entries.forEach { option ->
                                    DropdownMenuItem(
                                        text = { Text(option.label) },
                                        leadingIcon = { if (option == paper) Icon(TazIcons.Check, null) },
                                        onClick = { paper = option; paperMenu = false }
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        (0..2).forEach { level ->
                            SizeDot(level = level, picked = size == level) { size = level }
                        }
                    }
                    if (tool != SketchView.Tool.ERASER) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            InkColors.forEachIndexed { index, (color, name) ->
                                // White ink only makes sense on a photo.
                                if (name == "White" && initialPaper != null) return@forEachIndexed
                                val picked = index == colorIndex
                                Box(
                                    modifier = Modifier
                                        .size(if (picked) 34.dp else 30.dp)
                                        .clip(CircleShape)
                                        .background(color)
                                        .border(if (picked) 3.dp else 1.dp, if (picked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape)
                                        .clickable { colorIndex = index }
                                        .semantics { contentDescription = name; selected = picked }
                                )
                            }
                        }
                    } else {
                        Text(
                            "Tip: the eraser end of a stylus, or its button, erases too.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.height(34.dp).padding(top = 8.dp)
                        )
                    }
                }
            }
        }
    }

    typing?.let { start ->
        var text by remember { mutableStateOf(start) }
        AlertDialog(
            onDismissRequest = { typing = null },
            title = { Text(if (start.isEmpty()) "Add text" else "Change text") },
            text = {
                androidx.compose.material3.OutlinedTextField(text, { text = it.take(500) }, modifier = Modifier.fillMaxWidth(), maxLines = 6)
            },
            confirmButton = { TextButton(onClick = { view?.placeText(text); typing = null }) { Text("Done") } },
            dismissButton = { TextButton(onClick = { typing = null }) { Text("Cancel") } }
        )
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard this drawing?") },
            text = { Text("What you drew since opening it will be lost.") },
            confirmButton = { TextButton(onClick = { confirmDiscard = false; finished = true; onDismiss() }) { Text("Discard") } },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep drawing") } }
        )
    }
}

@Composable
private fun ToolButton(icon: ImageVector, label: String, picked: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (picked) scheme.secondaryContainer else Color.Transparent)
            .clickable(onClick = onClick)
            .semantics { contentDescription = label; selected = picked },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, null, tint = if (picked) scheme.onSecondaryContainer else scheme.onSurfaceVariant)
    }
}

@Composable
private fun SizeDot(level: Int, picked: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(if (picked) scheme.secondaryContainer else Color.Transparent)
            .clickable(onClick = onClick)
            .semantics { contentDescription = listOf("Thin", "Medium", "Thick")[level]; selected = picked },
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.size((6 + level * 5).dp).background(scheme.onSurface, CircleShape))
    }
}

/** A sketch inside a note: the paper (or photo), then the ink. Tapping it opens the editor (when allowed). */
@Composable
internal fun NoteSketch(ref: Sketches.Ref, onEdit: (() -> Unit)?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val loaded by produceState<Pair<Bitmap?, Bitmap?>?>(null, ref.name, ref.background) {
        value = withContext(Dispatchers.IO) {
            val store = NoteImageStore(VaultPaths.root(context.applicationContext))
            val ink = store.resolve(ref.name)?.takeIf { it.isFile }?.let { file ->
                try {
                    // Half size is plenty on a phone and keeps memory low.
                    BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = 2 })
                } catch (e: Exception) {
                    null
                } catch (e: OutOfMemoryError) {
                    null
                }
            }
            val photo = ref.background?.let { name -> store.resolve(name)?.let { decodeScaled(it) } }
            ink to photo
        }
    }
    val ink = loaded?.first
    val photo = loaded?.second
    // The page's shape: the photo's, or the ink's (a sketch can be taller than one page).
    val aspect = when {
        photo != null -> photo.width.toFloat() / photo.height.coerceAtLeast(1)
        ink != null -> ink.width.toFloat() / ink.height.coerceAtLeast(1)
        else -> Sketches.WIDTH.toFloat() / Sketches.HEIGHT
    }
    val shape = RoundedCornerShape(12.dp)
    val pattern = Color(0x1F2B4A73)
    val dots = Color(0x402B4A73)
    val isPhoto = ref.background != null
    Box(
        modifier = modifier
            .widthIn(max = 460.dp)
            .fillMaxWidth()
            .aspectRatio(aspect)
            .clip(shape)
            .background(if (isPhoto) MaterialTheme.colorScheme.surfaceVariant else Color.White)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .then(if (onEdit != null) Modifier.clickable(onClickLabel = if (isPhoto) "Edit drawing" else "Edit sketch", onClick = onEdit) else Modifier)
            .semantics { contentDescription = if (isPhoto) "Photo with drawing" else "Sketch" }
            .drawBehind {
                if (isPhoto) return@drawBehind
                val step = size.width * Sketches.PAPER_SPACING / Sketches.WIDTH
                val stroke = (size.width / Sketches.WIDTH * 2f).coerceAtLeast(1f)
                when (ref.paper) {
                    Sketches.Paper.PLAIN -> Unit
                    Sketches.Paper.LINES -> {
                        var y = step * 2
                        while (y < size.height) { drawLine(pattern, Offset(0f, y), Offset(size.width, y), stroke); y += step }
                    }
                    Sketches.Paper.GRID -> {
                        var x = step
                        while (x < size.width) { drawLine(pattern, Offset(x, 0f), Offset(x, size.height), stroke); x += step }
                        var y = step
                        while (y < size.height) { drawLine(pattern, Offset(0f, y), Offset(size.width, y), stroke); y += step }
                    }
                    Sketches.Paper.DOTS -> {
                        var y = step
                        while (y < size.height) {
                            var x = step
                            while (x < size.width) { drawCircle(dots, radius = stroke * 1.5f, center = Offset(x, y)); x += step }
                            y += step
                        }
                    }
                }
            }
    ) {
        photo?.let { Image(bitmap = it.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
        ink?.let { Image(bitmap = it.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
        if (isPhoto && loaded != null && photo == null) {
            Text(
                "Photo not available",
                modifier = Modifier.align(Alignment.Center).padding(12.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** Small "Draw" button shown on a note photo or a photo in Files. */
@Composable
fun DrawOnPhotoButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable(onClickLabel = "Draw on this photo", onClick = onClick)
            .heightIn(min = 36.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(TazIcons.Pen, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
        Spacer(Modifier.size(6.dp))
        Text("Draw", color = Color.White, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold))
    }
}
