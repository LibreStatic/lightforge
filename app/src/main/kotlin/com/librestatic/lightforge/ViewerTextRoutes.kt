package com.librestatic.lightforge

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.librestatic.lightforge.core.database.GalleryDatabaseFactory
import com.librestatic.lightforge.core.ml.DetectedContentRepository
import com.librestatic.lightforge.core.ml.LocalAnalysisFeature
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.feature.viewer.text.ViewerTextSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/**
 * Recognized text for the viewer's Text chip: the stored OCR row when the background index has one,
 * otherwise the viewer reads the photo itself. Null while the content analysis switch is off.
 * Kept out of ProductionGalleryApp, whose method is at the JVM size limit.
 */
@Composable
internal fun rememberViewerTextSource(viewModel: GalleryViewModel): ViewerTextSource? {
    val enabled = viewModel.localAnalysisSwitches.collectAsState().value.isActive(LocalAnalysisFeature.Content)
    val context = LocalContext.current.applicationContext
    return remember(enabled) {
        if (!enabled) null else object : ViewerTextSource {
            override fun persisted(key: MediaKey): Flow<String?> = flow {
                emit(DetectedContentRepository(GalleryDatabaseFactory.open(context)).ocr(key)?.rawText)
            }.flowOn(Dispatchers.IO)
        }
    }
}
