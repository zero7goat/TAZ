package com.zero7goat.taz.features.notes.presentation

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.zero7goat.taz.features.notes.domain.ShapeRecognizer
import com.zero7goat.taz.features.notes.domain.SketchLines
import com.zero7goat.taz.features.notes.domain.Sketches
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * The drawing surface of the sketch editor: a plain View, so it gets every touch sample (including
 * the ones Android batches between frames) with as little delay as possible.
 *
 * Finished strokes live in [layer], a transparent bitmap with only the ink; the stroke being drawn
 * is a path drawn on top each frame, so drawing never redraws old strokes. Strokes are smoothed
 * with curves through the midpoints of the touch samples.
 *
 * - Two fingers zoom and move the page. Once a stylus is used, single finger touches are ignored
 *   (resting a palm doesn't draw), and the stylus eraser end or button erases.
 * - Lines and arrows are dragged out; text is placed with a tap and moved like any stroke.
 * - Holding still at the end of a stroke turns it into a clean line, circle, ellipse or rectangle.
 * - The highlighter goes under the ink, so it never covers writing.
 * - A paper sketch grows when you write near its bottom. On a photo, the page is the photo.
 */
@SuppressLint("ViewConstructor")
class SketchView(context: Context) : View(context) {

    enum class Tool { PEN, MARKER, HIGHLIGHTER, ERASER, LINE, ARROW, TEXT, MOVE }

    /** A finished stroke. For typed text, [text] is set, [points] is its top left and [width] its size. */
    private class Stroke(val tool: Tool, val color: Int, val width: Float, val points: FloatArray, val smooth: Boolean, val text: String? = null)

    /** One step that can be undone. */
    private sealed interface Edit {
        class Add(val stroke: Stroke) : Edit
        class Replace(val index: Int, val old: Stroke, val new: Stroke) : Edit
        class Remove(val index: Int, val stroke: Stroke) : Edit
    }

    var paper: Sketches.Paper = Sketches.Paper.PLAIN
        set(value) { field = value; invalidate() }
    var tool: Tool = Tool.PEN
        set(value) {
            if (field == value) return
            field = value
            if (value != Tool.MOVE) select(-1)
        }
    var inkColor: Int = Color.BLACK
    /** 0, 1 or 2: thin, medium, thick. */
    var sizeLevel: Int = 1

    /** Called after every change to what can be undone or redone, and when the ink changes. */
    var onHistoryChanged: (() -> Unit)? = null
    /** Called with the zoom (1 = the page fits) whenever it changes. */
    var onZoomChanged: ((Float) -> Unit)? = null

    /** Called when the text tool taps the page: with the text already there, or null for new text. */
    var onTextTap: ((String?) -> Unit)? = null
    /** Called when something is picked with the move tool, or let go. */
    var onSelectionChanged: ((Boolean) -> Unit)? = null

    /** The page's height in sketch pixels; its width is always [Sketches.WIDTH]. */
    var sheetHeight: Int = Sketches.HEIGHT
        private set
    private var layer: Bitmap = Bitmap.createBitmap(Sketches.WIDTH, sheetHeight, Bitmap.Config.ARGB_8888)
    private var layerCanvas = Canvas(layer)
    private var base: Bitmap? = null
    /** The photo being drawn on, or null for paper. */
    private var photo: Bitmap? = null

    private val strokes = ArrayList<Stroke>()
    private val edits = ArrayList<Edit>()
    private val undone = ArrayList<Edit>()

    // Text tool: where the page was tapped, and the text being changed (-1: a new one).
    private var textX = 0f
    private var textY = 0f
    private var textIndex = -1

    // Move tool: the picked stroke, and while it is dragged or resized, how it looks right now.
    private var selected = -1
    private var moving: Stroke? = null
    private var resizing = false
    private var fromX = 0f
    private var fromY = 0f

    // The stroke being drawn, in sketch coordinates.
    private var points = FloatArray(512)
    private var count = 0
    private val livePath = Path()
    private var liveTool = Tool.PEN
    private var drawing = false
    private var snapped = false
    private var stylusSeen = false

    // Holding still: where the pen rested, to snap the stroke into a shape.
    private var restX = 0f
    private var restY = 0f
    private val snapCheck = Runnable { trySnap() }

    // View transform: screen = sketch * scale + (tx, ty).
    private var fitScale = 1f
    private var scale = 1f
    private var tx = 0f
    private var ty = 0f
    private var laidOut = false

    // Two-finger gesture.
    private var gesturing = false
    private var lastFocusX = 0f
    private var lastFocusY = 0f
    private var lastSpan = 0f

    private val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val underPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OVER)
    }
    private val clearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    }
    private val paperPaint = Paint().apply { color = Color.WHITE }
    private val photoPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val patternPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x1F2B4A73; strokeWidth = 2f }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x402B4A73 }
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x14000000; style = Paint.Style.STROKE; strokeWidth = 2f }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val selectPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SELECT_COLOR; style = Paint.Style.STROKE }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SELECT_COLOR }

    val canUndo: Boolean get() = edits.isNotEmpty()
    val canRedo: Boolean get() = undone.isNotEmpty()
    /** True once anything was drawn or erased in this session. */
    val hasChanges: Boolean get() = edits.isNotEmpty()
    val zoom: Float get() = if (fitScale == 0f) 1f else scale / fitScale

    init {
        isFocusable = true
        // Hardware layers keep the eraser's "clear" inside the ink, never through the paper.
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    /**
     * Sets the page: an earlier sketch's ink ([ink], whose height becomes the page height) and,
     * when drawing on a photo, the [background] photo (the page then has [photoHeight]).
     */
    fun setPage(ink: Bitmap?, background: Bitmap?, photoHeight: Int?) {
        base = ink
        photo = background
        val height = when {
            photoHeight != null -> photoHeight
            ink != null -> (Sketches.WIDTH.toLong() * ink.height / ink.width.coerceAtLeast(1)).toInt()
            else -> Sketches.HEIGHT
        }.coerceIn(Sketches.WIDTH / 4, Sketches.MAX_HEIGHT)
        resizeSheet(height)
        if (laidOut) fitToView()
        invalidate()
    }

    fun undo() {
        if (edits.isEmpty()) return
        select(-1)
        val edit = edits.removeAt(edits.lastIndex)
        when (edit) {
            is Edit.Add -> strokes.removeAt(strokes.lastIndex)
            is Edit.Replace -> strokes[edit.index] = edit.old
            is Edit.Remove -> strokes.add(edit.index, edit.stroke)
        }
        undone.add(edit)
        rebuildLayer()
        invalidate()
        onHistoryChanged?.invoke()
    }

    fun redo() {
        if (undone.isEmpty()) return
        select(-1)
        apply(undone.removeAt(undone.lastIndex))
    }

    /** Makes a new change, which ends any chance to redo. */
    private fun commit(edit: Edit) {
        undone.clear()
        apply(edit)
    }

    private fun apply(edit: Edit) {
        when (edit) {
            is Edit.Add -> strokes.add(edit.stroke)
            is Edit.Replace -> strokes[edit.index] = edit.new
            is Edit.Remove -> strokes.removeAt(edit.index)
        }
        edits.add(edit)
        // A new stroke goes on top of what is there; anything else needs the page drawn again.
        if (edit is Edit.Add) drawStroke(layerCanvas, edit.stroke) else rebuildLayer()
        invalidate()
        onHistoryChanged?.invoke()
    }

    // ---------- text ----------

    /** Puts [text] where the page was tapped, or changes the tapped text. Empty text removes it. */
    fun placeText(text: String) {
        val clean = text.trimEnd()
        val old = strokes.getOrNull(textIndex)
        when {
            old != null && clean.isEmpty() -> commit(Edit.Remove(textIndex, old))
            old != null && clean == old.text && inkColor == old.color -> Unit
            old != null -> commit(Edit.Replace(textIndex, old, fitted(Stroke(Tool.TEXT, inkColor, old.width, old.points, false, clean))))
            clean.isNotEmpty() -> commit(Edit.Add(fitted(Stroke(Tool.TEXT, inkColor, TEXT_SIZES[sizeLevel.coerceIn(0, 2)], floatArrayOf(textX, textY - TEXT_SIZES[sizeLevel.coerceIn(0, 2)] / 2), false, clean))))
        }
        textIndex = -1
    }

    /** Text that would run off the page starts further left, and gets smaller if it still doesn't fit. */
    private fun fitted(stroke: Stroke): Stroke {
        val room = Sketches.WIDTH - 2 * TEXT_MARGIN
        val wide = boundsOf(stroke).width()
        val size = if (wide > room) stroke.width * room / wide else stroke.width
        val x = stroke.points[0].coerceIn(TEXT_MARGIN, max(TEXT_MARGIN, Sketches.WIDTH - TEXT_MARGIN - min(wide, room)))
        val y = stroke.points[1].coerceIn(0f, max(0f, sheetHeight - size * 1.3f))
        return Stroke(stroke.tool, stroke.color, size, floatArrayOf(x, y), false, stroke.text)
    }

    // ---------- moving ----------

    fun deleteSelected() {
        val stroke = strokes.getOrNull(selected) ?: return
        val index = selected
        select(-1)
        commit(Edit.Remove(index, stroke))
    }

    private fun select(index: Int) {
        moving = null
        resizing = false
        if (selected == index) return
        selected = index
        invalidate()
        onSelectionChanged?.invoke(index >= 0)
    }

    private fun boundsOf(stroke: Stroke): RectF {
        val p = stroke.points
        if (stroke.text != null) {
            textPaint.textSize = stroke.width
            val lines = stroke.text.split('\n')
            return RectF(p[0], p[1], p[0] + lines.maxOf { textPaint.measureText(it) }, p[1] + lines.size * stroke.width * LINE_HEIGHT)
        }
        val box = RectF(p[0], p[1], p[0], p[1])
        for (i in 1 until p.size / 2) box.union(p[i * 2], p[i * 2 + 1])
        box.inset(-stroke.width / 2, -stroke.width / 2)
        return box
    }

    /** The topmost stroke at ([x], [y]) that can still be seen there, or -1. */
    private fun strokeAt(x: Float, y: Float, textOnly: Boolean = false): Int {
        val reach = 18f * resources.displayMetrics.density / scale
        for (i in strokes.lastIndex downTo 0) {
            val stroke = strokes[i]
            if (stroke.tool == Tool.ERASER || (textOnly && stroke.text == null)) continue
            val box = boundsOf(stroke).apply { inset(-reach, -reach) }
            if (!box.contains(x, y)) continue
            if (stroke.text != null) return i
            val p = stroke.points
            val near = reach + stroke.width / 2
            val hit = if (p.size == 2) true else (1 until p.size / 2).any { k ->
                distanceToSegment(x, y, p[k * 2 - 2], p[k * 2 - 1], p[k * 2], p[k * 2 + 1]) <= near
            }
            if (hit && hasInk(x, y, near)) return i
        }
        return -1
    }

    private fun distanceToSegment(x: Float, y: Float, x1: Float, y1: Float, x2: Float, y2: Float): Float {
        val dx = x2 - x1
        val dy = y2 - y1
        val length = dx * dx + dy * dy
        val t = if (length == 0f) 0f else (((x - x1) * dx + (y - y1) * dy) / length).coerceIn(0f, 1f)
        return hypot(x - x1 - t * dx, y - y1 - t * dy)
    }

    /** False where everything was erased, so a stroke that is gone can't be picked. */
    private fun hasInk(x: Float, y: Float, reach: Float): Boolean {
        val left = (x - reach).toInt().coerceIn(0, layer.width - 1)
        val top = (y - reach).toInt().coerceIn(0, layer.height - 1)
        val w = (reach * 2).toInt().coerceIn(1, layer.width - left)
        val h = (reach * 2).toInt().coerceIn(1, layer.height - top)
        val pixels = IntArray(w * h)
        layer.getPixels(pixels, 0, w, left, top, w, h)
        return pixels.any { (it ushr 24) != 0 }
    }

    /** Touches of the text and move tools. */
    private fun handlePick(event: MotionEvent) {
        val x = toSheetX(event.x)
        val y = toSheetY(event.y)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                fromX = x
                fromY = y
                if (tool == Tool.TEXT) return
                val box = strokes.getOrNull(selected)?.let(::boundsOf)
                resizing = box != null && hypot(x - box.right, y - box.bottom) < HANDLE_REACH * resources.displayMetrics.density / scale
                if (!resizing && (box == null || !box.contains(x, y))) select(strokeAt(x, y))
            }
            MotionEvent.ACTION_MOVE -> {
                val old = strokes.getOrNull(selected) ?: return
                if (tool == Tool.TEXT) return
                val slop = 6f * resources.displayMetrics.density / scale
                val first = moving == null
                if (first && hypot(x - fromX, y - fromY) < slop) return
                moving = if (resizing) resized(old, x, y) else moved(old, x - fromX, y - fromY)
                // The page without the stroke, which is drawn on top while it moves.
                if (first) rebuildLayer(skip = selected)
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                if (tool == Tool.TEXT) {
                    val far = hypot(x - fromX, y - fromY) > 16f * resources.displayMetrics.density / scale
                    if (far || x !in 0f..Sketches.WIDTH.toFloat() || y !in 0f..sheetHeight.toFloat()) return
                    textX = x
                    textY = y
                    textIndex = strokeAt(x, y, textOnly = true)
                    onTextTap?.invoke(strokes.getOrNull(textIndex)?.text)
                    return
                }
                val now = moving ?: return
                moving = null
                commit(Edit.Replace(selected, strokes[selected], now))
            }
            MotionEvent.ACTION_CANCEL -> cancelMove()
        }
    }

    private fun cancelMove() {
        if (moving == null) return
        moving = null
        rebuildLayer()
        invalidate()
    }

    private fun moved(stroke: Stroke, dx: Float, dy: Float): Stroke {
        // Some of it always stays on the page.
        val box = boundsOf(stroke)
        val keep = 40f
        val mx = dx.coerceIn(keep - box.right, max(keep - box.right, Sketches.WIDTH - keep - box.left))
        val my = dy.coerceIn(keep - box.bottom, max(keep - box.bottom, sheetHeight - keep - box.top))
        return Stroke(stroke.tool, stroke.color, stroke.width, FloatArray(stroke.points.size) { stroke.points[it] + if (it % 2 == 0) mx else my }, stroke.smooth, stroke.text)
    }

    private fun resized(stroke: Stroke, x: Float, y: Float): Stroke {
        val box = boundsOf(stroke)
        val before = hypot(box.width(), box.height()).coerceAtLeast(1f)
        val factor = (hypot(max(0f, x - box.left), max(0f, y - box.top)) / before).coerceIn(MIN_SIZE / before, 12f)
        val points = if (stroke.text != null) stroke.points else FloatArray(stroke.points.size) {
            val origin = if (it % 2 == 0) box.left else box.top
            origin + (stroke.points[it] - origin) * factor
        }
        return Stroke(stroke.tool, stroke.color, (stroke.width * factor).coerceIn(2f, 600f), points, stroke.smooth, stroke.text)
    }

    /** Back to the whole page width, at the top. */
    fun resetZoom() {
        fitToView()
        invalidate()
    }

    /** The finished ink, or null if the page is empty. A copy: the view can keep being used. */
    fun exportInk(): Bitmap? {
        val copy = layer.copy(Bitmap.Config.ARGB_8888, false)
        return if (isBlank(copy)) null else copy
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        laidOut = true
        fitToView()
    }

    private fun fitToView() {
        val pad = 12f * resources.displayMetrics.density
        val availableW = width - 2 * pad
        val availableH = height - 2 * pad
        if (availableW <= 0 || availableH <= 0) return
        // Fit the width, and a first page's height; taller pages scroll with two fingers.
        val visibleHeight = if (photo != null) sheetHeight else min(sheetHeight, Sketches.HEIGHT)
        fitScale = min(availableW / Sketches.WIDTH, availableH / visibleHeight)
        scale = fitScale
        tx = (width - Sketches.WIDTH * scale) / 2f
        val sheetH = sheetHeight * scale
        ty = if (sheetH < height) (height - sheetH) / 2f else pad
        onZoomChanged?.invoke(1f)
    }

    override fun onDraw(canvas: Canvas) {
        val w = Sketches.WIDTH.toFloat()
        val h = sheetHeight.toFloat()
        canvas.save()
        canvas.translate(tx, ty)
        canvas.scale(scale, scale)
        val p = photo
        if (p != null) {
            canvas.drawBitmap(p, null, RectF(0f, 0f, w, h), photoPaint)
        } else {
            canvas.drawRect(0f, 0f, w, h, paperPaint)
            drawPaperPattern(canvas, h)
        }
        canvas.drawRect(0f, 0f, w, h, edgePaint)
        // The ink and the live stroke share one offscreen layer, so erasing clears only ink.
        val saved = canvas.saveLayer(0f, 0f, w, h, null)
        canvas.drawBitmap(layer, 0f, 0f, null)
        moving?.let { drawStroke(canvas, it) }
        if (drawing && count > 0) {
            val paint = paintFor(liveTool, inkColor, widthFor(liveTool))
            canvas.drawPath(livePath, paint)
            // The tail from the last curve to the pen, so the ink never lags behind it.
            if (!snapped) {
                if (count >= 2) {
                    val lastMidX = (points[(count - 2) * 2] + points[(count - 1) * 2]) / 2f
                    val lastMidY = (points[(count - 2) * 2 + 1] + points[(count - 1) * 2 + 1]) / 2f
                    canvas.drawLine(lastMidX, lastMidY, points[(count - 1) * 2], points[(count - 1) * 2 + 1], paint)
                } else {
                    canvas.drawPoint(points[0], points[1], paint)
                }
            }
        }
        canvas.restoreToCount(saved)
        (moving ?: strokes.getOrNull(selected))?.let { drawSelection(canvas, boundsOf(it)) }
        canvas.restore()
    }

    private fun drawSelection(canvas: Canvas, box: RectF) {
        val density = resources.displayMetrics.density / scale
        selectPaint.strokeWidth = 1.5f * density
        selectPaint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(6f * density, 4f * density), 0f)
        canvas.drawRect(box, selectPaint)
        canvas.drawCircle(box.right, box.bottom, 9f * density, paperPaint)
        canvas.drawCircle(box.right, box.bottom, 7f * density, handlePaint)
    }

    private fun drawPaperPattern(canvas: Canvas, h: Float) {
        val s = Sketches.PAPER_SPACING
        val w = Sketches.WIDTH.toFloat()
        when (paper) {
            Sketches.Paper.PLAIN -> Unit
            Sketches.Paper.LINES -> {
                var y = s * 2
                while (y < h) { canvas.drawLine(0f, y, w, y, patternPaint); y += s }
            }
            Sketches.Paper.GRID -> {
                var x = s
                while (x < w) { canvas.drawLine(x, 0f, x, h, patternPaint); x += s }
                var y = s
                while (y < h) { canvas.drawLine(0f, y, w, y, patternPaint); y += s }
            }
            Sketches.Paper.DOTS -> {
                var y = s
                while (y < h) {
                    var x = s
                    while (x < w) { canvas.drawCircle(x, y, 3f, dotPaint); x += s }
                    y += s
                }
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val type = event.getToolType(0)
        val isPen = type == MotionEvent.TOOL_TYPE_STYLUS || type == MotionEvent.TOOL_TYPE_ERASER
        if (isPen) stylusSeen = true

        // Two fingers: zoom and move, never draw.
        if (event.pointerCount >= 2 && !isPen) {
            handleGesture(event)
            return true
        }
        if (gesturing) {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) gesturing = false
            return true
        }
        // Palm rejection: with a stylus around, a single finger doesn't draw.
        if (stylusSeen && type == MotionEvent.TOOL_TYPE_FINGER) {
            if (drawing) cancelStroke()
            return true
        }
        val penErases = type == MotionEvent.TOOL_TYPE_ERASER || (event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0
        if ((tool == Tool.TEXT || tool == Tool.MOVE) && !drawing && !penErases) {
            handlePick(event)
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                requestUnbufferedDispatch(event)
                parent?.requestDisallowInterceptTouchEvent(true)
                startStroke(if (penErases) Tool.ERASER else tool, toSheetX(event.x), toSheetY(event.y))
            }
            MotionEvent.ACTION_MOVE -> {
                if (drawing && (liveTool == Tool.LINE || liveTool == Tool.ARROW)) {
                    stretchTo(toSheetX(event.x), toSheetY(event.y))
                    return true
                }
                if (!drawing || snapped) return true
                for (h in 0 until event.historySize) {
                    addPoint(toSheetX(event.getHistoricalX(0, h)), toSheetY(event.getHistoricalY(0, h)))
                }
                val x = toSheetX(event.x)
                val y = toSheetY(event.y)
                addPoint(x, y)
                watchForRest(x, y)
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                if (drawing) {
                    if (!snapped) addPoint(toSheetX(event.x), toSheetY(event.y))
                    finishStroke()
                }
            }
            MotionEvent.ACTION_CANCEL -> if (drawing) cancelStroke()
        }
        return true
    }

    private fun handleGesture(event: MotionEvent) {
        if (drawing) cancelStroke()
        cancelMove()
        // Focus and spread of the fingers still down.
        val skip = if (event.actionMasked == MotionEvent.ACTION_POINTER_UP) event.actionIndex else -1
        var sumX = 0f
        var sumY = 0f
        var n = 0
        for (i in 0 until event.pointerCount) {
            if (i == skip) continue
            sumX += event.getX(i); sumY += event.getY(i); n++
        }
        if (n == 0) return
        val fx = sumX / n
        val fy = sumY / n
        var spread = 0f
        for (i in 0 until event.pointerCount) {
            if (i == skip) continue
            spread += hypot(event.getX(i) - fx, event.getY(i) - fy)
        }
        spread /= n

        when (event.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> {
                gesturing = true
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> if (gesturing) {
                val factor = if (lastSpan > 10f && spread > 10f) spread / lastSpan else 1f
                val minScale = min(fitScale, (height - 24f * resources.displayMetrics.density) / sheetHeight)
                val newScale = (scale * factor).coerceIn(minScale, fitScale * 6f)
                val applied = newScale / scale
                // Keep the point under the fingers in place while zooming, then follow the move.
                tx = fx - (lastFocusX - tx) * applied
                ty = fy - (lastFocusY - ty) * applied
                scale = newScale
                clampPan()
                onZoomChanged?.invoke(zoom)
                invalidate()
            }
        }
        lastFocusX = fx
        lastFocusY = fy
        lastSpan = spread
    }

    /** Keeps at least part of the page on screen. */
    private fun clampPan() {
        val sheetW = Sketches.WIDTH * scale
        val sheetH = sheetHeight * scale
        val margin = 48f * resources.displayMetrics.density
        tx = if (sheetW <= width) (width - sheetW) / 2f else tx.coerceIn(width - sheetW - margin, margin)
        ty = if (sheetH <= height) ty.coerceIn(0f, height - sheetH) else ty.coerceIn(height - sheetH - margin, margin)
    }

    private fun toSheetX(x: Float) = (x - tx) / scale
    private fun toSheetY(y: Float) = (y - ty) / scale

    private fun startStroke(strokeTool: Tool, x: Float, y: Float) {
        liveTool = strokeTool
        drawing = true
        snapped = false
        count = 0
        livePath.reset()
        livePath.moveTo(x, y)
        appendRaw(x, y)
        restX = x
        restY = y
        invalidate()
    }

    /** Restarts the "held still" timer whenever the pen really moves. */
    private fun watchForRest(x: Float, y: Float) {
        if (liveTool == Tool.ERASER) return
        val still = 10f / scale.coerceAtLeast(0.1f)
        if (hypot(x - restX, y - restY) > still) {
            restX = x
            restY = y
            removeCallbacks(snapCheck)
            postDelayed(snapCheck, SNAP_HOLD_MS)
        }
    }

    private fun trySnap() {
        if (!drawing || snapped || liveTool == Tool.ERASER) return
        val shape = ShapeRecognizer.recognize(points, count) ?: return
        val p = shape.points
        count = 0
        for (i in 0 until p.size / 2) appendRaw(p[i * 2], p[i * 2 + 1])
        livePath.reset()
        livePath.moveTo(p[0], p[1])
        for (i in 1 until p.size / 2) livePath.lineTo(p[i * 2], p[i * 2 + 1])
        snapped = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        invalidate()
    }

    private fun addPoint(x: Float, y: Float) {
        if (count > 0) {
            val px = points[(count - 1) * 2]
            val py = points[(count - 1) * 2 + 1]
            // Samples closer than half a sketch pixel add nothing but work.
            if ((x - px) * (x - px) + (y - py) * (y - py) < 0.25f) return
            if (count >= 2) {
                // Curve from the previous midpoint through the last sample to the new midpoint.
                livePath.quadTo(px, py, (px + x) / 2f, (py + y) / 2f)
            } else {
                livePath.lineTo((px + x) / 2f, (py + y) / 2f)
            }
        }
        appendRaw(x, y)
    }

    private fun appendRaw(x: Float, y: Float) {
        if ((count + 1) * 2 > points.size) points = points.copyOf(points.size * 2)
        points[count * 2] = x
        points[count * 2 + 1] = y
        count++
    }

    /** The live line or arrow, from where the pen went down to ([x], [y]). */
    private fun stretchTo(x: Float, y: Float) {
        val p = if (liveTool == Tool.ARROW) SketchLines.arrow(restX, restY, x, y, widthFor(liveTool)) else SketchLines.line(restX, restY, x, y)
        count = 0
        for (i in 0 until p.size / 2) appendRaw(p[i * 2], p[i * 2 + 1])
        livePath.reset()
        livePath.moveTo(p[0], p[1])
        for (i in 1 until p.size / 2) livePath.lineTo(p[i * 2], p[i * 2 + 1])
        snapped = true
        invalidate()
    }

    private fun finishStroke() {
        removeCallbacks(snapCheck)
        drawing = false
        val ruled = liveTool == Tool.LINE || liveTool == Tool.ARROW
        // A tap with a line tool draws nothing.
        if (count == 0 || (ruled && (!snapped || hypot(points[2] - points[0], points[3] - points[1]) < 12f))) {
            cancelStroke()
            return
        }
        val stroke = Stroke(if (ruled) Tool.PEN else liveTool, inkColor, widthFor(liveTool), points.copyOf(count * 2), smooth = !snapped)
        var lowest = 0f
        for (i in 0 until count) lowest = max(lowest, points[i * 2 + 1])
        commit(Edit.Add(stroke))
        livePath.reset()
        count = 0
        snapped = false
        // Writing near the bottom of a paper page adds more paper below.
        if (photo == null && liveTool != Tool.ERASER && lowest > sheetHeight - Sketches.GROW_MARGIN && sheetHeight < Sketches.MAX_HEIGHT) {
            resizeSheet(min(sheetHeight + Sketches.GROW_STEP, Sketches.MAX_HEIGHT))
        }
        invalidate()
    }

    private fun cancelStroke() {
        removeCallbacks(snapCheck)
        drawing = false
        snapped = false
        livePath.reset()
        count = 0
        invalidate()
    }

    private fun resizeSheet(height: Int) {
        if (height == sheetHeight && layer.height == height) {
            rebuildLayer()
            return
        }
        val old = layer
        sheetHeight = height
        layer = Bitmap.createBitmap(Sketches.WIDTH, height, Bitmap.Config.ARGB_8888)
        layerCanvas = Canvas(layer)
        rebuildLayer()
        old.recycle()
    }

    private fun widthFor(strokeTool: Tool): Float = when (strokeTool) {
        Tool.PEN, Tool.LINE, Tool.ARROW, Tool.TEXT, Tool.MOVE -> floatArrayOf(4f, 8f, 16f)[sizeLevel.coerceIn(0, 2)]
        Tool.MARKER -> floatArrayOf(22f, 36f, 56f)[sizeLevel.coerceIn(0, 2)]
        Tool.HIGHLIGHTER -> floatArrayOf(28f, 44f, 64f)[sizeLevel.coerceIn(0, 2)]
        Tool.ERASER -> floatArrayOf(24f, 50f, 100f)[sizeLevel.coerceIn(0, 2)]
    }

    private fun paintFor(strokeTool: Tool, color: Int, width: Float): Paint = when (strokeTool) {
        Tool.ERASER -> clearPaint.apply { strokeWidth = width }
        // Under the ink that is already there, see-through, flat ends.
        Tool.HIGHLIGHTER -> underPaint.apply {
            this.color = color
            alpha = 0x70
            strokeWidth = width
            strokeCap = Paint.Cap.BUTT
        }
        Tool.MARKER -> inkPaint.apply {
            this.color = color
            alpha = 0x5C
            strokeWidth = width
            strokeCap = Paint.Cap.SQUARE
        }
        Tool.PEN, Tool.LINE, Tool.ARROW, Tool.TEXT, Tool.MOVE -> inkPaint.apply {
            this.color = color
            alpha = 0xFF
            strokeWidth = width
            strokeCap = Paint.Cap.ROUND
        }
    }

    private fun drawStroke(target: Canvas, stroke: Stroke) {
        if (stroke.text != null) {
            textPaint.color = stroke.color
            textPaint.textSize = stroke.width
            stroke.text.split('\n').forEachIndexed { i, line ->
                target.drawText(line, stroke.points[0], stroke.points[1] + stroke.width * (i * LINE_HEIGHT + 1f), textPaint)
            }
            return
        }
        val paint = paintFor(stroke.tool, stroke.color, stroke.width)
        val p = stroke.points
        val n = p.size / 2
        if (n == 1) {
            target.drawPoint(p[0], p[1], paint)
            return
        }
        val path = Path()
        path.moveTo(p[0], p[1])
        if (!stroke.smooth) {
            for (i in 1 until n) path.lineTo(p[i * 2], p[i * 2 + 1])
            target.drawPath(path, paint)
            return
        }
        for (i in 1 until n) {
            val px = p[(i - 1) * 2]
            val py = p[(i - 1) * 2 + 1]
            val x = p[i * 2]
            val y = p[i * 2 + 1]
            if (i == 1) path.lineTo((px + x) / 2f, (py + y) / 2f) else path.quadTo(px, py, (px + x) / 2f, (py + y) / 2f)
        }
        path.lineTo(p[(n - 1) * 2], p[(n - 1) * 2 + 1])
        target.drawPath(path, paint)
    }

    private fun rebuildLayer(skip: Int = -1) {
        layer.eraseColor(Color.TRANSPARENT)
        base?.let { b ->
            // An earlier sketch keeps its scale: its width is the page width.
            val h = Sketches.WIDTH.toFloat() * b.height / b.width.coerceAtLeast(1)
            layerCanvas.drawBitmap(b, null, RectF(0f, 0f, Sketches.WIDTH.toFloat(), h), null)
        }
        strokes.forEachIndexed { i, stroke -> if (i != skip) drawStroke(layerCanvas, stroke) }
    }

    private fun isBlank(bitmap: Bitmap): Boolean {
        val row = IntArray(bitmap.width)
        for (y in 0 until bitmap.height step 2) {
            bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
            if (row.any { (it ushr 24) != 0 }) return false
        }
        return true
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(snapCheck)
        super.onDetachedFromWindow()
    }

    private companion object {
        const val SNAP_HOLD_MS = 550L
        val TEXT_SIZES = floatArrayOf(44f, 68f, 104f)
        const val LINE_HEIGHT = 1.25f
        const val TEXT_MARGIN = 12f
        const val HANDLE_REACH = 26f
        const val MIN_SIZE = 24f
        const val SELECT_COLOR = 0xFF1F4FD1.toInt()
    }
}
