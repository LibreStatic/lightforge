package com.librestatic.lightforge

import android.content.ContentResolver
import android.net.Uri
import android.util.Log
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.PortableTimelineOverrideEntity
import com.librestatic.lightforge.core.mediastore.EditedCopyFacts
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.TimelineMedia
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Keeps an edited copy next to the photo it was made from. A copy that carries the capture date gets there by itself.
 * One without a date (the source has none, or the format cannot hold it) would be listed on the day of the edit, far
 * from its source; one whose date has no time zone, some hours away. For both the library remembers the source's place.
 * The file is not given a date or a zone it never had.
 */
internal class EditedCopyPlacement(
    private val resolver: ContentResolver,
    private val database: () -> GalleryDatabase?,
    /** Reads one item again from the phone's media storage into its library row. */
    private val refreshRow: suspend (MediaKey) -> Unit,
) {
    /** The source's place in the timeline when [copy] needs to be moved there, or null when it lands there by itself. */
    suspend fun placeFor(copy: Uri, source: TimelineMedia): Long? = withContext(Dispatchers.IO) {
        if (EditedCopyFacts.exactCaptureMillis(resolver, copy) != null) null
        else row(source.key)?.timelineSortMillis ?: source.timelineSortMillis
    }

    /**
     * Moves the copy to [sortMillis], adding its library row first when it has none. Call it before a library refresh:
     * that can take long, and until the move the copy counts as a photo of today. Returns false when it could not be
     * done yet; the copy is saved either way, so a failure is logged and never fails the save.
     */
    suspend fun move(copy: MediaKey, source: TimelineMedia, sortMillis: Long): Boolean = withContext(Dispatchers.IO) {
        try {
            val db = database() ?: return@withContext false
            if (row(copy) == null) refreshRow(copy)
            val row = row(copy) ?: return@withContext false
            db.portableTimelineOverrideDao().put(
                PortableTimelineOverrideEntity(
                    volumeName = row.volumeName,
                    mediaStoreId = row.mediaStoreId,
                    generationAdded = row.generationAdded,
                    timelineSortMillis = sortMillis,
                    dateTakenMillis = row(source.key)?.dateTakenMillis,
                ),
            )
            refreshRow(copy)
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Log.w("EditedCopyPlacement", "The edited copy could not be placed next to its source", failure)
            false
        }
    }

    private suspend fun row(key: MediaKey) = database()?.libraryDao()?.media(key.volumeName, key.mediaStoreId)
}
