package com.zero7goat.taz.core.database

import com.zero7goat.taz.features.files.presentation.FileThumbnails
import com.zero7goat.taz.core.settings.ItemSort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderTreeTest {

    // Work > Projects > Old, and a separate Home.
    private val folders = listOf(
        FolderEntity("work", "NOTES", "Work", null, 1),
        FolderEntity("projects", "NOTES", "Projects", "work", 2),
        FolderEntity("old", "NOTES", "Old", "projects", 3),
        FolderEntity("home", "NOTES", "Home", null, 4)
    )

    @Test
    fun subtreeHasTheFolderAndEverythingBelowIt() {
        assertEquals(setOf("work", "projects", "old"), FolderTree.subtree(folders, "work"))
        assertEquals(setOf("home"), FolderTree.subtree(folders, "home"))
    }

    @Test
    fun subtreeSurvivesLoopingData() {
        val looping = listOf(
            FolderEntity("a", "NOTES", "A", "b", 1),
            FolderEntity("b", "NOTES", "B", "a", 2)
        )
        assertEquals(setOf("a", "b"), FolderTree.subtree(looping, "a"))
    }

    @Test
    fun aFolderNeverMovesIntoItselfOrItsSubfolders() {
        assertFalse(FolderTree.canMove(folders, "work", "work"))
        assertFalse(FolderTree.canMove(folders, "work", "projects"))
        assertFalse(FolderTree.canMove(folders, "work", "old"))
    }

    @Test
    fun aFolderMovesIntoOtherFoldersOrTheTopLevel() {
        assertTrue(FolderTree.canMove(folders, "projects", "home"))
        assertTrue(FolderTree.canMove(folders, "old", null))
        assertTrue(FolderTree.canMove(folders, "home", "old"))
    }

    @Test
    fun missingFoldersCannotMoveOrReceive() {
        assertFalse(FolderTree.canMove(folders, "gone", null))
        assertFalse(FolderTree.canMove(folders, "home", "gone"))
    }

    @Test
    fun summaryCountsSubfoldersAndItems() {
        val items = mapOf<String?, Int>("work" to 5, "projects" to 1, null to 9)
        assertEquals("1 folder · 5 notes", FolderTree.summary(folders, "work", items, "note"))
        assertEquals("1 folder · 1 note", FolderTree.summary(folders, "projects", items, "note"))
        assertEquals("Empty", FolderTree.summary(folders, "home", items, "note"))
    }

    @Test
    fun thumbnailSamplingKeepsTheShortSideAboveTheTarget() {
        assertEquals(1, FileThumbnails.sampleSize(100, 100, 120))
        assertEquals(4, FileThumbnails.sampleSize(4000, 3000, 700))
        assertEquals(8, FileThumbnails.sampleSize(4000, 3000, 360))
    }

    @Test
    fun unknownSortKeysFallBack() {
        assertEquals(ItemSort.NAME, ItemSort.fromKey("nonsense", ItemSort.NAME))
        assertEquals(ItemSort.RECENT, ItemSort.fromKey("recent", ItemSort.NAME))
        assertEquals(ItemSort.RECENT, ItemSort.fromKey(null, ItemSort.RECENT))
    }

    @Test
    fun entryCountIsSubfoldersPlusDirectItems() {
        assertEquals(1 + 3, FolderTree.entryCount(folders, "work", mapOf("work" to 3)))
        assertEquals(0, FolderTree.entryCount(folders, "home", emptyMap()))
    }

    private val utc = java.time.ZoneOffset.UTC
    private val now = java.time.ZonedDateTime.of(2026, 12, 10, 15, 0, 0, 0, utc).toInstant().toEpochMilli()
    private fun at(y: Int, m: Int, d: Int, h: Int = 9, min: Int = 5) =
        java.time.ZonedDateTime.of(y, m, d, h, min, 0, 0, utc).toInstant().toEpochMilli()

    @Test
    fun listSectionsGroupByDay() {
        val s = { t: Long -> com.zero7goat.taz.core.ui.ListDates.section(t, now, utc) }
        assertEquals("Today", s(at(2026, 12, 10, 0, 1)))
        assertEquals("Yesterday", s(at(2026, 12, 9, 23, 59)))
        assertEquals("Previous 7 days", s(at(2026, 12, 4)))
        assertEquals("Earlier this year", s(at(2026, 12, 3)))
        assertEquals("2025", s(at(2025, 12, 31)))
        assertEquals("Today", s(now + 60_000))
    }

    @Test
    fun shortLabelsPickTheRightForm() {
        val f = { t: Long -> com.zero7goat.taz.core.ui.ListDates.short(t, now, utc, java.util.Locale.UK) }
        assertEquals("09:05", f(at(2026, 12, 10)))
        assertEquals("Yesterday", f(at(2026, 12, 9)))
        assertEquals("Mon", f(at(2026, 12, 7)))
        assertEquals("3 Dec", f(at(2026, 12, 3)))
        assertEquals("31 Dec 2025", f(at(2025, 12, 31)))
    }
}
