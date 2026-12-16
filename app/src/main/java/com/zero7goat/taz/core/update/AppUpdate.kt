package com.zero7goat.taz.core.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** The newest TAZ release published on GitHub. */
data class ReleaseInfo(
    val versionName: String,
    val apkUrl: String,
    val apkSize: Long,
    val checksumUrl: String,
    val notes: String
)

/**
 * Manual update check against TAZ's GitHub releases.
 *
 * This is the only part of TAZ that uses the internet, and only when the user taps
 * "Check for updates". It sends no vault data: just a plain request for the latest release,
 * then (if the user agrees) the APK download. Before Android's installer is opened the APK must
 * match the published SHA-256 checksum, be TAZ itself, be newer than the installed version, and be
 * signed with the same key as the installed app, so a tampered file is never offered.
 * Android keeps all app data when an app is updated with the same signing key.
 */
object AppUpdate {
    private const val LATEST_URL = "https://api.github.com/repos/zero7goat/TAZ/releases/latest"
    /** Redirects to /releases/tag/<tag>. Used when the API refuses (it allows 60 requests an hour per network). */
    private const val LATEST_PAGE = "https://github.com/zero7goat/TAZ/releases/latest"
    private const val DOWNLOAD_BASE = "https://github.com/zero7goat/TAZ/releases/download"
    private const val MAX_APK_BYTES = 150L * 1024 * 1024
    private const val UPDATE_DIR = "updates"

