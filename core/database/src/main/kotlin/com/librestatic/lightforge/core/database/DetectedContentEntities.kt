package com.librestatic.lightforge.core.database

import androidx.room.Entity
import androidx.room.Embedded
import androidx.room.Index

@Entity(
    tableName = "media_label_runs",
    primaryKeys = ["volumeName", "mediaStoreId"],
    indices = [Index(name = "index_label_run_version", value = ["modelVersion", "generationModified"])],
)
data class MediaLabelRunEntity(
    val volumeName: String,
    val mediaStoreId: Long,
    val generationModified: Long,
    val modelVersion: String,
    val completedAtMillis: Long,
)

/**
 * Appended to the model version of a photo's label run and labels when they must be made again. The photo is then
 * pending for every model version, while its present labels keep serving albums, collections and search until the new
 * ones replace them.
 */
const val LabelRecheckSuffix = ":recheck"

@Entity(
    tableName = "media_labels",
    primaryKeys = ["volumeName", "mediaStoreId", "canonicalLabel"],
    indices = [Index(name = "index_media_label_canonical", value = ["canonicalLabel", "confidence"])],
)
data class MediaLabelEntity(
    val volumeName: String,
    val mediaStoreId: Long,
    val canonicalLabel: String,
    val rawLabel: String,
    val confidence: Float,
    val modelVersion: String,
)

@Entity(tableName = "label_suppressions")
data class LabelSuppressionEntity(
    @androidx.room.PrimaryKey val canonicalLabel: String,
    val suppressedAtMillis: Long,
)

@Entity(
    tableName = "media_ocr",
    primaryKeys = ["volumeName", "mediaStoreId"],
    indices = [Index(name = "index_media_ocr_version", value = ["modelVersion", "generationModified"])],
)
data class MediaOcrEntity(
    val volumeName: String,
    val mediaStoreId: Long,
    val generationModified: Long,
    val modelVersion: String,
    val rawText: String,
    val normalizedText: String,
    val blocksJson: String,
    val completedAtMillis: Long,
)

@Entity(
    tableName = "media_qr_runs",
    primaryKeys = ["volumeName", "mediaStoreId"],
    indices = [Index(name = "index_media_qr_run_version", value = ["modelVersion", "generationModified"])],
)
data class MediaQrRunEntity(
    val volumeName: String,
    val mediaStoreId: Long,
    val generationModified: Long,
    val modelVersion: String,
    val completedAtMillis: Long,
)

/** One detected code. [content] is the trimmed decoded payload; bounds are fractions of the image (0..1). */
@Entity(
    tableName = "media_qr_codes",
    primaryKeys = ["volumeName", "mediaStoreId", "codeIndex"],
    indices = [
        Index(name = "index_media_qr_codes_type", value = ["type"]),
        Index(name = "index_media_qr_codes_media", value = ["volumeName", "mediaStoreId"]),
    ],
)
data class MediaQrCodeEntity(
    val volumeName: String,
    val mediaStoreId: Long,
    val codeIndex: Int,
    val type: String,
    val content: String,
    val format: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

data class SearchRebuildRow(
    @Embedded val media: MediaItemEntity,
    val ocrText: String?,
    val ocrModelVersion: String?,
    val canonicalLabelsCsv: String?,
    val labelModelVersion: String?,
)

data class PetCollectionSummaryRow(
    val dogCount: Long,
    val catCount: Long,
    val dogCoverVolumeName: String?,
    val dogCoverMediaStoreId: Long?,
    val catCoverVolumeName: String?,
    val catCoverMediaStoreId: Long?,
)

/** The photos of servers with one kind of pet. */
data class ServerPetsRow(
    val canonicalLabel: String,
    val photos: Long,
    val newestId: Long,
    val newestSortMillis: Long,
)
