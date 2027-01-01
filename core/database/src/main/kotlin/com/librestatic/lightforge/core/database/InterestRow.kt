package com.librestatic.lightforge.core.database

/** What on-device analysis knows about one library item, for choosing the photos shown larger in the timeline. */
data class InterestRow(
    val volumeName: String,
    val mediaStoreId: Long,
    val mediaType: Int,
    val width: Int,
    val height: Int,
    val timelineSortMillis: Long,
    val isFavorite: Boolean,
    val isAnimated: Boolean,
    val displayName: String?,
    val bucketDisplayName: String?,
    val relativePath: String?,
    val blurScore: Float?,
    val clusterId: String?,
    /** `label:confidence` pairs separated by commas; null before the item is analysed. */
    val labels: String?,
    val faceCount: Int?,
    val faceQuality: Float?,
    /** Largest face as thousandths of the width times thousandths of the height. */
    val faceArea: Long?,
)

internal const val InterestQuery =
    "SELECT m.volumeName,m.mediaStoreId,m.mediaType,m.width,m.height,m.timelineSortMillis,m.isFavorite,m.isAnimated," +
        "m.displayName,m.bucketDisplayName,m.relativePath,f.blurScore AS blurScore,sm.clusterId AS clusterId," +
        "(SELECT group_concat(l.canonicalLabel || ':' || l.confidence) FROM media_labels l " +
        "WHERE l.volumeName=m.volumeName AND l.mediaStoreId=m.mediaStoreId) AS labels," +
        "fr.acceptedFaceCount AS faceCount," +
        "(SELECT MAX(d.qualityScore) FROM detected_faces d " +
        "WHERE d.volumeName=m.volumeName AND d.mediaStoreId=m.mediaStoreId) AS faceQuality," +
        "(SELECT MAX((d.rightPermille-d.leftPermille)*(d.bottomPermille-d.topPermille)) FROM detected_faces d " +
        "WHERE d.volumeName=m.volumeName AND d.mediaStoreId=m.mediaStoreId) AS faceArea " +
        "FROM media_items m LEFT JOIN similarity_features f ON f.volumeName=m.volumeName " +
        "AND f.mediaStoreId=m.mediaStoreId AND f.generationModified=m.generationModified " +
        "LEFT JOIN similarity_memberships sm ON sm.volumeName=m.volumeName AND sm.mediaStoreId=m.mediaStoreId " +
        "LEFT JOIN face_detection_runs fr ON fr.volumeName=m.volumeName AND fr.mediaStoreId=m.mediaStoreId " +
        "AND fr.generationModified=m.generationModified " +
        "WHERE m.isAccessible=1 AND m.isTrashed=0 AND " + MemoryNotConfirmedDocument + " " +
        "ORDER BY m.timelineSortMillis DESC,m.mediaStoreId DESC,m.volumeName DESC LIMIT :limit OFFSET :offset"
