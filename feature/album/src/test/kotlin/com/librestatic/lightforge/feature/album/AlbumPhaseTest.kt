package com.librestatic.lightforge.feature.album

import org.junit.Assert.assertEquals
import org.junit.Test

class AlbumPhaseTest {
    @Test fun anAlbumStillBeingReadIsNeverCalledEmpty() {
        assertEquals(AlbumPhase.Loading, albumPhase(available = true, loading = true, count = 0))
        assertEquals(AlbumPhase.Empty, albumPhase(available = true, loading = false, count = 0))
    }

    @Test fun photosAreHeldBackUntilTheyCanBeShownInTheirPlaces() {
        assertEquals(AlbumPhase.Loading, albumPhase(available = true, loading = true, count = 60))
        assertEquals(AlbumPhase.Photos, albumPhase(available = true, loading = false, count = 60))
        assertEquals(AlbumPhase.Unavailable, albumPhase(available = false, loading = true, count = 0))
    }

    @Test fun thePlaceholdersFollowTheKnownCountUpToAScreenful() {
        assertEquals(5, albumSkeletonTiles(5))
        assertEquals(96, albumSkeletonTiles(626))
        assertEquals(0, albumSkeletonTiles(0))
    }
}
