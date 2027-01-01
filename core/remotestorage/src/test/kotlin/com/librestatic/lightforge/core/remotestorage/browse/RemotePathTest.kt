package com.librestatic.lightforge.core.remotestorage.browse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RemotePathTest {
    @Test
    fun parsesBothSeparatorsAndIgnoresEmptyParts() {
        assertEquals(listOf("a", "b c"), RemotePath.parse("//a/b c/").segments)
        assertEquals(listOf("a", "b"), RemotePath.parse("a\\b").segments)
        assertEquals("/", RemotePath.Root.toString())
    }

    @Test
    fun refusesNamesThatWouldChangeThePath() {
        for (name in listOf("..", ".", "", "a/b", "a\nb", "a\u0000")) {
            assertThrows(IllegalArgumentException::class.java) { RemotePath.Root.child(name) }
        }
        assertThrows(IllegalArgumentException::class.java) { RemotePath.parse("/fotos/../../etc") }
    }

    @Test
    fun containsComparesWholeNames() {
        val photos = RemotePath.parse("/fotos")
        assertTrue(photos.contains(photos))
        assertTrue(photos.contains(RemotePath.parse("/fotos/2024")))
        assertFalse(photos.contains(RemotePath.parse("/fotos viejas")))
        assertTrue(RemotePath.Root.contains(photos))
    }
}
