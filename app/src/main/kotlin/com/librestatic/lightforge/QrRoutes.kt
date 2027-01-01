package com.librestatic.lightforge

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.librestatic.lightforge.core.ml.LocalAnalysisFeature
import com.librestatic.lightforge.feature.collections.QrPhotosEntry
import com.librestatic.lightforge.feature.settings.QrCodeSwitch

/**
 * The Collections shortcut for photos with QR codes, or null while the QR switch is off or nothing was
 * found. Kept out of ProductionGalleryApp, whose method is at the JVM size limit.
 */
@Composable
internal fun rememberQrPhotosEntry(viewModel: GalleryViewModel): QrPhotosEntry? {
    val count by viewModel.qrPhotoCount.collectAsState()
    return if (count > 0) QrPhotosEntry(count) else null
}

/** The QR codes row of the analysis settings, wired to the view model's switch. */
@Composable
internal fun rememberQrCodeSwitch(viewModel: GalleryViewModel): QrCodeSwitch {
    val switches by viewModel.localAnalysisSwitches.collectAsState()
    return QrCodeSwitch(LocalAnalysisFeature.QrCodes in switches.remembered, viewModel::setQrCodeAnalysisEnabled)
}
