package com.zero7goat.taz.features.files.presentation

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Paint
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zero7goat.taz.core.ui.countsAsUse
import com.zero7goat.taz.core.ui.TazIcons
import com.zero7goat.taz.features.files.data.FileEntity
import com.zero7goat.taz.features.files.data.ImageTools
import com.zero7goat.taz.features.files.data.PartRect
import com.zero7goat.taz.features.files.data.PdfPageRef
import com.zero7goat.taz.features.files.data.PdfTools
import com.zero7goat.taz.features.files.data.ZipItem
import com.zero7goat.taz.features.files.data.ZipTools
import com.zero7goat.taz.features.files.domain.PreviewKind
import com.zero7goat.taz.features.files.domain.SignaturePlacement
import com.zero7goat.taz.features.files.domain.formatFileSize
import com.zero7goat.taz.features.files.domain.previewKind
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The frame every file tool shares: close on the left, one button that saves on the right. */
@Composable
internal fun ToolFrame(
    title: String,
    doneLabel: String,
    doneEnabled: Boolean,
    busy: Boolean,
    onClose: () -> Unit,
    onDone: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, decorFitsSystemWindows = false)
    ) {
        BackHandler(onBack = onClose)
        Surface(Modifier.fillMaxSize().countsAsUse(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(TazIcons.Close, contentDescription = "Close") }
                    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = onDone, enabled = doneEnabled && !busy) { Text(if (busy) "Saving…" else doneLabel) }
                }
                content()
            }
        }
    }
}

@Composable
private fun DiscardDialog(onDiscard: () -> Unit, onKeep: () -> Unit) {
    AlertDialog(
        onDismissRequest = onKeep,
        title = { Text("Leave without saving?") },
        text = { Text("Your changes here will be lost. The original file is not affected.") },
        confirmButton = { TextButton(onClick = onDiscard) { Text("Leave") } },
        dismissButton = { TextButton(onClick = onKeep) { Text("Stay") } }
    )
}

