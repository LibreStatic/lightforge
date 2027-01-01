package com.librestatic.lightforge.core.mediastore

import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class VideoFrameStillTest {
    @Test fun zeroPosition() = assertEquals("clip_frame_00-00-00-000.jpg", frameStillDisplayName("clip.mp4", 0))
    @Test fun hoursMinutesSecondsMillis() =
        assertEquals("clip_frame_01-02-03-450.jpg", frameStillDisplayName("clip.mp4", 3_723_450))
    @Test fun subSecondPadding() = assertEquals("clip_frame_00-00-00-007.jpg", frameStillDisplayName("clip.mp4", 7))
    @Test fun exampleFromSpec() = assertEquals("clip_frame_00-01-23-450.jpg", frameStillDisplayName("clip.mp4", 83_450))
    @Test fun dottedBaseName() = assertEquals("a.b.c_frame_00-00-01-000.jpg", frameStillDisplayName("a.b.c.mov", 1_000))
    @Test fun noExtension() = assertEquals("clip_frame_00-00-01-000.jpg", frameStillDisplayName("clip", 1_000))
    @Test fun negativeClampsToZero() = assertEquals("clip_frame_00-00-00-000.jpg", frameStillDisplayName("clip.mp4", -5))
    @Test fun hoursPastNinetyNineGrow() =
        assertEquals("clip_frame_100-00-00-000.jpg", frameStillDisplayName("clip.mp4", 100L * 3_600_000))
    @Test fun longMaxDoesNotThrow() = assertNotNull(frameStillDisplayName("clip.mp4", Long.MAX_VALUE))
    @Test fun leadingDotNameKeptWhole() = assertEquals(".hidden_frame_00-00-00-000.jpg", frameStillDisplayName(".hidden", 0))
    @Test fun blankNameFallsBack() = assertEquals("video_frame_00-00-00-000.jpg", frameStillDisplayName("", 0))

    @Test fun dateMath() {
        assertEquals(1_000_450L, frameStillDateTakenMillis(1_000_000L, 450))
        assertEquals(1_000_000L, frameStillDateTakenMillis(1_000_000L, -10))
    }

    @Test fun exifDateAndOffset() {
        val utc = TimeZone.getTimeZone("UTC")
        assertEquals("1970:01:01 00:00:01", exifDateTime(1_000, utc))
        assertEquals("+00:00", exifOffsetTime(0, utc))
        assertEquals("-03:00", exifOffsetTime(0, TimeZone.getTimeZone("GMT-03:00")))
        assertEquals("+05:30", exifOffsetTime(0, TimeZone.getTimeZone("GMT+05:30")))
    }

    @Test fun iso6709() {
        assertEquals(37.4219 to -122.084, parseIso6709Location("+37.4219-122.0840/"))
        assertEquals(-34.6 to -58.38, parseIso6709Location("-34.6-58.38+012.5/"))
        assertNull(parseIso6709Location(null))
        assertNull(parseIso6709Location("garbage"))
        assertNull(parseIso6709Location("+95.0+010.0/"))
    }

    @Test fun relativePathKeepsDcim() = assertEquals("DCIM/Camera/", frameStillRelativePath("DCIM/Camera/"))
    @Test fun relativePathKeepsPicturesAndAddsSlash() = assertEquals("Pictures/x/", frameStillRelativePath("Pictures/x"))
    @Test fun relativePathCaseInsensitive() = assertEquals("dcim/Camera/", frameStillRelativePath("dcim/Camera/"))
    @Test fun relativePathMoviesFallsBack() = assertEquals("Pictures/Lightforge/", frameStillRelativePath("Movies/"))
    @Test fun relativePathMoviesSubfolderFallsBack() =
        assertEquals("Pictures/Lightforge/", frameStillRelativePath("Movies/WhatsApp/"))
    @Test fun relativePathDownloadFallsBack() = assertEquals("Pictures/Lightforge/", frameStillRelativePath("Download/"))
    @Test fun relativePathFallsBackForDoubleDots() {
        assertEquals("Pictures/Lightforge/", frameStillRelativePath("DCIM/Trip..2026/"))
        assertEquals("Pictures/Lightforge/", frameStillRelativePath("Pictures/../Other/"))
        assertEquals("Pictures/Trip.2026/", frameStillRelativePath("Pictures/Trip.2026/"))
    }

    @Test fun relativePathNullOrBlank() {
        assertEquals("Pictures/Lightforge/", frameStillRelativePath(null))
        assertEquals("Pictures/Lightforge/", frameStillRelativePath("  "))
    }
    @Test fun relativePathNotPrefixMatch() = assertEquals("Pictures/Lightforge/", frameStillRelativePath("PicturesBackup/x/"))
}
