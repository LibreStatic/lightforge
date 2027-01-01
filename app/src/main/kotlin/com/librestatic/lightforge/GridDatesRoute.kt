package com.librestatic.lightforge

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import com.librestatic.lightforge.core.database.AlbumMediaFilter
import com.librestatic.lightforge.core.database.AlbumSort
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.core.model.TimelineDayBucket
import com.librestatic.lightforge.feature.folders.FolderExplorerUiState
import com.librestatic.lightforge.feature.folders.FolderViewOptions
import com.librestatic.lightforge.feature.photos.GridDates
import com.librestatic.lightforge.feature.photos.PhotosGrouping
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest

/** The dates among the photos of an album, which has [days] of them. */
@Composable
internal fun albumDates(
    viewModel: GalleryViewModel,
    key: AlbumKey,
    filter: AlbumMediaFilter,
    sort: AlbumSort,
    days: List<TimelineDayBucket>,
): GridDates {
    val settings by viewModel.gallerySettings.collectAsState()
    // Read from the settings as they are now, so the first thing drawn is already divided as it was chosen.
    val grouping = PhotosGrouping.entries.firstOrNull {
        it.name == settings.operations.folderViewOptions[AlbumViewPrefs.groupingKeyOf(key)]
    } ?: PhotosGrouping.Day
    return remember(viewModel, key, filter, sort, days, grouping) {
        GridDates(
            days, grouping,
            onGroupingChange = { viewModel.saveAlbumGrouping(key, it) },
            photosAt = { places -> viewModel.albumRepository.first().mediaAt(key, filter, sort, places) },
        )
    }
}

/** The dates of the files of the folder that is open; [read] once they are known. */
internal class FolderDates(val dates: GridDates?, val read: Boolean)

/** The dates among the photos of the open folder of the device; null when it has none of its own to show. */
@OptIn(ExperimentalCoroutinesApi::class)
@Composable
internal fun rememberFolderDates(
    viewModel: GalleryViewModel,
    state: FolderExplorerUiState,
    onOptions: (FolderViewOptions) -> Unit,
): FolderDates {
    val folder = state as? FolderExplorerUiState.Folder ?: return FolderDates(null, false)
    val scope = folder.media ?: return FolderDates(null, false)
    val filter = scope.filter.toAlbumFilter()
    val sort = scope.sort.toAlbumSort()
    val days by key(scope) {
        remember(viewModel) {
            viewModel.albumRepository.flatMapLatest { it.folderDays(scope.volumeName, scope.relativePath, scope.includeSubfolders, filter, sort) }
        }.collectAsState(null)
    }
    val dates = remember(viewModel, scope, days, folder.options) {
        GridDates(
            days.orEmpty(), folder.options.grouping,
            onGroupingChange = { onOptions(folder.options.copy(grouping = it)) },
            photosAt = { places ->
                viewModel.albumRepository.first()
                    .folderMediaAt(scope.volumeName, scope.relativePath, scope.includeSubfolders, filter, sort, places)
            },
        )
    }
    return FolderDates(dates, days != null)
}
