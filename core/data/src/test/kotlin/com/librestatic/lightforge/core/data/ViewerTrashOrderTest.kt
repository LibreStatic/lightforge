package com.librestatic.lightforge.core.data

import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.selection.MediaQuery
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerTrashOrderTest {
    private fun anchor(expiresMillis: Long?) = TimelineMedia(
        key = MediaKey("external_primary", 7),
        kind = MediaKind.Image,
        generationModified = 1,
        timelineSortMillis = 5,
        width = 1,
        height = 1,
        durationMillis = 0,
        dateExpiresMillis = expiresMillis,
    )

    private val expiry = "COALESCE(m.dateExpiresSeconds, 9223372036854775807)"

    @Test
    fun trashPagesBySoonestExpiryInBothDirections() {
        val query = MediaQuery(trashedOnly = true, sort = MediaQuery.Sort.NewestFirst)
        val next = buildViewerPageQuery(query, anchor(3_000), ViewerPageSide.Next, 5)
        val previous = buildViewerPageQuery(query, anchor(3_000), ViewerPageSide.Previous, 5)
        assertTrue(next.sql, next.sql.contains("ORDER BY $expiry ASC, m.mediaStoreId ASC, m.volumeName ASC LIMIT ?"))
        assertTrue(next.sql, next.sql.contains("$expiry > ?"))
        assertTrue(previous.sql, previous.sql.contains("ORDER BY $expiry DESC, m.mediaStoreId DESC, m.volumeName DESC LIMIT ?"))
        assertTrue(previous.sql, previous.sql.contains("$expiry < ?"))
        assertTrue(next.sql, "timelineSortMillis" !in next.sql.substringAfter("ORDER BY"))
    }

    @Test
    fun nonTrashQueriesKeepTheirOwnOrder() {
        val sql = buildViewerPageQuery(MediaQuery(), anchor(null), ViewerPageSide.Next, 5).sql
        assertTrue(sql, "dateExpiresSeconds" !in sql)
    }
}
