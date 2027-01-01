package com.librestatic.lightforge

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.librestatic.lightforge.core.model.AlbumAvailability
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.feature.collections.CleanupContent
import com.librestatic.lightforge.feature.collections.StorageFolderUi

/** The album a storage-chart folder row opens, or null when MediaStore gave the folder no bucket. */
internal fun storageFolderAlbum(folder: StorageFolderUi): AlbumSummary? = folder.bucketId?.let { bucketId ->
    AlbumSummary(
        key = AlbumKey.Physical(folder.volumeName, bucketId),
        name = folder.name,
        itemCount = folder.count,
        latestSortMillis = null,
        cover = null,
        availability = AlbumAvailability.Available,
    )
}

/** Free up space with its actions wired; kept out of ProductionGalleryApp, whose method is near the JVM size limit. */
@Composable
internal fun CleanupRoute(
    viewModel: GalleryViewModel,
    thumbnails: ThumbnailLoader?,
    onBack: () -> Unit,
    onOpenViewer: (key: com.librestatic.lightforge.core.model.MediaKey, list: com.librestatic.lightforge.feature.collections.CleanupList) -> Unit,
    onOpenFolder: (AlbumSummary) -> Unit,
) {
    // Collected only here so the cleanup queries run while the screen is shown.
    val cleanup by viewModel.cleanup.collectAsState()
    CleanupContent(
        state = cleanup,
        thumbnailLoader = thumbnails,
        onBack = onBack,
        onEnableAnalysis = { viewModel.setCleanupAnalysisEnabled(true) },
        onOpen = onOpenViewer,
        onChooseKeep = viewModel::setCleanupKeep,
        onTrashDuplicateCopies = viewModel::trashDuplicateCopies,
        onTrashSection = viewModel::trashCleanupSection,
        onOpenFolder = { folder ->
            storageFolderAlbum(folder)?.let { album ->
                onOpenFolder(album)
                // Set after the album opens: opening an album clears it.
                viewModel.albumReturnsToCleanup = true
            }
        },
    )
}
