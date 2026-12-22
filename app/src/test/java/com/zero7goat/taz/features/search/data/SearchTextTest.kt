package com.zero7goat.taz.features.search.data

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchTextTest {
    @Test
    fun `note text is searched as people read it`() {
        assertEquals(
            "- Jam\n- Bread\nSee Trip plan",
            SearchIndexSource.readable("- [ ] Jam\n- [x] Bread\nSee [Trip plan](note:a6ef28ec-5795-48cb-a757-6fa4c3708a05)")
        )
    }

    @Test
    fun `web addresses stay searchable`() =
        assertEquals("[site](https://example.com)", SearchIndexSource.readable("[site](https://example.com)"))
}
