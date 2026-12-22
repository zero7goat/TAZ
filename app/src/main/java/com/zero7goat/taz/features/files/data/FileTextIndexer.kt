package com.zero7goat.taz.features.files.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.Log
import android.media.ExifInterface
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.zero7goat.taz.core.database.FileTextEntity
import com.zero7goat.taz.core.database.FileTextSource
import com.zero7goat.taz.core.database.TazDatabase
import com.zero7goat.taz.core.security.FieldCipher
import com.zero7goat.taz.core.security.KeystoreFieldCipher
import com.zero7goat.taz.core.security.VaultMode
import com.zero7goat.taz.core.settings.FeaturePrefs
import com.zero7goat.taz.core.storage.FileAccess
import com.zero7goat.taz.core.storage.VaultFileStore
import com.zero7goat.taz.core.storage.VaultPaths
import com.zero7goat.taz.features.files.domain.PreviewKind
import com.zero7goat.taz.features.files.domain.previewKind
import java.io.File
import java.util.UUID
import java.util.concurrent.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Raise this when reading gets better: every file is then read again in the background. */
const val FILE_TEXT_READER_VERSION = 1

private const val MAX_CHARS = 100_000

/** The searchable form of raw text: blank runs collapsed, cut to a sensible size, null when empty. */
internal fun tidyFileText(raw: String): String? = raw
    .replace('\u0000', ' ')
    .replace(Regex("[ \\t\\u00A0]+"), " ")
    .replace(Regex(" ?\\r?\\n ?"), "\n")
    .replace(Regex("\\n{3,}"), "\n\n")
    .trim()
    .take(MAX_CHARS)
    .takeIf { text -> text.any { it.isLetterOrDigit() } }

/** Keeps the readable text of files encrypted, bound to the file it belongs to. */
class FileTextCipher(private val cipher: FieldCipher = KeystoreFieldCipher()) {
    fun encrypt(fileId: String, text: String): ByteArray = cipher.encrypt(text, "file_text:$fileId")

    /** Null when it cannot be decrypted; it can always be read again from the file. */
    fun decrypt(entity: FileTextEntity): String? = try {
        entity.textCipher?.let { cipher.decrypt(it, "file_text:${entity.fileId}") }
    } catch (e: Exception) {
        null
    }
}

/** Reads the words in stored files in the background, so search can find them. Nothing leaves the phone. */
object FileTextIndexer {
    private const val WORK = "taz-read-files"

    /** Two runs must not read the same files, and switching the feature off waits for the current file. */
    internal val running = Mutex()

    /** Reads any file that has not been read yet. Cheap when there is nothing to do. */
    fun schedule(context: Context) {
        if (VaultMode.isDecoy) return
        try {
            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK, ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<FileTextWorker>()
                    .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                    .build()
            )
        } catch (e: Exception) {
            // WorkManager unavailable this time; tried again next start.
        }
    }

    /** Turns "search inside files" on or off. Off also deletes everything that was read. */
    suspend fun setEnabled(context: Context, on: Boolean) {
        val app = context.applicationContext
        FeaturePrefs(app).setSearchInsideFiles(on)
        if (on) {
            schedule(app)
        } else {
            WorkManager.getInstance(app).cancelUniqueWork(WORK)
            running.withLock { TazDatabase.getInstance(app).fileTextDao().deleteAll() }
        }
    }
}

class FileTextWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = applicationContext
        val prefs = FeaturePrefs(app)
        val database = TazDatabase.getInstance(app)
        val dao = database.fileTextDao()
        val repository = FileRepository(
            dao = database.fileDao(),
            store = VaultFileStore(VaultPaths.root(app)),
            cipher = FileAccess.cipher(),
            appContext = app
        )
        val textCipher = FileTextCipher()
        val seen = HashSet<String>()
        FileTextReader(app, repository).use { reader ->
            while (true) {
                // Asked again after each file: more may have been imported meanwhile.
                val file = dao.filesToRead(FILE_TEXT_READER_VERSION).firstOrNull { it.id !in seen } ?: break
                seen += file.id
                FileTextIndexer.running.withLock {
                    currentCoroutineContext().ensureActive()
                    if (VaultMode.isDecoy || !prefs.current().searchInsideFiles) return@withContext Result.success()
                    val (source, text) = try {
                        reader.read(file)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w("TazFileText", "A file could not be read: ${e.javaClass.simpleName}")
                        FileTextSource.NONE to null
                    } catch (e: OutOfMemoryError) {
                        FileTextSource.NONE to null
                    } catch (e: LinkageError) {
                        FileTextSource.NONE to null // a picture format this build has no decoder for
                    }
                    try {
                        dao.upsert(
                            FileTextEntity(
                                fileId = file.id,
                                textCipher = text?.let { textCipher.encrypt(file.id, it) },
                                source = (if (text == null) FileTextSource.NONE else source).key,
                                readerVersion = FILE_TEXT_READER_VERSION,
                                readAt = System.currentTimeMillis()
                            )
                        )
                    } catch (e: android.database.sqlite.SQLiteConstraintException) {
                        // The file was deleted for good while it was being read.
                    }
                }
            }
        }
        Result.success()
    }
}

