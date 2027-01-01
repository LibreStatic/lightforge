package com.librestatic.lightforge.core.search

import android.content.Context
import androidx.appsearch.app.AppSearchBatchResult
import androidx.appsearch.app.AppSearchResult
import androidx.appsearch.app.GenericDocument
import androidx.appsearch.app.PutDocumentsRequest
import androidx.appsearch.app.RemoveByDocumentIdRequest
import androidx.appsearch.app.SearchSpec
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.util.concurrent.TimeUnit

data class MediaSearchDocument(
    val key: MediaKey,
    val kind: MediaKind,
    val mimeType: String?,
    val displayName: String?,
    val bucketName: String?,
    val timelineSortMillis: Long,
    val generationModified: Long,
    val favorite: Boolean,
    val width: Int = 0,
    val height: Int = 0,
    val ocrText: String? = null,
    val canonicalLabels: List<String> = emptyList(),
    val personIds: List<String> = emptyList(),
    val labelModelVersion: Long = 0,
    val ocrModelVersion: Long = 0,
    val durationMillis: Long = 0,
)

interface MediaSearchIndex : Closeable {
    suspend fun ensureSchema(forceOverride: Boolean = false)
    suspend fun put(documents: List<MediaSearchDocument>)
    suspend fun remove(keys: List<MediaKey>)
    suspend fun purgeVolume(volumeName: String)
    suspend fun clear()
    /** Number of documents currently stored. */
    suspend fun documentCount(): Int

    companion object {
        const val DefaultDatabase = "media"
        const val MaxBatchSize = 500
    }
}

class AppSearchMediaIndex internal constructor(
    context: Context,
    private val databaseName: String,
    private val openSession: (LocalSearchSession, String) -> androidx.appsearch.app.AppSearchSession,
) : MediaSearchIndex {
    constructor(context: Context, databaseName: String = MediaSearchIndex.DefaultDatabase) :
        this(context, databaseName, { owner, name -> owner.open(name).get(30, TimeUnit.SECONDS) })

    private val owner = LocalSearchSession(context.applicationContext)
    private val mutex = Mutex()
    private var session: androidx.appsearch.app.AppSearchSession? = null

    override suspend fun ensureSchema(forceOverride: Boolean) {
        mutate { active ->
            active.setSchemaAsync(owner.schemaRequest(forceOverride)).get(30, TimeUnit.SECONDS)
        }
    }

    override suspend fun put(documents: List<MediaSearchDocument>) {
        require(documents.size <= MediaSearchIndex.MaxBatchSize)
        if (documents.isEmpty()) return
        mutate { active ->
            val request = PutDocumentsRequest.Builder()
                .addGenericDocuments(documents.map(MediaSearchDocument::genericDocument))
                .build()
            active.putAsync(request).get(60, TimeUnit.SECONDS).requireSuccess("put")
        }
    }

    override suspend fun remove(keys: List<MediaKey>) {
        require(keys.size <= MediaSearchIndex.MaxBatchSize)
        if (keys.isEmpty()) return
        mutate { active ->
            keys.groupBy(MediaKey::volumeName).forEach { (volume, volumeKeys) ->
                val request = RemoveByDocumentIdRequest.Builder(namespace(volume))
                    .addIds(volumeKeys.map(MediaKey::documentId))
                    .build()
                // A key that was never indexed (trashed, or hidden before it was drained) is already gone.
                active.removeAsync(request).get(30, TimeUnit.SECONDS).requireSuccess("remove", ignoreNotFound = true)
            }
        }
    }

    override suspend fun purgeVolume(volumeName: String) {
        mutate { active ->
            active.removeAsync(
                "",
                SearchSpec.Builder().addFilterNamespaces(namespace(volumeName)).build(),
            ).get(30, TimeUnit.SECONDS)
        }
    }

    override suspend fun clear() {
        mutate { active ->
            active.removeAsync("", SearchSpec.Builder().build()).get(30, TimeUnit.SECONDS)
        }
    }

    override suspend fun documentCount(): Int = withSession { active ->
        active.getStorageInfoAsync().get(30, TimeUnit.SECONDS).aliveDocumentsCount
    }

    override fun close() {
        session?.close()
        session = null
    }

    private suspend fun <T> withSession(block: (androidx.appsearch.app.AppSearchSession) -> T): T =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val active = session ?: openSession(owner, databaseName).also {
                    // Opening may have repaired files left behind by a killed process; keep the repair.
                    it.flush()
                    session = it
                }
                block(active)
            }
        }

    /**
     * AppSearch only writes the document log's own checksum after a put or remove. Without an explicit
     * flush, a force-stop leaves the term index files stale and every later start rebuilds them.
     * Callers may acknowledge the change once this returns.
     */
    private suspend fun mutate(block: (androidx.appsearch.app.AppSearchSession) -> Unit) {
        withSession { active ->
            block(active)
            active.flush()
        }
    }

    private fun androidx.appsearch.app.AppSearchSession.flush() {
        requestFlushAsync().get(60, TimeUnit.SECONDS)
    }

    private fun AppSearchBatchResult<String, Void>.requireSuccess(operation: String, ignoreNotFound: Boolean = false) {
        val failed = if (ignoreNotFound) failures.filterValues { it.resultCode != AppSearchResult.RESULT_NOT_FOUND } else failures
        check(failed.isEmpty()) { "$operation failed for ${failed.keys.take(5)}" }
    }
}

