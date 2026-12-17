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
import android.view.MotionEvent
import android.view.View
import com.zero7goat.taz.features.notes.domain.Sketches
import kotlin.math.min

/**
 * The drawing surface of the sketch editor: a plain View, so it gets every touch sample (including
 * the ones Android batches between frames) with as little delay as possible.
 *
 * Finished strokes live in [layer], a transparent bitmap with only the ink; the stroke being drawn
 * is a path drawn on top each frame, so drawing never redraws old strokes. Strokes are smoothed
 * with curves through the midpoints of the touch samples. Once a stylus is used, finger touches
 * are ignored (resting a palm doesn't draw), and the stylus eraser end or button erases.
 */
@SuppressLint("ViewConstructor")
class SketchView(context: Context) : View(context) {

    enum class Tool { PEN, MARKER, ERASER }

    private class Stroke(val tool: Tool, val color: Int, val width: Float, val points: FloatArray)

    var paper: Sketches.Paper = Sketches.Paper.PLAIN
        set(value) { field = value; invalidate() }
    var tool: Tool = Tool.PEN
    var inkColor: Int = Color.BLACK
    /** 0, 1 or 2: thin, medium, thick. */
    var sizeLevel: Int = 1

    /** Called after every change to what can be undone or redone, and when the ink changes. */
    var onHistoryChanged: (() -> Unit)? = null

    private val layer: Bitmap = Bitmap.createBitmap(Sketches.WIDTH, Sketches.HEIGHT, Bitmap.Config.ARGB_8888)
    private val layerCanvas = Canvas(layer)
    private var base: Bitmap? = null

    private val strokes = ArrayList<Stroke>()
    private val undone = ArrayList<Stroke>()

    // The stroke being drawn, in sketch coordinates.
    private var points = FloatArray(512)
    private var count = 0
    private val livePath = Path()
    private var liveTool = Tool.PEN
    private var drawing = false
    private var stylusSeen = false

    private val sheet = RectF()
    private var scale = 1f

