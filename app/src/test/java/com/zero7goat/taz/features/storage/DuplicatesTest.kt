package com.zero7goat.taz.features.storage

import org.junit.Assert.assertEquals
import org.junit.Test

class DuplicatesTest {

    private data class F(val name: String, val size: Long, val content: String?, val created: Long)

    @Test
    fun groupsOnlyIdenticalContent() {
        val files = listOf(
            F("a", 10, "x", 3), F("b", 10, "x", 1), F("c", 10, "y", 2),
            F("d", 5, "z", 1), F("e", 0, "", 1), F("f", 0, "", 2), F("g", 10, null, 4)
        )
        val hashed = mutableListOf<String>()
        val groups = Duplicates.find(files, { it.size }) { hashed += it.name; it.content }
        assertEquals(listOf(listOf("a", "b")), groups.map { g -> g.map { it.name } })
        // Unique sizes and empty files are never read.
        assertEquals(setOf("a", "b", "c", "g"), hashed.toSet())
        // The oldest copy is kept.
        assertEquals(listOf("a"), Duplicates.extras(groups) { it.created }.map { it.name })
    }

    @Test
    fun biggestWasteComesFirst() {
        val files = listOf(F("s1", 10, "s", 1), F("s2", 10, "s", 2), F("b1", 100, "b", 1), F("b2", 100, "b", 2))
        assertEquals(listOf("b1", "s1"), Duplicates.find(files, { it.size }) { it.content }.map { it.first().name })
    }
}
