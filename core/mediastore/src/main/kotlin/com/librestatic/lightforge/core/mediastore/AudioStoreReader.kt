package com.librestatic.lightforge.core.mediastore

import android.content.ContentResolver
import android.database.Cursor
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import com.librestatic.lightforge.core.model.AudioKind
import com.librestatic.lightforge.core.model.MediaKey

/** One audio row of MediaStore. No file is opened to read it. */
data class AudioStoreRecord(
    val key: MediaKey,
    val kind: AudioKind,
    val mimeType: String?,
    val displayName: String?,
    val title: String?,
    val artist: String?,
    val album: String?,
    val albumId: Long?,
    val trackNumber: Int?,
    val sizeBytes: Long,
    val durationMillis: Long,
    val dateTakenMillis: Long?,
    val dateAddedSeconds: Long,
    val dateModifiedSeconds: Long,
    val generationAdded: Long,
    val generationModified: Long,
    val bucketId: Long?,
    val bucketDisplayName: String?,
    val relativePath: String?,
    val isFavorite: Boolean,
    val isTrashed: Boolean,
    val dateExpiresSeconds: Long?,
)

/**
 * Bounded, per-volume reads of the audio collection, trashed rows included.
 *
 * Without the audio permission MediaStore does not fail: it answers with this app's own files only. The
 * caller must check the permission around every read before it takes an absence for a deletion.
 */
interface AudioStoreSource {
    /** Rows with an id above [afterId], ascending by id. */
    fun readIdPage(volumeName: String, afterId: Long, limit: Int): List<AudioStoreRecord>

    /** Rows changed after the ([afterGeneration], [afterId]) cursor, ascending by it. */
    fun readGenerationPage(volumeName: String, afterGeneration: Long, afterId: Long, limit: Int): List<AudioStoreRecord>

    /** Ids only, ascending after [afterId]: cheap enough to list the whole volume. */
    fun readIdsOnly(volumeName: String, afterId: Long, limit: Int): LongArray
}

