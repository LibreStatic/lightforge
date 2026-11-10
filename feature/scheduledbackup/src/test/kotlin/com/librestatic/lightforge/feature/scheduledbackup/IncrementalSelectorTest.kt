package com.librestatic.lightforge.feature.scheduledbackup

import com.librestatic.lightforge.core.remotestorage.RemoteNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IncrementalSelectorTest {
    private fun c(
        id: Long, gen: Long = 1, name: String? = "a.jpg", bucket: Long? = 10, trashed: Boolean = false,
    ) = BackupCandidate(id, "external_primary", gen, name, 100, bucket, trashed, "image/jpeg")

    private val none = UploadLedger()

    @Test
    fun trashed_skipped() {
        assertEquals(listOf(2L), select(listOf(c(1, trashed = true), c(2)), BackupScope(BackupScopeKind.All), none, null).map { it.mediaStoreId })
    }

    @Test
    fun album_filter() {
        val scope = BackupScope(BackupScopeKind.Albums, setOf(10L))
        val r = select(listOf(c(1, bucket = 10), c(2, bucket = 11), c(3, bucket = null)), scope, none, null)
        assertEquals(listOf(1L), r.map { it.mediaStoreId })
    }

    @Test
    fun ledger_skips_and_changed_generation_reselected() {
        val ledger = none.plus("1:1", LedgerEntry("LF-1-1-a.jpg", 1, 1))
        for (kind in listOf(BackupScopeKind.All, BackupScopeKind.NewSinceLast)) {
            val scope = BackupScope(kind)
            assertEquals(emptyList<Long>(), select(listOf(c(1)), scope, ledger, 5).map { it.mediaStoreId })
            val edited = select(listOf(c(1, gen = 2)), scope, ledger, 5)
            assertEquals(1, edited.size)
            assertTrue(remoteName(edited[0]) != remoteName(c(1, gen = 1)))
        }
    }

    @Test
    fun first_run_selects_everything_in_id_order() {
        val r = select(listOf(c(5), c(2), c(9)), BackupScope(), none, null)
        assertEquals(listOf(2L, 5L, 9L), r.map { it.mediaStoreId })
    }

    @Test
    fun remote_name_basic() {
        assertEquals("LF-7-3-IMG_1.jpg", remoteName(c(7, 3, "IMG_1.jpg")))
    }

    @Test
    fun illegal_names_are_sanitized() {
        val names = listOf(
            "a/b\\c:d*e?f\"g<h>i|j.jpg", "photo😀.png", "trailing.", "..", ".", " ", null, "", "ctrl\u0001\u007f.jpg",
            "noext   ", ".hidden", "x.", "dir/..", "end space .jpg ",
        )
        for (n in names) {
            val r = remoteName(c(1, 2, n))
            assertEquals(r, RemoteNames.requireChild(r))
            assertTrue(r.startsWith("LF-1-2-"))
        }
        assertEquals("LF-1-2-a_b.jpg", remoteName(c(1, 2, "a/b.jpg")))
        assertEquals("LF-1-2-photo_.png", remoteName(c(1, 2, "photo😀.png")))
    }

    @Test
    fun long_names_truncated_keeping_extension() {
        val r = remoteName(c(123456789, 987654321, "x".repeat(500) + ".jpeg"))
        assertTrue(r.length <= 240)
        assertTrue(r.endsWith(".jpeg"))
        RemoteNames.requireChild(r)
        val emoji = remoteName(c(1, 1, "😀".repeat(400) + ".jpg"))
        assertTrue(emoji.length <= 240)
        RemoteNames.requireChild(emoji)
    }

    @Test
    fun stripped_entries_reselected_only_when_location_granted() {
        val ledger = none.plus("1:1", LedgerEntry("LF-1-1-a.jpg", 1, 1, locationStripped = true))
            .plus("2:1", LedgerEntry("LF-2-1-a.jpg", 1, 1))
        val scope = BackupScope(BackupScopeKind.All)
        val items = listOf(c(1), c(2))
        assertEquals(emptyList<Long>(), select(items, scope, ledger, null, locationGranted = false).map { it.mediaStoreId })
        assertEquals(listOf(1L), select(items, scope, ledger, null, locationGranted = true).map { it.mediaStoreId })
    }

    @Test
    fun location_name_is_distinct() {
        val n = remoteName(c(1), withLocation = true)
        assertTrue(n.startsWith("LFL-1-1-"))
        assertTrue(n != remoteName(c(1)))
    }
}
