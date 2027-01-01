package com.librestatic.lightforge

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.paging.PagingData
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest

/** Photos read by pages, together with what they are the photos of. */
internal class KeyedPages<K : Any, T : Any>(val key: K, val pages: Flow<PagingData<T>>)

/**
 * The pages of whatever this flow asks for now. Each one has its own flow, so a grid can tell its photos from the
 * ones of what was open before, which one shared flow gives on until the new ones are read.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun <K : Any, T : Any> Flow<K?>.pagesByKey(
    scope: CoroutineScope,
    pages: (K, CoroutineScope) -> Flow<PagingData<T>>,
): StateFlow<KeyedPages<K, T>?> = distinctUntilChanged()
    .transformLatest { key ->
        if (key == null) emit(null)
        else coroutineScope {
            emit(KeyedPages(key, pages(key, this)))
            awaitCancellation()
        }
    }
    .stateIn(scope, SharingStarted.Eagerly, null)

/** The photos of what [matches], and none, still loading, while there are only those of something else. */
@Composable
internal fun <K : Any, T : Any> StateFlow<KeyedPages<K, T>?>.collectMatching(matches: (K) -> Boolean): LazyPagingItems<T> {
    val latest by collectAsState()
    val current = latest?.takeIf { matches(it.key) }
    return key(current) { remember { current?.pages ?: emptyFlow<PagingData<T>>() }.collectAsLazyPagingItems() }
}
