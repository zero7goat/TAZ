package com.zero7goat.taz.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ItemLooksTest {

    @Test
    fun knownIconsAreKeptAndUnknownOnesDropped() {
        ItemLooks.iconKeys.forEach { assertEquals(it, ItemLooks.safeIcon(it)) }
        assertNull(ItemLooks.safeIcon("rocket"))
        assertNull(ItemLooks.safeIcon(""))
        assertNull(ItemLooks.safeIcon(null))
    }

    @Test
    fun colourOutsideThePaletteFallsBackToDefault() {
        ItemLooks.colorNames.indices.forEach { assertEquals(it, ItemLooks.safeColor(it)) }
        assertEquals(0, ItemLooks.safeColor(-1))
        assertEquals(0, ItemLooks.safeColor(ItemLooks.colorNames.size))
    }
}
