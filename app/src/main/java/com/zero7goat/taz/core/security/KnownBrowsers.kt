package com.zero7goat.taz.core.security

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

/**
 * The browsers TAZ believes when they say which website is open. Any app can claim to show a
 * site, so the name alone is not enough: the app must also be signed by the browser's maker.
 * Taken from Google's public list of browsers trusted with passkeys (December 2026).
 */
object KnownBrowsers {
    private const val CHROME = "f0fd6c5b410f25cb25c3b53346c8972fae30f8ee7411df910480ad6b2d60db83"
    private const val CHROME_TEST = "3d7a1223019aa39d9ea0e3436ab7c0896bfb4fb679f4de5fe7c23f326c8f994a"
    private const val VANADIUM = "c6adb8b83c6d4c17d292afde56fd488a51d316ff8f2c11c5410223bff8a7dbb3"
    private const val FIREFOX = "a78b62a5165b4494b2fead9e76a280d22d937fee6251aece599446b2ea319b04"
    private const val FOCUS = "6203a473be36d64ee37f87fa500edbc79eab930610ab9b9fa4ca7d5c1f1b4ffc"
    private const val EDGE = "01e1999710a82c2749b4d50c445dc85d670b6136089d0a766a73827c82a1eac9"
    private const val BRAVE = "9c2db70513515fdbfbbc585b3edf3d7123d4dc67c94ffd306361c1d79bbf18ac"
    private const val VIVALDI = "e8a78544655ba8c09817f732768f5689b1662ec4b2bc5a0bc0ec138d33ca3d1e"
    private const val SAMSUNG = "34df0e7a9f1cf1892e45c056b4973cd81ccf148a4050d11aea4ac5a65f900a42"
    private const val OPERA = "5d6afbf87f652af04647ada0df634cf22370900b164b09d50bd23aa2cb5285b8"
    private const val OPERA_MINI = "57acbc525f1b2ebd19196cd6f014397cc910fd18841e0ae850febc3e1e593ff2"
    private const val YANDEX = "aca405ded8b25cb2e8c6da69425d2b4307d087c1276fc06ad5942731ccc51dba"

    /** Package name → SHA-256 of the certificates it may be signed with. */
    val signers: Map<String, Set<String>> = mapOf(
        "com.android.chrome" to setOf(CHROME),
        "com.chrome.beta" to setOf("da633d34b69e63ae2103b49d53ce052fc5f7f3c53aab94fdc2a208bdfd14249c", CHROME_TEST),
        "com.chrome.dev" to setOf("9044ee5fee4bbc5e21dd44665431c4eb1f1f71a32716a0bc927bcbb39233cabf", CHROME_TEST),
        "com.chrome.canary" to setOf("2019dfa1fb23efbf70c5bcd1443c5beab04f3f2ff4366e9ac1e3457639a24cfc"),
        "org.chromium.chrome" to setOf(VANADIUM),
        "app.vanadium.browser" to setOf(VANADIUM),
        "org.mozilla.firefox" to setOf(FIREFOX),
        "org.mozilla.firefox_beta" to setOf(FIREFOX),
        "org.mozilla.fenix" to setOf("5004779088e7f988d5bc5cc5f8798febf4f8cd084a1b2a46efd4c8ee4aeaf211"),
        "org.mozilla.focus" to setOf(FOCUS),
        "org.mozilla.klar" to setOf(FOCUS),
        "com.microsoft.emmx" to setOf(EDGE),
        "com.microsoft.emmx.beta" to setOf(EDGE),
        "com.microsoft.emmx.dev" to setOf(EDGE),
        "com.microsoft.emmx.canary" to setOf(EDGE),
        "com.brave.browser" to setOf(BRAVE),
        "com.brave.browser_beta" to setOf(BRAVE),
        "com.brave.browser_nightly" to setOf(BRAVE),
        "com.vivaldi.browser" to setOf(VIVALDI),
        "com.vivaldi.browser.snapshot" to setOf(VIVALDI),
        "com.sec.android.app.sbrowser" to setOf(SAMSUNG),
        "com.sec.android.app.sbrowser.beta" to setOf(SAMSUNG),
        "com.duckduckgo.mobile.android" to setOf("bb7bb31c573c46a1da7fc5c528a6acf432108456feec50810c7f33694eb3d2d4"),
        "com.opera.browser" to setOf(OPERA),
        "com.opera.browser.beta" to setOf(OPERA),
        "com.opera.mini.native" to setOf(OPERA_MINI),
        "com.yandex.browser" to setOf(YANDEX)
    )

    /** The same list the way androidx.credentials wants it. */
    val credentialsJson: String by lazy {
        signers.entries.joinToString(",", "{\"apps\":[", "]}") { (name, prints) ->
            val signatures = prints.joinToString(",") { print ->
                "{\"build\":\"release\",\"cert_fingerprint_sha256\":\"${print.uppercase().chunked(2).joinToString(":")}\"}"
            }
            "{\"type\":\"android\",\"info\":{\"package_name\":\"$name\",\"signatures\":[$signatures]}}"
        }
    }

    fun matches(packageName: String, prints: Set<String>): Boolean =
        prints.isNotEmpty() && signers[packageName]?.containsAll(prints) == true

    /** True if [packageName], as installed on this phone, is one of these browsers. */
    fun isInstalled(context: Context, packageName: String): Boolean =
        packageName in signers && matches(packageName, currentSigners(context.packageManager, packageName))

    @Suppress("DEPRECATION")
    private fun currentSigners(manager: PackageManager, packageName: String): Set<String> = try {
        val certificates = if (Build.VERSION.SDK_INT >= 28) {
            manager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners
        } else {
            manager.getPackageInfo(packageName, PackageManager.GET_SIGNATURES).signatures
        }
        certificates.orEmpty().map { c ->
            MessageDigest.getInstance("SHA-256").digest(c.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
    } catch (e: PackageManager.NameNotFoundException) {
        emptySet()
    }
}
