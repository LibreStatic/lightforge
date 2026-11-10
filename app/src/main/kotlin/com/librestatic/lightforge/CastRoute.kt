package com.librestatic.lightforge

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalContext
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
): (() -> Unit)? {
    var sheetOpen by remember { mutableStateOf(false) }
    val open = remember { { sheetOpen = true } }
    if (enabled && sheetOpen) {
        ViewerCastSheet(media, mediaItems, viewModel, stripLocation) { sheetOpen = false }
    }
    return open.takeIf { enabled }
}

private fun TimelineMedia.toCastItem(
    viewModel: GalleryViewModel,
    context: android.content.Context,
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
    media: TimelineMedia,
    mediaItems: List<TimelineMedia>,
    viewModel: GalleryViewModel,
    stripLocation: Boolean,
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
            val all = viewModel.slideshowItems(SlideshowSource.Viewer(media, mediaItems))
                .takeIf { items -> items.any { it.viewerId == media.viewerId } } ?: listOf(media)
            val plan = CastQueuePlan.build(
                all.map { it.toCastItem(viewModel, context, stripLocation) },
                currentId = media.viewerId,
                photosOnly = slideshowOn,
            )
            if (plan.items.isNotEmpty()) {
                CastController.cast(
                    context,
                    device,
                    plan.items,
                    plan.startIndex,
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
    val localNetworkPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        CastController.retry(context)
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
        ).takeIf { mediaItems.any { it.kind == MediaKind.Image } },
    )
}
