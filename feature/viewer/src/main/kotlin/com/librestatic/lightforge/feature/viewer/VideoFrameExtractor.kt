package com.librestatic.lightforge.feature.viewer

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Reads evenly spaced small frames from a video. */
object VideoFrameExtractor {
    /**
     * Hands each frame to [onFrame] on the caller's dispatcher as soon as it is read, and returns how
     * many could be read. Frame i shows the middle of its share of the video.
     */
    suspend fun extract(
        context: Context,
        uri: Uri,
        durationMillis: Long,
        frameCount: Int,
        onFrame: (index: Int, frame: Bitmap) -> Unit,
    ): Int {
        require(frameCount > 0 && durationMillis > 0L)
        val retriever = MediaMetadataRetriever()
        var own: MediaDataSource? = null
        try {
            withContext(Dispatchers.IO) {
                own = context.ownVideo(uri)
                own?.let(retriever::setDataSource) ?: retriever.setDataSource(context.applicationContext, uri)
            }
            // Exact frames cost a decode from the previous key frame; in a long video that is not worth it.
            val option = if (frameCount <= EXACT_FRAMES_MAX) {
                MediaMetadataRetriever.OPTION_CLOSEST
            } else {
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC
            }
            var read = 0
            repeat(frameCount) { index ->
                val positionUs = durationMillis * 1_000L * (2 * index + 1) / (2 * frameCount)
                val frame = withContext(Dispatchers.IO) {
                    ensureActive()
                    retriever.getScaledFrameAtTime(positionUs, option, FRAME_BOX_PX, FRAME_BOX_PX)
                }
                if (frame != null) {
                    onFrame(index, frame)
                    read++
                }
            }
            return read
        } finally {
            retriever.release()
            own?.close()
        }
    }

    private const val EXACT_FRAMES_MAX = 10

    /** Frames keep the video's shape inside this box, which covers the strip on a dense screen. */
    private const val FRAME_BOX_PX = 320
}
