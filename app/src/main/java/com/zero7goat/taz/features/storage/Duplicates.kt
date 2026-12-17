package com.zero7goat.taz.features.storage

/**
 * Finds files with exactly the same content. Files are first grouped by size (cheap); only sizes
 * shared by two or more files are read and hashed. Empty files are never called duplicates.
 */
object Duplicates {

    /**
     * Groups of identical items, biggest waste first. [hash] reads an item's content and returns
     * a digest, or null if it can't be read (that item is left out).
     */
    fun <T> find(items: List<T>, size: (T) -> Long, hash: (T) -> String?): List<List<T>> =
        items.filter { size(it) > 0 }
            .groupBy(size)
            .values
            .filter { it.size > 1 }
            .flatMap { sameSize ->
                sameSize.mapNotNull { item -> hash(item)?.let { it to item } }
                    .groupBy({ it.first }, { it.second })
                    .values
                    .filter { it.size > 1 }
            }
            .sortedByDescending { group -> size(group.first()) * (group.size - 1) }

    /** In each group, the copy to keep by default: the oldest (the original). The rest are picked to remove. */
    fun <T> extras(groups: List<List<T>>, createdAt: (T) -> Long): List<T> =
        groups.flatMap { group -> group.sortedBy(createdAt).drop(1) }
}