class AudioStoreReader(
    private val resolver: ContentResolver,
    sdkInt: Int = Build.VERSION.SDK_INT,
) : AudioStoreSource {
    private val columns = AudioColumns + if (sdkInt >= 31) arrayOf(IsRecordingColumn) else emptyArray()

    override fun readIdPage(volumeName: String, afterId: Long, limit: Int): List<AudioStoreRecord> {
        require(limit in 1..1_000)
        return query(
            volumeName, columns, "${MediaStore.MediaColumns._ID}>?", arrayOf(afterId.toString()),
            arrayOf(MediaStore.MediaColumns._ID), limit,
        ) { it.records(volumeName, limit) }
    }

    override fun readGenerationPage(
        volumeName: String,
        afterGeneration: Long,
        afterId: Long,
        limit: Int,
    ): List<AudioStoreRecord> {
        require(limit in 1..1_000)
        val generation = MediaStore.MediaColumns.GENERATION_MODIFIED
        return query(
            volumeName, columns,
            "($generation>? OR ($generation=? AND ${MediaStore.MediaColumns._ID}>?))",
            arrayOf(afterGeneration.toString(), afterGeneration.toString(), afterId.toString()),
            arrayOf(generation, MediaStore.MediaColumns._ID), limit,
        ) { it.records(volumeName, limit) }
    }

    override fun readIdsOnly(volumeName: String, afterId: Long, limit: Int): LongArray {
        require(limit in 1..10_000)
        return query(
            volumeName, arrayOf(MediaStore.MediaColumns._ID), "${MediaStore.MediaColumns._ID}>?",
            arrayOf(afterId.toString()), arrayOf(MediaStore.MediaColumns._ID), limit,
        ) { cursor ->
            buildList { while (size < limit && cursor.moveToNext()) add(cursor.getLong(0)) }.toLongArray()
        }
    }

    private fun <T> query(
        volumeName: String,
        projection: Array<String>,
        selection: String,
        selectionArgs: Array<String>,
        order: Array<String>,
        limit: Int,
        read: (Cursor) -> T,
    ): T {
        require(volumeName.isNotBlank())
        val queryArgs = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, selectionArgs)
            putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, order)
            putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_ASCENDING)
            putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
        }
        val cursor = resolver.query(MediaStore.Audio.Media.getContentUri(volumeName), projection, queryArgs, null)
        // No answer is not an empty library: the caller would drop everything it knows.
        return checkNotNull(cursor) { "MediaStore gave no answer for the audio of $volumeName" }.use(read)
    }

    private fun Cursor.records(volumeName: String, limit: Int): List<AudioStoreRecord> =
        buildList { while (size < limit && moveToNext()) add(toRecord(volumeName)) }

    private fun Cursor.toRecord(volumeName: String): AudioStoreRecord {
        val displayName = string(MediaStore.MediaColumns.DISPLAY_NAME)
        val relativePath = string(MediaStore.MediaColumns.RELATIVE_PATH)
        return AudioStoreRecord(
            key = MediaKey(volumeName, long(MediaStore.MediaColumns._ID) ?: 0),
            kind = audioKind(
                AudioFlags(
                    music = flag(MediaStore.Audio.AudioColumns.IS_MUSIC),
                    recording = getColumnIndex(IsRecordingColumn) >= 0 && flag(IsRecordingColumn),
                    podcast = flag(MediaStore.Audio.AudioColumns.IS_PODCAST),
                    audiobook = flag(MediaStore.Audio.AudioColumns.IS_AUDIOBOOK),
                    ringtone = flag(MediaStore.Audio.AudioColumns.IS_RINGTONE),
                    notification = flag(MediaStore.Audio.AudioColumns.IS_NOTIFICATION),
                    alarm = flag(MediaStore.Audio.AudioColumns.IS_ALARM),
                ),
                relativePath,
                displayName,
            ),
            mimeType = string(MediaStore.MediaColumns.MIME_TYPE),
            displayName = displayName,
            title = string(MediaStore.MediaColumns.TITLE).known(),
            artist = string(MediaStore.MediaColumns.ARTIST).known(),
            album = string(MediaStore.MediaColumns.ALBUM).known(),
            albumId = long(MediaStore.Audio.AudioColumns.ALBUM_ID),
            trackNumber = long(MediaStore.Audio.AudioColumns.TRACK)?.toInt()?.takeIf { it > 0 },
            sizeBytes = long(MediaStore.MediaColumns.SIZE) ?: 0,
            durationMillis = long(MediaStore.MediaColumns.DURATION) ?: 0,
            dateTakenMillis = long(MediaStore.MediaColumns.DATE_TAKEN)?.takeIf { it > 0 },
            dateAddedSeconds = long(MediaStore.MediaColumns.DATE_ADDED) ?: 0,
            dateModifiedSeconds = long(MediaStore.MediaColumns.DATE_MODIFIED) ?: 0,
            generationAdded = long(MediaStore.MediaColumns.GENERATION_ADDED) ?: 0,
            generationModified = long(MediaStore.MediaColumns.GENERATION_MODIFIED) ?: 0,
            bucketId = long(MediaStore.MediaColumns.BUCKET_ID),
            bucketDisplayName = string(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME),
            relativePath = relativePath,
            isFavorite = flag(MediaStore.MediaColumns.IS_FAVORITE),
            isTrashed = flag(MediaStore.MediaColumns.IS_TRASHED),
            dateExpiresSeconds = long(MediaStore.MediaColumns.DATE_EXPIRES),
        )
    }

    private fun Cursor.string(name: String): String? = getColumnIndexOrThrow(name).let { if (isNull(it)) null else getString(it) }
    private fun Cursor.long(name: String): Long? = getColumnIndexOrThrow(name).let { if (isNull(it)) null else getLong(it) }
    private fun Cursor.flag(name: String): Boolean = (long(name) ?: 0) != 0L

    private fun String?.known(): String? = this?.takeIf { it.isNotBlank() && it != MediaStore.UNKNOWN_STRING }
}

/** Added in API 31; asking an older MediaStore for it fails the whole query. */
private const val IsRecordingColumn = "is_recording"

private val AudioColumns = arrayOf(
    MediaStore.MediaColumns._ID,
    MediaStore.MediaColumns.MIME_TYPE,
    MediaStore.MediaColumns.DISPLAY_NAME,
    MediaStore.MediaColumns.TITLE,
    MediaStore.MediaColumns.ARTIST,
    MediaStore.MediaColumns.ALBUM,
    MediaStore.Audio.AudioColumns.ALBUM_ID,
    MediaStore.Audio.AudioColumns.TRACK,
    MediaStore.MediaColumns.SIZE,
    MediaStore.MediaColumns.DURATION,
    MediaStore.MediaColumns.DATE_TAKEN,
    MediaStore.MediaColumns.DATE_ADDED,
    MediaStore.MediaColumns.DATE_MODIFIED,
    MediaStore.MediaColumns.GENERATION_ADDED,
    MediaStore.MediaColumns.GENERATION_MODIFIED,
    MediaStore.MediaColumns.BUCKET_ID,
    MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
    MediaStore.MediaColumns.RELATIVE_PATH,
    MediaStore.MediaColumns.IS_FAVORITE,
    MediaStore.MediaColumns.IS_TRASHED,
    MediaStore.MediaColumns.DATE_EXPIRES,
    MediaStore.Audio.AudioColumns.IS_MUSIC,
    MediaStore.Audio.AudioColumns.IS_PODCAST,
    MediaStore.Audio.AudioColumns.IS_AUDIOBOOK,
    MediaStore.Audio.AudioColumns.IS_RINGTONE,
    MediaStore.Audio.AudioColumns.IS_NOTIFICATION,
    MediaStore.Audio.AudioColumns.IS_ALARM,
)
