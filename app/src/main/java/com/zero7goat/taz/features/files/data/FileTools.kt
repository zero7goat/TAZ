package com.zero7goat.taz.features.files.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.util.Matrix
import com.zero7goat.taz.core.storage.sanitizeFileName
import com.zero7goat.taz.features.files.domain.SignaturePlacement
import java.io.File
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** One page of the PDF being put together: page [index] of [source], turned by [rotation] more degrees. */
data class PdfPageRef(val source: String, val index: Int, val rotation: Int = 0)

/**
 * Works on PDFs without re-drawing them: text stays text and pictures keep their quality. Every
 * call reads plain temporary copies and writes a new file; originals are never changed.
 */
object PdfTools {

    private fun open(context: Context, file: File): PDDocument {
        PDFBoxResourceLoader.init(context.applicationContext)
        return PDDocument.load(file, MemoryUsageSetting.setupMainMemoryOnly())
    }

    /** Writes the given [pages] (from [sources], by name) into [target], in order. */
    fun assemble(context: Context, sources: Map<String, File>, pages: List<PdfPageRef>, target: File) {
        val opened = HashMap<String, PDDocument>()
        val result = PDDocument()
        try {
            pages.forEach { ref ->
                val source = opened.getOrPut(ref.source) { open(context, sources.getValue(ref.source)) }
                val original = source.getPage(ref.index)
                val page = result.importPage(original)
                // importPage leaves inherited resources behind; without them text and pictures vanish.
                page.resources = original.resources
                page.mediaBox = original.mediaBox
                page.cropBox = original.cropBox
                page.rotation = Math.floorMod(original.rotation + ref.rotation, 360)
                // Links point at pages of the old document, which are not part of this one.
                page.annotations = original.annotations.filter { it.subtype != "Link" && it.subtype != "Popup" }
                    .onEach { it.cosObject.removeItem(COSName.P); it.cosObject.removeItem(COSName.PARENT) }
            }
            result.save(target)
        } finally {
            result.close()
            opened.values.forEach { it.close() }
        }
    }

    /** Puts [signature] (transparent ink) on a page of [source] and writes the result to [target]. */
    fun sign(context: Context, source: File, signature: Bitmap, placement: SignaturePlacement, target: File) {
        open(context, source).use { document ->
            val page: PDPage = document.getPage(placement.page)
            val box = page.cropBox
            val spot = placement.onPage(box.width, box.height, page.rotation, signature.height.toFloat() / signature.width)
            val image = LosslessFactory.createFromImage(document, signature)
            PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true, true).use { content ->
                val m = spot.matrix
                content.transform(Matrix(m[0], m[1], m[2], m[3], m[4] + box.lowerLeftX, m[5] + box.lowerLeftY))
                content.drawImage(image, spot.x, spot.y, spot.width, spot.height)
            }
            document.save(target)
        }
    }
}

/** One file inside a ZIP. */
data class ZipItem(val path: String, val name: String, val size: Long)

/** Looks inside ZIP files and makes new ones. */
object ZipTools {
    const val MAX_ITEMS = 2_000

    /** The files in the archive (folders themselves are left out). Throws if it is not a readable ZIP. */
    fun list(zip: File): List<ZipItem> = ZipFile(zip).use { archive ->
        archive.entries().asSequence()
            .filterNot { it.isDirectory || it.name.startsWith("__MACOSX/") }
            .take(MAX_ITEMS)
            .map { ZipItem(it.name, sanitizeFileName(it.name.replace('\\', '/').substringAfterLast('/')), it.size) }
            .toList()
    }

    /**
     * Writes one file of the archive to [target]. Stops when it grows past [limit]: a damaged or
     * hostile archive can claim to be small and then fill the phone.
     */
    fun extract(zip: File, item: ZipItem, target: File, limit: Long) {
        ZipFile(zip).use { archive ->
            val entry = archive.getEntry(item.path) ?: throw java.io.IOException("Not in the archive")
            archive.getInputStream(entry).use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > limit) throw java.io.IOException("Larger than the free space")
                        output.write(buffer, 0, n)
                    }
                }
            }
        }
    }

    /** Writes [files] (name and contents) into a new archive. Equal names get " (2)" and so on. */
    fun create(files: List<Pair<String, () -> InputStream?>>, target: File) {
        val used = HashSet<String>()
        ZipOutputStream(target.outputStream().buffered()).use { zip ->
            files.forEach { (name, open) ->
                val input = open() ?: throw java.io.IOException("A file is missing")
                input.use {
                    zip.putNextEntry(ZipEntry(freeName(name, used)))
                    it.copyTo(zip, 64 * 1024)
                    zip.closeEntry()
                }
            }
        }
    }

    internal fun freeName(name: String, used: MutableSet<String>): String {
        var candidate = name
        var n = 2
        val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
        while (!used.add(candidate.lowercase())) candidate = name.substring(0, dot) + " (${n++})" + name.substring(dot)
        return candidate
    }
}

/** A rectangle in fractions (0..1) of the picture's width and height. */
data class PartRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    companion object { val FULL = PartRect(0f, 0f, 1f, 1f) }
}

object ImageTools {
    /** [image] with the [hidden] parts painted solid black, then cut to [crop]. What is hidden is really gone. */
    fun edit(image: Bitmap, crop: PartRect, hidden: List<PartRect>): Bitmap {
        val painted = image.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(painted)
        val black = Paint().apply { color = android.graphics.Color.BLACK }
        hidden.forEach {
            // Whole pixels, rounded outwards: no thin edge of the original is left.
            canvas.drawRect(
                kotlin.math.floor(it.left * image.width), kotlin.math.floor(it.top * image.height),
                kotlin.math.ceil(it.right * image.width), kotlin.math.ceil(it.bottom * image.height), black
            )
        }
        val x = (crop.left * image.width).toInt().coerceIn(0, image.width - 1)
        val y = (crop.top * image.height).toInt().coerceIn(0, image.height - 1)
        val w = ((crop.right - crop.left) * image.width).toInt().coerceIn(1, image.width - x)
        val h = ((crop.bottom - crop.top) * image.height).toInt().coerceIn(1, image.height - y)
        return Bitmap.createBitmap(painted, x, y, w, h)
    }

    /** Pixel size of the picture in [file], or null if it is not one. */
    fun sizeOf(file: File): Pair<Int, Int>? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        return if (bounds.outWidth > 0) bounds.outWidth to bounds.outHeight else null
    }
}
