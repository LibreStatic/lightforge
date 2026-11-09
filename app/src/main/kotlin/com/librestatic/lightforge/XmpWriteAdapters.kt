package com.librestatic.lightforge

import android.content.ContentResolver
import com.librestatic.lightforge.core.data.IncrementalMediaSynchronizer
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.mediastore.XmpAnnotations
import com.librestatic.lightforge.core.mediastore.XmpEditBatch
import com.librestatic.lightforge.core.mediastore.XmpEditJournal
import com.librestatic.lightforge.core.mediastore.XmpFileWriter
import com.librestatic.lightforge.core.mediastore.XmpSkipReason
import com.librestatic.lightforge.core.mediastore.XmpWriteResult
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Room-backed [XmpWriteStore]; the database and synchronizer are looked up per call. */
internal class RoomXmpWriteStore(
    private val database: () -> GalleryDatabase?,
    private val synchronizer: () -> IncrementalMediaSynchronizer?,
) : XmpWriteStore {
    override suspend fun targets(keys: List<MediaKey>): List<XmpTarget> = withContext(Dispatchers.IO) {
        val db = database() ?: return@withContext emptyList()
        keys.mapNotNull { key ->
            db.libraryDao().media(key.volumeName, key.mediaStoreId)?.let { XmpTarget(key, it.mimeType.orEmpty()) }
        }
    }

    override suspend fun annotationsOf(key: MediaKey): XmpAnnotations = withContext(Dispatchers.IO) {
        val dao = database()?.annotationDao() ?: return@withContext XmpAnnotations(0, emptyList(), "")
        val annotation = dao.annotationOf(key.volumeName, key.mediaStoreId)
        XmpAnnotations(
            annotation?.rating?.coerceIn(0, 5) ?: 0,
            dao.tagsOf(key.volumeName, key.mediaStoreId).map { it.displayTag ?: it.tag },
            annotation?.description.orEmpty(),
        )
    }

    override suspend fun refresh(key: MediaKey) {
        synchronizer()?.applyRowHint(key)
    }
}

/** Writes XMP through the app's content resolver; every file must already be covered by a write grant. */
internal class ResolverXmpWriteFiles(
    private val resolver: ContentResolver,
    private val cacheDir: File,
) : XmpWriteFiles {
    override suspend fun write(key: MediaKey, annotations: XmpAnnotations): XmpWriteResult =
        guarded { XmpFileWriter.embedToUri(resolver, mediaUri(key, MediaKind.Image), annotations, cacheDir) }

    override suspend fun restore(key: MediaKey, previousPacket: ByteArray?): XmpWriteResult =
        guarded { XmpFileWriter.restoreToUri(resolver, mediaUri(key, MediaKind.Image), previousPacket, cacheDir) }

    private suspend fun guarded(block: suspend () -> XmpWriteResult): XmpWriteResult = try {
        block()
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (failure: SecurityException) {
        XmpWriteResult.Skipped(XmpSkipReason.ReadOnly, failure)
    } catch (failure: Exception) {
        XmpWriteResult.Skipped(XmpSkipReason.IoError, failure)
    }
}

internal class FileXmpJournal(private val journal: XmpEditJournal) : XmpJournalPort {
    override fun write(batch: XmpEditBatch) = journal.write(batch)
    override fun read(id: String): XmpEditBatch? = journal.read(id)
    override fun delete(id: String) = journal.delete(id)
}
