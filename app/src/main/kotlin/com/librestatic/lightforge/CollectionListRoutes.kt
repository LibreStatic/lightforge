package com.librestatic.lightforge

import androidx.compose.runtime.Composable
import androidx.paging.compose.LazyPagingItems
import com.librestatic.lightforge.core.data.MomentRepository
import com.librestatic.lightforge.core.database.MomentEntity
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.feature.collections.MemoriesBrowserContent
import kotlinx.coroutines.flow.Flow
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.feature.collections.AllAlbumsContent

/** Full album list behind the Collections "See all"; kept out of ProductionGalleryApp, whose method is near the JVM size limit. */
@Composable
internal fun AllAlbumsRoute(
    albums: LazyPagingItems<AlbumSummary>,
    thumbnailLoader: ThumbnailLoader?,
    onAlbumClick: (AlbumSummary) -> Unit,
    onBack: () -> Unit,
) {
    val folders = rememberAlbumFolderSection(onAlbumClick, thumbnailLoader, appliesTopInset = true)
    // The ungrouped list replaces the full one so albums in folders are not listed twice.
    AllAlbumsContent(folders.virtualAlbums, thumbnailLoader, onAlbumClick = onAlbumClick, onBack = onBack, albumFolders = folders)
}

/** Memories browser; moved here to keep ProductionGalleryApp under the JVM method-size limit. */
@Composable
internal fun MemoriesBrowserRoute(
    repository: MomentRepository?,
    thumbnailLoader: ThumbnailLoader?,
    momentPlaceLabels: ((String) -> Flow<String?>)?,
    onMomentClick: (MomentEntity) -> Unit,
    onCreate: () -> Unit,
    onBack: () -> Unit,
) {
    repository?.let {
        MemoriesBrowserContent(
            repository = it,
            thumbnailLoader = thumbnailLoader,
            onBack = onBack,
            onMomentClick = onMomentClick,
            onCreate = onCreate,
            momentPlaceLabels = momentPlaceLabels,
        )
    }
}
