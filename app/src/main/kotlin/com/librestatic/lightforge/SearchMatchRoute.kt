package com.librestatic.lightforge

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.feature.viewer.search.ViewerSearchMatch

/**
 * The OCR text that made [key] a search result, for the viewer's match strip; null unless the viewer was opened
 * from search. Kept out of ProductionGalleryApp, whose method is near the JVM size limit.
 */
@Composable
internal fun rememberViewerSearchMatch(viewModel: GalleryViewModel, key: MediaKey): ViewerSearchMatch? =
    remember(viewModel, key) {
        viewModel.viewerSearchReason(key)?.let { ViewerSearchMatch(checkNotNull(it.snippet), it.highlights) }
    }
