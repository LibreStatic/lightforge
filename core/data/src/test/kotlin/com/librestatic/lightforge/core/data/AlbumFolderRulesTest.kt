package com.librestatic.lightforge.core.data

import com.librestatic.lightforge.core.data.AlbumFolderRules.MAX_FOLDER_DEPTH
import com.librestatic.lightforge.core.data.AlbumFolderRules.Node
import com.librestatic.lightforge.core.model.MediaKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AlbumFolderRulesTest {
    private val nodes = listOf(Node(1, null, "A"), Node(2, 1, "b"), Node(3, 1, "C"), Node(4, 2, "d"), Node(5, null, "Z"))

    @Test fun nameIsTrimmedCollapsedAndValidated() {
        assertEquals("My trip", AlbumFolderRules.displayName("  My   trip "))
        assertThrows(IllegalArgumentException::class.java) { AlbumFolderRules.displayName("   ") }
        assertThrows(IllegalArgumentException::class.java) { AlbumFolderRules.displayName("x".repeat(201)) }
    }

    @Test fun conflictsAreCaseInsensitiveByNormalizedName() {
        val taken = setOf(AlbumFolderRules.normalized("Trip"))
        assertThrows(IllegalArgumentException::class.java) {
            AlbumFolderRules.requireNoNameConflict(AlbumFolderRules.normalized("TRIP"), taken)
        }
        AlbumFolderRules.requireNoNameConflict("other", taken)
    }

    @Test fun uniqueNameAddsFirstFreeSuffix() {
        assertEquals("Trip", AlbumFolderRules.uniqueName("Trip", emptySet()))
        assertEquals("Trip (2)", AlbumFolderRules.uniqueName("Trip", setOf("trip")))
        assertEquals("Trip (3)", AlbumFolderRules.uniqueName("Trip", setOf("trip", "trip (2)")))
    }

    @Test fun depthIncludesTheMovedSubtree() {
        AlbumFolderRules.requireDepthAllowed(MAX_FOLDER_DEPTH - 1)
        assertThrows(IllegalArgumentException::class.java) { AlbumFolderRules.requireDepthAllowed(MAX_FOLDER_DEPTH) }
        AlbumFolderRules.requireDepthAllowed(MAX_FOLDER_DEPTH - 3, subtreeHeight = 3)
        assertThrows(IllegalArgumentException::class.java) { AlbumFolderRules.requireDepthAllowed(MAX_FOLDER_DEPTH - 3, subtreeHeight = 4) }
    }

    @Test fun moveRejectsSelfAndDescendantsButAllowsTopLevel() {
        val subtree = AlbumFolderRules.subtree(1, nodes)
        assertEquals(setOf(1L, 2L, 3L, 4L), subtree)
        assertThrows(IllegalArgumentException::class.java) { AlbumFolderRules.requireMoveAllowed(1, 1, subtree, 3, 0) }
        assertThrows(IllegalArgumentException::class.java) { AlbumFolderRules.requireMoveAllowed(1, 4, subtree, 3, 3) }
        AlbumFolderRules.requireMoveAllowed(1, null, subtree, 3, 0)
        AlbumFolderRules.requireMoveAllowed(1, 5, subtree, 3, 1)
    }

    @Test fun pathIsRootFirstAndUnknownIsEmpty() {
        assertEquals(listOf(1L, 2L, 4L), AlbumFolderRules.path(4, nodes).map { it.id })
        assertEquals(emptyList<Long>(), AlbumFolderRules.path(99, nodes).map { it.id })
        val cyclic = listOf(Node(1, 2, "x"), Node(2, 1, "y"))
        assertEquals(2, AlbumFolderRules.path(1, cyclic).size)
    }

    @Test fun mosaicTakesDirectCoversFirstThenSubfoldersInNameOrderUpToFour() {
        fun k(i: Long) = MediaKey("v", i)
        val direct = mapOf(1L to listOf(k(1)), 2L to listOf(k(2), k(3)), 3L to listOf(k(4), k(1)), 4L to listOf(k(9)))
        // 1 direct, then b(2) with its subfolder d(4) after its own, then C(3)
        assertEquals(listOf(k(1), k(2), k(3), k(9)), AlbumFolderRules.mosaicCovers(1, nodes, direct))
        assertEquals(listOf(k(1), k(2), k(3), k(4)), AlbumFolderRules.mosaicCovers(1, nodes, direct - 4L))
        assertEquals(emptyList<MediaKey>(), AlbumFolderRules.mosaicCovers(5, nodes, direct))
    }
}