@Composable
private fun ToolHint(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

private fun baseName(file: FileEntity, fallback: String) = file.displayName.substringBeforeLast('.').ifBlank { fallback }.take(80)

// ---------- PDF pages ----------

private class PageItem(val ref: PdfPageRef, val key: Int)

/**
 * The pages of one or more PDFs as small pictures, to put in order, turn or leave out. The result
 * is saved as a new PDF; the originals stay as they are.
 */
@Composable
fun PdfPagesScreen(files: List<FileEntity>, viewModel: FilesViewModel, onSaved: (FileEntity) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val documents = remember { mutableStateMapOf<String, PdfPreviewDocument>() }
    val pages = remember { mutableStateListOf<PageItem>() }
    var nextKey by remember { mutableIntStateOf(0) }
    var selectedKey by remember { mutableStateOf<Int?>(null) }
    var changed by remember { mutableStateOf(files.size > 1) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }

    suspend fun add(file: FileEntity) {
        val document = documents[file.id] ?: withContext(Dispatchers.IO) { viewModel.resolveBlob(file)?.let(PdfPreviewDocument::open) }
        if (document == null) {
            problem = "\"${file.displayName}\" can't be opened. It may be damaged or protected with a password."
            return
        }
        documents[file.id] = document
        repeat(document.pageCount) { pages += PageItem(PdfPageRef(file.id, it), nextKey++) }
    }
    LaunchedEffect(Unit) {
        files.forEach { add(it) }
        loading = false
    }
    DisposableEffect(Unit) { onDispose { documents.values.forEach { it.close() } } }

    fun close() { if (changed && pages.isNotEmpty()) leaving = true else onDismiss() }
    fun save() {
        busy = true
        scope.launch {
            val refs = pages.map { it.ref }
            val name = baseName(files.first(), "Document") + if (refs.map { it.source }.distinct().size > 1) " (joined).pdf" else " (edited).pdf"
            val used = refs.map { it.source }.distinct()
            val saved = viewModel.saveNew(name, files.first().folderId) { target ->
                val sources = used.associateWith { id -> documents.getValue(id).file }
                PdfTools.assemble(context, sources, refs, target)
            }
            busy = false
            if (saved != null) onSaved(saved) else problem = "The PDF couldn't be saved. It may be protected, or there isn't enough free storage."
        }
    }

    ToolFrame(
        title = if (files.size > 1) "Join PDFs" else "Pages",
        doneLabel = "Save copy", doneEnabled = changed && pages.isNotEmpty(), busy = busy,
        onClose = ::close, onDone = ::save
    ) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (loading) CircularProgressIndicator(Modifier.align(Alignment.Center))
            LazyVerticalGrid(
                columns = GridCells.Adaptive(104.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(pages, key = { _, item -> item.key }) { index, item ->
                    val picked = item.key == selectedKey
                    val image by produceState<ImageBitmap?>(null, item.ref) {
                        value = documents[item.ref.source]?.renderPage(item.ref.index, 300)?.let { page ->
                            if (item.ref.rotation == 0) page else withContext(Dispatchers.Default) { page.turned(item.ref.rotation) }
                        }?.asImageBitmap()
                    }
                    Column(Modifier.animateItem(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(0.72f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.White)
                                .border(
                                    if (picked) 3.dp else 1.dp,
                                    if (picked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable { selectedKey = if (picked) null else item.key }
                                .semantics { contentDescription = "Page ${index + 1}"; selected = picked }
                        ) {
                            image?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                        }
                        Text("${index + 1}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        val at = pages.indexOfFirst { it.key == selectedKey }
        if (at < 0) {
            ToolHint("Tap a page to move, turn or remove it.")
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.Center) {
                TextButton(onClick = { picking = true }, enabled = !busy) {
                    Icon(TazIcons.Plus, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("Add another PDF")
                }
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                ToolAction(TazIcons.ChevronLeft, "Earlier", at > 0) { pages.add(at - 1, pages.removeAt(at)); changed = true }
                ToolAction(TazIcons.ChevronRight, "Later", at < pages.lastIndex) { pages.add(at + 1, pages.removeAt(at)); changed = true }
                ToolAction(TazIcons.Redo, "Turn", true) {
                    val item = pages[at]
                    pages[at] = PageItem(item.ref.copy(rotation = (item.ref.rotation + 90) % 360), item.key)
                    changed = true
                }
                ToolAction(TazIcons.Trash, "Remove", pages.size > 1) { pages.removeAt(at); selectedKey = null; changed = true }
            }
        }
    }
    if (picking) {
        PickPdfDialog(
            viewModel,
            onPick = { file -> picking = false; scope.launch { add(file); changed = true } },
            onDismiss = { picking = false }
        )
    }
    problem?.let { text ->
        AlertDialog(
            onDismissRequest = { problem = null; if (pages.isEmpty()) onDismiss() },
            text = { Text(text) },
            confirmButton = { TextButton(onClick = { problem = null; if (pages.isEmpty()) onDismiss() }) { Text("OK") } }
        )
    }
    if (leaving) DiscardDialog(onDiscard = onDismiss, onKeep = { leaving = false })
}

private fun Bitmap.turned(degrees: Int): Bitmap =
    if (degrees % 360 == 0) this else Bitmap.createBitmap(this, 0, 0, width, height, Matrix().apply { postRotate(degrees.toFloat()) }, true)

@Composable
private fun ToolAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = null)
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun PickPdfDialog(viewModel: FilesViewModel, onPick: (FileEntity) -> Unit, onDismiss: () -> Unit) {
    val all by remember { viewModel.observeAllFiles() }.collectAsStateWithLifecycle(null)
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val access = com.zero7goat.taz.core.ui.rememberFolderAccess()
    // Files behind a lock of their own, or in a folder that is not open, are not offered.
    val choices = all?.filter {
        previewKind(it.mimeType, it.displayName) == PreviewKind.PDF && !it.isLocked && !access.hides(state.allFolders, it.folderId)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add another PDF") },
        text = {
            if (choices != null && choices.isEmpty()) {
                Text("There are no PDFs in Files.")
            } else {
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(choices.orEmpty(), key = { it.id }) { file ->
                        Text(
                            file.displayName,
                            modifier = Modifier.fillMaxWidth().clickable { onPick(file) }.padding(vertical = 14.dp),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

// ---------- signing ----------

/** Sign a PDF: draw the signature once, then drag it into place. Saved as a new, signed copy. */
@Composable
fun SignPdfScreen(file: FileEntity, viewModel: FilesViewModel, onSaved: (FileEntity) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var signature by remember { mutableStateOf<Bitmap?>(null) }
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    var live by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var document by remember { mutableStateOf<PdfPreviewDocument?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    var page by remember { mutableIntStateOf(0) }
    var center by remember { mutableStateOf(Offset(0.68f, 0.82f)) }
    var width by remember { mutableFloatStateOf(0.32f) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(file.id) {
        val opened = withContext(Dispatchers.IO) { viewModel.resolveBlob(file)?.let(PdfPreviewDocument::open) }
        document = opened
        if (opened == null) failed = "This PDF can't be opened. It may be damaged or protected with a password."
        page = ((opened?.pageCount ?: 1) - 1).coerceAtLeast(0) // signatures are usually on the last page
    }
    DisposableEffect(Unit) { onDispose { document?.close() } }

    val ink = signature
    ToolFrame(
        title = if (ink == null) "Draw your signature" else "Place it",
        doneLabel = if (ink == null) "Next" else "Save copy",
        doneEnabled = if (ink == null) strokes.isNotEmpty() else document != null,
        busy = busy,
        onClose = { if (ink != null) signature = null else onDismiss() },
        onDone = {
            if (ink == null) {
                signature = signatureBitmap(strokes)
            } else {
                busy = true
                scope.launch {
                    val placement = SignaturePlacement(page, center.x, center.y, width)
                    val source = document?.file
                    val saved = viewModel.saveNew(baseName(file, "Document") + " (signed).pdf", file.folderId) { target ->
                        PdfTools.sign(context, source ?: error("Closed"), ink, placement, target)
                    }
                    busy = false
                    if (saved != null) onSaved(saved) else failed = "The signed copy couldn't be saved. The PDF may be protected, or storage is full."
                }
            }
        }
    ) {
        if (ink == null) {
            ToolHint("Sign with a finger or a pen. The signature is only used for this file and isn't kept.")
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .weight(1f, fill = false)
                    .aspectRatio(1.6f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White)
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { live = listOf(it) },
                            onDrag = { change, _ -> change.consume(); live = live + change.position },
                            onDragEnd = { if (live.size > 1) strokes += live; live = emptyList() },
                            onDragCancel = { live = emptyList() }
                        )
                    }
            ) {
                androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                    val y = size.height * 0.74f
                    drawLine(Color(0x33000000), Offset(size.width * 0.08f, y), Offset(size.width * 0.92f, y), 1.5.dp.toPx())
                    (strokes + listOf(live)).forEach { points ->
                        if (points.size > 1) drawPath(smoothPath(points), Color(0xFF14213D), style = Stroke(3.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.Center) {
                TextButton(onClick = { strokes.clear() }, enabled = strokes.isNotEmpty()) { Text("Clear") }
            }
        } else {
            val doc = document
            val shown by produceState<ImageBitmap?>(null, doc, page) { value = null; value = doc?.renderPage(page, 1200)?.asImageBitmap() }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                val image = shown
                if (image == null) {
                    CircularProgressIndicator()
                } else {
                    val density = LocalDensity.current
                    val scale = minOf(constraints.maxWidth / image.width.toFloat(), constraints.maxHeight / image.height.toFloat())
                    val shownW = image.width * scale
                    val shownH = image.height * scale
                    val aspect = ink.height.toFloat() / ink.width
                    Box(Modifier.size(with(density) { shownW.toDp() }, with(density) { shownH.toDp() }).background(Color.White)) {
                        Image(image, contentDescription = "Page ${page + 1}", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                        val w = width * shownW
                        val h = w * aspect
                        val currentSize by rememberUpdatedState(Size(shownW, shownH))
                        Image(
                            ink.asImageBitmap(),
                            contentDescription = "Your signature. Drag to move it.",
                            modifier = Modifier
                                .offset { IntOffset((center.x * shownW - w / 2).roundToInt(), (center.y * shownH - h / 2).roundToInt()) }
                                .size(with(density) { w.toDp() }, with(density) { h.toDp() })
                                .border(1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(4.dp))
                                .pointerInput(Unit) {
                                    detectDragGestures { change, drag ->
                                        change.consume()
                                        center = Offset(
                                            (center.x + drag.x / currentSize.width).coerceIn(0f, 1f),
                                            (center.y + drag.y / currentSize.height).coerceIn(0f, 1f)
                                        )
                                    }
                                },
                            contentScale = ContentScale.FillBounds
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Size", style = MaterialTheme.typography.labelLarge)
                Slider(value = width, onValueChange = { width = it }, valueRange = 0.1f..0.7f, modifier = Modifier.weight(1f).padding(start = 16.dp))
            }
            val count = doc?.pageCount ?: 1
            if (count > 1) {
                Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { page-- }, enabled = page > 0) { Icon(TazIcons.ChevronLeft, contentDescription = "Previous page") }
                    Text("Page ${page + 1} of $count", style = MaterialTheme.typography.bodyMedium)
                    IconButton(onClick = { page++ }, enabled = page < count - 1) { Icon(TazIcons.ChevronRight, contentDescription = "Next page") }
                }
            }
        }
    }
    failed?.let { text ->
        AlertDialog(
            onDismissRequest = { failed = null; if (document == null) onDismiss() },
            text = { Text(text) },
            confirmButton = { TextButton(onClick = { failed = null; if (document == null) onDismiss() }) { Text("OK") } }
        )
    }
}

private fun smoothPath(points: List<Offset>): Path = Path().apply {
    moveTo(points[0].x, points[0].y)
    for (i in 1 until points.size) {
        val a = points[i - 1]
        val b = points[i]
        quadraticTo(a.x, a.y, (a.x + b.x) / 2, (a.y + b.y) / 2)
    }
    lineTo(points.last().x, points.last().y)
}

/** The strokes cut to their edges on a transparent picture, sharp enough to print. */
private fun signatureBitmap(strokes: List<List<Offset>>): Bitmap {
    val all = strokes.flatten()
    val left = all.minOf { it.x }
    val top = all.minOf { it.y }
    val w = (all.maxOf { it.x } - left).coerceAtLeast(8f)
    val h = (all.maxOf { it.y } - top).coerceAtLeast(8f)
    val scale = 1000f / maxOf(w, h)
    val pad = 16f
    val bitmap = Bitmap.createBitmap((w * scale + 2 * pad).toInt(), (h * scale + 2 * pad).toInt(), Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF14213D.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 14f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    strokes.forEach { points ->
        val path = android.graphics.Path()
        fun x(o: Offset) = (o.x - left) * scale + pad
        fun y(o: Offset) = (o.y - top) * scale + pad
        path.moveTo(x(points[0]), y(points[0]))
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            path.quadTo(x(a), y(a), (x(a) + x(b)) / 2, (y(a) + y(b)) / 2)
        }
        path.lineTo(x(points.last()), y(points.last()))
        canvas.drawPath(path, paint)
    }
    return bitmap
}

// ---------- pictures ----------

private enum class ImageMode(val label: String) { CROP("Crop"), HIDE("Hide parts") }

/** Crop, turn, or black out parts of a picture. Saved as a new copy; what is blacked out is gone from it. */
@Composable
fun ImageEditScreen(file: FileEntity, viewModel: FilesViewModel, onSaved: (FileEntity) -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var image by remember { mutableStateOf<Bitmap?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    var mode by remember { mutableStateOf(ImageMode.CROP) }
    var crop by remember { mutableStateOf(PartRect.FULL) }
    val hidden = remember { mutableStateListOf<PartRect>() }
    var drawing by remember { mutableStateOf<PartRect?>(null) }
    var turned by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    val changed = turned || hidden.isNotEmpty() || crop != PartRect.FULL

    LaunchedEffect(file.id) {
        image = withContext(Dispatchers.IO) { viewModel.resolveBlob(file)?.let { decodeImageForViewer(it, 3000) } }?.bitmap?.asAndroidBitmap()
        if (image == null) failed = "This picture couldn't be opened."
    }

    ToolFrame(
        title = "Edit picture", doneLabel = "Save copy", doneEnabled = changed && image != null, busy = busy,
        onClose = { if (changed) leaving = true else onDismiss() },
        onDone = {
            val source = image ?: return@ToolFrame
            busy = true
            scope.launch {
                val png = file.mimeType == "image/png"
                val parts = hidden.toList()
                val saved = viewModel.saveNew(baseName(file, "Image") + if (png) " (edited).png" else " (edited).jpg", file.folderId) { target ->
                    val result = ImageTools.edit(source, crop, parts)
                    target.outputStream().use { result.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 93, it) }
                }
                busy = false
                if (saved != null) onSaved(saved) else failed = "The copy couldn't be saved. Check free storage."
            }
        }
    ) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
            val current = image
            if (current == null) {
                CircularProgressIndicator()
            } else {
                val density = LocalDensity.current
                val scale = minOf(constraints.maxWidth / current.width.toFloat(), constraints.maxHeight / current.height.toFloat())
                val shown = remember(current) { current.asImageBitmap() }
                val accent = MaterialTheme.colorScheme.primary
                Box(
                    Modifier
                        .size(with(density) { (current.width * scale).toDp() }, with(density) { (current.height * scale).toDp() })
                        .pointerInput(mode, current) {
                            var start = Offset.Zero
                            var grab = -1 // 0..3 corners, 4 the whole frame
                            fun fraction(o: Offset) = Offset((o.x / size.width).coerceIn(0f, 1f), (o.y / size.height).coerceIn(0f, 1f))
                            detectDragGestures(
                                onDragStart = { at ->
                                    start = fraction(at)
                                    if (mode == ImageMode.CROP) {
                                        val corners = listOf(crop.left to crop.top, crop.right to crop.top, crop.right to crop.bottom, crop.left to crop.bottom)
                                        val distances = corners.map { (x, y) -> hypot(x * size.width - at.x, y * size.height - at.y) }
                                        val nearest = distances.indices.minBy { distances[it] }
                                        grab = when {
                                            distances[nearest] < 48.dp.toPx() -> nearest
                                            start.x in crop.left..crop.right && start.y in crop.top..crop.bottom -> 4
                                            else -> -1
                                        }
                                    }
                                },
                                onDrag = { change, drag ->
                                    change.consume()
                                    if (mode == ImageMode.HIDE) {
                                        val now = fraction(change.position)
                                        drawing = PartRect(minOf(start.x, now.x), minOf(start.y, now.y), maxOf(start.x, now.x), maxOf(start.y, now.y))
                                    } else {
                                        val dx = drag.x / size.width
                                        val dy = drag.y / size.height
                                        val c = crop
                                        val min = 0.08f
                                        crop = when (grab) {
                                            0 -> c.copy(left = (c.left + dx).coerceIn(0f, c.right - min), top = (c.top + dy).coerceIn(0f, c.bottom - min))
                                            1 -> c.copy(right = (c.right + dx).coerceIn(c.left + min, 1f), top = (c.top + dy).coerceIn(0f, c.bottom - min))
                                            2 -> c.copy(right = (c.right + dx).coerceIn(c.left + min, 1f), bottom = (c.bottom + dy).coerceIn(c.top + min, 1f))
                                            3 -> c.copy(left = (c.left + dx).coerceIn(0f, c.right - min), bottom = (c.bottom + dy).coerceIn(c.top + min, 1f))
                                            4 -> {
                                                val mx = dx.coerceIn(-c.left, 1f - c.right)
                                                val my = dy.coerceIn(-c.top, 1f - c.bottom)
                                                PartRect(c.left + mx, c.top + my, c.right + mx, c.bottom + my)
                                            }
                                            else -> c
                                        }
                                    }
                                },
                                onDragEnd = {
                                    drawing?.let { if (it.right - it.left > 0.005f && it.bottom - it.top > 0.005f) hidden += it }
                                    drawing = null
                                },
                                onDragCancel = { drawing = null }
                            )
                        }
                ) {
                    Image(shown, contentDescription = "Picture", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                        (hidden + listOfNotNull(drawing)).forEach {
                            drawRect(Color.Black, Offset(it.left * size.width, it.top * size.height), Size((it.right - it.left) * size.width, (it.bottom - it.top) * size.height))
                        }
                        val l = crop.left * size.width
                        val t = crop.top * size.height
                        val r = crop.right * size.width
                        val b = crop.bottom * size.height
                        val shade = Color.Black.copy(alpha = 0.55f)
                        drawRect(shade, Offset.Zero, Size(size.width, t))
                        drawRect(shade, Offset(0f, b), Size(size.width, size.height - b))
                        drawRect(shade, Offset(0f, t), Size(l, b - t))
                        drawRect(shade, Offset(r, t), Size(size.width - r, b - t))
                        if (mode == ImageMode.CROP) {
                            drawRect(Color.White, Offset(l, t), Size(r - l, b - t), style = Stroke(2.dp.toPx()))
                            listOf(Offset(l, t), Offset(r, t), Offset(r, b), Offset(l, b)).forEach {
                                drawCircle(Color.White, 9.dp.toPx(), it)
                                drawCircle(accent, 6.dp.toPx(), it)
                            }
                        }
                    }
                }
            }
        }
        ToolHint(if (mode == ImageMode.CROP) "Drag the corners." else "Drag over anything to cover it. It is really removed from the saved copy.")
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            ImageMode.entries.forEach { option ->
                FilterChip(selected = mode == option, onClick = { mode = option }, label = { Text(option.label) })
            }
            TextButton(onClick = {
                val current = image ?: return@TextButton
                image = current.turned(90)
                crop = crop.turnedRight()
                hidden.indices.forEach { hidden[it] = hidden[it].turnedRight() }
                turned = true
            }) { Text("Turn") }
            if (hidden.isNotEmpty()) TextButton(onClick = { hidden.removeAt(hidden.lastIndex) }) { Text("Undo") }
        }
    }
    failed?.let { text ->
        AlertDialog(
            onDismissRequest = { failed = null; if (image == null) onDismiss() },
            text = { Text(text) },
            confirmButton = { TextButton(onClick = { failed = null; if (image == null) onDismiss() }) { Text("OK") } }
        )
    }
    if (leaving) DiscardDialog(onDiscard = onDismiss, onKeep = { leaving = false })
}

/** The same part of the picture after it is turned a quarter to the right. */
internal fun PartRect.turnedRight() = PartRect(1f - bottom, left, 1f - top, right)

// ---------- ZIP ----------

/** What is inside a ZIP: take one file out, or unpack everything into a new folder. */
@Composable
fun ZipContentsDialog(file: FileEntity, viewModel: FilesViewModel, onUnpack: (List<ZipItem>) -> Unit, onDismiss: () -> Unit) {
    val items by produceState<Result<List<ZipItem>>?>(null, file.id) {
        value = withContext(Dispatchers.IO) { runCatching { ZipTools.list(viewModel.resolveBlob(file) ?: error("Missing")) } }
    }
    val list = items?.getOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Inside this ZIP") },
        text = {
            when {
                items == null -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator() }
                list == null -> Text("This archive can't be read. It may be damaged, or not a ZIP.")
                list.isEmpty() -> Text("It is empty.")
                else -> LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    items(list) { item ->
                        Row(
                            Modifier.fillMaxWidth().clickable(onClickLabel = "Take this file out") { onUnpack(listOf(item)) }.padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(item.name, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                            if (item.size >= 0) {
                                Text(formatFileSize(item.size), modifier = Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (!list.isNullOrEmpty()) TextButton(onClick = { onUnpack(list) }) { Text(if (list.size == 1) "Take out" else "Unpack all") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
