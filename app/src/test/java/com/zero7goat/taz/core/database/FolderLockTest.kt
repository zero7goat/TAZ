package com.zero7goat.taz.core.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderLockTest {

    // Private (locked) > Bank > Cards, and an unlocked Work folder.
    private val folders = listOf(
        FolderEntity("private", "PASSWORDS", "Private", null, 1L, isLocked = true),
        FolderEntity("bank", "PASSWORDS", "Bank", "private", 2L),
        FolderEntity("cards", "PASSWORDS", "Cards", "bank", 3L),
        FolderEntity("work", "PASSWORDS", "Work", null, 4L)
    )

    @Test
    fun aLockedFolderHidesItselfAndEverythingBelowIt() {
        assertEquals("private", FolderTree.lockedBy(folders, "private") { false }?.id)
        assertEquals("private", FolderTree.lockedBy(folders, "cards") { false }?.id)
        assertNull(FolderTree.lockedBy(folders, "work") { false })
        assertNull(FolderTree.lockedBy(folders, null) { false })
    }

    @Test
    fun anOpenedFolderNoLongerHides() {
        assertNull(FolderTree.lockedBy(folders, "cards") { it == "private" })
    }

    @Test
    fun loopingDataDoesNotHang() {
        val loop = listOf(
            FolderEntity("a", "NOTES", "A", "b", 1L),
            FolderEntity("b", "NOTES", "B", "a", 2L)
        )
        assertNull(FolderTree.lockedBy(loop, "a") { false })
    }

    @Test
    fun accessFollowsTheAppLockAndOpenedFolders() {
        val locked = FolderAccess(lockOn = true, openedKeys = emptySet())
        assertTrue(locked.hides(folders, "bank"))
        assertFalse(locked.hides(folders, "work"))

        val opened = FolderAccess(lockOn = true, openedKeys = setOf(FolderAccess.key("private")))
        assertFalse(opened.hides(folders, "cards"))

        // Without an app lock there is no passcode to ask for, so nothing is hidden.
        assertFalse(FolderAccess(lockOn = false, openedKeys = emptySet()).hides(folders, "cards"))
    }
}
