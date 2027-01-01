package com.librestatic.lightforge.feature.viewer

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** The frames of one video, filled in as they are read; the missing ones are null. */
@Stable
internal class FilmstripFrames(val count: Int) {
    private val images = mutableStateListOf<ImageBitmap?>().apply { repeat(count) { add(null) } }

    operator fun get(index: Int): ImageBitmap? = images.getOrNull(index)

    operator fun set(index: Int, bitmap: Bitmap) {
        images[index] = bitmap.asImageBitmap()
    }
}

/** Where the strip's frames come from; previews and tests replace it, as they have no real video. */
internal fun interface FilmstripFrameReader {
    suspend fun extract(context: Context, uri: Uri, durationMillis: Long, frameCount: Int, onFrame: (Int, Bitmap) -> Unit): Int
}

internal val LocalFilmstripFrameReader = staticCompositionLocalOf { FilmstripFrameReader(VideoFrameExtractor::extract) }

/**
 * Reads the frames of the video at [uri] once the person opens the strip, or after they have stayed on
 * the video for a moment, so swiping past many videos reads nothing.
 */
@Composable
internal fun rememberFilmstripFrames(
    uri: Uri?,
    durationMillis: Long,
    generation: Long?,
    opened: Boolean,
    /** False while the video itself needs all that its server gives. */
    mayRead: Boolean = true,
    onUnavailable: () -> Unit,
): FilmstripFrames {
    val context = LocalContext.current
    val reader = LocalFilmstripFrameReader.current
    val frames = remember(uri, durationMillis, generation) { FilmstripFrames(filmstripFrameCount(durationMillis)) }
    val latestOpened by rememberUpdatedState(opened)
    val latestMayRead by rememberUpdatedState(mayRead)
    val latestOnUnavailable by rememberUpdatedState(onUnavailable)
    LaunchedEffect(frames, uri) {
        if (uri == null || durationMillis <= 0L) return@LaunchedEffect
        withTimeoutOrNull(FRAMES_START_DELAY_MILLIS) { snapshotFlow { latestOpened }.first { it } }
        snapshotFlow { latestOpened || latestMayRead }.first { it }
        val read = try {
            reader.extract(context, uri, durationMillis, frames.count) { index, bitmap -> frames[index] = bitmap }
        } catch (failure: CancellationException) {
            throw failure
        } catch (_: Exception) {
            0
        }
        if (read == 0) latestOnUnavailable()
    }
    return frames
}

private const val FRAMES_START_DELAY_MILLIS = 600L
