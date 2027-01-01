package com.librestatic.lightforge.core.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.booleanPreferencesKey
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

/** Pure list rules for recent searches: newest first, case-insensitive de-duplication, bounded. */
object SearchHistoryList {
    const val MaxEntries = 10

    /** Trims and collapses whitespace; returns null when nothing is left. */
    fun normalize(query: String): String? =
        query.trim().replace(Regex("\\s+"), " ").takeIf { it.isNotEmpty() }

    fun record(history: List<String>, query: String, max: Int = MaxEntries): List<String> {
        val normalized = normalize(query) ?: return history
        return (listOf(normalized) + history.filterNot { it.equals(normalized, ignoreCase = true) }).take(max)
    }

    fun remove(history: List<String>, query: String): List<String> {
        val normalized = normalize(query) ?: return history
        return history.filterNot { it.equals(normalized, ignoreCase = true) }
    }
}

/**
 * Keep queries in a device-local key outside [GallerySettings] and portable exports. Sharing
 * the settings transaction lets disabling history clear it atomically and reject late writes.
 */
class SearchHistoryStore(private val store: DataStore<Preferences>) {
    constructor(context: Context) : this(context.applicationContext.gallerySettingsStore)

    val history: Flow<List<String>> = store.data
        .map { decode(it[Key]) }
        .catch { failure ->
            if (failure !is IOException) throw failure
            emit(emptyList())
        }

    suspend fun record(query: String) = update { SearchHistoryList.record(it, query) }

    suspend fun remove(query: String) = update { SearchHistoryList.remove(it, query) }

    suspend fun clear() {
        store.edit { it.remove(Key) }
    }

    private suspend fun update(transform: (List<String>) -> List<String>) {
        store.edit { prefs ->
            if (prefs[Enabled] == false) return@edit
            val next = transform(decode(prefs[Key]))
            if (next.isEmpty()) prefs.remove(Key) else prefs[Key] = next.joinToString(Separator)
        }
    }

    private fun decode(raw: String?): List<String> =
        raw.orEmpty().split(Separator).mapNotNull(SearchHistoryList::normalize).distinctBy { it.lowercase() }
            .take(SearchHistoryList.MaxEntries)

    internal companion object {
        val Enabled = booleanPreferencesKey("security.save_search_history")
        val Key = stringPreferencesKey("recent_queries")
        const val Separator = "\n"
    }
}
