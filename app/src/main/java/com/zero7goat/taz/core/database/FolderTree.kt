package com.zero7goat.taz.core.database

/**
 * Pure helpers for the folder tree shared by Notes, Passwords and Files. Folders form a tree by
 * [FolderEntity.parentId]; these keep it a tree (no folder inside itself) and describe it.
 */
object FolderTree {

    /** [folderId] and every folder below it, at any depth. Safe against broken (looping) data. */
    fun subtree(folders: List<FolderEntity>, folderId: String): Set<String> {
        val children = folders.groupBy { it.parentId }
        val result = LinkedHashSet<String>()
        val queue = ArrayDeque(listOf(folderId))
        while (queue.isNotEmpty()) {
            val id = queue.removeFirst()
            if (!result.add(id)) continue
            children[id]?.forEach { queue.addLast(it.id) }
        }
        return result
    }

    /**
     * True if [folderId] may move into [newParentId] (null = the top level): never into itself or
     * one of its own subfolders, and only into a folder that exists.
     */
    fun canMove(folders: List<FolderEntity>, folderId: String, newParentId: String?): Boolean {
        if (folders.none { it.id == folderId }) return false
        if (newParentId == null) return true
        if (folders.none { it.id == newParentId }) return false
        return newParentId !in subtree(folders, folderId)
    }

    /**
     * "2 folders · 5 notes", "1 login", or "Empty". [itemsByFolder] counts the items directly in
     * each folder; [itemNoun] is singular ("note"), made plural with an "s".
     */
    /**
     * The nearest locked folder that hides [folderId] (the folder itself or one above it) and has not
     * been opened with the passcode yet ([isOpened]), or null if nothing hides it.
     */
    fun lockedBy(folders: List<FolderEntity>, folderId: String?, isOpened: (String) -> Boolean): FolderEntity? {
        if (folderId == null) return null
        val byId = folders.associateBy { it.id }
        val seen = HashSet<String>()
        var current = byId[folderId]
        while (current != null && seen.add(current.id)) {
            if (current.isLocked && !isOpened(current.id)) return current
            current = current.parentId?.let { byId[it] }
        }
        return null
    }

    /** How many entries [folderId] shows when opened: its subfolders plus the items directly in it. */
    fun entryCount(folders: List<FolderEntity>, folderId: String, itemsByFolder: Map<String?, Int>): Int =
        folders.count { it.parentId == folderId } + (itemsByFolder[folderId] ?: 0)

    fun summary(folders: List<FolderEntity>, folderId: String, itemsByFolder: Map<String?, Int>, itemNoun: String): String {
        val subfolders = folders.count { it.parentId == folderId }
        val items = itemsByFolder[folderId] ?: 0
        val parts = buildList {
            if (subfolders > 0) add(if (subfolders == 1) "1 folder" else "$subfolders folders")
            if (items > 0) add(if (items == 1) "1 $itemNoun" else "$items ${itemNoun}s")
        }
        return if (parts.isEmpty()) "Empty" else parts.joinToString(" · ")
    }
}
