package com.librestatic.lightforge

import com.librestatic.lightforge.core.model.FeaturedSize
import com.librestatic.lightforge.core.model.MediaKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineLookCodecTest {
    private val look = SavedTimelineLook(
        hadPhotos = true,
        featured = mapOf(
            MediaKey("external_primary", 7) to FeaturedSize.Large,
            MediaKey("external_primary", 9) to FeaturedSize.Medium,
            MediaKey("1234-abcd", 7) to FeaturedSize.Medium,
        ),
    )

    @Test
    fun everythingSurvivesARoundTrip() {
        for (value in listOf(look, look.copy(featured = null), SavedTimelineLook(false, emptyMap()))) {
            assertEquals(value, TimelineLookCodec.decode(TimelineLookCodec.encode(value)))
        }
    }

    @Test
    fun anotherVersionIsIgnoredAndADamagedFileFails() {
        val bytes = TimelineLookCodec.encode(look)
        assertNull(TimelineLookCodec.decode(bytes.copyOf().also { it[3] = 99 }))
        assertTrue(runCatching { TimelineLookCodec.decode(bytes.copyOf(bytes.size / 2)) }.isFailure)
    }
}
