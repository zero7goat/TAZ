package com.zero7goat.taz.features.notes.presentation

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.BackgroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import com.zero7goat.taz.core.storage.ShareStaging
import com.zero7goat.taz.core.storage.VaultPaths
import com.zero7goat.taz.features.notes.data.NoteImageStore
import com.zero7goat.taz.features.notes.domain.Sketches
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class NoteShareFormat(val label: String, val hint: String) {
    PDF("PDF", "Pages, ready to print"),
    IMAGE("Picture", "One long picture, for chats"),
    TEXT("Text", "Just the words")
}

/**
 * Lays a note out on white paper and writes it as PDF pages or one tall picture. Drawn by TAZ
 * itself, so nothing leaves the phone until the user picks an app to share with.
 */
internal object NoteExport {
    private const val PAGE_W = 595 // A4 in points
    private const val PAGE_H = 842
    private const val MARGIN = 48f
    private const val WIDTH = PAGE_W - 2 * MARGIN
    private const val MAX_IMAGE_HEIGHT = 16_000
    private const val INK = 0xFF1B1B1F.toInt()
    private const val SOFT = 0xFF5B5B66.toInt()
    private const val LINE = 0xFFD5D5DC.toInt()

    class TooLong : Exception()

    /** A piece of the page. Text can be cut between lines; everything else moves to the next page whole. */
    private sealed interface Piece {
        class Text(val layout: StaticLayout, val x: Float, val bar: Boolean = false, val fill: Boolean = false, val mark: String? = null) : Piece
        class Picture(val load: () -> Bitmap?, val height: Float, val width: Float) : Piece
        class TableRow(val cells: List<StaticLayout>, val cellWidth: Float, val header: Boolean) : Piece
        class Gap(val height: Float) : Piece
    }

