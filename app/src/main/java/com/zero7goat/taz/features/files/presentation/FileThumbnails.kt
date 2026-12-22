package com.zero7goat.taz.features.files.presentation

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.zero7goat.taz.features.files.data.FileEntity
import com.zero7goat.taz.features.files.data.FileRepository
import com.zero7goat.taz.features.files.domain.FileCategory
import com.zero7goat.taz.features.files.domain.fileCategory
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Small previews of images for the Files list and grid. Images are decrypted and scaled down in
 * memory only: no preview is ever written to disk. The cache is emptied when TAZ locks, and files
 * with their own lock never get a preview.
 */
object FileThumbnails {

    private const val MAX_SOURCE_BYTES = 40L * 1024 * 1024
    private val cache = object : LruCache<String, ImageBitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    // Goes up at every lock, so a preview still being read then is not kept.
    private val generation = java.util.concurrent.atomic.AtomicInteger()
    // A few at a time, so scrolling a long grid does not decrypt dozens of images at once.
    private val permits = Semaphore(3)

    fun canPreview(file: FileEntity): Boolean =
        !file.isLocked && file.sizeBytes in 1..MAX_SOURCE_BYTES &&
            fileCategory(file.mimeType, file.displayName) == FileCategory.IMAGE

    fun cached(file: FileEntity, sizePx: Int): ImageBitmap? = cache.get(key(file, sizePx))

    suspend fun load(repository: FileRepository, file: FileEntity, sizePx: Int): ImageBitmap? {
        if (!canPreview(file)) return null
        val key = key(file, sizePx)
        val started = generation.get()
        cache.get(key)?.let { return it }
        return permits.withPermit {
            withContext(Dispatchers.IO) {
                try {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    repository.openContent(file)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return@withContext null
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
                    val options = BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, sizePx) }
                    val bitmap = repository.openContent(file)?.use { input: InputStream -> BitmapFactory.decodeStream(input, null, options) }
                        ?: return@withContext null
                    bitmap.asImageBitmap().also { if (generation.get() == started) cache.put(key, it) }
                } catch (e: Exception) {
                    null // a damaged image just shows its icon
                } catch (e: OutOfMemoryError) {
                    null
                }
            }
        }
    }

    /** Forgets every preview. Called when TAZ locks. One still being read then is not kept either. */
    fun clear() {
        generation.incrementAndGet()
        cache.evictAll()
    }

    /** The largest power of two that keeps the shorter side at least [target] pixels. */
    internal fun sampleSize(width: Int, height: Int, target: Int): Int {
        var sample = 1
        val shorter = minOf(width, height)
        while (shorter / (sample * 2) >= target) sample *= 2
        return sample
    }

    private fun key(file: FileEntity, sizePx: Int) = "${file.id}|${file.updatedAt}|$sizePx"
}
