package com.librestatic.lightforge.feature.collections

import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import com.librestatic.lightforge.core.database.MomentSummaryRow
import com.librestatic.lightforge.core.designsystem.rememberGalleryReducedMotion
import com.librestatic.lightforge.core.model.AlbumFolder
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.core.model.MediaKey

/** What the Collections home showed last. A launch shows it until the library has been read and checked. */
@Immutable
data class SavedCollections(
    val folders: List<AlbumFolder> = emptyList(),
    val virtualAlbums: List<AlbumSummary> = emptyList(),
    val physicalAlbums: List<AlbumSummary> = emptyList(),
    val moments: List<MomentSummaryRow> = emptyList(),
    val dogCount: Long = 0,
    val dogCover: MediaKey? = null,
    val catCount: Long = 0,
    val catCover: MediaKey? = null,
    val peopleCount: Long = 0,
    val peopleCover: MediaKey? = null,
    val documentCount: Long = 0,
    val archiveCount: Long = 0,
    val trashCount: Long = 0,
    val qrPhotos: Long = 0,
) {
    companion object {
        /** One more than a section previews, so "See all" shows whenever it did. */
        const val SectionItems = CollectionPreviewLimit + 1
        /** The sizes the tiles ask for: a cover, and one picture of a folder's group of covers. */
        const val CoverPx = 512
        const val MosaicPx = 256
    }
}

/** A section that appears or goes slides the ones below it. */
@Composable
internal fun LazyItemScope.collectionSectionMotion(): Modifier =
    if (rememberGalleryReducedMotion()) Modifier else Modifier.animateItem()
