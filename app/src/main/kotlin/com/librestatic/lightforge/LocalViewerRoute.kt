package com.librestatic.lightforge

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.librestatic.lightforge.core.designsystem.GalleryAdaptiveLayoutInfo
import com.librestatic.lightforge.core.designsystem.GalleryLoadingIndicator
import com.librestatic.lightforge.core.designsystem.LocalMediaDragOutProvider
import com.librestatic.lightforge.core.mediastore.MediaAction
import com.librestatic.lightforge.core.mediastore.MediaActionPhase
import com.librestatic.lightforge.core.mediastore.MediaActionTarget
import com.librestatic.lightforge.core.mediastore.ScopedMediaOperations
import com.librestatic.lightforge.core.model.ExifLoadResult
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.ServerVolume
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.raw.DngCameraFramingReader
import com.librestatic.lightforge.core.raw.isRawMimeOrName
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.feature.details.DetailsContent
import com.librestatic.lightforge.feature.details.VirtualCropInfo
import com.librestatic.lightforge.feature.folders.RenameFileDialog
import com.librestatic.lightforge.feature.motionphotos.MotionPhotoInput
import com.librestatic.lightforge.feature.motionphotos.MotionPhotoSession
import com.librestatic.lightforge.feature.places.OfflineGazetteer
import com.librestatic.lightforge.feature.places.rememberPlaceNames
import com.librestatic.lightforge.feature.viewer.PhotoLoadState

/** The viewer over what Photos shows: the library of the device and the photos of servers that are in it. */
@Composable
internal fun LocalViewerRoute(
    media: TimelineMedia,
    mediaItems: List<TimelineMedia>,
    photoState: PhotoLoadState?,
    adjacentPhotoStates: Map<MediaKey, PhotoLoadState.Ready>,
    thumbnailLoader: ThumbnailLoader?,
    viewModel: GalleryViewModel,
    showDetails: Boolean,
    adaptiveInfo: GalleryAdaptiveLayoutInfo,
    onTreeOperation: (Boolean) -> Unit,
    onShowDetails: () -> Unit,
    onHideDetails: () -> Unit,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onMotionPhoto: () -> Unit,
    onShareSanitized: () -> Unit,
    gazetteer: OfflineGazetteer? = null,
    sessionVideoMuted: Boolean? = null,
    onSessionVideoMutedChange: (Boolean?) -> Unit = {},
    trashContext: Boolean = false,
    onMoveToPrivate: () -> Unit = {},
    onSlideshow: () -> Unit = {},
    /** Opens the photos of a stack to choose from, or the list of stacks when null. */
    onOpenStacks: (stackId: String?) -> Unit = {},
    onSearchText: ((String) -> Unit)? = null,
) {
    // Only the source changes with the place of the item: the viewer stays the same one while the person swipes.
    val server = if (media.key.volumeName == ServerVolume) rememberLibraryServerItem(media, viewModel, showDetails, onBack) else null
    val dragOut = LocalMediaDragOutProvider.current
    CompositionLocalProvider(LocalMediaDragOutProvider provides dragOut.takeIf { server == null }) {
        ViewerHost(
            media = media,
            mediaItems = mediaItems,
            source = server?.source ?: rememberLocalViewerSource(
                media, mediaItems, photoState, viewModel, showDetails, onTreeOperation, onBack, onEdit, onMotionPhoto,
                onShareSanitized, gazetteer, trashContext, onMoveToPrivate, onSlideshow, onOpenStacks, onSearchText,
            ),
            photoState = if (server != null) server.photo ?: photoState else photoState,
            adjacentPhotoStates = adjacentPhotoStates,
            thumbnailLoader = thumbnailLoader,
            viewModel = viewModel,
            adaptiveInfo = adaptiveInfo,
            showDetails = showDetails,
            onShowDetails = onShowDetails,
            onHideDetails = onHideDetails,
            onBack = onBack,
            onSelectMedia = { selected ->
                mediaItems.firstOrNull { it.viewerId == selected.viewerId }?.let(viewModel::selectViewerMedia)
            },
            sessionVideoMuted = sessionVideoMuted,
            onSessionVideoMutedChange = onSessionVideoMutedChange,
        )
    }
    server?.overlay?.invoke()
}

