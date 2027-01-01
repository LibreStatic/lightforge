package com.librestatic.lightforge

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.feature.cast.CastController
import com.librestatic.lightforge.feature.cast.CastControls
import com.librestatic.lightforge.feature.cast.CastItem
import com.librestatic.lightforge.feature.cast.CastKind
import com.librestatic.lightforge.feature.cast.CastLocalNetwork
import com.librestatic.lightforge.feature.cast.CastPrivacy
import com.librestatic.lightforge.feature.cast.CastQueuePlan
import com.librestatic.lightforge.feature.cast.CastSheet
import com.librestatic.lightforge.feature.cast.CastSlideshowOption
import com.librestatic.lightforge.feature.cast.CastSources
import com.librestatic.lightforge.feature.cast.CastUiState
import com.librestatic.lightforge.feature.cast.RendererDevice
import com.librestatic.lightforge.feature.remotealbums.RemoteAlbumsEngine
import com.librestatic.lightforge.feature.remotealbums.RemoteMedia
import com.librestatic.lightforge.feature.remotealbums.RemoteMediaProvider
import com.librestatic.lightforge.feature.viewer.VideoViewerController
import kotlinx.coroutines.launch

/**
 * The viewer's Cast action: returns the click handler for the top-bar button (null when [enabled] is
 * false, e.g. the setting is off or the item is in the trash) and hosts the sheet it opens. Private
 * album media has its own viewer and never reaches this route, and [CastQueuePlan] drops any item
 * flagged private regardless; the flag comes from the item's URI and from the items moved into the private album ([CastPrivacy.markMovedToPrivate]). Kept out of ProductionGalleryApp, whose method is near the JVM size limit.
 */
@Composable
internal fun rememberViewerCastAction(
    media: TimelineMedia,
    mediaItems: List<TimelineMedia>,
    viewModel: GalleryViewModel,
    enabled: Boolean,
    stripLocation: Boolean,
    videoController: VideoViewerController?,
): (() -> Unit)? {
    PausePhoneWhileCasting(videoController)
    var sheetOpen by remember { mutableStateOf(false) }
    val open = remember { { sheetOpen = true } }
    if (enabled && sheetOpen) {
        val context = LocalContext.current
        ViewerCastSheet(
            plan = { photosOnly ->
                val all = viewModel.slideshowItems(SlideshowSource.Viewer(media, mediaItems))
                    .takeIf { items -> items.any { it.viewerId == media.viewerId } } ?: listOf(media)
                CastQueuePlan.build(all.map { it.toCastItem(viewModel, context, stripLocation) }, media.viewerId, photosOnly)
            },
            offerSlideshow = mediaItems.any { it.kind == MediaKind.Image },
        ) { sheetOpen = false }
    }
    return open.takeIf { enabled }
}

/**
 * The same for the photo or video of a server on screen, once [address] can be read. Only that one is cast: the rest of
 * the folder stays where it is, also as a slideshow, and the TV loses it as soon as the cast ends ([CastPrivacy]).
 */
@Composable
internal fun rememberServerCastAction(
    media: RemoteMedia,
    address: Uri?,
    engine: RemoteAlbumsEngine,
    enabled: Boolean,
    stripLocation: Boolean,
    videoController: VideoViewerController?,
): (() -> Unit)? {
    PausePhoneWhileCasting(videoController)
    var sheetOpen by remember(media.viewerId) { mutableStateOf(false) }
    val open = remember(media.viewerId) { { sheetOpen = true } }
    if (enabled && sheetOpen && address != null) {
        val context = LocalContext.current
        ViewerCastSheet(
            plan = { CastQueuePlan.build(listOf(media.toCastItem(context, engine, address, stripLocation)), media.viewerId) },
            offerSlideshow = false,
        ) { sheetOpen = false }
    }
    return open.takeIf { enabled && address != null }
}

private fun RemoteMedia.toCastItem(context: Context, engine: RemoteAlbumsEngine, address: Uri, stripLocation: Boolean): CastItem {
    val video = kind == MediaKind.Video
    val permit = CastPrivacy.permitServerItem(address.toString(), address.scheme, address.authority, RemoteMediaProvider.authority(context))
    return CastItem(
        id = viewerId,
        title = displayName,
        tvTitle = context.getString(
            if (video) com.librestatic.lightforge.feature.cast.R.string.cast_tv_title_video
            else com.librestatic.lightforge.feature.cast.R.string.cast_tv_title_photo,
        ),
        kind = if (video) CastKind.Video else CastKind.Image,
        source = if (permit == null) CastSources.photo(context, address, stripLocation)
        else CastSources.ofServer(context, address, permit, ServerVideo(context, engine, ref, address).takeIf { video }, video, stripLocation),
        // Without a permit the plan leaves it out.
        isPrivate = CastPrivacy.isPrivate(address.toString(), address.scheme, address.authority, permit),
        fileName = displayName,
        durationMs = durationMillis.takeIf { it > 0 },
        permit = permit,
    )
}

