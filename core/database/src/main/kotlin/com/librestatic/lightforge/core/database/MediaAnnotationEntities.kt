package com.librestatic.lightforge.core.database

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import java.text.Normalizer
import java.util.Locale

/**
 * One user tag of one item. [tag] is the normalized key (see [normalizeMediaTag]); [displayTag] keeps what the
 * user typed. Like archived_media, rows follow their media_items row through a CASCADE foreign key: a
 * MediaStore re-index upserts media_items in place, so tags survive it, and only a row that is really gone
 * takes its tags with it.
 */
@Entity(
    tableName = "media_tags",
    primaryKeys = ["volumeName", "mediaStoreId", "tag"],
    foreignKeys = [
        ForeignKey(
            entity = MediaItemEntity::class,
            parentColumns = ["volumeName", "mediaStoreId"],
            childColumns = ["volumeName", "mediaStoreId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(name = "index_media_tags_tag", value = ["tag"])],
)
data class MediaTagEntity(
    val volumeName: String,
    val mediaStoreId: Long,
    val tag: String,
    val displayTag: String? = null,
)

/**
 * The user's star rating (0..5, 0 = none) and free-text description of one item. [searchText] is the
 * description normalized like search terms, so text search is case and diacritic insensitive.
 */
@Entity(
    tableName = "media_annotations",
    primaryKeys = ["volumeName", "mediaStoreId"],
    foreignKeys = [
        ForeignKey(
            entity = MediaItemEntity::class,
            parentColumns = ["volumeName", "mediaStoreId"],
            childColumns = ["volumeName", "mediaStoreId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class MediaAnnotationEntity(
    val volumeName: String,
    val mediaStoreId: Long,
    val rating: Int,
    val description: String,
    val updatedAtMillis: Long,
    val searchText: String = normalizeAnnotationText(description),
) {
    companion object {
        const val MaxRating = 5
    }
}

/** Tags with how many items carry them, for autocomplete. */
data class TagCountRow(val tag: String, val displayTag: String?, val itemCount: Long)

private val CombiningMarks = Regex("\\p{M}+")
private val NonWord = Regex("[^\\p{L}\\p{N}_-]+")
private val Whitespace = Regex("\\s+")

/**
 * Lower-case, diacritic-free, whitespace-collapsed key of a tag; blank when nothing is left.
 * Must stay identical to tagKey in core/designsystem TagEditor.kt; TagKeyAgreementTest in :app pins both.
 */
fun normalizeMediaTag(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFD)
    .replace(CombiningMarks, "")
    .lowercase(Locale.ROOT)
    .replace(Whitespace, " ")
    .trim()

/** Description text normalized exactly like the search terms of core/search (SearchTextNormalizer). */
fun normalizeAnnotationText(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFD)
    .replace(CombiningMarks, "")
    .lowercase(Locale.ROOT)
    .replace(NonWord, " ")
    .replace(Whitespace, " ")
    .trim()
