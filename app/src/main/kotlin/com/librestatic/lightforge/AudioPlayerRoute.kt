package com.librestatic.lightforge

import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.librestatic.lightforge.core.database.AudioItemEntity
import com.librestatic.lightforge.core.designsystem.GalleryAnimatedVisibility
import com.librestatic.lightforge.core.designsystem.GalleryMotionEdge
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.model.GrantLevel
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.feature.audioplayer.AudioPlayerState
import com.librestatic.lightforge.feature.audioplayer.AudioPlayer
import com.librestatic.lightforge.feature.audioplayer.AudioQueue
import com.librestatic.lightforge.feature.audioplayer.AudioTrack
import com.librestatic.lightforge.feature.audioplayer.MiniPlayerBar
import com.librestatic.lightforge.feature.permissions.PermissionCoordinator
import com.librestatic.lightforge.feature.remotealbums.RemoteAlbumsEngine
import com.librestatic.lightforge.feature.remotealbums.RemoteMediaProvider
import com.librestatic.lightforge.feature.remotealbums.RemoteMediaRef
import com.librestatic.lightforge.feature.viewer.AppAudioPlayer

/** What the player bar takes from the screens under it. It belongs to the window, as the player belongs to the app. */
internal object MiniPlayerSpace {
    private var barHeight by mutableStateOf(0.dp)
    private var covered by mutableIntStateOf(0)

    /** Lists leave this much more room at their end, so that their last row is never under the bar. */
    val height: Dp get() = if (hidden) 0.dp else barHeight

    val hidden: Boolean get() = covered > 0

    fun measured(height: Dp) { barHeight = height }

    fun cover() { covered++ }

    fun uncover() { covered-- }
}

/** While this is shown there is no player bar: what plays goes on, but nothing lies over the photo or video. */
@Composable
internal fun HideMiniPlayer() {
    DisposableEffect(Unit) {
        MiniPlayerSpace.cover()
        onDispose { MiniPlayerSpace.uncover() }
    }
}

/** The library and everything that lists it; never over a photo, a video, an editor or the private album. */
internal fun surfaceShowsMiniPlayer(route: SurfaceRoute): Boolean =
    !surfaceIsFocalTask(route)

/** The bar of what plays, above the navigation and the selection bar of the screen it is on. */
@Composable
internal fun AudioMiniPlayer(route: SurfaceRoute) {
    val context = LocalContext.current
    val player = remember(context) { AppAudioPlayer.get(context) }
    val state by player.state.collectAsStateWithLifecycle()
    // Kept while the bar goes away.
    var shown by remember { mutableStateOf<AudioPlayerState?>(null) }
    if (state != null) shown = state
    val visible = state != null && surfaceShowsMiniPlayer(route) && !MiniPlayerSpace.hidden
    if (!visible) MiniPlayerSpaceReset()
    GalleryAnimatedVisibility(visible = visible, edge = GalleryMotionEdge.Bottom) {
        val density = LocalDensity.current
        shown?.let {
            MiniPlayerBar(
                state = it,
                onTogglePlayback = player::togglePlayback,
                onPrevious = player::previous,
                onNext = player::next,
                onClose = player::close,
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .onSizeChanged { size -> if (visible) MiniPlayerSpace.measured(with(density) { size.height.toDp() } + GallerySpacing.Sm) },
            )
        }
    }
}

@Composable
private fun MiniPlayerSpaceReset() {
    DisposableEffect(Unit) {
        MiniPlayerSpace.measured(0.dp)
        onDispose { }
    }
}

/** Whether the audio of the device can be read, and how to ask for it. */
internal class AudioAccess(
    val granted: Boolean,
    /** The person never answered: a screen about audio may ask as soon as it opens. */
    val neverAsked: Boolean = false,
    val request: () -> Unit,
)

/**
 * For the screens about audio: nothing is asked until [AudioAccess.request] is called, which they do when the person
 * opens audio or turns on something that needs it. [onGranted] reads the audio for the first time.
 */
@Composable
internal fun rememberAudioAccess(permissions: PermissionCoordinator, onGranted: () -> Unit): AudioAccess {
    val access by permissions.audioAccess.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val wanted = remember(permissions) { permissions.audioRequest().permissions }
    val asked = remember(context) { context.getSharedPreferences("audio_access", Context.MODE_PRIVATE) }
    val activity = LocalActivity.current
    fun explains() = wanted.any { activity?.shouldShowRequestPermissionRationale(it) == true }
    var explained by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val before = asked.getBoolean("asked", false)
        asked.edit().putBoolean("asked", true).apply()
        when {
            permissions.revalidateAudio() == GrantLevel.Full -> onGranted()
            // Android shows nothing any more once it was refused twice: only the settings of the app are left.
            before && !explained && !explains() -> context.openAppSettings()
        }
    }
    val granted = access == GrantLevel.Full
    return remember(granted, launcher, permissions) {
        AudioAccess(granted, neverAsked = !asked.getBoolean("asked", false)) {
            explained = explains()
            launcher.launch(wanted.toTypedArray())
        }
    }
}