    /** Reads the GitHub "latest release" JSON. Null when it has no APK with a checksum next to it. */
    fun parseRelease(json: String): ReleaseInfo? {
        val root = JSONObject(json)
        if (root.optBoolean("draft") || root.optBoolean("prerelease")) return null
        val version = root.optString("tag_name").trim().removePrefix("v").removePrefix("V")
        if (version.isEmpty()) return null
        val assets = root.optJSONArray("assets") ?: return null
        var apk: JSONObject? = null
        var checksum: JSONObject? = null
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name").lowercase()
            when {
                name.endsWith(".apk") && apk == null -> apk = asset
                name.endsWith(".apk.sha256") && checksum == null -> checksum = asset
            }
        }
        val apkUrl = apk?.optString("browser_download_url").orEmpty()
        val checksumUrl = checksum?.optString("browser_download_url").orEmpty()
        if (!apkUrl.startsWith("https://") || !checksumUrl.startsWith("https://")) return null
        return ReleaseInfo(
            versionName = version,
            apkUrl = apkUrl,
            apkSize = apk?.optLong("size") ?: 0L,
            checksumUrl = checksumUrl,
            notes = root.optString("body").trim()
        )
    }

    /** Compares dotted versions number by number: "2.10" is newer than "2.9". */
    fun isNewer(candidate: String, installed: String): Boolean {
        val a = versionParts(candidate)
        val b = versionParts(installed)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun versionParts(version: String): List<Int> =
        version.split('.', '-', ' ').map { part -> part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }

    /** First word of a ".sha256" file ("<hex>  TAZ-2.2.apk"), lower-cased, or null if it isn't a hash. */
    fun parseChecksum(text: String): String? {
        val hex = text.trim().split(Regex("\\s+")).firstOrNull()?.lowercase() ?: return null
        return hex.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
    }

    /** Short release notes for the dialog: markdown markers removed, the download section dropped. */
    fun shortNotes(body: String, maxLines: Int = 12): String =
        body.lineSequence()
            .takeWhile { !it.trim().startsWith("### Download", ignoreCase = true) }
            .map { it.trim().replace("**", "").replace("`", "") }
            .filter { it.isNotEmpty() && !it.startsWith("## ") }
            .map { if (it.startsWith("### ")) it.removePrefix("### ") else it.replaceFirst(Regex("^[-*] "), "• ") }
            .take(maxLines)
            .joinToString("\n")

    fun installedVersion(context: Context): String =
        runCatching { packageInfo(context.packageManager, context.packageName, 0).versionName }.getOrNull() ?: "?"

    suspend fun fetchLatest(): ReleaseInfo? = withContext(Dispatchers.IO) {
        try {
            parseRelease(readText(LATEST_URL, maxBytes = 1024 * 1024))
        } catch (e: UpdateException) {
            throw e
        } catch (e: IOException) {
            // Usually the API's hourly limit on shared mobile networks: read the releases page instead.
            latestFromReleasePage() ?: throw e
        }
    }

    /** Tag from the releases page redirect. Release files are named TAZ-<version>.apk and TAZ-<version>.apk.sha256. */
    private fun latestFromReleasePage(): ReleaseInfo? {
        val connection = URL(LATEST_PAGE).openConnection() as HttpURLConnection
        val location = try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", "TAZ-Android")
            connection.responseCode
            connection.getHeaderField("Location")
        } finally {
            connection.disconnect()
        } ?: return null
        return releaseFromTagUrl(location)
    }

    /** Builds the release from ".../releases/tag/v2.3", or null if the address isn't one. */
    fun releaseFromTagUrl(location: String): ReleaseInfo? {
        val prefix = "https://github.com/zero7goat/TAZ/releases/tag/"
        if (!location.startsWith(prefix)) return null
        val tag = location.removePrefix(prefix).substringBefore('?').substringBefore('#')
        if (tag.isEmpty() || !tag.all { it.isLetterOrDigit() || it in "._-" }) return null
        val version = tag.removePrefix("v").removePrefix("V")
        if (version.isEmpty() || !version.first().isDigit()) return null
        val apk = "$DOWNLOAD_BASE/$tag/TAZ-$version.apk"
        return ReleaseInfo(versionName = version, apkUrl = apk, apkSize = 0L, checksumUrl = "$apk.sha256", notes = "")
    }

    /**
     * Downloads and checks the update. Returns the verified APK file, or throws [UpdateException]
     * with a message that can be shown as is.
     */
    suspend fun download(context: Context, release: ReleaseInfo, onProgress: (Float) -> Unit): File =
        withContext(Dispatchers.IO) {
            val expected = parseChecksum(readText(release.checksumUrl, maxBytes = 4096))
                ?: throw UpdateException("The update's checksum couldn't be read. Try again later.")
            val dir = File(context.cacheDir, UPDATE_DIR)
            dir.deleteRecursively()
            dir.mkdirs()
            val target = File(dir, "TAZ-update.apk")
            val digest = MessageDigest.getInstance("SHA-256")
            val connection = open(release.apkUrl)
            try {
                val total = connection.contentLengthLong.takeIf { it > 0 } ?: release.apkSize
                if (total > MAX_APK_BYTES) throw UpdateException("The update file is unexpectedly large.")
                var read = 0L
                connection.inputStream.use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            read += n
                            if (read > MAX_APK_BYTES) throw UpdateException("The update file is unexpectedly large.")
                            output.write(buffer, 0, n)
                            digest.update(buffer, 0, n)
                            if (total > 0) onProgress((read.toFloat() / total).coerceIn(0f, 1f))
                        }
                    }
                }
            } catch (e: Exception) {
                target.delete()
                throw e
            } finally {
                connection.disconnect()
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (actual != expected) {
                target.delete()
                throw UpdateException("The download didn't match the published checksum, so it wasn't installed.")
            }
            verifyApk(context, target)
            target
        }

    /** Same package, newer version, same signing key as the installed TAZ. */
    private fun verifyApk(context: Context, apk: File) {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        val candidate = (if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageArchiveInfo(apk.path, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION") pm.getPackageArchiveInfo(apk.path, flags)
        }) ?: fail(apk, "The downloaded file isn't a valid app.")
        if (candidate.packageName != context.packageName) fail(apk, "The downloaded file isn't TAZ.")
        val installed = packageInfo(pm, context.packageName, flags)
        if (versionCode(candidate) <= versionCode(installed)) fail(apk, "The download isn't newer than this version.")
        if (signerDigests(candidate) != signerDigests(installed) || signerDigests(installed).isEmpty()) {
            fail(apk, "The update isn't signed by TAZ's developer, so it wasn't installed.")
        }
    }

    private fun fail(apk: File, message: String): Nothing {
        apk.delete()
        throw UpdateException(message)
    }

    @Suppress("DEPRECATION")
    private fun signerDigests(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= 28) {
            val signing = info.signingInfo ?: return emptySet()
            if (signing.hasMultipleSigners()) signing.apkContentsSigners else signing.signingCertificateHistory
        } else {
            info.signatures
        } ?: return emptySet()
        val sha = MessageDigest.getInstance("SHA-256")
        return signatures.map { sig -> sha.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()
    }

    @Suppress("DEPRECATION")
    private fun versionCode(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()

    private fun packageInfo(pm: PackageManager, name: String, flags: Int): PackageInfo =
        if (Build.VERSION.SDK_INT >= 33) pm.getPackageInfo(name, PackageManager.PackageInfoFlags.of(flags.toLong()))
        else @Suppress("DEPRECATION") pm.getPackageInfo(name, flags)

    /** Android 8+ asks the user once to let TAZ install updates. */
    fun canInstall(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(context: Context) {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** Hands the verified APK to Android's installer, which updates TAZ in place and keeps its data. */
    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    /** Removes a downloaded update that is no longer needed. */
    fun clearDownloads(context: Context) {
        File(context.cacheDir, UPDATE_DIR).deleteRecursively()
    }

    private fun open(url: String): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", "TAZ-Android")
        connection.setRequestProperty("Accept", "application/vnd.github+json, application/octet-stream")
        val code = connection.responseCode
        if (code !in 200..299) {
            connection.disconnect()
            throw IOException("HTTP $code")
        }
        if (connection.url.protocol != "https") {
            connection.disconnect()
            throw UpdateException("The update server answered insecurely.")
        }
        return connection
    }

    private fun readText(url: String, maxBytes: Int): String {
        val connection = open(url)
        try {
            val bytes = connection.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (out.size() + n > maxBytes) throw UpdateException("The update server sent too much data.")
                    out.write(buffer, 0, n)
                }
                out.toByteArray()
            }
            return String(bytes, Charsets.UTF_8)
        } finally {
            connection.disconnect()
        }
    }
}

class UpdateException(message: String) : Exception(message)