    fun writePdf(context: Context, title: String, description: String, body: String, target: File) {
        val pieces = lay(context, title, description, body)
        val document = PdfDocument()
        try {
            var number = 1
            var page = document.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, number).create())
            var y = MARGIN
            val bottom = PAGE_H - MARGIN
            fun newPage() {
                document.finishPage(page)
                number++
                page = document.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, number).create())
                y = MARGIN
            }
            pieces.forEach { piece ->
                if (piece is Piece.Text) {
                    var line = 0
                    while (line < piece.layout.lineCount) {
                        val top = piece.layout.getLineTop(line)
                        var end = line
                        while (end < piece.layout.lineCount && y + piece.layout.getLineBottom(end) - top <= bottom) end++
                        if (end == line) {
                            if (y > MARGIN) { newPage(); continue }
                            end = line + 1 // a single line taller than a page: draw it anyway
                        }
                        drawText(page.canvas, piece, line, end, y)
                        y += piece.layout.getLineBottom(end - 1) - top
                        line = end
                        if (line < piece.layout.lineCount) newPage()
                    }
                } else {
                    val h = heightOf(piece)
                    if (y + h > bottom && y > MARGIN) newPage()
                    if (piece !is Piece.Gap || y > MARGIN) {
                        draw(page.canvas, piece, y)
                        y += h
                    }
                }
            }
            document.finishPage(page)
            target.outputStream().use { document.writeTo(it) }
        } finally {
            document.close()
        }
    }

    fun writeImage(context: Context, title: String, description: String, body: String, target: File) {
        val pieces = lay(context, title, description, body)
        val total = 2 * MARGIN + pieces.sumOf { heightOf(it).toDouble() }.toFloat()
        // Sharp for short notes, a little less so for long ones; beyond that a PDF is the right choice.
        val scale = minOf(2f, MAX_IMAGE_HEIGHT / total)
        if (scale < 1f) throw TooLong()
        val bitmap = Bitmap.createBitmap((PAGE_W * scale).toInt(), (total * scale).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        canvas.scale(scale, scale)
        var y = MARGIN
        pieces.forEach { piece ->
            if (piece is Piece.Text) drawText(canvas, piece, 0, piece.layout.lineCount, y) else draw(canvas, piece, y)
            y += heightOf(piece)
        }
        target.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    private fun heightOf(piece: Piece): Float = when (piece) {
        is Piece.Text -> piece.layout.height.toFloat()
        is Piece.Picture -> piece.height
        is Piece.TableRow -> (piece.cells.maxOfOrNull { it.height } ?: 0) + 12f
        is Piece.Gap -> piece.height
    }

    private fun drawText(canvas: Canvas, piece: Piece.Text, from: Int, to: Int, y: Float) {
        val layout = piece.layout
        val top = layout.getLineTop(from).toFloat()
        val height = layout.getLineBottom(to - 1) - top
        if (piece.fill) canvas.drawRect(MARGIN, y, PAGE_W - MARGIN, y + height, fill(0xFFF3F3F6.toInt()))
        if (piece.bar) canvas.drawRect(MARGIN, y, MARGIN + 2.5f, y + height, fill(0xFF9A9AA6.toInt()))
        if (piece.mark != null && from == 0) checkbox(canvas, y, piece.mark == "x")
        canvas.save()
        canvas.clipRect(0f, y, PAGE_W.toFloat(), y + height)
        canvas.translate(piece.x, y - top)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun checkbox(canvas: Canvas, y: Float, done: Boolean) {
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = INK; style = Paint.Style.STROKE; strokeWidth = 1.2f }
        val box = RectF(MARGIN + 1f, y + 2.5f, MARGIN + 11f, y + 12.5f)
        canvas.drawRoundRect(box, 2f, 2f, stroke)
        if (done) {
            canvas.drawLine(box.left + 2.2f, box.top + 5.2f, box.left + 4.4f, box.bottom - 2.4f, stroke)
            canvas.drawLine(box.left + 4.4f, box.bottom - 2.4f, box.right - 2f, box.top + 2.6f, stroke)
        }
    }

    private fun draw(canvas: Canvas, piece: Piece, y: Float) {
        when (piece) {
            is Piece.Picture -> {
                val bitmap = piece.load() ?: return
                canvas.drawBitmap(bitmap, null, RectF(MARGIN, y, MARGIN + piece.width, y + piece.height), Paint(Paint.FILTER_BITMAP_FLAG))
            }
            is Piece.TableRow -> {
                val h = heightOf(piece)
                val border = Paint().apply { color = LINE; style = Paint.Style.STROKE; strokeWidth = 0.8f }
                piece.cells.forEachIndexed { i, cell ->
                    val left = MARGIN + i * piece.cellWidth
                    if (piece.header) canvas.drawRect(left, y, left + piece.cellWidth, y + h, fill(0xFFF3F3F6.toInt()))
                    canvas.drawRect(left, y, left + piece.cellWidth, y + h, border)
                    canvas.save()
                    canvas.translate(left + 6f, y + 6f)
                    cell.draw(canvas)
                    canvas.restore()
                }
            }
            is Piece.Gap, is Piece.Text -> Unit
        }
    }

    private fun fill(color: Int) = Paint().apply { this.color = color }

    private fun lay(context: Context, title: String, description: String, body: String): List<Piece> {
        val store = NoteImageStore(VaultPaths.root(context.applicationContext))
        val out = ArrayList<Piece>()
        if (title.isNotBlank()) out += Piece.Text(layout(title, 22f, bold = true), MARGIN)
        if (description.isNotBlank()) {
            out += Piece.Gap(4f)
            out += Piece.Text(layout(description, 12f, color = SOFT), MARGIN)
        }
        if (out.isNotEmpty()) out += Piece.Gap(14f)
        parseBlocks(body).forEach { block ->
            when (block) {
                Block.Blank -> out += Piece.Gap(8f)
                is Block.Heading -> {
                    out += Piece.Gap(8f)
                    out += Piece.Text(layout(rich(block.heading.title), floatArrayOf(17f, 14.5f, 12.5f)[block.heading.level - 1], bold = true), MARGIN)
                    out += Piece.Gap(3f)
                }
                is Block.Paragraph -> out += Piece.Text(layout(rich(block.text), 12f), MARGIN)
                is Block.Quote -> out += Piece.Text(layout(rich(block.text), 12f, color = SOFT, width = WIDTH - 12f), MARGIN + 12f, bar = true)
                is Block.Code -> out += Piece.Text(layout(block.text.ifEmpty { " " }, 10.5f, width = WIDTH - 16f, mono = true), MARGIN + 8f, fill = true)
                is Block.Task -> Unit
                is Block.Tasks -> block.items.forEach { task ->
                    val text = SpannableStringBuilder(rich(task.text))
                    if (task.checked) text.setSpan(StrikethroughSpan(), 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out += Piece.Text(layout(text, 12f, color = if (task.checked) SOFT else INK, width = WIDTH - 20f), MARGIN + 20f, mark = if (task.checked) "x" else "")
                    out += Piece.Gap(2f)
                }
                is Block.Table -> {
                    out += Piece.Gap(4f)
                    val width = WIDTH / (block.rows.firstOrNull()?.size ?: 1).coerceAtLeast(1)
                    block.rows.forEachIndexed { r, row ->
                        out += Piece.TableRow(row.map { layout(rich(it), 10.5f, bold = r == 0, width = (width - 12f).coerceAtLeast(12f)) }, width, r == 0)
                    }
                    out += Piece.Gap(6f)
                }
                is Block.Image -> store.resolve(block.name)?.let { picture(it, null, null)?.let { p -> out += p; out += Piece.Gap(6f) } }
                is Block.Sketch -> store.resolve(block.ref.name)?.let { ink ->
                    val photo = block.ref.background?.let { store.resolve(it) }
                    picture(photo ?: ink, if (photo != null) ink else null, block.ref.paper.takeIf { photo == null })?.let { p -> out += p; out += Piece.Gap(6f) }
                }
            }
        }
        return out
    }

    private fun picture(file: File, over: File?, paper: Sketches.Paper?): Piece.Picture? {
        if (!file.isFile) return null
        // Measured with the photo's own rotation, which decodeScaled applies.
        val first = decodeScaled(file) ?: return null
        val ratio = first.height.toFloat() / first.width.coerceAtLeast(1)
        first.recycle()
        val maxHeight = PAGE_H - 2 * MARGIN
        val width = minOf(WIDTH, maxHeight / ratio)
        return Piece.Picture({
            val base = decodeScaled(file)
            if (base == null || (over == null && paper == null)) base else {
                val flat = Bitmap.createBitmap(base.width, base.height, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(flat)
                if (paper != null) {
                    canvas.drawColor(Color.WHITE)
                    paperPattern(canvas, paper)
                }
                // Hardware bitmaps can't be drawn on a normal canvas.
                canvas.drawBitmap(base.copy(Bitmap.Config.ARGB_8888, false), 0f, 0f, null)
                over?.let { BitmapFactory.decodeFile(it.path) }?.let {
                    canvas.drawBitmap(it, null, RectF(0f, 0f, flat.width.toFloat(), flat.height.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
                }
                flat
            }?.let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false) }
        }, width * ratio, width)
    }

    private fun paperPattern(canvas: Canvas, paper: Sketches.Paper) {
        if (paper == Sketches.Paper.PLAIN) return
        val step = canvas.width * Sketches.PAPER_SPACING / Sketches.WIDTH
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x302B4A73; strokeWidth = (canvas.width / 600f).coerceAtLeast(1f) }
        var y = step
        while (y < canvas.height) {
            if (paper == Sketches.Paper.DOTS) {
                var x = step
                while (x < canvas.width) { canvas.drawCircle(x, y, paint.strokeWidth * 1.5f, paint); x += step }
            } else {
                canvas.drawLine(0f, y, canvas.width.toFloat(), y, paint)
            }
            y += step
        }
        if (paper == Sketches.Paper.GRID) {
            var x = step
            while (x < canvas.width) { canvas.drawLine(x, 0f, x, canvas.height.toFloat(), paint); x += step }
        }
    }

    private fun layout(text: CharSequence, size: Float, bold: Boolean = false, color: Int = INK, width: Float = WIDTH, mono: Boolean = false): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            typeface = Typeface.create(if (mono) Typeface.MONOSPACE else Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, width.toInt())
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(2f, 1.05f)
            .setIncludePad(false)
            .build()
    }

    /** The note's bold, italic and highlighted text for Android's own text drawing. */
    private fun rich(text: String): SpannableStringBuilder {
        val styled: AnnotatedString = plainInline(text)
        val out = SpannableStringBuilder(styled.text)
        styled.spanStyles.forEach { range ->
            fun set(span: Any) = out.setSpan(span, range.start, range.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (range.item.fontWeight == FontWeight.Bold) set(StyleSpan(Typeface.BOLD))
            if (range.item.fontStyle == FontStyle.Italic) set(StyleSpan(Typeface.ITALIC))
            if (range.item.background == ExportHighlight) set(BackgroundColorSpan(0xFFFFF0A8.toInt()))
            if (range.item.textDecoration == TextDecoration.Underline) set(UnderlineSpan())
        }
        return out
    }
}

/** Makes the note into [format] and opens Android's share sheet. Returns a message on failure. */
internal suspend fun shareNote(context: Context, format: NoteShareFormat, title: String, description: String, body: String): String? {
    val send = Intent(Intent.ACTION_SEND)
    if (format == NoteShareFormat.TEXT) {
        send.type = "text/plain"
        if (title.isNotBlank()) send.putExtra(Intent.EXTRA_SUBJECT, title)
        val plain = parseBlocks(body).joinToString("\n") { plainText(it) }
        send.putExtra(Intent.EXTRA_TEXT, listOf(title, description, plain).filter { it.isNotBlank() }.joinToString("\n\n"))
    } else {
        val extension = if (format == NoteShareFormat.PDF) "pdf" else "png"
        val name = title.replace('\n', ' ').trim().take(60).ifBlank { "Note" } + "." + extension
        val made = withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "making/" + UUID.randomUUID())
            try {
                dir.mkdirs()
                val temp = File(dir, "note")
                if (format == NoteShareFormat.PDF) NoteExport.writePdf(context, title, description, body, temp)
                else NoteExport.writeImage(context, title, description, body, temp)
                Result.success(ShareStaging.stage(context, temp, name))
            } catch (e: CancellationException) {
                throw e
            } catch (e: NoteExport.TooLong) {
                return@withContext Result.failure(Exception("This note is too long for one picture. Share it as PDF instead."))
            } catch (e: Exception) {
                Result.failure(Exception("Couldn't make the file. Check free storage."))
            } catch (e: OutOfMemoryError) {
                Result.failure(Exception("This note is too large to share this way."))
            } finally {
                dir.deleteRecursively()
            }
        }
        val uri = made.getOrElse { return it.message }
        send.type = if (format == NoteShareFormat.PDF) "application/pdf" else "image/png"
        send.putExtra(Intent.EXTRA_STREAM, uri)
        send.clipData = ClipData.newRawUri(name, uri)
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return try {
        context.startActivity(Intent.createChooser(send, null))
        null
    } catch (e: Exception) {
        "No app is available to share with"
    }
}

private fun plainText(block: Block): String = when (block) {
    Block.Blank -> ""
    is Block.Heading -> plainInline(block.heading.title).text
    is Block.Paragraph -> plainInline(block.text).text
    is Block.Quote -> "> " + plainInline(block.text).text
    is Block.Code -> block.text
    is Block.Table -> block.rows.joinToString("\n") { row -> row.joinToString("  |  ") { plainInline(it).text } }
    is Block.Task -> (if (block.checked) "☑ " else "☐ ") + plainInline(block.text).text
    is Block.Tasks -> block.items.joinToString("\n") { plainText(it) }
    is Block.Image -> "[picture]"
    is Block.Sketch -> "[sketch]"
}
