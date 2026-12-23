package com.zero7goat.taz.features.files.presentation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas as DrawCanvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.zero7goat.taz.core.scan.PageCleaner
import com.zero7goat.taz.core.scan.PageCorners
import com.zero7goat.taz.core.scan.PageFinder
import com.zero7goat.taz.core.scan.PageLook
import com.zero7goat.taz.core.scan.ScanPageImage
import com.zero7goat.taz.core.scan.ScanPdf
import com.zero7goat.taz.core.scan.ScanPoint
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Outline = Color(0xFF4C8DFF)

/** A photographed page: the photo as taken (kept only in memory) and what to make of it. */
private data class ScannedPage(
    val photo: ByteArray,
    val rotation: Int,
    val corners: PageCorners,
    val look: PageLook,
    val thumbnail: Bitmap
) {
    override fun equals(other: Any?) = this === other
    override fun hashCode() = System.identityHashCode(this)
}

/**
 * Photographs pages one after another and joins them into a PDF. The page's edges are found by
 * themselves and the page is straightened and cleaned up; tapping a page lets the user correct it.
 */
@Composable
fun DocumentScanDialog(onCaptured: (File) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pages = remember { mutableStateListOf<ScannedPage>() }
    var editing by remember { mutableStateOf<Int?>(null) }
    var look by remember { mutableStateOf(PageLook.CLEAN) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var leaving by remember { mutableStateOf(false) }
    val leave = { if (busy) Unit else if (editing != null) editing = null else if (pages.isEmpty()) onDismiss() else leaving = true }

    FullScreen(leave) {
        val open = editing?.let { pages.getOrNull(it) }
        if (open != null) {
            val index = pages.indexOf(open)
            PageEditor(
                page = open,
                position = "Page ${index + 1} of ${pages.size}",
                canMoveUp = index > 0,
                canMoveDown = index < pages.lastIndex,
                onChange = { changed ->
                    look = changed.look
                    val at = pages.indexOf(open)
                    if (at >= 0) pages[at] = changed
                },
                onMove = { by -> pages.removeAt(index); pages.add(index + by, open); editing = index + by },
                onDelete = { pages.removeAt(index); editing = null },
                onClose = { editing = null }
            )
        } else {
            ScanCamera(
                pages = pages,
                busy = busy,
                message = problem,
                onBusy = { busy = it; problem = null },
                onProblem = { problem = it; busy = false },
                onPhoto = { bytes, rotation ->
                    scope.launch {
                        try {
                            val (page, found) = withContext(Dispatchers.Default) { newPage(bytes, rotation, look) }
                            pages += page
                            // Nothing stood out as a page: the user sets the corners.
                            if (!found) editing = pages.lastIndex
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            problem = "That photo couldn't be used. Try again."
                        }
                        busy = false
                    }
                },
                onOpen = { editing = it },
                onDone = {
                    busy = true
                    problem = null
                    scope.launch {
                        try {
                            val all = pages.toList()
                            onCaptured(withContext(Dispatchers.Default) { writePdf(context, all) })
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            problem = "The PDF couldn't be made. Check the free storage and try again."
                            busy = false
                        }
                    }
                },
                onClose = leave
            )
        }
    }
    if (leaving) AlertDialog(
        onDismissRequest = { leaving = false },
        title = { Text("Discard this scan?") },
        text = { Text("The ${if (pages.size == 1) "page" else "${pages.size} pages"} you scanned will be lost.") },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Discard") } },
        dismissButton = { TextButton(onClick = { leaving = false }) { Text("Keep scanning") } }
    )
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.ScanCamera(
    pages: List<ScannedPage>,
    busy: Boolean,
    message: String?,
    onBusy: (Boolean) -> Unit,
    onProblem: (String) -> Unit,
    onPhoto: (ByteArray, Int) -> Unit,
    onOpen: (Int) -> Unit,
    onDone: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FIT_CENTER } }
    val capture = remember { ImageCapture.Builder().build() }
    val analysis = remember { ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build() }
    var live by remember { mutableStateOf<LivePage?>(null) }
    DisposableEffect(Unit) {
        val worker = Executors.newSingleThreadExecutor()
        val main = ContextCompat.getMainExecutor(context)
        var last = 0L
        analysis.setAnalyzer(worker) { image ->
            try {
                val now = System.currentTimeMillis()
                if (now - last > 180) { // a few looks a second are enough, and keep the phone cool
                    last = now
                    val found = runCatching { findLive(image) }.getOrNull()
                    main.execute { live = found }
                }
            } finally {
                image.close()
            }
        }
        onDispose {
            analysis.clearAnalyzer()
            worker.shutdown()
        }
    }
    AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
    BindCamera(previewView, capture, analysis)
    live?.let { page ->
        DrawCanvas(Modifier.fillMaxSize()) {
            val scale = min(size.width / page.width, size.height / page.height)
            val shown = Size(page.width * scale, page.height * scale)
            val origin = Offset((size.width - shown.width) / 2, (size.height - shown.height) / 2)
            val path = outline(page.corners, origin, shown)
            drawPath(path, Outline.copy(alpha = 0.18f))
            drawPath(path, Outline, style = Stroke(3.dp.toPx()))
        }
    }
    CloseButton(onClose)
    Column(
        Modifier.align(Alignment.BottomCenter).systemBarsPadding().padding(bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (pages.isNotEmpty()) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                pages.forEachIndexed { index, page ->
                    Image(
                        page.thumbnail.asImageBitmap(),
                        contentDescription = "Page ${index + 1}, tap to edit",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(width = 48.dp, height = 64.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .border(1.5.dp, Color.White, RoundedCornerShape(6.dp))
                            .clickable(enabled = !busy) { onOpen(index) }
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        Text(
            message ?: when {
                busy -> "Working..."
                pages.isNotEmpty() -> "Tap a page to change it"
                live != null -> "Page found. Take the picture"
                else -> "Point the camera at the page"
            },
            modifier = Modifier.background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 6.dp),
            color = Color.White,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            Spacer(Modifier.size(88.dp))
            Box(Modifier.semantics { contentDescription = "Take picture" }) {
                ShutterButton(enabled = !busy) {
                    onBusy(true)
                    capture.takePicture(ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageCapturedCallback() {
                        override fun onCaptureSuccess(image: ImageProxy) {
                            val bytes = runCatching { image.planes[0].buffer.let { b -> ByteArray(b.remaining()).also { b.get(it) } } }.getOrNull()
                            val rotation = image.imageInfo.rotationDegrees
                            image.close()
                            if (bytes == null) onProblem("That photo couldn't be used. Try again.") else onPhoto(bytes, rotation)
                        }

                        override fun onError(exception: ImageCaptureException) = onProblem("The camera couldn't take the picture. Try again.")
                    })
                }
            }
            Box(Modifier.size(width = 88.dp, height = 44.dp)) {
                if (pages.isNotEmpty()) Button(enabled = !busy, onClick = onDone, modifier = Modifier.fillMaxSize()) { Text("Done") }
            }
        }
    }
}

/** One page: how it will look, its corners, its place in the document. */
@Composable
private fun PageEditor(
    page: ScannedPage,
    position: String,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onChange: (ScannedPage) -> Unit,
    onMove: (Int) -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit
) {
    val scope = rememberCoroutineScope()
    // The photo, big enough to judge on screen.
    val photo by produceState<Bitmap?>(null, page.photo) {
        value = withContext(Dispatchers.Default) { runCatching { decodeUpright(page.photo, page.rotation, 1400) }.getOrNull() }
    }
    var corners by remember(page.photo) { mutableStateOf(page.corners) }
    // A page whose edges weren't found opens on its corners.
    var setting by remember(page.photo) { mutableStateOf(page.corners == PageCorners.GUESS) }
    var working by remember { mutableStateOf(false) }

    fun apply(next: ScannedPage) {
        if (working) return
        working = true
        scope.launch {
            val shown = withContext(Dispatchers.Default) { runCatching { next.copy(thumbnail = thumbnail(next)) }.getOrNull() }
            working = false
            if (shown != null) onChange(shown)
        }
    }

    Column(Modifier.fillMaxSize().systemBarsPadding().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(if (setting) "Drag the corners onto the page" else position, color = Color.White, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(12.dp))
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val source = photo
            if (source == null) {
                CircularProgressIndicator()
            } else if (setting) {
                CornerSetter(source, corners) { corners = it }
            } else {
                val result by produceState<Bitmap?>(null, source, page.corners, page.look) {
                    value = withContext(Dispatchers.Default) { runCatching { finish(source, page.corners, page.look, 1400) }.getOrNull() }
                }
                val done = result
                if (done == null) CircularProgressIndicator()
                else Image(done.asImageBitmap(), contentDescription = position, modifier = Modifier.fillMaxSize().padding(bottom = 4.dp))
            }
        }
        Spacer(Modifier.height(12.dp))
        if (setting) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                WhiteButton("Whole photo", true) { corners = PageCorners.WHOLE }
                Button(enabled = corners.isUsable && !working, onClick = {
                    setting = false
                    if (corners != page.corners) apply(page.copy(corners = corners))
                }) { Text("Use these corners") }
            }
        } else {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PageLook.entries.forEach { choice ->
                    FilterChip(
                        selected = page.look == choice,
                        onClick = { if (choice != page.look) apply(page.copy(look = choice)) },
                        label = { Text(choice.label, color = if (page.look == choice) Color.Unspecified else Color.White) }
                    )
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                WhiteButton("Corners", !working) { corners = page.corners; setting = true }
                if (canMoveUp || canMoveDown) {
                    WhiteButton("Move up", canMoveUp && !working) { onMove(-1) }
                    WhiteButton("Move down", canMoveDown && !working) { onMove(1) }
                }
                WhiteButton("Delete", !working, onDelete)
            }
            Button(enabled = !working, onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("Done") }
        }
    }
}

