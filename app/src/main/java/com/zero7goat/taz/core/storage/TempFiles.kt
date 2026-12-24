package com.zero7goat.taz.core.storage

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Process
import android.os.SystemClock
import com.zero7goat.taz.core.database.TazDatabase
import com.zero7goat.taz.features.files.data.FileRepository
import com.zero7goat.taz.features.files.data.ImportResult
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The readable temporary files TAZ needs for a moment (a recording, a scan, a picture being marked
 * up, a copy for another app). They are deleted right after use; this removes what stays behind
 * when Android stops TAZ in the middle.
 */
object TempFiles {
    const val CAPTURE_DIR = "capture"
    private val WORK_DIRS = listOf("making", "markup", "reading", FileAccess.VIEW_DIR)
    private const val SHARE_KEEP_MS = 60 * 60 * 1000L
    private val done = AtomicBoolean(false)

    /**
     * Once per start: moves finished recordings, photos and scans that were never saved into the
     * vault, and deletes everything else that is older than this start.
     */
    suspend fun cleanUpOnce(context: Context) {
        if (!done.compareAndSet(false, true)) return
        val app = context.applicationContext
        val started = System.currentTimeMillis() - (SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime())
        withContext(Dispatchers.IO) {
            WORK_DIRS.forEach { deleteOlder(File(app.cacheDir, it), started) }
            // Another app may still be reading a shared copy, so a recent one stays a little longer.
            deleteOlder(File(app.cacheDir, ShareStaging.SHARE_DIR), minOf(started, System.currentTimeMillis() - SHARE_KEEP_MS))
            rescueCaptures(app, started)
        }
    }

    private suspend fun rescueCaptures(app: Context, before: Long) {
        val left = File(app.cacheDir, CAPTURE_DIR).listFiles()?.filter { it.isFile && it.lastModified() < before }.orEmpty()
        if (left.isEmpty()) return
        val files = FileRepository(TazDatabase.getInstance(app).fileDao(), VaultFileStore(VaultPaths.root(app)), app, cipher = FileAccess.cipher())
        left.forEach { file ->
            // Only a file that opens is worth keeping: a recording cut off half-way has no ending and can't be played.
            val saved = if (!opens(file)) true else try {
                files.importUri(Uri.fromFile(file), folderId = null) is ImportResult.Imported
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false // kept in TAZ's private storage and tried again next start
            }
            if (saved) file.delete()
        }
    }

    private fun opens(file: File): Boolean = try {
        when (file.extension.lowercase()) {
            "jpg" -> BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(file.path, it) }.outWidth > 0
            "pdf" -> file.length() > 1024 && file.inputStream().use { input -> ByteArray(5).also { input.read(it) } }.decodeToString() == "%PDF-" &&
                java.io.RandomAccessFile(file, "r").use { raf -> raf.seek(maxOf(0, raf.length() - 32)); ByteArray(32).also { raf.read(it) }.decodeToString().contains("%%EOF") }
            else -> {
                val reader = MediaMetadataRetriever()
                try {
                    reader.setDataSource(file.path)
                    (reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0) > 0
                } finally {
                    reader.release()
                }
            }
        }
    } catch (e: Exception) {
        false
    }

    /** Deletes what is directly in [dir] and was last changed before [before]. */
    internal fun deleteOlder(dir: File, before: Long) {
        dir.listFiles()?.forEach { if (it.lastModified() < before) it.deleteRecursively() }
    }

    /** Deletes every temporary file, whatever its age. For "erase all data". */
    fun deleteAll(context: Context) {
        context.applicationContext.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
    }
}
