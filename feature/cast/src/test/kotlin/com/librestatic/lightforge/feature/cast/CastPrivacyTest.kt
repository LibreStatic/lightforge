package com.librestatic.lightforge.feature.cast

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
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

    private val server = "content://app.remotemedia/0123/video.mp4"

    private fun permit(uri: String = server, authority: String = "app.remotemedia") =
        CastPrivacy.permitServerItem(uri, "content", authority, "app.remotemedia")

    @Test fun onlyTheChosenItemOfAServerCanBeCastAndOnlyUntilTheCastEnds() {
        CastPrivacy.forgetAllForTests()
        fun isPrivate(uri: String, permit: ServerCastPermit?) = CastPrivacy.isPrivate(uri, "content", "app.remotemedia", permit)
        val chosen = permit()!!

        assertTrue(isPrivate(server, null))
        assertFalse(isPrivate(server, chosen))
        // The one next to it, or a photo of the private album, does not get through with it.
        assertTrue(isPrivate("content://app.remotemedia/4567/other.mp4", chosen))
        assertTrue(CastPrivacy.isPrivate("content://x.private/1", "content", "x.private", chosen))

        chosen.end()
        assertTrue(isPrivate(server, chosen))
    }

    @Test fun nothingButAServerItemGetsAPermit() {
        assertNull(permit("content://x.private/1", "x.private"))
        assertNull(CastPrivacy.permitServerItem("file:///data/user/0/app/files/private/1", "file", null, "app.remotemedia"))
    }

    @Test fun theTvGetsNothingFromAServerOnceTheCastEnded() {
        val permit = permit()!!
        val source = PermittedCastSource(EmptySource, permit)
        source.openStream(0, null).close()

        permit.end()

        assertThrows(IOException::class.java) { source.openStream(0, null) }
        assertThrows(IOException::class.java) { runBlocking { source.prepare() } }
    }

    private object EmptySource : CastSource {
        override val mimeType = "image/jpeg"
        override val length: Long? = 0
        override fun openStream(offset: Long, length: Long?): InputStream = ByteArrayInputStream(ByteArray(0))
    }
}