@Composable
private fun WhiteButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled) { Text(label, color = Color.White.copy(alpha = if (enabled) 1f else 0.4f)) }
}

@Composable
private fun CornerSetter(photo: Bitmap, corners: PageCorners, onChange: (PageCorners) -> Unit) {
    val current by rememberUpdatedState(corners)
    val change by rememberUpdatedState(onChange)
    Box(
        Modifier
            .aspectRatio(photo.width.toFloat() / photo.height)
            .pointerInput(photo) {
                var held = -1
                detectDragGestures(
                    onDragStart = { at ->
                        // The nearest corner follows the finger, wherever the drag starts.
                        held = current.points.indices.minBy { hypot(current.points[it].x * size.width - at.x, current.points[it].y * size.height - at.y) }
                    },
                    onDrag = { input, by ->
                        input.consume()
                        if (held >= 0) {
                            val p = current.points[held]
                            change(current.moved(held, ScanPoint(p.x + by.x / size.width, p.y + by.y / size.height)))
                        }
                    }
                )
            }
    ) {
        Image(photo.asImageBitmap(), contentDescription = "Photo of the page", modifier = Modifier.fillMaxSize())
        DrawCanvas(Modifier.fillMaxSize()) {
            val color = if (corners.isUsable) Outline else Color(0xFFE53935)
            drawPath(outline(corners, Offset.Zero, size), color, style = Stroke(2.5.dp.toPx()))
            corners.points.forEach { p ->
                val at = Offset(p.x * size.width, p.y * size.height)
                drawCircle(Color.White, 12.dp.toPx(), at)
                drawCircle(color, 9.dp.toPx(), at)
            }
        }
    }
}

