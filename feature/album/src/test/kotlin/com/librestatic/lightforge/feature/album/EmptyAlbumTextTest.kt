package com.librestatic.lightforge.feature.album

import com.librestatic.lightforge.core.database.AlbumMediaFilter
import org.junit.Assert.assertEquals
import org.junit.Test

class EmptyAlbumTextTest {
    @Test
    fun aFilterWithNothingDoesNotSayTheAlbumIsEmpty() {
        assertEquals(R.string.album_empty, emptyAlbumText(AlbumMediaFilter.All).first)
        assertEquals(R.string.album_no_match, emptyAlbumText(AlbumMediaFilter.Videos).first)
        assertEquals(R.string.album_no_match, emptyAlbumText(AlbumMediaFilter.Images).first)
    }
}
