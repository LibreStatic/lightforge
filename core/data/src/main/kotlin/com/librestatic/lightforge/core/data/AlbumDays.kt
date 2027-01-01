package com.librestatic.lightforge.core.data

import androidx.sqlite.db.SupportSQLiteQuery
import com.librestatic.lightforge.core.database.AlbumSort
import com.librestatic.lightforge.core.database.MediaOrder

/** Questions about the photos of an album or folder, from the [SupportSQLiteQuery] that lists them. */
internal object AlbumDays {
    /** How many photos each day has, in the order of the list; null when it is not in order of a date. */
    fun counts(list: SupportSQLiteQuery, sort: AlbumSort): SupportSQLiteQuery? {
        val seconds = when (sort.order) {
            MediaOrder.DateTaken -> "timelineSortMillis/1000"
            MediaOrder.DateModified -> "dateModifiedSeconds"
            else -> return null
        }
        return list.with(
            "SELECT COALESCE(strftime('%Y-%m-%d', $seconds, 'unixepoch', 'localtime'), '1970-01-01') AS day, COUNT(*) AS count " +
                "FROM (${list.sql}) GROUP BY day ORDER BY day ${if (sort.ascending) "ASC" else "DESC"}",
        )
    }

    /** The photos at [places] of the list. */
    fun rows(list: SupportSQLiteQuery, places: IntRange): SupportSQLiteQuery =
        list.with("${list.sql} LIMIT ${places.count()} OFFSET ${places.first}")

    private fun SupportSQLiteQuery.with(sql: String): SupportSQLiteQuery {
        val list = this
        return object : SupportSQLiteQuery by list {
            override val sql: String = sql
        }
    }
}
