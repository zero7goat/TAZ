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
}
