package com.librestatic.lightforge.feature.cast

import java.io.ByteArrayInputStream
import java.io.InputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CastPrivacyTest {
    @Test fun itemsMovedToThePrivateAlbumAreNeverCastable() {
        CastPrivacy.forgetAllForTests()
        val uri = "content://media/external/images/media/42"
        assertFalse(CastPrivacy.isPrivate(uri, "content", "media"))
        CastPrivacy.markMovedToPrivate(listOf(uri))
        assertTrue(CastPrivacy.isPrivate(uri, "content", "media"))
        assertFalse(CastPrivacy.isPrivate("content://media/external/images/media/43", "content", "media"))
        // Anything that is not a library item stays refused.
        assertTrue(CastPrivacy.isPrivate("content://x.private/1", "content", "x.private"))
        CastPrivacy.forgetAllForTests()
    }

    @Test fun aPrivateItemIsDroppedFromTheQueuePlan() {
        CastPrivacy.forgetAllForTests()
        val uri = "content://media/external/images/media/7"
        CastPrivacy.markMovedToPrivate(listOf(uri))
        fun item(id: String, u: String) = CastItem(
            id, id, CastKind.Image, EmptySource, isPrivate = CastPrivacy.isPrivate(u, "content", "media"),
        )
        val plan = CastQueuePlan.build(
            listOf(item("a", "content://media/external/images/media/6"), item("b", uri), item("c", "content://media/external/images/media/8")),
            currentId = "b",
        )
        assertEquals(listOf("a", "c"), plan.items.map { it.id })
        assertEquals(1, plan.skippedPrivate)
        CastPrivacy.forgetAllForTests()
    }

    private object EmptySource : CastSource {
        override val mimeType = "image/jpeg"
        override val length: Long? = 0
        override fun openStream(offset: Long, length: Long?): InputStream = ByteArrayInputStream(ByteArray(0))
    }
}
