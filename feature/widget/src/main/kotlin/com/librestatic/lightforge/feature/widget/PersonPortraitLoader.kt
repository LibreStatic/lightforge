package com.librestatic.lightforge.feature.widget

import android.content.ContentUris
import android.content.Context
import android.graphics.Rect
import android.os.CancellationSignal
import android.provider.MediaStore
import android.util.Log
import android.util.LruCache
import android.util.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.librestatic.lightforge.core.ml.FaceCropper
import com.librestatic.lightforge.core.thumbnail.NativeImageDecoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Cuts each person's face out of their clearest photo, so people without a name can still be told apart. */
internal class PersonPortraitLoader(private val context: Context) {
    private val decoder = NativeImageDecoder(context)
    private val turns = Semaphore(PARALLEL_LOADS)
    private val cache = LruCache<String, ImageBitmap>(CACHED_PORTRAITS)

    /** Null when the person has no usable photo; throws when their photo cannot be read. */
    suspend fun load(clusterId: String): ImageBitmap? = cache.get(clusterId) ?: turns.withPermit {
        withContext(Dispatchers.IO) {
            try {
                portrait(clusterId)?.also { cache.put(clusterId, it) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w(TAG, "Portrait failed", failure)
                throw failure
            }
        }
    }

    private fun portrait(clusterId: String): ImageBitmap? {
        val face = MemoryWidgetProvider.database(context).personDao().widgetPersonFace(clusterId) ?: return null
        val uri = ContentUris.withAppendedId(
                if (com.librestatic.lightforge.core.model.MislabelledMedia.indexedAsVideo("external", face.mediaStoreId, false)) MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                else MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                face.mediaStoreId,
            )
        // The face bounds were measured on a thumbnail like this one, already turned upright.
        val photo = decoder.thumbnail(uri, Size(PHOTO_PIXELS, PHOTO_PIXELS), CancellationSignal())
        val crop = Rect(
            face.cropLeftPermille * photo.width / 1000,
            face.cropTopPermille * photo.height / 1000,
            face.cropRightPermille * photo.width / 1000,
            face.cropBottomPermille * photo.height / 1000,
        )
        if (crop.isEmpty) return photo.asImageBitmap()
        val portrait = FaceCropper.crop(photo, crop, PORTRAIT_PIXELS)
        // createBitmap may hand back the photo itself when the crop covers all of it.
        if (portrait !== photo) photo.recycle()
        return portrait.asImageBitmap()
    }

    private companion object {
        const val TAG = "PersonPortrait"
        const val PHOTO_PIXELS = 1_024
        const val PORTRAIT_PIXELS = 320
        const val PARALLEL_LOADS = 3
        const val CACHED_PORTRAITS = 60
    }
}
