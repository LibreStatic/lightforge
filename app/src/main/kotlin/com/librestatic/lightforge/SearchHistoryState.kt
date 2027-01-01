package com.librestatic.lightforge

import android.content.Context
import android.widget.Toast
import java.io.IOException
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.librestatic.lightforge.core.preferences.GallerySettings
import com.librestatic.lightforge.core.preferences.SearchHistoryStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Recent searches for the Search tab, gated by the Save search history setting. */
internal class SearchHistoryState(
    val saving: Boolean,
    private val store: SearchHistoryStore,
    private val scope: CoroutineScope,
    private val onWriteFailure: () -> Unit,
    private val updateSettings: ((GallerySettings) -> GallerySettings) -> Unit,
) {
    val items: List<String>
        @Composable get() = if (saving) store.history.collectAsState(initial = emptyList()).value else emptyList()

    private fun write(action: suspend () -> Unit) {
        scope.launch {
            try {
                action()
            } catch (_: IOException) {
                onWriteFailure()
            }
        }
    }

    fun record(query: String) {
        if (saving) write { store.record(query) }
    }

    fun remove(query: String) {
        write { store.remove(query) }
    }

    fun clear() {
        write { store.clear() }
    }

    fun toggleSaving() = updateSettings { it.copy(security = it.security.copy(saveSearchHistory = !it.security.saveSearchHistory)) }
}

@Composable
internal fun rememberSearchHistory(
    settings: GallerySettings,
    updateSettings: ((GallerySettings) -> GallerySettings) -> Unit,
): SearchHistoryState {
    val context: Context = LocalContext.current
    val store = remember(context) { SearchHistoryStore(context) }
    val scope = rememberCoroutineScope()
    val saving = settings.security.saveSearchHistory
    return SearchHistoryState(
        saving, store, scope,
        onWriteFailure = {
            Toast.makeText(context, com.librestatic.lightforge.feature.search.R.string.search_history_write_failed, Toast.LENGTH_LONG).show()
        },
        updateSettings = updateSettings,
    )
}
