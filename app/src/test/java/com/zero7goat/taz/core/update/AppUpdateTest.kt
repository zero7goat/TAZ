package com.zero7goat.taz.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateTest {

    private fun release(
        tag: String = "v2.3",
        assets: String = """
            {"name":"TAZ-2.3.apk","size":5446808,"browser_download_url":"https://github.com/example/TAZ/releases/download/v2.3/TAZ-2.3.apk"},
            {"name":"TAZ-2.3.apk.sha256","size":78,"browser_download_url":"https://github.com/example/TAZ/releases/download/v2.3/TAZ-2.3.apk.sha256"}
        """,
        extra: String = ""
    ) = """{"tag_name":"$tag","body":"## TAZ 2.3\n\n### New\n- **Updates** from Settings\n\n### Download\nGet `TAZ-2.3.apk`",$extra"assets":[$assets]}"""

    @Test
    fun `reads version, apk and checksum from the latest release`() {
        val info = AppUpdate.parseRelease(release())
        assertNotNull(info)
        info!!
        assertEquals("2.3", info.versionName)
        assertTrue(info.apkUrl.endsWith("TAZ-2.3.apk"))
        assertTrue(info.checksumUrl.endsWith("TAZ-2.3.apk.sha256"))
        assertEquals(5446808L, info.apkSize)
    }

    @Test
    fun `a release without a checksum file is not offered`() {
        val json = release(assets = """{"name":"TAZ-2.3.apk","size":1,"browser_download_url":"https://github.com/x/TAZ-2.3.apk"}""")
        assertNull(AppUpdate.parseRelease(json))
    }

    @Test
    fun `a release with a plain http download is not offered`() {
        val json = release(assets = """
            {"name":"TAZ-2.3.apk","size":1,"browser_download_url":"http://github.com/x/TAZ-2.3.apk"},
            {"name":"TAZ-2.3.apk.sha256","size":1,"browser_download_url":"https://github.com/x/TAZ-2.3.apk.sha256"}
        """)
        assertNull(AppUpdate.parseRelease(json))
    }

    @Test
    fun `pre-releases and drafts are ignored`() {
        assertNull(AppUpdate.parseRelease(release(extra = "\"prerelease\":true,")))
        assertNull(AppUpdate.parseRelease(release(extra = "\"draft\":true,")))
    }

    @Test
    fun `versions compare number by number`() {
        assertTrue(AppUpdate.isNewer("2.3", "2.2"))
        assertTrue(AppUpdate.isNewer("2.10", "2.9"))
        assertTrue(AppUpdate.isNewer("3.0", "2.9.9"))
        assertTrue(AppUpdate.isNewer("2.2.1", "2.2"))
        assertFalse(AppUpdate.isNewer("2.2", "2.2"))
        assertFalse(AppUpdate.isNewer("2.2", "2.2.0"))
        assertFalse(AppUpdate.isNewer("2.1", "2.2"))
    }

    @Test
    fun `checksum file is read in sha256sum format`() {
        val hex = "4aca7f0e6ccf2be655d568e08d1793102b3062382472553d3142f96b33d5468b"
        assertEquals(hex, AppUpdate.parseChecksum("$hex *TAZ-2.2.apk\n"))
        assertEquals(hex, AppUpdate.parseChecksum(hex.uppercase()))
        assertNull(AppUpdate.parseChecksum("not a hash"))
        assertNull(AppUpdate.parseChecksum(""))
    }

    @Test
    fun `release page redirect gives the version and file names`() {
        val info = AppUpdate.releaseFromTagUrl("https://github.com/zero7goat/TAZ/releases/tag/v2.3")
        assertNotNull(info)
        info!!
        assertEquals("2.3", info.versionName)
        assertEquals("https://github.com/zero7goat/TAZ/releases/download/v2.3/TAZ-2.3.apk", info.apkUrl)
        assertEquals("https://github.com/zero7goat/TAZ/releases/download/v2.3/TAZ-2.3.apk.sha256", info.checksumUrl)
    }

    @Test
    fun `release page redirect elsewhere is refused`() {
        assertNull(AppUpdate.releaseFromTagUrl("https://github.com/someone/TAZ/releases/tag/v9.9"))
        assertNull(AppUpdate.releaseFromTagUrl("http://github.com/zero7goat/TAZ/releases/tag/v2.3"))
        assertNull(AppUpdate.releaseFromTagUrl("https://github.com/zero7goat/TAZ/releases"))
        assertNull(AppUpdate.releaseFromTagUrl("https://github.com/zero7goat/TAZ/releases/tag/v2.3/../../x"))
        assertNull(AppUpdate.releaseFromTagUrl("https://github.com/zero7goat/TAZ/releases/tag/latest"))
    }

    @Test
    fun `release notes are shortened and the download section dropped`() {
        val notes = AppUpdate.shortNotes(AppUpdate.parseRelease(release())!!.notes)
        assertEquals("New\n• Updates from Settings", notes)
    }
}
