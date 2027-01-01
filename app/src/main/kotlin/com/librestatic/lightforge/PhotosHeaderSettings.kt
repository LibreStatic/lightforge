package com.librestatic.lightforge

import com.librestatic.lightforge.core.preferences.LibraryFilter
import com.librestatic.lightforge.core.preferences.LibraryGrouping
import com.librestatic.lightforge.core.preferences.activeFilters
import com.librestatic.lightforge.core.preferences.withFilterToggled
import com.librestatic.lightforge.core.preferences.LibrarySettings
import com.librestatic.lightforge.core.preferences.LibrarySort
import com.librestatic.lightforge.core.preferences.withSort
import com.librestatic.lightforge.feature.photos.PhotosFilter
import com.librestatic.lightforge.feature.photos.PhotosGrouping
import com.librestatic.lightforge.feature.photos.PhotosSort

// The Photos header shows the library query settings as filter chips and a sort menu; these map
// both ways so the header and Settings always agree.

private fun LibraryFilter.toPhotos(): PhotosFilter = when (this) {
    LibraryFilter.All -> PhotosFilter.All
    LibraryFilter.Images -> PhotosFilter.Photos
    LibraryFilter.Videos -> PhotosFilter.Videos
    LibraryFilter.Animated -> PhotosFilter.Animated
    LibraryFilter.Raw -> PhotosFilter.Raw
}

private fun PhotosFilter.toLibrary(): LibraryFilter = when (this) {
    PhotosFilter.All -> LibraryFilter.All
    PhotosFilter.Photos -> LibraryFilter.Images
    PhotosFilter.Videos -> LibraryFilter.Videos
    PhotosFilter.Animated -> LibraryFilter.Animated
    PhotosFilter.Raw -> LibraryFilter.Raw
    // It is a list of its own and not a kind of photo: see [rememberPhotosAudio].
    PhotosFilter.Audio -> LibraryFilter.All
}

/** The chosen type chips; empty means All. */
internal fun LibrarySettings.photosFilters(): Set<PhotosFilter> = activeFilters().map { it.toPhotos() }.toSet()

/** Adds or removes [value] from the multi-select chips; All clears them. */
internal fun LibrarySettings.withPhotosFilterToggled(value: PhotosFilter): LibrarySettings =
    withFilterToggled(value.toLibrary())

internal fun LibrarySettings.photosGrouping(): PhotosGrouping = when (grouping) {
    LibraryGrouping.Day -> PhotosGrouping.Day
    LibraryGrouping.Month -> PhotosGrouping.Month
    LibraryGrouping.Year -> PhotosGrouping.Year
    LibraryGrouping.None -> PhotosGrouping.None
}

internal fun LibrarySettings.withPhotosGrouping(value: PhotosGrouping): LibrarySettings = copy(
    grouping = when (value) {
        PhotosGrouping.Day -> LibraryGrouping.Day
        PhotosGrouping.Month -> LibraryGrouping.Month
        PhotosGrouping.Year -> LibraryGrouping.Year
        PhotosGrouping.None -> LibraryGrouping.None
    },
)

/** Every order of the settings has its entry in the menu; random has no direction. */
internal fun LibrarySettings.photosSort(): PhotosSort = when (sort) {
    LibrarySort.DateTaken -> if (ascending) PhotosSort.Oldest else PhotosSort.Newest
    LibrarySort.DateModified -> if (ascending) PhotosSort.LeastRecentlyModified else PhotosSort.RecentlyModified
    LibrarySort.Name -> if (ascending) PhotosSort.Name else PhotosSort.NameDescending
    LibrarySort.NameExact -> if (ascending) PhotosSort.NameExact else PhotosSort.NameExactDescending
    LibrarySort.Path -> if (ascending) PhotosSort.Folder else PhotosSort.FolderDescending
    LibrarySort.Size -> if (ascending) PhotosSort.Smallest else PhotosSort.Largest
    LibrarySort.Random -> PhotosSort.Random
}

internal fun LibrarySettings.withPhotosSort(value: PhotosSort): LibrarySettings = when (value) {
    PhotosSort.Newest -> withSort(LibrarySort.DateTaken, ascending = false)
    PhotosSort.Oldest -> withSort(LibrarySort.DateTaken, ascending = true)
    PhotosSort.RecentlyModified -> withSort(LibrarySort.DateModified, ascending = false)
    PhotosSort.LeastRecentlyModified -> withSort(LibrarySort.DateModified, ascending = true)
    PhotosSort.Name -> withSort(LibrarySort.Name, ascending = true)
    PhotosSort.NameDescending -> withSort(LibrarySort.Name, ascending = false)
    PhotosSort.NameExact -> withSort(LibrarySort.NameExact, ascending = true)
    PhotosSort.NameExactDescending -> withSort(LibrarySort.NameExact, ascending = false)
    PhotosSort.Folder -> withSort(LibrarySort.Path, ascending = true)
    PhotosSort.FolderDescending -> withSort(LibrarySort.Path, ascending = false)
    PhotosSort.Largest -> withSort(LibrarySort.Size, ascending = false)
    PhotosSort.Smallest -> withSort(LibrarySort.Size, ascending = true)
    // Date headings, when shown, keep the newest day on top.
    PhotosSort.Random -> withSort(LibrarySort.Random, ascending = false)
}
