package com.zero7goat.taz.core.database

/**
 * Which locked folders may show what is inside them right now. A locked folder opens with the
 * passcode and stays open until TAZ locks again. Without an app lock nothing is hidden.
 */
class FolderAccess(private val lockOn: Boolean, private val openedKeys: Set<String>) {

    fun isOpened(folderId: String): Boolean = !lockOn || key(folderId) in openedKeys

    /** True while [folderId] (an item's folder, or a folder's parent) sits in a locked, unopened folder. */
    fun hides(folders: List<FolderEntity>, folderId: String?): Boolean =
        FolderTree.lockedBy(folders, folderId, ::isOpened) != null

    companion object {
        /** Nothing hidden: for tests and places without an app lock. */
        val OPEN = FolderAccess(lockOn = false, openedKeys = emptySet())

        /** The key an opened folder is remembered under, next to items with their own lock. */
        fun key(folderId: String) = "FOLDER:$folderId"
    }
}
