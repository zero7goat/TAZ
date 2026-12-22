package com.zero7goat.taz.features.files.data

import android.content.Context
import android.graphics.Bitmap
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.Closeable
import java.io.File
import java.io.IOException

/**
 * Reads printed text in pictures, on the device, with Tesseract. The English model ships inside the
 * app and is copied once to private storage, because the library can only open real files. Not
 * thread-safe: one engine per job, closed when the job ends.
 */
class OcrEngine private constructor(private val api: TessBaseAPI) : Closeable {

    /** The text in [bitmap], or "" when what was found looks like noise rather than words. */
    fun read(bitmap: Bitmap): String {
        val image = if (bitmap.config == Bitmap.Config.ARGB_8888) bitmap else bitmap.copy(Bitmap.Config.ARGB_8888, false)
        return try {
            api.setImage(image)
            val text = api.utF8Text.orEmpty()
            if (api.meanConfidence() < MIN_CONFIDENCE) "" else text
        } finally {
            api.clear()
            if (image !== bitmap) image.recycle()
        }
    }

    override fun close() = api.recycle()

    companion object {
        private const val MIN_CONFIDENCE = 45
        private const val LANGUAGE = "eng"

        /** Null when the engine cannot start (for example, no free space for the model). */
        fun open(context: Context): OcrEngine? = try {
            val api = TessBaseAPI()
            if (api.init(prepareModel(context).path, LANGUAGE)) {
                api.pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO
                OcrEngine(api)
            } else {
                api.recycle()
                null
            }
        } catch (e: Exception) {
            null
        } catch (e: LinkageError) {
            null // no native library for this processor
        }

        /** The folder that holds "tessdata/", with the bundled model in it. */
        private fun prepareModel(context: Context): File {
            val root = File(context.noBackupFilesDir, "ocr")
            val folder = File(root, "tessdata")
            if (!folder.isDirectory && !folder.mkdirs()) throw IOException("Cannot create the model folder")
            val asset = "tessdata/$LANGUAGE.traineddata"
            val target = File(folder, "$LANGUAGE.traineddata")
            val expected = context.assets.open(asset).use { it.available().toLong() }
            if (target.length() != expected) {
                val part = File(folder, "$LANGUAGE.part")
                context.assets.open(asset).use { input -> part.outputStream().use { input.copyTo(it) } }
                if (!part.renameTo(target)) throw IOException("Cannot store the model")
            }
            return root
        }
    }
}
