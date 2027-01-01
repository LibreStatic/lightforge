package com.librestatic.lightforge.core.preferences

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchHistoryStoreTest {
    private fun test(block: suspend (SearchHistoryStore, GallerySettingsRepository) -> Unit) = runBlocking {
        val directory = kotlin.io.path.createTempDirectory("search-history").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = PreferenceDataStoreFactory.create(scope = scope) { File(directory, "test.preferences_pb") }
        try {
            block(SearchHistoryStore(store), GallerySettingsRepository(store))
        } finally {
            scope.coroutineContext[Job]!!.cancelAndJoin()
            directory.deleteRecursively()
        }
    }

    @Test
    fun `newest first and de-duplicated ignoring case`() {
        var list = emptyList<String>()
        list = SearchHistoryList.record(list, "beach")
        list = SearchHistoryList.record(list, "dog")
        list = SearchHistoryList.record(list, "  BEACH ")
        assertEquals(listOf("BEACH", "dog"), list)
    }

    @Test
    fun `whitespace is collapsed and blanks are ignored`() {
        assertEquals(listOf("red car"), SearchHistoryList.record(emptyList(), "  red \n  car "))
        assertEquals(listOf("a"), SearchHistoryList.record(listOf("a"), "   "))
    }

    @Test
    fun `list is capped`() {
        val list = (1..15).fold(emptyList<String>()) { acc, i -> SearchHistoryList.record(acc, "q$i") }
        assertEquals(SearchHistoryList.MaxEntries, list.size)
        assertEquals("q15", list.first())
        assertEquals("q6", list.last())
    }

    @Test
    fun `remove drops one entry ignoring case`() {
        assertEquals(listOf("b"), SearchHistoryList.remove(listOf("A", "b"), "a"))
    }

    @Test
    fun `store persists records, removals and clear`() = test { store, _ ->
        assertTrue(store.history.first().isEmpty())
        store.record("beach")
        store.record("dog")
        store.record("Beach")
        assertEquals(listOf("Beach", "dog"), store.history.first())
        store.remove("DOG")
        assertEquals(listOf("Beach"), store.history.first())
        store.record("sunset")
        store.clear()
        assertTrue(store.history.first().isEmpty())
    }

    @Test
    fun `disabling clears queries without a screen and blocks stale submissions`() = test { store, settings ->
        store.record("synthetic query")
        assertTrue(!settings.exportJson().toString().contains("synthetic query"))
        settings.update { it.copy(security = it.security.copy(saveSearchHistory = false)) }
        val disabled = settings.exportJson()
        store.record("late submission")
        settings.update { it.copy(security = it.security.copy(saveSearchHistory = true)) }
        assertTrue(store.history.first().isEmpty())
        store.record("new query")
        assertEquals(listOf("new query"), store.history.first())
        settings.importJson(disabled)
        assertTrue(store.history.first().isEmpty())
    }
}
