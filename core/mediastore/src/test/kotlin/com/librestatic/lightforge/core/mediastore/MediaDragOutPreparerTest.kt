package com.librestatic.lightforge.core.mediastore

import android.net.Uri
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MediaDragOutPreparerTest {
    private fun candidate(id: Long, private: Boolean = false) = ShareCandidate(
        MediaActionTarget(MediaKey("external", id), MediaKind.Image), "image/jpeg", private,
    )

    private fun original(c: ShareCandidate) = PreparedShareAsset(Uri.parse("content://media/external/images/media/${c.target.key.mediaStoreId}"), "image/jpeg")
    private fun copy(c: ShareCandidate) = PreparedShareAsset(Uri.parse("content://app.fileprovider/share/${c.target.key.mediaStoreId}.jpg"), "image/jpeg")

    private fun preparer(
        copies: MutableList<Long> = mutableListOf(),
        failing: Set<Long> = emptySet(),
        now: () -> Long = { 0L },
        max: Int = MediaDragOutPreparer.MaxPreparedCopies,
    ) = MediaDragOutPreparer(
        originals = { it.map(::original) },
        prepareCopy = { c ->
            copies += c.target.key.mediaStoreId
            if (c.target.key.mediaStoreId in failing) error("boom")
            copy(c)
        },
        nowMillis = now,
        maxPrepared = max,
    )

    @Test
    fun `setting off drags the MediaStore originals without preparing copies`() = runBlocking {
        val prepared = mutableListOf<Long>()
        val result = preparer(prepared).prepare(listOf(candidate(1), candidate(2)), withoutLocation = false)
        assertEquals(listOf("content://media/external/images/media/1", "content://media/external/images/media/2"), result.plan!!.assets.map { it.uri.toString() })
        assertTrue(prepared.isEmpty())
        assertTrue(result.notice.isEmpty)
    }

    @Test
    fun `setting on drags only prepared copies`() = runBlocking {
        val result = preparer().prepare(listOf(candidate(1), candidate(2)), withoutLocation = true)
        assertTrue(result.plan!!.assets.all { it.uri.toString().startsWith("content://app.fileprovider/") })
        assertTrue(result.notice.isEmpty)
    }

    @Test
    fun `private items are left out and counted in both modes`() = runBlocking {
        for (without in listOf(false, true)) {
            val result = preparer().prepare(listOf(candidate(1), candidate(2, private = true), candidate(3, private = true)), without)
            assertEquals(1, result.plan!!.assets.size)
            assertEquals(2, result.notice.privateLeftOut)
        }
    }

    @Test
    fun `copies are capped and the cap is reported`() = runBlocking {
        val prepared = mutableListOf<Long>()
        val result = preparer(prepared, max = 3).prepare((1L..5L).map { candidate(it) }, withoutLocation = true)
        assertEquals(3, result.plan!!.assets.size)
        assertEquals(listOf(1L, 2L, 3L), prepared)
        assertEquals(3, result.notice.cappedAt)
    }

    @Test
    fun `no cap notice when the drag fits`() = runBlocking {
        val result = preparer(max = 3).prepare((1L..3L).map { candidate(it) }, withoutLocation = true)
        assertNull(result.notice.cappedAt)
    }

    @Test
    fun `a failed copy is skipped and counted never replaced by its original`() = runBlocking {
        val result = preparer(failing = setOf(2L)).prepare(listOf(candidate(1), candidate(2), candidate(3)), withoutLocation = true)
        assertEquals(2, result.plan!!.assets.size)
        assertTrue(result.plan!!.assets.none { it.uri.toString().startsWith("content://media/") })
        assertEquals(1, result.notice.failed)
    }

    @Test
    fun `when every copy fails there is no plan`() = runBlocking {
        val result = preparer(failing = setOf(1L)).prepare(listOf(candidate(1)), withoutLocation = true)
        assertNull(result.plan)
        assertEquals(1, result.notice.failed)
    }

    @Test
    fun `a copy is reused until it expires`() = runBlocking {
        var now = 0L
        val prepared = mutableListOf<Long>()
        val p = preparer(prepared, now = { now })
        p.prepare(listOf(candidate(1)), true)
        now = 1_000
        p.prepare(listOf(candidate(1)), true)
        assertEquals(listOf(1L), prepared)
        now = MediaDragOutPreparer.CopyTtlMillis + 1
        p.prepare(listOf(candidate(1)), true)
        assertEquals(listOf(1L, 1L), prepared)
    }
}
