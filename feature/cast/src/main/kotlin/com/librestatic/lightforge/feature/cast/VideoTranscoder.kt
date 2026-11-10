@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.librestatic.lightforge.feature.cast

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Effects
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Converts a video the renderer cannot play into [output] (H.264/AAC in MP4). Throws [TranscodeFailedException]. */
interface VideoTranscoder {
    suspend fun transcode(source: Uri, output: File, toneMapToSdr: Boolean, downscaleHeight: Int? = null)
}

class Media3VideoTranscoder(context: Context) : VideoTranscoder {
    private val appContext = context.applicationContext

    override suspend fun transcode(source: Uri, output: File, toneMapToSdr: Boolean, downscaleHeight: Int?) {
        // Transformer needs a thread with a Looper; the main thread is the one that is always there.
        withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine<Unit> { continuation ->
                check(Looper.myLooper() == Looper.getMainLooper())
                val transformer = Transformer.Builder(appContext)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            if (continuation.isActive) continuation.resume(Unit)
                        }

                        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                            output.delete()
                            if (continuation.isActive) {
                                continuation.resumeWithException(
                                    TranscodeFailedException("The video could not be converted: ${exportException.errorCodeName}", exportException),
                                )
                            }
                        }
                    })
                    .build()
                continuation.invokeOnCancellation {
                    // The coroutine can be cancelled from any thread; Transformer must be touched on its own.
                    android.os.Handler(Looper.getMainLooper()).post { transformer.cancel(); output.delete() }
                }
                val item = EditedMediaItem.Builder(MediaItem.fromUri(source))
                    .setEffects(
                        Effects(
                            emptyList(),
                            // Presentation keeps the aspect ratio and fits the short side to the UHD cap.
                            downscaleHeight?.let { listOf(Presentation.createForHeight(it)) } ?: emptyList(),
                        ),
                    )
                    .build()
                val composition = Composition.Builder(
                    listOf(EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_VIDEO)).addItem(item).build()),
                ).setHdrMode(
                    if (toneMapToSdr) Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL else Composition.HDR_MODE_KEEP_HDR,
                ).build()
                transformer.start(composition, output.absolutePath)
            }
        }
    }
}
