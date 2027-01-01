package com.librestatic.lightforge

import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.feature.collections.PersonMemberCardUi

/** One face of a person with what the grid tile shows and says about its photo. */
internal fun personMemberCard(media: MediaItemEntity, faceOrdinal: Int) = PersonMemberCardUi(
    key = MediaKey(media.volumeName, media.mediaStoreId),
    faceOrdinal = faceOrdinal,
    displayName = media.displayName,
    kind = if (media.mediaType == 3) MediaKind.Video else MediaKind.Image,
    isFavorite = media.isFavorite,
    durationMillis = media.durationMillis,
    takenMillis = media.timelineSortMillis,
    generationModified = media.generationModified,
)