/** Finds the text in one file at a time. The OCR engine is only started when a file needs it. */
private class FileTextReader(private val context: Context, private val repository: FileRepository) : AutoCloseable {

    private val workDir = File(context.cacheDir, "reading")
    private var engine: OcrEngine? = null
    private var engineTried = false

    init {
        workDir.deleteRecursively() // left behind if an earlier run was killed
    }

    suspend fun read(file: FileEntity): Pair<FileTextSource, String?> = when (previewKind(file.mimeType, file.displayName)) {
        PreviewKind.TEXT -> FileTextSource.PLAIN to readPlain(file)
        PreviewKind.IMAGE -> FileTextSource.OCR to readImage(file)
        PreviewKind.PDF -> readPdf(file)
        PreviewKind.NONE -> FileTextSource.NONE to null
    }

    private fun readPlain(file: FileEntity): String? {
        val bytes = repository.openContent(file)?.use { it.readUpTo(MAX_TEXT_BYTES) } ?: return null
        return tidyFileText(String(bytes, Charsets.UTF_8))
    }

    private fun readImage(file: FileEntity): String? {
        if (file.sizeBytes > MAX_IMAGE_BYTES) return null
        // Decoded from memory: a photo is never written out in the clear just to be searched.
        val bytes = repository.openContent(file)?.use { it.readBytes() } ?: return null
        val bitmap = decode(bytes) ?: return null
        return try {
            ocr()?.read(bitmap)?.let(::tidyFileText)
        } finally {
            bitmap.recycle()
        }
    }

    private suspend fun readPdf(file: FileEntity): Pair<FileTextSource, String?> {
        // Android's PDF reader needs a real file: a private copy, deleted right after.
        workDir.mkdirs()
        val copy = File(workDir, UUID.randomUUID().toString())
        try {
            repository.openContent(file)?.use { input -> copy.outputStream().use { input.copyTo(it) } }
                ?: return FileTextSource.NONE to null
            textLayer(copy)?.let { return FileTextSource.PDF to it }
            return ParcelFileDescriptor.open(copy, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                PdfRenderer(descriptor).use { pdf -> FileTextSource.OCR to ocrPages(pdf) }
            }
        } finally {
            copy.delete()
        }
    }

    private fun textLayer(file: File): String? {
        if (file.length() > MAX_PDF_TEXT_BYTES) return null
        return try {
            PDFBoxResourceLoader.init(context)
            PDDocument.load(file, MemoryUsageSetting.setupMainMemoryOnly()).use { pdf ->
                val stripper = PDFTextStripper().apply { endPage = MAX_TEXT_PAGES }
                tidyFileText(stripper.getText(pdf))
            }
        } catch (e: Exception) {
            null // password-protected or damaged: the pages may still be readable as pictures
        }
    }

    private suspend fun ocrPages(pdf: PdfRenderer): String? {
        val reader = ocr() ?: return null
        val text = StringBuilder()
        for (index in 0 until minOf(pdf.pageCount, MAX_OCR_PAGES)) {
            currentCoroutineContext().ensureActive()
            val bitmap = pdf.openPage(index).use { page ->
                val width = OCR_PAGE_WIDTH
                val height = (width.toFloat() * page.height / page.width.coerceAtLeast(1)).toInt().coerceIn(1, 4000)
                Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                    it.eraseColor(android.graphics.Color.WHITE)
                    page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                }
            }
            try {
                text.append(reader.read(bitmap)).append('\n')
            } finally {
                bitmap.recycle()
            }
        }
        return tidyFileText(text.toString())
    }

    private fun ocr(): OcrEngine? {
        if (!engineTried) {
            engineTried = true
            engine = OcrEngine.open(context)
        }
        return engine
    }

    private fun decode(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_IMAGE_SIDE) sample *= 2
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val rotation = try {
            when (ExifInterface(bytes.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } catch (e: Exception) {
            0
        }
        if (rotation == 0) return bitmap
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(rotation.toFloat()) }, true)
            .also { if (it !== bitmap) bitmap.recycle() }
    }

    override fun close() {
        engine?.close()
        workDir.deleteRecursively()
    }

    private fun java.io.InputStream.readUpTo(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (out.size() < limit) {
            val n = read(buffer, 0, minOf(buffer.size, limit - out.size()))
            if (n < 0) break
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    private companion object {
        const val MAX_TEXT_BYTES = 256 * 1024
        const val MAX_IMAGE_BYTES = 40L * 1024 * 1024
        const val MAX_IMAGE_SIDE = 2600
        const val MAX_PDF_TEXT_BYTES = 60L * 1024 * 1024
        const val MAX_TEXT_PAGES = 300
        const val MAX_OCR_PAGES = 10
        const val OCR_PAGE_WIDTH = 1600
    }
}