/** The device's side of the viewer: every action works through the library, and the details come from it. */
@Composable
internal fun rememberLocalViewerSource(
    media: TimelineMedia,
    mediaItems: List<TimelineMedia>,
    photoState: PhotoLoadState?,
    viewModel: GalleryViewModel,
    showDetails: Boolean,
    onTreeOperation: (Boolean) -> Unit,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onMotionPhoto: () -> Unit,
    onShareSanitized: () -> Unit,
    gazetteer: OfflineGazetteer?,
    trashContext: Boolean,
    onMoveToPrivate: () -> Unit,
    onSlideshow: () -> Unit,
    onOpenStacks: (stackId: String?) -> Unit,
    onSearchText: ((String) -> Unit)?,
): ViewerItemSource {
    val context = LocalContext.current
    val gallerySettings by viewModel.gallerySettings.collectAsState()
    val viewerSnapshot by viewModel.viewerRestoreSnapshot.collectAsState()
    val recoveredViewer by viewModel.viewerRecovered.collectAsState()
    val currentSnapshot = viewerSnapshot?.takeIf { it.key == media.key && it.generationModified == media.generationModified }
    var hasMotion by remember(media.key, media.generationModified) { mutableStateOf(false) }
    LaunchedEffect(media.key, media.generationModified, trashContext, currentSnapshot?.generationAdded) {
        hasMotion = !trashContext && media.kind == MediaKind.Image && currentSnapshot != null &&
            MotionPhotoSession.inspect(context,
                MotionPhotoInput(viewModel.mediaUri(media), media.generationModified, currentSnapshot.generationAdded))
    }
    // Swiping clears the previous item's details, so reload them for the new one while the panel is open.
    LaunchedEffect(media.key, media.generationModified, showDetails) {
        if (showDetails) viewModel.loadDetails()
    }
    val chooserTitle = stringResource(R.string.viewer_choose_app)
    val actionUnavailable = stringResource(R.string.viewer_action_unavailable)
    var renameDialogVisible by rememberSaveable(media.key) { mutableStateOf(false) }
    var renameValue by rememberSaveable(media.key) { mutableStateOf(media.displayName.orEmpty()) }
    val target = remember(media.key, media.kind) { MediaActionTarget(media.key, media.kind) }
    val wildcardMime = if (media.kind == MediaKind.Video) "video/*" else "image/*"
    fun launchExternal(intent: Intent) {
        runCatching { context.startActivity(Intent.createChooser(intent, chooserTitle)) }
            .onFailure { Toast.makeText(context, actionUnavailable, Toast.LENGTH_SHORT).show() }
    }
    fun runViewerDestructive(block: () -> Unit) = context.runBehindDestructiveLock(gallerySettings.security.destructiveActionLockEnabled, block = block)
    val mediaArchived by remember(media.key) { viewModel.isArchived(media) }
        .collectAsState(initial = false)
    val mediaFavorite by remember(media.key) { viewModel.isFavorite(media) }
        .collectAsState(initial = media.isFavorite)
    val archiveLabel = stringResource(if (mediaArchived) R.string.archive_unarchive else R.string.archive_move)
    // Restore/Delete from the trash viewer leaves the item stale in this list; close on completion.
    var trashActionPending by remember(media.key) { mutableStateOf(false) }
    // Moving to trash from the library leaves the photo stale too: advance to its neighbour,
    // captured before the list drops the row, or close when it was the last one (V-05).
    var advanceAfterTrash by remember(media.key) { mutableStateOf(false) }
    var trashNeighbour by remember(media.key) { mutableStateOf<TimelineMedia?>(null) }
    val systemActionState by viewModel.systemAction.collectAsState()
    LaunchedEffect(trashActionPending, advanceAfterTrash, systemActionState?.phase) {
        when (systemActionState?.phase) {
            MediaActionPhase.Complete -> {
                if (trashActionPending) {
                    trashActionPending = false
                    onBack()
                } else if (advanceAfterTrash) {
                    advanceAfterTrash = false
                    // Reload the window so the trashed row leaves the pager and filmstrip too.
                    trashNeighbour?.let { viewModel.selectViewerMediaAfterTrash(it, media.key) } ?: onBack()
                }
            }
            is MediaActionPhase.Cancelled,
            is MediaActionPhase.RequestFailed -> {
                trashActionPending = false
                advanceAfterTrash = false
            }
            else -> Unit
        }
    }
    if (renameDialogVisible) RenameFileDialog(
        title = stringResource(R.string.viewer_rename),
        fieldLabel = stringResource(R.string.viewer_file_name),
        value = renameValue,
        onValueChange = { renameValue = it },
        confirmLabel = stringResource(R.string.viewer_rename),
        confirmEnabled = runCatching { ScopedMediaOperations.validateDisplayName(renameValue) }.isSuccess,
        onConfirm = {
            runCatching { viewModel.requestRename(media, renameValue) }
                .onSuccess { renameDialogVisible = false }
                .onFailure {
                    android.util.Log.w("ProductionGalleryApp", "Media action failed", it)
                    Toast.makeText(context, actionUnavailable, Toast.LENGTH_SHORT).show()
                }
        },
        usePatternLabel = stringResource(R.string.batch_rename_use_pattern),
        onUsePattern = { renameDialogVisible = false; viewModel.openBatchRename(media.key) },
        cancelLabel = stringResource(android.R.string.cancel),
        onDismiss = { renameDialogVisible = false },
    )
    return ViewerItemSource(
        address = viewModel.mediaUri(media),
        // Reopened after the system closed the app: the person did not ask for the video to play again.
        autoplay = !recoveredViewer,
        trashed = trashContext,
        positions = remember(viewModel, media) {
            object : ViewerPositions {
                override suspend fun saved() = viewModel.restoredVideoPosition(media)

                override fun save(positionMillis: Long, durationMillis: Long) = viewModel.saveVideoPosition(media, positionMillis)
            }
        },
        actions = { videoController ->
            ViewerItemActions(
                isFavorite = mediaFavorite,
                onToggleFavorite = if (trashContext) null else ({
                    media.key.byHome(
                        server = { viewModel.setServerMediaFavorite(media, !mediaFavorite) },
                        device = { viewModel.beginSystemAction(media, MediaAction.Favorite(!mediaFavorite)) },
                    )
                }),
                onShare = if (trashContext) null else ({
                    if (gallerySettings.operations.shareWithoutLocationByDefault) {
                        onShareSanitized()
                    } else {
                        viewModel.shareOriginal(media)
                    }
                }),
                onShareSanitized = onShareSanitized.takeUnless { trashContext },
                onEdit = onEdit.takeUnless { trashContext || (media.kind == MediaKind.Image && !photoCanBeEdited(media.displayName, null, photoState)) },
                onRename = if (trashContext) null else ({
                    renameValue = media.displayName.orEmpty()
                    renameDialogVisible = true
                }),
                onCopy = if (trashContext) null else ({ onTreeOperation(false) }),
                onMove = if (trashContext) null else ({ onTreeOperation(true) }),
                onOpenWith = if (trashContext) null else ({ context.launchChooser(ScopedMediaOperations.viewIntent(target, wildcardMime)) }),
                onSetAs = if (trashContext) null else ({ launchExternal(ScopedMediaOperations.setAsIntent(target, wildcardMime)) }),
                onPrint = if (trashContext) null else ({
                    runCatching { ScopedMediaOperations.printImage(context, target, media.displayName ?: "Lightforge") }
                        .onFailure {
                        android.util.Log.w("ProductionGalleryApp", "Media action failed", it)
                        Toast.makeText(context, actionUnavailable, Toast.LENGTH_SHORT).show()
                    }
                }),
                onRepairDate = if (trashContext) null else ({ viewModel.openDateEdit(listOf(target)) }),
                onEditLocation = if (trashContext) null else ({ viewModel.openGeoEdit(listOf(target)) }),
                onTrash = {
                    runViewerDestructive {
                        trashActionPending = trashContext
                        if (!trashContext) {
                            trashNeighbour = viewModel.viewerNeighbourAfterTrash(media)
                            advanceAfterTrash = true
                        }
                        viewModel.beginSystemAction(media, MediaAction.Trash(!trashContext))
                    }
                },
                trashLabel = if (trashContext) {
                    stringResource(com.librestatic.lightforge.feature.trash.R.string.trash_restore)
                } else null,
                onDelete = if (trashContext) ({
                    runViewerDestructive {
                        trashActionPending = true
                        viewModel.beginSystemAction(media, MediaAction.Delete)
                    }
                }) else null,
                deleteLabel = if (trashContext) {
                    stringResource(com.librestatic.lightforge.feature.trash.R.string.trash_delete_permanently)
                } else null,
                onArchive = if (trashContext) null else ({
                    viewModel.setMediaArchived(media, !mediaArchived)
                    onBack()
                }),
                archiveLabel = if (trashContext) null else archiveLabel,
                onMoveToPrivate = onMoveToPrivate.takeUnless { trashContext },
                onMotionPhoto = onMotionPhoto.takeIf { hasMotion },
                motionPhotoLabel = stringResource(com.librestatic.lightforge.feature.motionphotos.R.string.motion_title),
                onSlideshow = onSlideshow.takeUnless { trashContext },
                onCast = rememberViewerCastAction(media, mediaItems, viewModel, gallerySettings.playback.castToTv && !trashContext, gallerySettings.operations.shareWithoutLocationByDefault, videoController),
                onSaveFrame = if (trashContext) null else { positionMs -> viewModel.saveVideoFrame(media, positionMs) },
                onSaveSlowMotionClip = { clip ->
                    viewModel.saveQuickSlowMotionClip(media, clip.startMillis, clip.endMillis)
                },
                onAddSubtitleFile = rememberVideoSubtitleRoute(videoController, media, viewModel),
                onSearchText = onSearchText,
                searchMatch = rememberViewerSearchMatch(viewModel, media.key),
                stack = rememberViewerStackUi(viewModel, media, trashContext, ::runViewerDestructive, onOpenStacks),
            )
        },
        details = { padding -> LocalViewerDetails(media, viewModel, gazetteer, padding) },
    )
}

