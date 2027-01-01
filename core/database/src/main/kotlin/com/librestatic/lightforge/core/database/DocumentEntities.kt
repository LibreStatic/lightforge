package com.librestatic.lightforge.core.database

import androidx.room.*

/** User decisions, separate from replaceable OCR/model output; originals are not moved. [AnalysedPhotos] takes them away with their photo. */
@Entity(
    tableName = "document_annotations",
    primaryKeys = ["volumeName", "mediaStoreId"],
)
data class DocumentAnnotationEntity(
    val volumeName: String,
    val mediaStoreId: Long,
    val category: String,
    val updatedAtMillis: Long,
)

data class DocumentRow(
    @Embedded val media: MediaItemEntity,
    val category: String?,
    val ocrText: String?,
    val archived: Boolean,
)

internal const val DocumentFrom =
    """ FROM media_items m
LEFT JOIN document_annotations c ON c.volumeName=m.volumeName AND c.mediaStoreId=m.mediaStoreId
LEFT JOIN media_ocr o ON o.volumeName=m.volumeName AND o.mediaStoreId=m.mediaStoreId AND o.generationModified=m.generationModified
LEFT JOIN archived_media a ON a.volumeName=m.volumeName AND a.mediaStoreId=m.mediaStoreId
WHERE m.isAccessible=1 AND m.isTrashed=0 AND m.mediaType=1 """
internal const val DocumentEligible =
    """ AND (
c.category IN ('Receipt','Ticket','Note','Other') OR (c.category IS NULL AND (
length(trim(o.rawText))>0 OR EXISTS (
SELECT 1 FROM media_labels l JOIN media_label_runs r ON r.volumeName=l.volumeName AND r.mediaStoreId=l.mediaStoreId
WHERE l.volumeName=m.volumeName AND l.mediaStoreId=m.mediaStoreId AND r.generationModified=m.generationModified
AND r.modelVersion=l.modelVersion AND l.canonicalLabel='document' AND l.confidence>=0.5
AND NOT EXISTS (SELECT 1 FROM label_suppressions s WHERE s.canonicalLabel='document'))))) """
internal const val DocumentProjection =
    "SELECT m.*, c.category, substr(o.rawText,1,20000) AS ocrText, (a.mediaStoreId IS NOT NULL) AS archived "

/** The same for the photos of servers that Photos shows. There is no text of them. */
private const val ServerDocumentProjection =
    "SELECT " + ServerItemAsMediaColumns + ",c.category AS category,NULL AS ocrText,(archivedAtMillis IS NOT NULL) AS archived "
private const val ServerDocumentFrom =
    " FROM server_items s LEFT JOIN document_annotations c ON c.volumeName='$ServerItemsVolume' AND c.mediaStoreId=s.itemId " +
        "WHERE mediaType=1 AND missingSinceMillis IS NULL "

/**
 * From the few that have a label or a decision, not from all of them. On the device the text that was read makes a
 * document. Here nothing is read, and the labels never say "document", so the ones for paper stand for it.
 */
private const val ServerDocumentCandidate =
    " AND s.itemId IN (SELECT l.mediaStoreId FROM media_labels l WHERE l.volumeName='$ServerItemsVolume' " +
        "AND l.canonicalLabel IN ('document','paper','receipt') AND l.confidence>=0.5 " +
        "AND NOT EXISTS (SELECT 1 FROM label_suppressions x WHERE x.canonicalLabel IN ('document',l.canonicalLabel)) " +
        "UNION SELECT d.mediaStoreId FROM document_annotations d WHERE d.volumeName='$ServerItemsVolume') "
private const val ServerDocumentEligible = ServerDocumentCandidate + " AND (c.category IS NULL OR c.category!='Excluded') "

/** By name, because a library that was updated has the columns of media_items in another order. */
private const val DeviceDocumentProjection =
    "SELECT " + MemoryColumns + ",c.category AS category,substr(o.rawText,1,20000) AS ocrText,(a.mediaStoreId IS NOT NULL) AS archived "

@Dao
interface DocumentDao {
    /** The documents of the device and of the servers. */
    @Query(
        DeviceDocumentProjection +
            DocumentFrom +
            """ AND (
        (:category='Excluded' AND c.category='Excluded') OR
        (:category!='Excluded' """ +
            DocumentEligible +
            """ AND
            (:category='All' OR (:category='Suggested' AND c.category IS NULL) OR c.category=:category)))
        AND (coalesce(m.displayName,'') LIKE :search ESCAPE '\' OR coalesce(o.rawText,'') LIKE :search ESCAPE '\')
        UNION ALL """ +
            ServerDocumentProjection +
            ServerDocumentFrom +
            ServerDocumentCandidate +
            """ AND (
        (:category='Excluded' AND c.category='Excluded') OR
        (:category!='Excluded' AND (c.category IS NULL OR c.category!='Excluded') AND
            (:category='All' OR (:category='Suggested' AND c.category IS NULL) OR c.category=:category)))
        AND displayName LIKE :search ESCAPE '\'
        ORDER BY timelineSortMillis DESC, mediaStoreId DESC, volumeName DESC"""
    )
    fun page(category: String, search: String): androidx.paging.PagingSource<Int, DocumentRow>

    /** Only the ones of the device: a PDF is made from its files.
     *
     * Bounded, non-paged list for surfaces that just need "the most recent eligible documents"
     * without a scrolling PagingSource (PDF Studio's Media panel, Phase F item 3). */
    @Query(
        DocumentProjection +
            DocumentFrom +
            DocumentEligible +
            " ORDER BY m.timelineSortMillis DESC, m.mediaStoreId DESC, m.volumeName DESC LIMIT :limit"
    )
    suspend fun recent(limit: Int): List<DocumentRow>

    @Query(
        "SELECT (SELECT COUNT(*) " + DocumentFrom + DocumentEligible + ")+(SELECT COUNT(*) " + ServerDocumentFrom + ServerDocumentEligible + ")"
    )
    fun count(): kotlinx.coroutines.flow.Flow<Long>

    @Query(DocumentProjection + DocumentFrom + " AND m.volumeName=:volume AND m.mediaStoreId=:id")
    fun observe(volume: String, id: Long): kotlinx.coroutines.flow.Flow<DocumentRow?>

    @Query(DocumentProjection + DocumentFrom + " AND m.volumeName=:volume AND m.mediaStoreId=:id")
    suspend fun get(volume: String, id: Long): DocumentRow?

    /** [observe] for a photo of a server. */
    @Query(ServerDocumentProjection + ServerDocumentFrom + " AND s.itemId=:id")
    fun observeServer(id: Long): kotlinx.coroutines.flow.Flow<DocumentRow?>

    @Query(ServerDocumentProjection + ServerDocumentFrom + " AND s.itemId=:id")
    suspend fun getServer(id: Long): DocumentRow?

    @Upsert suspend fun put(annotation: DocumentAnnotationEntity)

    @Query("DELETE FROM document_annotations WHERE volumeName=:volume AND mediaStoreId=:id")
    suspend fun clear(volume: String, id: Long)

    @Query(
        "SELECT archivedAtMillis FROM archived_media WHERE volumeName=:volume AND mediaStoreId=:id"
    )
    suspend fun archivedAt(volume: String, id: Long): Long?
}
