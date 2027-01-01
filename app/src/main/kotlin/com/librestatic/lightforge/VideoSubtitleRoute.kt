package com.librestatic.lightforge

import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.feature.viewer.SubtitleFiles
import com.librestatic.lightforge.feature.viewer.TrackKind
import com.librestatic.lightforge.feature.viewer.VideoViewerController
import com.librestatic.lightforge.feature.viewer.VideoViewerState
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** The most sidecar files offered for one video. */
private const val MaxSidecars = 4

/**
 * Wires the video viewer's subtitle features that need the app: the saved audio and subtitle languages,
 * the file picker for a subtitle file, and (advanced storage mode only) subtitle files next to the video.
 * Returns the action that opens the file picker, or null when there is nothing to attach it to.
 * Kept out of ProductionGalleryApp, whose method is near the JVM size limit.
 */
@Composable
internal fun rememberVideoSubtitleRoute(
    controller: VideoViewerController?,
    /** Null for a video of a server, which has no folder on this device to look for subtitles in. */
    media: TimelineMedia?,
    viewModel: GalleryViewModel,
): (() -> Unit)? {
    val context = LocalContext.current
    val settings by viewModel.gallerySettings.collectAsState()
    val advancedActive by viewModel.advancedActive.collectAsState()
    val currentController by rememberUpdatedState(controller)

    SideEffect {
        controller?.apply {
            preferredAudioLanguage = settings.playback.preferredAudioLanguage
            preferredSubtitleLanguage = settings.playback.preferredSubtitleLanguage
            onLanguageChosen = { kind, language ->
                viewModel.updateGallerySettings { current ->
                    when (kind) {
                        TrackKind.Audio -> current.copy(playback = current.playback.copy(preferredAudioLanguage = language))
                        TrackKind.Text -> current.copy(playback = current.playback.copy(preferredSubtitleLanguage = language))
                    }
                }
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
            ?: uri.lastPathSegment.orEmpty()
        currentController?.addSubtitleFile(
            uri = uri,
            displayName = name,
            // An unrecognised extension is most likely SubRip, the format people share most.
            mimeType = SubtitleFiles.mimeType(name) ?: "application/x-subrip",
            language = SubtitleFiles.languageOf(name),
            show = true,
        )
    }

    // Looking beside the video needs the all-files permission, which only non-Play builds can hold.
    LaunchedEffect(controller, media?.key, advancedActive) {
        val active = controller ?: return@LaunchedEffect
        if (!BuildConfig.ALL_FILES_ACCESS || !advancedActive || media?.kind != MediaKind.Video) return@LaunchedEffect
        val uri = viewModel.mediaUri(media)
        val found = withContext(Dispatchers.IO) {
            val path = context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: return@withContext emptyList()
            val video = File(path)
            val siblings = video.parentFile?.list()?.toList().orEmpty()
            SubtitleFiles.sidecars(video.name, siblings).take(MaxSidecars).map { it to File(video.parentFile, it.fileName) }
        }
        if (found.isEmpty()) return@LaunchedEffect
        active.state.first { it is VideoViewerState.Ready && it.uri == uri }
        found.forEach { (sidecar, file) ->
            active.addSubtitleFile(Uri.fromFile(file), sidecar.fileName, sidecar.mimeType, sidecar.language, show = false)
        }
    }

    if (controller == null) return null
    return remember(controller) { { picker.launch(arrayOf("*/*")) } }
}