@Composable
private fun LocalViewerDetails(media: TimelineMedia, viewModel: GalleryViewModel, gazetteer: OfflineGazetteer?, padding: PaddingValues) {
    val context = LocalContext.current
    val cheap by viewModel.cheapDetails.collectAsState()
    val exif by viewModel.exifDetails.collectAsState()
    val detectedText by viewModel.detectedText.collectAsState()
    val technical by viewModel.technicalDetails.collectAsState()
    val placeNames = rememberPlaceNames()
    val placeName = remember(exif, placeNames) {
        val location = (exif as? ExifLoadResult.Ready)?.details?.location
        if (location != null && gazetteer != null) {
            gazetteer.reverseGeocode(location.latitude, location.longitude)?.city?.let(placeNames::city)
        } else null
    }
    val details = cheap
    if (details == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { GalleryLoadingIndicator() }
    } else {
        // Only a RAW can carry a DNG virtual crop; the note stays whatever the warning setting says.
        val virtualCrop by produceState<VirtualCropInfo?>(null, media.key, details.key, details.mimeType, details.displayName) {
            value = null
            if (details.key == media.key && media.kind == MediaKind.Image && isRawMimeOrName(details.mimeType, details.displayName)) {
                value = DngCameraFramingReader.read(context.contentResolver, viewModel.mediaUri(media))
                    ?.takeIf { it.isMeaningful }
                    ?.let { VirtualCropInfo(it.fullWidth, it.fullHeight, it.cropWidth, it.cropHeight) }
            }
        }
        DetailsContent(
            details,
            exif,
            false,
            viewModel::loadDetails,
            detectedText,
            modifier = Modifier.fillMaxSize(),
            technical = technical,
            placeName = placeName,
            showTitle = false,
            contentPadding = padding,
            virtualCrop = virtualCrop,
            annotations = rememberDetailsAnnotations(viewModel.annotations, media.key),
        )
    }
}
