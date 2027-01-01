package com.librestatic.lightforge

import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.feature.remotealbums.RemoteMediaRef
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RemoteSharingTest {
    private var setting = false
    private val refs = listOf("a.jpg", "b.mp4").map {
        RemoteMediaRef("s", RemotePath.parse("/$it"), 1, 1, if (it.endsWith("jpg")) MediaKind.Image else MediaKind.Video)
    }

    private fun sharing(clean: (RemoteMediaRef) -> String = { "clean ${it.name}" }) =
        RemoteSharing({ setting }, { SharedCopy("original ${it.name}", "x") }, { SharedCopy(clean(it), "x") })

    private fun RemoteSharing<String>.names(without: Boolean) = runBlocking { copies(refs, without).map { it.address } }

    @Test
    fun withTheSettingOnTheLocationNeverLeaves() {
        setting = true
        assertEquals(listOf("clean a.jpg", "clean b.mp4"), sharing().names(without = false))
        // Not even when the clean copy fails.
        assertThrows(IOException::class.java) { sharing { throw IOException() }.names(without = false) }
    }

    @Test
    fun audioIsSharedAsItIs() {
        setting = true
        val song = RemoteMediaRef("s", RemotePath.parse("/c.mp3"), 1, 1, MediaKind.Image, "audio/mpeg")
        // Cleaning is for photos and videos, and it would fail.
        val sharing = sharing { if (it == song) throw IOException() else "clean ${it.name}" }
        val names = runBlocking { sharing.copies(refs + song, askedWithout = true).map { it.address } }
        assertEquals(listOf("clean a.jpg", "clean b.mp4", "original c.mp3"), names)
    }

    @Test
    fun withTheSettingOffItIsAskedForEachTime() {
        assertEquals(listOf("original a.jpg", "original b.mp4"), sharing().names(without = false))
        assertEquals(listOf("clean a.jpg", "clean b.mp4"), sharing().names(without = true))
    }
}
