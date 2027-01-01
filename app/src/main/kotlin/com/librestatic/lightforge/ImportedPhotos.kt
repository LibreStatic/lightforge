package com.librestatic.lightforge

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.util.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.librestatic.lightforge.core.model.AlbumAvailability
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.feature.importer.ImportedMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What an import left in its folder of Pictures and Movies. */
internal object ImportedPhotos {
    private const val Volume = "external_primary"

    /** The newest [limit] of [destination]; empty when they cannot be read. */
    fun recent(context: Context, destination: String, limit: Int): List<ImportedMedia> =
        if (limit <= 0) emptyList() else query(context, destination, limit) { id, video, _ ->
            val collection = if (video) MediaStore.Video.Media.getContentUri(Volume) else MediaStore.Images.Media.getContentUri(Volume)
            ImportedMedia(ContentUris.withAppendedId(collection, id).toString(), video)
        }

    /** The folder to open for [destination]: the one with photos, or the one with videos when there are no photos. */
    suspend fun album(context: Context, destination: String): AlbumSummary? = withContext(Dispatchers.IO) {
        val folders = query(context, destination, 200) { _, video, bucket -> video to bucket }
        val bucket = (folders.firstOrNull { !it.first } ?: folders.firstOrNull())?.second ?: return@withContext null
        AlbumSummary(
            key = AlbumKey.Physical(Volume, bucket),
            name = destination.substringAfterLast('/'),
            itemCount = folders.count { it.second == bucket }.toLong(),
            latestSortMillis = null,
            cover = null,
            availability = AlbumAvailability.Available,
        )
    }

    suspend fun thumbnail(context: Context, media: ImportedMedia, sizePx: Int): ImageBitmap? = withContext(Dispatchers.IO) {
        runCatching { context.contentResolver.loadThumbnail(Uri.parse(media.uri), Size(sizePx, sizePx), null).asImageBitmap() }.getOrNull()
    }

    private fun <T> query(context: Context, destination: String, limit: Int, row: (Long, Boolean, Long) -> T): List<T> = runCatching {
        val columns = MediaStore.Files.FileColumns._ID
        val options = Bundle().apply {
            putString(
                android.content.ContentResolver.QUERY_ARG_SQL_SELECTION,
                "${MediaStore.MediaColumns.RELATIVE_PATH} IN (?,?) AND ${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (1,3)",
            )
            putStringArray(
                android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                arrayOf("Pictures/$destination/", "Movies/$destination/"),
            )
            putString(android.content.ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "$columns DESC")
            putInt(android.content.ContentResolver.QUERY_ARG_LIMIT, limit)
        }
        val projection = arrayOf(columns, MediaStore.Files.FileColumns.MEDIA_TYPE, MediaStore.MediaColumns.BUCKET_ID)
        context.contentResolver.query(MediaStore.Files.getContentUri(Volume), projection, options, null)?.use { cursor ->
            buildList { while (size < limit && cursor.moveToNext()) add(row(cursor.getLong(0), cursor.getInt(1) == 3, cursor.getLong(2))) }
        }
    }.getOrNull().orEmpty()
}