private fun outline(corners: PageCorners, origin: Offset, size: Size) = Path().apply {
    corners.points.forEachIndexed { i, p ->
        val x = origin.x + p.x * size.width
        val y = origin.y + p.y * size.height
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

// ---------- pictures ----------

/** A page seen by the camera, and the shape of the upright camera picture it was seen in. */
private class LivePage(val corners: PageCorners, val width: Int, val height: Int)

/** Looks for a page on a camera frame. The frame stays in memory and is dropped at once. */
private fun findLive(image: ImageProxy): LivePage? {
    val plane = image.planes[0]
    val buffer = plane.buffer
    val turned = image.imageInfo.rotationDegrees
    val sideways = turned == 90 || turned == 270
    val upW = if (sideways) image.height else image.width
    val upH = if (sideways) image.width else image.height
    val scale = max(upW, upH).toFloat() / PageFinder.WORK_SIZE
    val w = (upW / scale).toInt()
    val h = (upH / scale).toInt()
    val gray = IntArray(w * h) { i ->
        val x = ((i % w + 0.5f) * upW / w).toInt()
        val y = ((i / w + 0.5f) * upH / h).toInt()
        val (sx, sy) = when (turned) {
            90 -> y to image.height - 1 - x
            180 -> image.width - 1 - x to image.height - 1 - y
            270 -> image.width - 1 - y to x
            else -> x to y
        }
        buffer.get(sy * plane.rowStride + sx * plane.pixelStride).toInt() and 0xFF
    }
    return PageFinder.find(gray, w, h)?.let { LivePage(it, upW, upH) }
}

/** The page on a fresh photo, and whether its edges were found. */
private fun newPage(photo: ByteArray, rotation: Int, look: PageLook): Pair<ScannedPage, Boolean> {
    val small = decodeUpright(photo, rotation, 1000)
    val found = findPage(small)
    val corners = found ?: PageCorners.GUESS
    val thumbnail = finish(small, corners, look, 240)
    return ScannedPage(photo, rotation, corners, look, thumbnail) to (found != null)
}

private fun thumbnail(page: ScannedPage): Bitmap = finish(decodeUpright(page.photo, page.rotation, 1000), page.corners, page.look, 240)

private fun findPage(photo: Bitmap): PageCorners? {
    val scale = PageFinder.WORK_SIZE.toFloat() / max(photo.width, photo.height)
    val small = Bitmap.createScaledBitmap(photo, max(1, (photo.width * scale).roundToInt()), max(1, (photo.height * scale).roundToInt()), true)
    val pixels = IntArray(small.width * small.height)
    small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
    val gray = IntArray(pixels.size) { ((pixels[it] shr 16 and 0xFF) * 30 + (pixels[it] shr 8 and 0xFF) * 59 + (pixels[it] and 0xFF) * 11) / 100 }
    return PageFinder.find(gray, small.width, small.height)
}

/** The photo the right way up, its longest side at least [wanted] pixels when it has them. */
private fun decodeUpright(photo: ByteArray, rotation: Int, wanted: Int): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(photo, 0, photo.size, bounds)
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= wanted) sample *= 2
    val raw = BitmapFactory.decodeByteArray(photo, 0, photo.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: error("Unreadable")
    if (rotation == 0) return raw
    return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { postRotate(rotation.toFloat()) }, true)
}

