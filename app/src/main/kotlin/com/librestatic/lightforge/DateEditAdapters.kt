package com.librestatic.lightforge

import android.content.ContentResolver
import android.content.ContentUris
import android.net.Uri
import android.provider.MediaStore
import com.librestatic.lightforge.core.data.IncrementalMediaSynchronizer
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.PortableTimelineOverrideEntity
import com.librestatic.lightforge.core.mediastore.DateEditBatch
import com.librestatic.lightforge.core.mediastore.DateEditJournal
import com.librestatic.lightforge.core.mediastore.DateEditSkipReason
import com.librestatic.lightforge.core.mediastore.DateEditWriteResult
import com.librestatic.lightforge.core.mediastore.ExifDateSnapshot
import com.librestatic.lightforge.core.mediastore.ExifDateWriter
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.TimeZone

/** Room-backed [DateEditStore]. The database and synchronizer are looked up per call: they are replaced when access changes. */
internal class RoomDateEditStore(
    private val database: () -> GalleryDatabase?,
    private val synchronizer: () -> IncrementalMediaSynchronizer?,
) : DateEditStore {
    override suspend fun sources(keys: List<MediaKey>): List<DateEditSource> = withContext(Dispatchers.IO) {
        val db = database() ?: return@withContext emptyList()
        keys.mapNotNull { key ->
            val row = db.libraryDao().media(key.volumeName, key.mediaStoreId) ?: return@mapNotNull null
            val override = db.portableTimelineOverrideDao().get(key.volumeName, key.mediaStoreId)
                ?.let { DateEditOverride(it.timelineSortMillis, it.dateTakenMillis) }
            DateEditSource(
                key = key,
                kind = if (row.mediaType == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO) MediaKind.Video else MediaKind.Image,
                mimeType = row.mimeType.orEmpty(),
                displayName = row.displayName,
                originalMillis = override?.takenMillis ?: override?.sortMillis ?: row.dateTakenMillis ?: row.timelineSortMillis,
                previousOverride = override,
            )
        }
    }

    override suspend fun putOverride(key: MediaKey, millis: Long) = withContext(Dispatchers.IO) {
        val db = database() ?: return@withContext
        val row = db.libraryDao().media(key.volumeName, key.mediaStoreId) ?: return@withContext
        db.portableTimelineOverrideDao().put(
            PortableTimelineOverrideEntity(row.volumeName, row.mediaStoreId, row.generationAdded, millis, millis),
        )
    }

    override suspend fun restoreOverride(key: MediaKey, previous: DateEditOverride?) = withContext(Dispatchers.IO) {
        val db = database() ?: return@withContext
        if (previous == null) {
            db.portableTimelineOverrideDao().remove(key.volumeName, key.mediaStoreId)
        } else {
            val row = db.libraryDao().media(key.volumeName, key.mediaStoreId) ?: return@withContext
            db.portableTimelineOverrideDao().put(
                PortableTimelineOverrideEntity(row.volumeName, row.mediaStoreId, row.generationAdded, previous.sortMillis, previous.takenMillis),
            )
        }
        Unit
    }

    override suspend fun refresh(key: MediaKey) {
        synchronizer()?.applyRowHint(key)
    }
}

/** Writes EXIF dates through the app's content resolver; every file must already be covered by a write grant. */
internal class ResolverDateEditFiles(
    private val resolver: ContentResolver,
    private val cacheDir: File,
    private val zone: () -> TimeZone = { TimeZone.getDefault() },
) : DateEditFiles {
    override suspend fun apply(key: MediaKey, kind: MediaKind, newMillis: Long): DateEditWriteResult = guarded {
        ExifDateWriter.applyToUri(resolver, mediaUri(key, kind), newMillis, zone(), cacheDir)
    }

    override suspend fun restore(key: MediaKey, kind: MediaKind, snapshot: ExifDateSnapshot): DateEditWriteResult = guarded {
        ExifDateWriter.restoreToUri(resolver, mediaUri(key, kind), snapshot, cacheDir)
    }

    private suspend fun guarded(block: suspend () -> DateEditWriteResult): DateEditWriteResult = try {
        block()
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (failure: SecurityException) {
        DateEditWriteResult.Failed(DateEditSkipReason.ReadOnly, failure)
    } catch (failure: Exception) {
        DateEditWriteResult.Failed(DateEditSkipReason.IoError, failure)
    }
}

internal fun mediaUri(key: MediaKey, kind: MediaKind): Uri = ContentUris.withAppendedId(
    when (com.librestatic.lightforge.core.model.MislabelledMedia.indexKind(key.volumeName, key.mediaStoreId, kind)) {
        MediaKind.Image -> MediaStore.Images.Media.getContentUri(key.volumeName)
        MediaKind.Video -> MediaStore.Video.Media.getContentUri(key.volumeName)
    },
    key.mediaStoreId,
)

internal class FileDateEditJournal(private val journal: DateEditJournal) : DateEditJournalPort {
    override fun write(batch: DateEditBatch) = journal.write(batch)
    override fun read(id: String): DateEditBatch? = journal.read(id)
    override fun latest(): DateEditBatch? = journal.latest()
    override fun delete(id: String) = journal.delete(id)
}