private fun Context.openAppSettings() {
    val settings = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
    try {
        startActivity(settings)
    } catch (error: ActivityNotFoundException) {
        Log.w("AudioAccess", "This device has no settings for an app", error)
    }
}

/** Plays [tapped], a file of a server, and then the rest of [sounds] when [queueFolder] says so. */
internal fun playServerAudio(
    context: Context,
    engine: RemoteAlbumsEngine,
    tapped: RemoteMediaRef,
    sounds: List<RemoteMediaRef>,
    queueFolder: Boolean,
) {
    // A folder can have a hundred thousand: only the ones that will be in the queue are made into tracks.
    val near = if (queueFolder) AudioQueue.around(sounds, sounds.indexOf(tapped)) else emptyList()
    fun track(ref: RemoteMediaRef): AudioTrack {
        // The address works only for files the app itself has shown.
        engine.show(ref)
        return AudioTrack(
            id = serverAudioId(ref),
            uri = RemoteMediaProvider.uri(context, ref).toString(),
            title = ref.name.substringBeforeLast('.'),
            subtitle = ref.path.segments.dropLast(1).lastOrNull(),
        )
    }
    AppAudioPlayer.get(context).play(AudioQueue.forTap(track(tapped), near.map(::track), queueFolder))
}

/** Plays [tapped], a file of the device, and then the rest of [folder] when [queueFolder] says so. */
internal fun playDeviceAudio(context: Context, tapped: AudioItemEntity, folder: List<AudioItemEntity>, queueFolder: Boolean) {
    fun same(item: AudioItemEntity) = item.mediaStoreId == tapped.mediaStoreId && item.volumeName == tapped.volumeName
    val near = if (queueFolder) AudioQueue.around(folder, folder.indexOfFirst(::same)) else emptyList()
    AppAudioPlayer.get(context).play(AudioQueue.forTap(tapped.toTrack(), near.map { it.toTrack() }, queueFolder))
}

/** The names of files in the queue, for [com.librestatic.lightforge.feature.audioplayer.AudioPlayer.remove]. */
internal fun serverAudioId(ref: RemoteMediaRef): String = "server/${ref.key}"

internal fun deviceAudioId(volumeName: String, id: Long): String = "device/$volumeName/$id"

/**
 * Takes out of the queue of [player] the files of the device that [find] no longer has: deleted, in the trash, on a
 * card that was taken out, or no longer allowed. To be called when the audio of the device was read again. The files of
 * servers are left alone: only whoever deletes one knows that it is gone.
 */
internal suspend fun removeLostAudio(player: AudioPlayer, find: suspend (volumeName: String, id: Long) -> AudioItemEntity?) {
    val queued = player.state.value?.queue?.tracks.orEmpty().map { it.id }
    val lost = queued.filterTo(HashSet()) { name ->
        val (volumeName, id) = deviceAudio(name) ?: return@filterTo false
        find(volumeName, id)?.takeIf { it.isAccessible && !it.isTrashed } == null
    }
    if (lost.isNotEmpty()) player.remove(lost)
}

/**
 * Takes out of the queue of [player] what was at [path] of a server, a file or everything in a folder, after the app
 * deleted it or gave it another name. [known] says which file a name in the queue stands for.
 */
internal fun removeGoneAudio(player: AudioPlayer, connectionId: String, path: RemotePath, known: (key: String) -> RemoteMediaRef?) {
    val gone = player.state.value?.queue?.tracks.orEmpty().map { it.id }.filterTo(HashSet()) { name ->
        val ref = name.takeIf { it.startsWith("server/") }?.removePrefix("server/")?.let(known)
        ref != null && ref.connectionId == connectionId && (ref.path == path || path.contains(ref.path))
    }
    if (gone.isNotEmpty()) player.remove(gone)
}

/** The volume and the number inside a [deviceAudioId]; null for any other file. */
private fun deviceAudio(name: String): Pair<String, Long>? {
    val parts = name.split('/')
    if (parts.size != 3 || parts[0] != "device") return null
    return parts[2].toLongOrNull()?.let { parts[1] to it }
}

/** The address of a file of the device. */
internal fun AudioItemEntity.deviceUri(): Uri = ContentUris.withAppendedId(MediaStore.Audio.Media.getContentUri(volumeName), mediaStoreId)

private fun AudioItemEntity.toTrack() = AudioTrack(
    id = deviceAudioId(volumeName, mediaStoreId),
    uri = deviceUri().toString(),
    title = title?.takeIf { it.isNotBlank() } ?: displayName.orEmpty().substringBeforeLast('.'),
    // Android writes this word when the file does not say who made it.
    subtitle = artist?.takeIf { it.isNotBlank() && it != MediaStore.UNKNOWN_STRING } ?: bucketDisplayName,
    durationMillis = durationMillis.takeIf { it > 0 },
)
