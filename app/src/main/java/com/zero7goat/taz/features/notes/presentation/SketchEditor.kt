package com.zero7goat.taz.features.notes.presentation

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zero7goat.taz.core.storage.VaultPaths
import com.zero7goat.taz.core.ui.TazIcons
import com.zero7goat.taz.features.notes.data.NoteImageStore
import com.zero7goat.taz.features.notes.domain.Sketches
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** Ink colours for white paper: dark enough to read, distinct from each other. */
private val InkColors = listOf(
    Color(0xFF1B1B1F) to "Black",
    Color(0xFF1F4FD1) to "Blue",
    Color(0xFFD32F2F) to "Red",
    Color(0xFF2E7D32) to "Green",
    Color(0xFFEF6C00) to "Orange",
    Color(0xFF7B1FA2) to "Purple",
    Color(0xFFF9D33A) to "Yellow"
)

/**
 * Full-screen sketch editor. [existing] is the sketch being changed (null for a new one). On Done
 * the ink is stored as a new note image and [onSaved] gets its name and paper; an empty sheet
 * gives null (nothing to keep). The old image is cleaned up later once no note refers to it.
 */
@Composable
fun SketchEditorDialog(
    existing: Sketches.Ref?,
    onSaved: (name: String?, paper: Sketches.Paper) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember(context) { NoteImageStore(VaultPaths.root(context.applicationContext)) }
    var view by remember { mutableStateOf<SketchView?>(null) }
    var tool by remember { mutableStateOf(SketchView.Tool.PEN) }
    var colorIndex by remember { mutableIntStateOf(0) }
    var size by remember { mutableIntStateOf(1) }
    var paper by remember { mutableStateOf(existing?.paper ?: Sketches.Paper.PLAIN) }
    var canUndo by remember { mutableStateOf(false) }
    var canRedo by remember { mutableStateOf(false) }
    var changed by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var paperMenu by remember { mutableStateOf(false) }

    // An earlier sketch's ink, loaded once.
    val base by produceState<Bitmap?>(null, existing?.name) {
        value = existing?.name?.let { name ->
            withContext(Dispatchers.IO) {
                store.resolve(name)?.takeIf { it.isFile }?.let { file ->
                    try {
                        BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inMutable = false })
                    } catch (e: Exception) {
                        null
                    } catch (e: OutOfMemoryError) {
                        null
                    }
                }
            }
        }
    }

    fun close() {
        if (changed || (existing != null && paper != existing.paper)) confirmDiscard = true else onDismiss()
    }

    fun save() {
        val v = view ?: return
        if (saving) return
        if (!changed && existing != null) {
            // Only the paper changed (or nothing): keep the same ink file.
            onSaved(existing.name, paper)
            return
        }
        saving = true
        val ink = v.exportInk()
        scope.launch {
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
            saving = false
            if (ink != null && name == null) {
                // Storing failed: stay in the editor so nothing is lost.
                return@launch
            }
            onSaved(name, paper)
        }
    }

    Dialog(
        onDismissRequest = { close() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, decorFitsSystemWindows = false)
    ) {
        BackHandler { close() }
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                // Top bar.
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { close() }) { Icon(TazIcons.Close, contentDescription = "Close") }
                    Text(if (existing == null) "New sketch" else "Edit sketch", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    IconButton(onClick = { view?.undo() }, enabled = canUndo) { Icon(TazIcons.Undo, contentDescription = "Undo") }
                    IconButton(onClick = { view?.redo() }, enabled = canRedo) { Icon(TazIcons.Redo, contentDescription = "Redo") }
                    TextButton(onClick = { save() }, enabled = !saving) { Text(if (saving) "Saving…" else "Done") }
                }
                // The sheet.
                AndroidView(
                    factory = { ctx ->
                        SketchView(ctx).also { v ->
                            v.onHistoryChanged = {
                                canUndo = v.canUndo
                                canRedo = v.canRedo
                                changed = v.hasChanges || changed
                            }
                            view = v
                        }
                    },
                    update = { v ->
                        v.tool = tool
                        v.inkColor = InkColors[colorIndex].first.toArgb()
                        v.sizeLevel = size
                        v.paper = paper
                    },
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
                // Loads the earlier ink once it is decoded.
                LaunchedEffect(base, view) { val b = base; val v = view; if (b != null && v != null) v.setBase(b) }

                // Tools.
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ToolButton(TazIcons.Pen, "Pen", tool == SketchView.Tool.PEN) { tool = SketchView.Tool.PEN }
                        ToolButton(TazIcons.Highlight, "Marker", tool == SketchView.Tool.MARKER) { tool = SketchView.Tool.MARKER }
                        ToolButton(TazIcons.Eraser, "Eraser", tool == SketchView.Tool.ERASER) { tool = SketchView.Tool.ERASER }
                        Spacer(Modifier.weight(1f))
                        (0..2).forEach { level ->
                            SizeDot(level = level, picked = size == level) { size = level }
                        }
                        Box {
                            TextButton(onClick = { paperMenu = true }) {
                                Icon(TazIcons.Grid, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(6.dp))
                                Text(paper.label)
                            }
                            DropdownMenu(expanded = paperMenu, onDismissRequest = { paperMenu = false }) {
                                Sketches.Paper.entries.forEach { option ->
                                    DropdownMenuItem(
                                        text = { Text(option.label) },
                                        leadingIcon = { if (option == paper) Icon(TazIcons.Check, null) },
                                        onClick = { paper = option; paperMenu = false }
                                    )
                                }
                            }
                        }
                    }
                    if (tool != SketchView.Tool.ERASER) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            InkColors.forEachIndexed { index, (color, name) ->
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

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard this sketch?") },
            text = { Text("What you drew since opening it will be lost.") },
            confirmButton = { TextButton(onClick = { confirmDiscard = false; onDismiss() }) { Text("Discard") } },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep drawing") } }
        )
    }
}

@Composable
private fun ToolButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, picked: Boolean, onClick: () -> Unit) {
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

/** A sketch inside a note: the paper, then the ink. Tapping it opens the editor (when allowed). */
@Composable
internal fun NoteSketch(ref: Sketches.Ref, onEdit: (() -> Unit)?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val ink by produceState<Bitmap?>(null, ref.name) {
        value = withContext(Dispatchers.IO) {
            NoteImageStore(VaultPaths.root(context.applicationContext)).resolve(ref.name)?.takeIf { it.isFile }?.let { file ->
                try {
                    // Half size is plenty on a phone and keeps memory low.
                    BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = 2 })
                } catch (e: Exception) {
                    null
                } catch (e: OutOfMemoryError) {
                    null
                }
            }
        }
    }
    val shape = RoundedCornerShape(12.dp)
    val pattern = Color(0x1F2B4A73)
    val dots = Color(0x402B4A73)
    Box(
        modifier = modifier
            .widthIn(max = 460.dp)
            .fillMaxWidth()
            .aspectRatio(Sketches.WIDTH.toFloat() / Sketches.HEIGHT)
            .clip(shape)
            .background(Color.White)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .then(if (onEdit != null) Modifier.clickable(onClickLabel = "Edit sketch", onClick = onEdit) else Modifier)
            .semantics { contentDescription = "Sketch" }
            .drawBehind {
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
        ink?.let {
            Image(bitmap = it.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        }
    }
}