    private val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val clearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    }
    private val paperPaint = Paint().apply { color = Color.WHITE }
    private val patternPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x1F2B4A73; strokeWidth = 2f }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x402B4A73 }
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x14000000; style = Paint.Style.STROKE; strokeWidth = 2f }

    val canUndo: Boolean get() = strokes.isNotEmpty()
    val canRedo: Boolean get() = undone.isNotEmpty()
    /** True once anything was drawn or erased in this session. */
    val hasChanges: Boolean get() = strokes.isNotEmpty()

    init {
        isFocusable = true
        // Hardware layers keep the eraser's "clear" inside the ink, never through the paper.
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    /** Starts from an earlier sketch's ink (scaled to the sketch size if needed). */
    fun setBase(bitmap: Bitmap?) {
        base = bitmap
        rebuildLayer()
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

    /** The finished ink, or null if the sheet is empty. A copy: the view can keep being used. */
    fun exportInk(): Bitmap? {
        val copy = layer.copy(Bitmap.Config.ARGB_8888, false)
        return if (isBlank(copy)) null else copy
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val pad = 12f * resources.displayMetrics.density
        val availableW = w - 2 * pad
        val availableH = h - 2 * pad
        scale = min(availableW / Sketches.WIDTH, availableH / Sketches.HEIGHT)
        val sheetW = Sketches.WIDTH * scale
        val sheetH = Sketches.HEIGHT * scale
        val left = (w - sheetW) / 2f
        val top = (h - sheetH) / 2f
        sheet.set(left, top, left + sheetW, top + sheetH)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.save()
        canvas.translate(sheet.left, sheet.top)
        canvas.scale(scale, scale)
        canvas.drawRect(0f, 0f, Sketches.WIDTH.toFloat(), Sketches.HEIGHT.toFloat(), paperPaint)
        drawPaperPattern(canvas)
        canvas.drawRect(0f, 0f, Sketches.WIDTH.toFloat(), Sketches.HEIGHT.toFloat(), edgePaint)
        // The ink and the live stroke share one offscreen layer, so erasing clears only ink.
        val saved = canvas.saveLayer(0f, 0f, Sketches.WIDTH.toFloat(), Sketches.HEIGHT.toFloat(), null)
        canvas.drawBitmap(layer, 0f, 0f, null)
        if (drawing && count > 0) {
            val paint = paintFor(liveTool, inkColor, widthFor(liveTool))
            canvas.drawPath(livePath, paint)
            // The tail from the last curve to the finger, so the ink never lags behind it.
            if (count >= 2) {
                val lastMidX = (points[(count - 2) * 2] + points[(count - 1) * 2]) / 2f
                val lastMidY = (points[(count - 2) * 2 + 1] + points[(count - 1) * 2 + 1]) / 2f
                canvas.drawLine(lastMidX, lastMidY, points[(count - 1) * 2], points[(count - 1) * 2 + 1], paint)
            } else {
                canvas.drawPoint(points[0], points[1], paint)
            }
        }
        canvas.restoreToCount(saved)
        canvas.restore()
    }

    private fun drawPaperPattern(canvas: Canvas) {
        val s = Sketches.PAPER_SPACING
        val w = Sketches.WIDTH.toFloat()
        val h = Sketches.HEIGHT.toFloat()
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
        // Palm rejection: with a stylus around, fingers don't draw.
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
            MotionEvent.ACTION_POINTER_DOWN -> {
                // A second finger means a gesture, not drawing.
                if (drawing) cancelStroke()
            }
            MotionEvent.ACTION_MOVE -> {
                if (!drawing || event.pointerCount > 1) return true
                for (h in 0 until event.historySize) {
                    addPoint(toSheetX(event.getHistoricalX(0, h)), toSheetY(event.getHistoricalY(0, h)))
                }
                addPoint(toSheetX(event.x), toSheetY(event.y))
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                if (drawing) {
                    addPoint(toSheetX(event.x), toSheetY(event.y))
                    finishStroke()
                }
            }
            MotionEvent.ACTION_CANCEL -> if (drawing) cancelStroke()
        }
        return true
    }

    private fun toSheetX(x: Float) = (x - sheet.left) / scale
    private fun toSheetY(y: Float) = (y - sheet.top) / scale

    private fun startStroke(strokeTool: Tool, x: Float, y: Float) {
        liveTool = strokeTool
        drawing = true
        count = 0
        livePath.reset()
        livePath.moveTo(x, y)
        appendRaw(x, y)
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
        drawing = false
        if (count == 0) return
        val stroke = Stroke(liveTool, inkColor, widthFor(liveTool), points.copyOf(count * 2))
        strokes.add(stroke)
        undone.clear()
        drawStroke(layerCanvas, stroke)
        livePath.reset()
        count = 0
        invalidate()
        onHistoryChanged?.invoke()
    }

    private fun cancelStroke() {
        drawing = false
        livePath.reset()
        count = 0
        invalidate()
    }

    private fun widthFor(strokeTool: Tool): Float = when (strokeTool) {
        Tool.PEN -> floatArrayOf(4f, 8f, 16f)[sizeLevel.coerceIn(0, 2)]
        Tool.MARKER -> floatArrayOf(22f, 36f, 56f)[sizeLevel.coerceIn(0, 2)]
        Tool.ERASER -> floatArrayOf(24f, 50f, 100f)[sizeLevel.coerceIn(0, 2)]
    }

    private fun paintFor(strokeTool: Tool, color: Int, width: Float): Paint = when (strokeTool) {
        Tool.ERASER -> clearPaint.apply { strokeWidth = width }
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
        base?.let { layerCanvas.drawBitmap(it, null, RectF(0f, 0f, Sketches.WIDTH.toFloat(), Sketches.HEIGHT.toFloat()), null) }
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
}
