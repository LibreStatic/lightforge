package com.librestatic.lightforge.core.data

import androidx.sqlite.db.SimpleSQLiteQuery
import com.librestatic.lightforge.core.database.GalleryDatabase

/** Which of [ids] (one volume) are camera RAW photos by the library's own rule (`RawFormats`: MIME and extension). */
suspend fun GalleryDatabase.rawMediaIds(volumeName: String, ids: List<Long>): List<Long> {
    if (ids.isEmpty()) return emptyList()
    val placeholders = ids.joinToString(",") { "?" }
    return libraryDao().rawIds(
        SimpleSQLiteQuery(
            "SELECT m.mediaStoreId FROM media_items m WHERE m.volumeName=? AND m.isAccessible=1 AND m.isTrashed=0 " +
                "AND NOT EXISTS (SELECT 1 FROM archived_media a WHERE a.volumeName=m.volumeName AND a.mediaStoreId=m.mediaStoreId) " +
                "AND m.mediaType=1 AND ${rawPredicate("m")} AND m.mediaStoreId IN ($placeholders)",
            (listOf<Any?>(volumeName) + ids).toTypedArray(),
        ),
    )
}
