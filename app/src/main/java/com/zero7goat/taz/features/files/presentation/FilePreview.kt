package com.zero7goat.taz.features.files.presentation

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.os.ParcelFileDescriptor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.zero7goat.taz.features.files.data.FileEntity
import java.io.File
import java.util.concurrent.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A PDF being opened for the viewer. */
sealed interface PdfState {
    data object Loading : PdfState

    /** The stored copy is missing, or its recorded path is not a safe one. */
    data object Missing : PdfState

    /** It could not be read: damaged, or protected with a password. */
    data object Failed : PdfState

    data class Ready(val document: PdfPreviewDocument) : PdfState
}

private const val MAX_IMAGE_DIMENSION = 2048

/** Opens a PDF on a background thread and releases it when it leaves the screen. */
@Composable
fun rememberPdfState(file: FileEntity, resolveBlob: (FileEntity) -> File?): State<PdfState> =
    produceState<PdfState>(PdfState.Loading, file.id, file.storedPath) {
        val loaded = withContext(Dispatchers.IO) { loadPdf(resolveBlob(file)) }
        value = loaded
        awaitDispose {
            if (loaded is PdfState.Ready) {
                CoroutineScope(Dispatchers.IO).launch { loaded.document.close() }
            }
        }
    }

private suspend fun loadPdf(blob: File?): PdfState {
    if (blob == null || !blob.isFile) return PdfState.Missing
    val document = PdfPreviewDocument.open(blob)
    if (document == null || document.pageCount == 0) {
        document?.close()
        return PdfState.Failed
    }
    try {
        currentCoroutineContext().ensureActive()
    } catch (e: CancellationException) {
        document.close()
        throw e
    }
    return PdfState.Ready(document)
}

/** A decoded image and the size of the original file in pixels (after EXIF rotation). */
class DecodedImage(val bitmap: ImageBitmap, val originalWidth: Int, val originalHeight: Int)

/**
 * Decodes an image for the full-screen viewer: downsampled so its longer side is at most
 * [maxDimension] pixels, plus the original pixel size (used for "actual size"). Null if it cannot
 * be decoded. Runs on the calling thread; call it off the main thread.
 */
fun decodeImageForViewer(file: File, maxDimension: Int = MAX_IMAGE_DIMENSION): DecodedImage? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    try {
        BitmapFactory.decodeFile(file.path, bounds)
    } catch (e: Exception) {
        return null
    }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val bitmap = decodeImage(file, maxDimension) ?: return null
    val rotated = exifRotation(file) % 180 != 0
    return DecodedImage(
        bitmap = bitmap.asImageBitmap(),
        originalWidth = if (rotated) bounds.outHeight else bounds.outWidth,
        originalHeight = if (rotated) bounds.outWidth else bounds.outHeight
    )
}

/** Decodes a downsampled copy so large photos cannot exhaust memory. Returns null if it cannot be decoded. */
private fun decodeImage(file: File, maxDimension: Int = MAX_IMAGE_DIMENSION): Bitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxDimension ||
            bounds.outHeight / (sample * 2) >= maxDimension
        ) {
            sample *= 2
        }
        val bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null

        val rotation = exifRotation(file)
        if (rotation == 0) {
            bitmap
        } else {
            val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }
    } catch (e: Exception) {
        null
    } catch (e: OutOfMemoryError) {
        null
    }
}

private fun exifRotation(file: File): Int =
    try {
        when (ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    } catch (e: Exception) {
        0
    }

/**
 * A PDF opened for rendering with the platform PdfRenderer. The renderer allows one page at a
 * time, so rendering and closing are serialized.
 */
class PdfPreviewDocument private constructor(
    /** The plain private copy being shown. */
    val file: File,
    private val descriptor: ParcelFileDescriptor,
    private val renderer: PdfRenderer
) {
    val pageCount: Int = renderer.pageCount

    private val lock = Any()
    private var closed = false
    private val aspects = HashMap<Int, Float>()

    /** Height divided by width of page [index] (1.414 for A4 portrait); 1.414 if it cannot be read. */
    suspend fun pageAspect(index: Int): Float = withContext(Dispatchers.IO) {
        synchronized(lock) {
            aspects[index]?.let { return@synchronized it }
            if (closed || index !in 0 until pageCount) return@synchronized DEFAULT_ASPECT
            val aspect = try {
                val page = renderer.openPage(index)
                try {
                    if (page.width > 0) page.height.toFloat() / page.width else DEFAULT_ASPECT
                } finally {
                    page.close()
                }
            } catch (e: Exception) {
                DEFAULT_ASPECT
            }
            aspects[index] = aspect
            aspect
        }
    }

    suspend fun renderPage(index: Int, targetWidthPx: Int): Bitmap? = withContext(Dispatchers.IO) {
        synchronized(lock) {
            if (closed || index !in 0 until pageCount) return@synchronized null
            try {
                val page = renderer.openPage(index)
                try {
                    val width = targetWidthPx.coerceIn(200, 2400)
                    val height = (width.toFloat() * page.height / page.width).toInt().coerceIn(1, 6000)
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(android.graphics.Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap
                } finally {
                    page.close()
                }
            } catch (e: Exception) {
                null
            } catch (e: OutOfMemoryError) {
                null
            }
        }
    }

    fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            try {
                renderer.close()
            } catch (e: Exception) {
                // Already closed or invalid; nothing else to release.
            }
            try {
                descriptor.close()
            } catch (e: Exception) {
                // Same.
            }
        }
    }

    companion object {
        private const val DEFAULT_ASPECT = 1.414f

        /** Returns null if the file is not a readable PDF (corrupt, or password protected). */
        fun open(file: File): PdfPreviewDocument? {
            var descriptor: ParcelFileDescriptor? = null
            return try {
                descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                PdfPreviewDocument(file, descriptor, PdfRenderer(descriptor))
            } catch (e: Exception) {
                try {
                    descriptor?.close()
                } catch (closeError: Exception) {
                    // Ignore.
                }
                null
            }
        }
    }
}

