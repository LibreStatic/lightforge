package com.librestatic.lightforge

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.librestatic.lightforge.core.database.GalleryDatabaseFactory
import com.librestatic.lightforge.core.database.MediaQrCodeEntity
import com.librestatic.lightforge.core.ml.InteractiveQrScanner
import com.librestatic.lightforge.core.ml.LocalAnalysisFeature
import com.librestatic.lightforge.core.ml.QrMlEngine
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.QrPayloadParser
import com.librestatic.lightforge.feature.viewer.qr.QrViewerCode
import com.librestatic.lightforge.feature.viewer.qr.ViewerQrSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/**
 * Codes for the viewer's chip row: stored rows when the background index has them, an on-demand scan
 * otherwise. Null while the QR analysis switch is off. One on-demand scanner per viewer, released
 * when it leaves composition.
 */
@Composable
internal fun rememberViewerQrSource(viewModel: GalleryViewModel): ViewerQrSource? {
    val enabled = viewModel.localAnalysisSwitches.collectAsState().value.isActive(LocalAnalysisFeature.QrCodes)
    val context = LocalContext.current.applicationContext
    val scanner = remember { InteractiveQrScanner() }
    DisposableEffect(scanner) { onDispose { scanner.close() } }
    return remember(scanner, enabled) {
        if (!enabled) null else object : ViewerQrSource {
            override fun persisted(key: MediaKey): Flow<List<QrViewerCode>?> = flow {
                val dao = GalleryDatabaseFactory.open(context).libraryDao()
                emitAll(
                    combine(
                        dao.observeQrScanned(key.volumeName, key.mediaStoreId, QrMlEngine.ModelVersion),
                        dao.observeQrCodes(key.volumeName, key.mediaStoreId),
                    ) { scanned, rows -> if (scanned) rows.map(MediaQrCodeEntity::toViewerCode) else null },
                )
            }.flowOn(Dispatchers.IO)

            override suspend fun scan(bitmap: Bitmap): List<QrViewerCode> = scanner.scan(bitmap).map { raw ->
                QrViewerCode(QrPayloadParser.parse(raw.content, raw.format), raw.left, raw.top, raw.right, raw.bottom)
            }
        }
    }
}

private fun MediaQrCodeEntity.toViewerCode() =
    QrViewerCode(QrPayloadParser.parse(content, format), left, top, right, bottom)