internal fun MediaSearchDocument.genericDocument(): GenericDocument =
    GenericDocument.Builder<GenericDocument.Builder<*>>(
        namespace(key.volumeName),
        key.documentId(),
        MediaSearchSchema.Type,
    )
        .setCreationTimestampMillis(timelineSortMillis.coerceAtLeast(0))
        .setPropertyString(MediaSearchSchema.Property.MediaKey, "${key.volumeName}:${key.mediaStoreId}")
        .setPropertyString(MediaSearchSchema.Property.VolumeName, key.volumeName)
        .setPropertyLong(MediaSearchSchema.Property.MediaStoreId, key.mediaStoreId)
        .setPropertyString(MediaSearchSchema.Property.Kind, kind.name.lowercase())
        .setPropertyStringIfPresent(MediaSearchSchema.Property.MimeType, mimeType)
        .setPropertyStringIfPresent(MediaSearchSchema.Property.DisplayName, displayName)
        .setPropertyStringIfPresent(MediaSearchSchema.Property.BucketName, bucketName)
        .setPropertyStringIfPresent(MediaSearchSchema.Property.OcrText, ocrText)
        .setPropertyString(
            MediaSearchSchema.Property.NormalizedText,
            SearchTextNormalizer.normalizeForIndex(
                listOfNotNull(displayName, bucketName, ocrText) + canonicalLabels,
            ),
        )
        .setPropertyStringsIfPresent(MediaSearchSchema.Property.CanonicalLabels, canonicalLabels)
        .setPropertyStringsIfPresent(MediaSearchSchema.Property.PersonIds, personIds)
        .setPropertyLong(MediaSearchSchema.Property.TimelineSortMillis, timelineSortMillis)
        .setPropertyLong(MediaSearchSchema.Property.GenerationModified, generationModified)
        .setPropertyLong(MediaSearchSchema.Property.DurationMillis, durationMillis.coerceAtLeast(0L))
        .setPropertyLong(MediaSearchSchema.Property.Width, width.coerceAtLeast(0).toLong())
        .setPropertyLong(MediaSearchSchema.Property.Height, height.coerceAtLeast(0).toLong())
        .setPropertyBoolean(MediaSearchSchema.Property.Favorite, favorite)
        .setPropertyString(MediaSearchSchema.Property.FavoriteToken, if (favorite) "favorite" else "normal")
        .setPropertyLong(MediaSearchSchema.Property.SchemaVersion, MediaSearchSchema.Version)
        .setPropertyLong(MediaSearchSchema.Property.LabelModelVersion, labelModelVersion)
        .setPropertyLong(MediaSearchSchema.Property.OcrModelVersion, ocrModelVersion)
        .build()

private fun GenericDocument.Builder<*>.setPropertyStringIfPresent(name: String, value: String?) = apply {
    value?.takeIf(String::isNotBlank)?.let { setPropertyString(name, it) }
}

private fun GenericDocument.Builder<*>.setPropertyStringsIfPresent(name: String, values: List<String>) = apply {
    values.filter(String::isNotBlank).takeIf(List<String>::isNotEmpty)?.let {
        setPropertyString(name, *it.toTypedArray())
    }
}

private fun namespace(volumeName: String) = "media:$volumeName"
private fun MediaKey.documentId() = "$volumeName:$mediaStoreId"