/** Straightens the page inside [corners] and cleans it up; the longest side is at most [limit]. */
private fun finish(photo: Bitmap, corners: PageCorners, look: PageLook, limit: Int): Bitmap {
    val p = corners.points.map { it.x * photo.width to it.y * photo.height }
    fun side(a: Int, b: Int) = hypot(p[a].first - p[b].first, p[a].second - p[b].second)
    val wide = max(side(0, 1), side(3, 2))
    val high = max(side(0, 3), side(1, 2))
    val scale = min(1f, limit / max(wide, high))
    val w = (wide * scale).roundToInt().coerceAtLeast(8)
    val h = (high * scale).roundToInt().coerceAtLeast(8)
    val from = p.flatMap { listOf(it.first, it.second) }.toFloatArray()
    val to = floatArrayOf(0f, 0f, w.toFloat(), 0f, w.toFloat(), h.toFloat(), 0f, h.toFloat())
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val matrix = Matrix()
    if (!matrix.setPolyToPoly(from, 0, to, 0, 4)) error("Corners can't be straightened")
    Canvas(out).drawBitmap(photo, matrix, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    val pixels = IntArray(w * h)
    out.getPixels(pixels, 0, w, 0, 0, w, h)
    PageCleaner.apply(pixels, w, h, look)
    out.setPixels(pixels, 0, w, 0, 0, w, h)
    return out
}

private fun writePdf(context: Context, pages: List<ScannedPage>): File {
    val file = captureFile(context, "Scan", "pdf")
    try {
        file.outputStream().buffered().use { out ->
            ScanPdf.write(out, pages.size) { index ->
                val page = pages[index]
                val photo = decodeUpright(page.photo, page.rotation, 2400)
                val done = finish(photo, page.corners, page.look, 2200)
                if (done !== photo) photo.recycle()
                val jpeg = ByteArrayOutputStream().also { done.compress(Bitmap.CompressFormat.JPEG, 82, it) }.toByteArray()
                ScanPageImage(jpeg, done.width, done.height).also { done.recycle() }
            }
        }
    } catch (e: Throwable) {
        file.delete()
        throw e
    }
    return file
}
