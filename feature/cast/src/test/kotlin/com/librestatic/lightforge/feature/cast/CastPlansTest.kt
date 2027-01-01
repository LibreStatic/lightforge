package com.librestatic.lightforge.feature.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoCastPlanTest {
    @Test
    fun uprightSmallJpegIsPassedThrough() {
        assertEquals(PhotoCastPlan.Plan.Passthrough, PhotoCastPlan.decide("image/jpeg", 4000 - 200, 2000, 1, 3_000_000))
    }

    @Test
    fun oversizedJpegIsScaledToTheCap() {
        val plan = PhotoCastPlan.decide("image/jpeg", 8000, 6000, 1, 5_000_000)
        assertEquals(PhotoCastPlan.Plan.Convert(3840, 2880), plan)
    }

    @Test
    fun rotatedJpegIsConvertedWithSwappedSides() {
        // Stored 4000x3000 with a 90 degree tag shows as 3000x4000, which already exceeds the cap on the long side.
        val plan = PhotoCastPlan.decide("image/jpeg", 4000, 3000, 6, 1_000_000)
        assertEquals(PhotoCastPlan.Plan.Convert(2880, 3840), plan)
    }

    @Test
    fun smallRotatedJpegKeepsItsSizeButIsReencoded() {
        assertEquals(PhotoCastPlan.Plan.Convert(1000, 2000), PhotoCastPlan.decide("image/jpeg", 2000, 1000, 8, 100_000))
    }

    @Test
    fun otherFormatsAreConverted() {
        assertEquals(PhotoCastPlan.Plan.Convert(1920, 1080), PhotoCastPlan.decide("image/heic", 1920, 1080, 1, 1_000))
        assertEquals(PhotoCastPlan.Plan.Convert(800, 600), PhotoCastPlan.decide("image/webp", 800, 600, 0, null))
    }

    @Test
    fun heavyJpegIsReencoded() {
        val plan = PhotoCastPlan.decide("image/jpeg", 3000, 2000, 1, PhotoCastPlan.MAX_PASSTHROUGH_BYTES + 1)
        assertTrue(plan is PhotoCastPlan.Plan.Convert)
    }

    @Test
    fun unknownBoundsConvertWithTheFullCap() {
        assertEquals(PhotoCastPlan.Plan.Convert(3840, 3840), PhotoCastPlan.decide("image/heic", 0, 0, 1, null))
    }

    @Test
    fun fitNeverEnlargesAndKeepsAspect() {
        assertEquals(500 to 300, PhotoCastPlan.fitWithin(500, 300, 3840))
        assertEquals(3840 to 2160, PhotoCastPlan.fitWithin(7680, 4320, 3840))
        assertEquals(1 to 3840, PhotoCastPlan.fitWithin(1, 100_000, 3840))
    }
}

class VideoCastPlanTest {
    private val ok = VideoProbe("video/mp4", "video/avc", listOf("audio/mp4a-latm"), 1920, 1080)

    @Test
    fun h264AacMp4IsPassedThrough() {
        assertEquals(VideoCastPlan.Plan.Passthrough, VideoCastPlan.decide(ok))
        assertEquals(VideoCastPlan.Plan.Passthrough, VideoCastPlan.decide(ok.copy(audioMimes = emptyList())))
    }

    @Test
    fun hevcOrOtherContainersAreTranscoded() {
        assertEquals(VideoCastPlan.Plan.Transcode(false), VideoCastPlan.decide(ok.copy(videoMime = "video/hevc")))
        assertEquals(VideoCastPlan.Plan.Transcode(false), VideoCastPlan.decide(ok.copy(containerMime = "video/x-matroska")))
        assertEquals(VideoCastPlan.Plan.Transcode(false), VideoCastPlan.decide(ok.copy(audioMimes = listOf("audio/mp4a-latm", "audio/ac3"))))
        assertEquals(VideoCastPlan.Plan.Transcode(false, 2160), VideoCastPlan.decide(ok.copy(width = 7680, height = 4320)))
    }

    @Test
    fun hdrIsToneMapped() {
        assertEquals(VideoCastPlan.Plan.Transcode(true), VideoCastPlan.decide(ok.copy(isHdr = true)))
    }

    @Test
    fun missingVideoTrackIsUnplayable() {
        assertTrue(VideoCastPlan.decide(ok.copy(videoMime = null)) is VideoCastPlan.Plan.Unplayable)
    }

    @Test fun aTallPhoneRecordingIsScaledToWhatTvsDecode() {
        val plan = VideoCastPlan.decide(ok.copy(width = 1080, height = 2520))
        assertEquals(VideoCastPlan.Plan.Transcode(toneMapToSdr = false, downscaleHeight = 2160), plan)
        assertEquals(VideoCastPlan.Plan.Passthrough, VideoCastPlan.decide(ok.copy(width = 1080, height = 1920)))
        assertEquals(2160, VideoCastPlan.downscaledHeight(7680, 4320))
    }
}
