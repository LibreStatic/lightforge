package com.librestatic.lightforge

import com.librestatic.lightforge.feature.importer.ImportProgressUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * In-process hand-over between [GalleryImportWorker] and the import screen: the worker publishes, the
 * screen observes. Null means no import is known; it is lost with the process, and the next run republishes.
 */
internal object ImportRunStore {
    private val mutable = MutableStateFlow<ImportProgressUiState?>(null)
    val state: StateFlow<ImportProgressUiState?> = mutable.asStateFlow()

    fun publish(state: ImportProgressUiState?) {
        mutable.value = state
    }
}
