package com.zero7goat.taz.core.scan

import java.io.OutputStream
import kotlin.math.roundToInt

/** One finished page: a JPEG and its size in pixels. */
class ScanPageImage(val jpeg: ByteArray, val width: Int, val height: Int)

/**
 * Writes scanned pages as a PDF, one JPEG per page, taking the pages one at a time so a long scan
 * doesn't fill the phone's memory. Pure Kotlin, unit tested.
 */
object ScanPdf {
    private const val SHORT_SIDE = 595 // A4 in points
    private const val MAX_SIDE = 14_000

    fun write(out: OutputStream, pageCount: Int, page: (Int) -> ScanPageImage) {
        require(pageCount > 0)
        var at = 0L
        val starts = LongArray(3 + pageCount * 3)
        fun put(bytes: ByteArray) {
            out.write(bytes)
            at += bytes.size
        }
        fun put(text: String) = put(text.toByteArray(Charsets.ISO_8859_1))
        fun begin(id: Int) {
            starts[id] = at
            put("$id 0 obj\n")
        }
        put("%PDF-1.4\n%\u00e2\u00e3\u00cf\u00d3\n")
        begin(1)
        put("<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
        begin(2)
        put("<< /Type /Pages /Count $pageCount /Kids [${(0 until pageCount).joinToString(" ") { "${3 + it * 3} 0 R" }}] >>\nendobj\n")
        for (i in 0 until pageCount) {
            val image = page(i)
            val scale = SHORT_SIDE.toDouble() / minOf(image.width, image.height)
            val w = (image.width * scale).roundToInt().coerceIn(1, MAX_SIDE)
            val h = (image.height * scale).roundToInt().coerceIn(1, MAX_SIDE)
            val id = 3 + i * 3
            begin(id)
            put(
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $w $h] " +
                    "/Resources << /XObject << /Im0 ${id + 2} 0 R >> >> /Contents ${id + 1} 0 R >>\nendobj\n"
            )
            val draw = "q $w 0 0 $h 0 0 cm /Im0 Do Q"
            begin(id + 1)
            put("<< /Length ${draw.length} >>\nstream\n$draw\nendstream\nendobj\n")
            begin(id + 2)
            put(
                "<< /Type /XObject /Subtype /Image /Width ${image.width} /Height ${image.height} " +
                    "/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${image.jpeg.size} >>\nstream\n"
            )
            put(image.jpeg)
            put("\nendstream\nendobj\n")
        }
        val table = at
        put("xref\n0 ${starts.size}\n0000000000 65535 f \n")
        for (id in 1 until starts.size) put(starts[id].toString().padStart(10, '0') + " 00000 n \n")
        put("trailer\n<< /Size ${starts.size} /Root 1 0 R >>\nstartxref\n$table\n%%EOF\n")
        out.flush()
    }
}
