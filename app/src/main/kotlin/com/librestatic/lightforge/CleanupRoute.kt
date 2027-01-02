package com.librestatic.lightforge

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import com.librestatic.lightforge.core.model.AlbumAvailability
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.feature.collections.CleanupContent
import com.librestatic.lightforge.feature.collections.CleanupList
import com.librestatic.lightforge.feature.collections.StorageFolderUi
import com.librestatic.lightforge.feature.collections.cleanupFolderLabel

/** The album a storage-chart folder row opens, or null when MediaStore gave the folder no bucket. */
internal fun storageFolderAlbum(folder: StorageFolderUi): AlbumSummary? = folder.bucketId?.let { bucketId ->
    AlbumSummary(
        key = AlbumKey.Physical(folder.volumeName, bucketId),
        // The same label the row shows: the bucket name alone can be blank while the path names the folder.
        name = cleanupFolderLabel(folder.relativePath, folder.name),
        itemCount = folder.count,
        latestSortMillis = null,
        cover = null,
        availability = AlbumAvailability.Available,
    )
}

/** Applies [leftPanelessAlbum]; covers Back as well as the navigation bar or rail. */
@Composable
internal fun ForgetPanelessAlbum(
    viewModel: GalleryViewModel,
    route: SurfaceRoute,
    albumReturnRoute: SurfaceRoute,
    albumSelected: Boolean,
) {
    val left = leftPanelessAlbum(route, albumReturnRoute, albumSelected)
    LaunchedEffect(left) {
        if (left) {
            viewModel.clearSelection()
            viewModel.clearAlbum()
        }
    }
}

/** Free up space with its actions wired; kept out of ProductionGalleryApp, whose method is near the JVM size limit. */
@Composable
internal fun CleanupRoute(
    viewModel: GalleryViewModel,
    thumbnails: ThumbnailLoader?,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onOpenViewer: (key: MediaKey, list: CleanupList) -> Unit,
    onOpenFolder: (AlbumSummary) -> Unit,
) {
    // Collected only here so the cleanup queries run while the screen is shown.
    val cleanup by viewModel.cleanup.collectAsState()
    val context = LocalContext.current
    LaunchedEffect(viewModel, context) {
        viewModel.cleanupNotice.collect { snackbarHostState.showSnackbar(context.getString(it)) }
    }
    CleanupContent(
        state = cleanup,
        thumbnailLoader = thumbnails,
        onBack = onBack,
        onEnableAnalysis = { viewModel.setCleanupAnalysisEnabled(true) },
        onOpen = onOpenViewer,
        onChooseKeep = viewModel::setCleanupKeep,
        onTrashDuplicateCopies = viewModel::trashDuplicateCopies,
        onTrashSection = viewModel::trashCleanupSection,
        onOpenFolder = { folder -> storageFolderAlbum(folder)?.let(onOpenFolder) },
    )
}
