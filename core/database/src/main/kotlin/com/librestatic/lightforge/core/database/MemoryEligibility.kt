package com.librestatic.lightforge.core.database

/** Indexed joins over selected identities, not an in-memory scan of the library. */
internal const val MemoryCurrentPersonMatches =
    """
SELECT x.ruleId,m.volumeName,m.mediaStoreId
FROM memory_person_exclusions x JOIN person_clusters c
ON c.clusterId=x.clusterId AND c.algorithmVersion=x.algorithmVersion
JOIN person_memberships p ON p.clusterId=c.clusterId AND p.algorithmVersion=c.algorithmVersion
JOIN media_items m ON m.volumeName=p.volumeName AND m.mediaStoreId=p.mediaStoreId
JOIN face_detection_runs r ON r.volumeName=p.volumeName AND r.mediaStoreId=p.mediaStoreId
JOIN detected_faces f ON f.volumeName=p.volumeName AND f.mediaStoreId=p.mediaStoreId AND f.faceOrdinal=p.faceOrdinal
JOIN face_embeddings e ON e.volumeName=p.volumeName AND e.mediaStoreId=p.mediaStoreId AND e.faceOrdinal=p.faceOrdinal
WHERE m.mediaType=1 AND r.generationModified=m.generationModified
AND f.modelVersion=r.modelVersion AND e.detectionModelVersion=r.modelVersion
"""

/** What was found in a photo of a server goes when its file changes, so there is no version to compare. */
internal const val MemoryServerPersonMatches =
    " UNION ALL SELECT x.ruleId,p.volumeName,p.mediaStoreId FROM memory_person_exclusions x JOIN person_clusters c " +
        "ON c.clusterId=x.clusterId AND c.algorithmVersion=x.algorithmVersion JOIN person_memberships p " +
        "ON p.clusterId=c.clusterId AND p.algorithmVersion=c.algorithmVersion WHERE p.volumeName='$ServerItemsVolume'"

/** Only explicit classifications are documents; a rejected suggestion (Excluded) stays eligible. */
internal const val MemoryConfirmedDocumentCategories = "('Receipt','Ticket','Note','Other')"

internal const val MemoryNotConfirmedDocument =
    "NOT EXISTS (SELECT 1 FROM document_annotations document WHERE " +
        "document.volumeName=m.volumeName AND document.mediaStoreId=m.mediaStoreId " +
        "AND document.category IN " + MemoryConfirmedDocumentCategories + ")"

internal const val MemoryColumns =
    "m.volumeName,m.mediaStoreId,m.mediaType,m.mimeType,m.displayName,m.sizeBytes,m.width,m.height,m.durationMillis," +
        "m.orientationDegrees,m.dateTakenMillis,m.dateAddedSeconds,m.dateModifiedSeconds,m.timelineSortMillis,m.generationAdded," +
        "m.generationModified,m.bucketId,m.bucketDisplayName,m.relativePath,m.isFavorite,m.isTrashed,m.isAccessible," +
        "m.lastSeenScanId,m.dateExpiresSeconds,m.isAnimated,m.needsProbe,m.nameSortKey,m.pathSortKey"

/** What [MemoryAllowed] needs in front: the photos of hidden people, also the ones found after they were hidden. */
internal const val MemoryHiddenCte =
    "WITH current_hidden AS (" + MemoryCurrentPersonMatches + MemoryServerPersonMatches + ") "

/** Over a media table called m: not archived, and not of a date or a person the person hid from memories. */
internal const val MemoryAllowed =
    "NOT EXISTS (SELECT 1 FROM archived_media a WHERE a.volumeName=m.volumeName AND a.mediaStoreId=m.mediaStoreId) " +
        "AND NOT EXISTS (SELECT 1 FROM memory_date_exclusions d WHERE m.timelineSortMillis>=d.fromMillis AND m.timelineSortMillis<d.untilMillis) " +
        "AND NOT EXISTS (SELECT 1 FROM memory_person_sources s WHERE s.volumeName=m.volumeName AND s.mediaStoreId=m.mediaStoreId) " +
        "AND NOT EXISTS (SELECT 1 FROM current_hidden h WHERE h.volumeName=m.volumeName AND h.mediaStoreId=m.mediaStoreId)"

private const val MemoryOwned =
    "JOIN moment_members vm ON vm.volumeName=m.volumeName AND vm.mediaStoreId=m.mediaStoreId " +
        "JOIN moments owner ON owner.momentId=vm.momentId WHERE (owner.includeSpecialMedia=1 OR " + MemoryNotConfirmedDocument + ")"

/**
 * The photos of servers that Photos shows, when the photo itself says when it was taken: the date of a file on a server
 * is often the day it was copied there.
 */
internal const val MemoryServerItems =
    "SELECT " + ServerItemAsMediaColumns + " FROM server_items WHERE mediaType=1 AND missingSinceMillis IS NULL " +
        "AND archivedAtMillis IS NULL AND dateTakenMillis IS NOT NULL"

/**
 * A reversible view filter. Generation retains references so removing a rule restores stories. The two kinds of photos
 * stay apart until memory_visible, so that looking for one still goes by the key of its table.
 */
internal const val MemoryVisibleCte =
    "WITH current_hidden AS (" + MemoryCurrentPersonMatches + MemoryServerPersonMatches + "), memory_base AS (" +
        "SELECT m.* FROM media_items m WHERE m.mediaType=1 AND m.isAccessible=1 AND m.isTrashed=0 AND " + MemoryAllowed +
        "), memory_server_base AS (SELECT m.* FROM (" + MemoryServerItems + ") m WHERE " + MemoryAllowed +
        "), memory_visible AS (" +
        "SELECT " + MemoryColumns + ",vm.momentId AS visibleMomentId FROM memory_base m " + MemoryOwned +
        " UNION ALL SELECT " + MemoryColumns + ",vm.momentId AS visibleMomentId FROM memory_server_base m " + MemoryOwned +
        ") "