/**
 * The video plays on the TV, so the phone's own player stops, and a video opened later starts paused.
 * Playing one here on purpose still works.
 */
@Composable
private fun PausePhoneWhileCasting(videoController: VideoViewerController?) {
    val state by CastController.state.collectAsState()
    val casting = state is CastUiState.Casting
    LaunchedEffect(videoController, casting) { if (casting) videoController?.pause() }
}

private fun TimelineMedia.toCastItem(
    viewModel: GalleryViewModel,
    context: Context,
    stripLocation: Boolean,
): CastItem {
    val uri = viewModel.mediaUri(this)
    val image = kind == MediaKind.Image
    return CastItem(
        id = viewerId,
        title = displayName.orEmpty(),
        tvTitle = context.getString(
            if (image) com.librestatic.lightforge.feature.cast.R.string.cast_tv_title_photo
            else com.librestatic.lightforge.feature.cast.R.string.cast_tv_title_video,
        ),
        kind = if (image) CastKind.Image else CastKind.Video,
        source = if (image) CastSources.photo(context, uri, stripLocation) else CastSources.video(context, uri, stripLocation),
        // Not a MediaStore item, or an item the user moved into the private album (its original may linger in the timeline).
        isPrivate = CastPrivacy.isPrivate(uri.toString(), uri.scheme, uri.authority),
        fileName = displayName,
        durationMs = durationMillis.takeIf { it > 0 },
    )
}

@Composable
private fun ViewerCastSheet(
    /** What to cast, with only the photos for a slideshow. */
    plan: suspend (photosOnly: Boolean) -> CastQueuePlan,
    offerSlideshow: Boolean,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by CastController.state.collectAsState()
    var slideshowOn by remember { mutableStateOf(false) }
    var intervalSeconds by remember { mutableIntStateOf(5) }
    var pendingDevice by remember { mutableStateOf<RendererDevice?>(null) }

    // Discovery runs only while the sheet is open and nothing is being cast.
    val busy = state is CastUiState.Casting || state is CastUiState.Error
    DisposableEffect(busy) {
        if (!busy) CastController.startDiscovery(context)
        onDispose { if (!busy) CastController.stopDiscovery() }
    }

    fun start(device: RendererDevice) {
        scope.launch {
            val chosen = plan(slideshowOn)
            if (chosen.items.isNotEmpty()) {
                CastController.cast(
                    context,
                    device,
                    chosen.items,
                    chosen.startIndex,
                    slideshowIntervalMs = if (slideshowOn) intervalSeconds * 1_000L else null,
                )
            }
        }
    }

    // The playback notification needs the notification permission; casting goes on if it is refused.
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        pendingDevice?.let(::start)
        pendingDevice = null
    }
    val activity = LocalActivity.current
    val localNetworkPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted || activity?.shouldShowRequestPermissionRationale(CastLocalNetwork.PERMISSION) != false) {
            CastController.retry(context)
        } else {
            // Android no longer asks: only the app's settings page can allow it.
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
    // Back from the settings page with the permission allowed: search right away.
    val waitingForPermission = state is CastUiState.PermissionNeeded
    LifecycleResumeEffect(waitingForPermission) {
        if (waitingForPermission && CastLocalNetwork.isGranted(context)) CastController.retry(context)
        onPauseOrDispose { }
    }

    CastSheet(
        state = state,
        onDismiss = onDismiss,
        onSelectDevice = { device ->
            if (Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                pendingDevice = device
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                start(device)
            }
        },
        onRetry = { CastController.retry(context) },
        onGrantPermission = { localNetworkPermission.launch(CastLocalNetwork.PERMISSION) },
        onOpenWifiSettings = {
            context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        },
        controls = CastControls(
            onTogglePlay = CastController::togglePlayPause,
            onSeek = CastController::seekTo,
            onVolume = CastController::setVolume,
            onPrevious = CastController::previous,
            onNext = CastController::next,
            onStop = { CastController.stop(context) },
        ),
        slideshow = CastSlideshowOption(
            enabled = slideshowOn,
            intervalSeconds = intervalSeconds,
            onEnabledChange = { slideshowOn = it },
            onIntervalChange = { intervalSeconds = it },
        ).takeIf { offerSlideshow },
    )
}
