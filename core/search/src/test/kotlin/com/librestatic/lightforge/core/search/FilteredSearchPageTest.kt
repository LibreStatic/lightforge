package com.librestatic.lightforge.core.search

import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class FilteredSearchPageTest {
    private fun cursor(vararg pages: MediaSearchPage) = object : SearchResultCursor {
        val remaining = pages.iterator()
        override suspend fun nextPage() = remaining.next()
        override fun close() = Unit
    }

    @Test fun continuesAcrossEmptyBatchesButStopsAtFirstHit() = runBlocking {
        val empty = MediaSearchPage(emptyList(), false)
        val hit = MediaSearchHit(MediaKey("external", 1), MediaKind.Image, null, 1, 1, true,
            SearchRankingDebug("type:raw favorites", "test", 1.0, emptyList()))
        val match = MediaSearchPage(listOf(hit), false)
        val terminal = MediaSearchPage(emptyList(), true)
        val results = cursor(empty, empty, match, empty, terminal)
        assertEquals(match, results.nextVisiblePage())
        assertEquals(terminal, results.nextVisiblePage())
    }
}
