package com.librestatic.lightforge.core.mediastore

import com.librestatic.lightforge.core.model.MediaKind
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExifCaptureDateTest {
    private val madrid = ZoneId.of("Europe/Madrid")

    // 2024-06-01 10:00:00 UTC
    private val instant = 1_717_236_000_000L

    @Test fun aDateWithoutTimeZoneIsLocalTime() {
        assertEquals(instant, ExifCaptureDate.millisOf("2024:06:01 12:00:00", null, madrid))
        assertEquals(instant, ExifCaptureDate.millisOf(" 2024-06-01 12:00:00 ", " ", madrid))
    }

    @Test fun theTimeZoneInTheFileWins() {
        assertEquals(instant, ExifCaptureDate.millisOf("2024:06:01 07:00:00", "-03:00", madrid))
        assertEquals(instant, ExifCaptureDate.millisOf("2024:06:01 12:00:00", "bogus", madrid))
    }

    @Test fun placeholdersAreNotDates() {
        for (text in listOf(null, "", "   ", "0000:00:00 00:00:00", "2024:02:30 10:00:00", "    :  :     :  :  ", "yesterday")) {
            assertNull(text, ExifCaptureDate.millisOf(text, null, madrid))
        }
    }

    @Test fun onlyImagesWithoutADateAreOpenedForIt() {
        assertTrue(needsCaptureDate(MediaKind.Image, "image/jpeg", null))
        assertTrue(needsFileProbe(MediaKind.Image, "image/jpeg", 0, 10, 10, null))
        assertFalse(needsFileProbe(MediaKind.Image, "image/jpeg", 0, 10, 10, instant))
        assertFalse(needsCaptureDate(MediaKind.Image, "image/gif", null))
        assertFalse(needsCaptureDate(MediaKind.Video, "video/mp4", null))
    }
}
