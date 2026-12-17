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
 * - Holding still at the end of a stroke turns it into a clean line, circle, ellipse or rectangle.
 * - The highlighter goes under the ink, so it never covers writing.
 * - A paper sketch grows when you write near its bottom. On a photo, the page is the photo.
 */
@SuppressLint("ViewConstructor")
class SketchView(context: Context) : View(context) {

    enum class Tool { PEN, MARKER, HIGHLIGHTER, ERASER }

    private class Stroke(val tool: Tool, val color: Int, val width: Float, val points: FloatArray, val smooth: Boolean)

    var paper: Sketches.Paper = Sketches.Paper.PLAIN
        set(value) { field = value; invalidate() }
    var tool: Tool = Tool.PEN
    var inkColor: Int = Color.BLACK
    /** 0, 1 or 2: thin, medium, thick. */
    var sizeLevel: Int = 1

    /** Called after every change to what can be undone or redone, and when the ink changes. */
    var onHistoryChanged: (() -> Unit)? = null
    /** Called with the zoom (1 = the page fits) whenever it changes. */
    var onZoomChanged: ((Float) -> Unit)? = null

    /** The page's height in sketch pixels; its width is always [Sketches.WIDTH]. */
    var sheetHeight: Int = Sketches.HEIGHT
        private set
    private var layer: Bitmap = Bitmap.createBitmap(Sketches.WIDTH, sheetHeight, Bitmap.Config.ARGB_8888)
    private var layerCanvas = Canvas(layer)
    private var base: Bitmap? = null
    /** The photo being drawn on, or null for paper. */
    private var photo: Bitmap? = null

    private val strokes = ArrayList<Stroke>()
    private val undone = ArrayList<Stroke>()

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

    val canUndo: Boolean get() = strokes.isNotEmpty()
    val canRedo: Boolean get() = undone.isNotEmpty()
    /** True once anything was drawn or erased in this session. */
    val hasChanges: Boolean get() = strokes.isNotEmpty()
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
        if (strokes.isEmpty()) return
        undone.add(strokes.removeAt(strokes.lastIndex))
        rebuildLayer()
        invalidate()
        onHistoryChanged?.invoke()
    }

    fun redo() {
        if (undone.isEmpty()) return
        val stroke = undone.removeAt(undone.lastIndex)
        strokes.add(stroke)
        drawStroke(layerCanvas, stroke)
        invalidate()
        onHistoryChanged?.invoke()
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
        canvas.restore()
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
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                requestUnbufferedDispatch(event)
                parent?.requestDisallowInterceptTouchEvent(true)
                val erasing = type == MotionEvent.TOOL_TYPE_ERASER ||
                    (event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0
                startStroke(if (erasing) Tool.ERASER else tool, toSheetX(event.x), toSheetY(event.y))
            }
            MotionEvent.ACTION_MOVE -> {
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

    private fun finishStroke() {
        removeCallbacks(snapCheck)
        drawing = false
        if (count == 0) return
        val stroke = Stroke(liveTool, inkColor, widthFor(liveTool), points.copyOf(count * 2), smooth = !snapped)
        var lowest = 0f
        for (i in 0 until count) lowest = max(lowest, points[i * 2 + 1])
        strokes.add(stroke)
        undone.clear()
        drawStroke(layerCanvas, stroke)
        livePath.reset()
        count = 0
        snapped = false
        // Writing near the bottom of a paper page adds more paper below.
        if (photo == null && liveTool != Tool.ERASER && lowest > sheetHeight - Sketches.GROW_MARGIN && sheetHeight < Sketches.MAX_HEIGHT) {
            resizeSheet(min(sheetHeight + Sketches.GROW_STEP, Sketches.MAX_HEIGHT))
        }
        invalidate()
        onHistoryChanged?.invoke()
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
        Tool.PEN -> floatArrayOf(4f, 8f, 16f)[sizeLevel.coerceIn(0, 2)]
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
        Tool.PEN -> inkPaint.apply {
            this.color = color
            alpha = 0xFF
            strokeWidth = width
            strokeCap = Paint.Cap.ROUND
        }
    }

    private fun drawStroke(target: Canvas, stroke: Stroke) {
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

    private fun rebuildLayer() {
        layer.eraseColor(Color.TRANSPARENT)
        base?.let { b ->
            // An earlier sketch keeps its scale: its width is the page width.
            val h = Sketches.WIDTH.toFloat() * b.height / b.width.coerceAtLeast(1)
            layerCanvas.drawBitmap(b, null, RectF(0f, 0f, Sketches.WIDTH.toFloat(), h), null)
        }
        strokes.forEach { drawStroke(layerCanvas, it) }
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
    }
}
