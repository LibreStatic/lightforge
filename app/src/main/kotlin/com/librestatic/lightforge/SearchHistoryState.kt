package com.librestatic.lightforge

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.librestatic.lightforge.core.preferences.GallerySettings
import com.librestatic.lightforge.core.preferences.SearchHistoryStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Recent searches for the Search tab, gated by the Save search history setting. */
internal class SearchHistoryState(
    val items: List<String>,
    val saving: Boolean,
    private val store: SearchHistoryStore,
    private val scope: CoroutineScope,
    private val updateSettings: ((GallerySettings) -> GallerySettings) -> Unit,
) {
    fun record(query: String) {
        if (saving) scope.launch { store.record(query) }
    }

    fun remove(query: String) {
        scope.launch { store.remove(query) }
    }

    fun clear() {
        scope.launch { store.clear() }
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
    val items by store.history.collectAsState(initial = emptyList())
    return SearchHistoryState(if (saving) items else emptyList(), saving, store, scope, updateSettings)
}

/** Turning Save search history off, from Settings or the Search menu, deletes what was saved. */
@Composable
internal fun ClearSearchHistoryWhenOff(settings: GallerySettings) {
    val context: Context = LocalContext.current
    val saving = settings.security.saveSearchHistory
    LaunchedEffect(saving) { if (!saving) SearchHistoryStore(context).clear() }
}
