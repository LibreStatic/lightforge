package com.librestatic.lightforge.core.ml

import android.graphics.Bitmap
import java.io.Closeable

/**
 * Viewer-time barcode scan of an already decoded bitmap. Like [InteractiveTextRecognizer] it never
 * persists anything, and the ML Kit client is only created by the first scan.
 */
class InteractiveQrScanner : Closeable {
    private val inference = lazy { BundledMlKitBarcodeInference() }

    suspend fun scan(bitmap: Bitmap): List<RawQrCode> = inference.value.infer(bitmap)

    override fun close() {
        if (inference.isInitialized()) inference.value.close()
    }
}
