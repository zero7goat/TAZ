package com.zero7goat.taz.core.storage

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TempFilesTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun onlyWhatIsOlderIsDeleted() {
        val old = folder.newFile("old").apply { setLastModified(1_000_000) }
        val oldDir = folder.newFolder("oldDir").also { File(it, "inside").writeText("x"); it.setLastModified(1_000_000) }
        val recent = folder.newFile("recent").apply { setLastModified(9_000_000) }
        TempFiles.deleteOlder(folder.root, 5_000_000)
        assertEquals(listOf(false, false, true), listOf(old, oldDir, recent).map { it.exists() })
        TempFiles.deleteOlder(File(folder.root, "missing"), 5_000_000) // nothing to do, no error
    }
}
