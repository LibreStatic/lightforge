package com.librestatic.lightforge.core.mediastore

import android.net.Uri
import android.view.View
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MediaDragOutTest {
    private fun asset(id: Int, mime: String) = PreparedShareAsset(Uri.parse("content://media/external/images/media/$id"), mime)

    private fun candidate(id: Long, private: Boolean = false) = ShareCandidate(
        MediaActionTarget(MediaKey("external", id), MediaKind.Image), "image/jpeg", private,
    )

    @Test
    fun `flags are global and grant URI read`() {
        assertEquals(View.DRAG_FLAG_GLOBAL or View.DRAG_FLAG_GLOBAL_URI_READ, MediaDragOut.plan(listOf(asset(1, "image/jpeg")))!!.flags)
    }

    @Test
    fun `clip carries one item per asset and every real mime type`() {
        val plan = MediaDragOut.plan(listOf(asset(1, "image/jpeg"), asset(2, "video/mp4"), asset(3, "IMAGE/JPEG")))!!
        val clip = MediaDragOut.clip(plan)
        assertEquals(3, clip.itemCount)
        assertEquals(listOf("image/jpeg", "video/mp4"), (0 until clip.description.mimeTypeCount).map(clip.description::getMimeType))
        assertEquals(plan.assets.map { it.uri }, (0 until clip.itemCount).map { clip.getItemAt(it).uri })
    }

    @Test
    fun `plan is bounded by the share limit and drops duplicate uris`() {
        val many = (1..ShareCoordinator.MaxShareItems + 40).map { asset(it, "image/png") } + asset(1, "image/png")
        assertEquals(ShareCoordinator.MaxShareItems, MediaDragOut.plan(many)!!.assets.size)
    }

    @Test
    fun `empty plan is null`() {
        assertNull(MediaDragOut.plan(emptyList()))
    }

    @Test
    fun `eligible drops private and duplicate items and stays bounded`() {
        val list = listOf(candidate(1), candidate(2, private = true), candidate(1)) + (10L..700L).map { candidate(it) }
        val kept = MediaDragOut.eligible(list)
        assertTrue(kept.none(ShareCandidate::isPrivate))
        assertEquals(kept.size, kept.map { it.target.key }.distinct().size)
        assertEquals(ShareCoordinator.MaxShareItems, kept.size)
    }
}
