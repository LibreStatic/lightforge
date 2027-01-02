package com.librestatic.lightforge.feature.viewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ViewerColorModePolicyTest {
    private val hdr = HdrInfo(4f)

    private fun decide(
        sdk: Int = 35,
        displayHdr: Boolean = true,
        wide: Boolean = true,
        enabled: Boolean = true,
        photo: HdrInfo? = hdr,
        pip: Boolean = false,
        max: Float? = null,
        fallback: Boolean = true,
    ) = ViewerColorModePolicy.decide(sdk, displayHdr, wide, enabled, photo, pip, max, fallback)

    @Test
    fun hdrPhotoOnCapableDisplayGoesHdrWithGainMapHeadroom() {
        assertEquals(ViewerColorModePlan(ViewerColorMode.Hdr, 4f), decide())
    }

    @Test
    fun headroomIsCappedByTheDisplay() {
        assertEquals(2.5f, decide(max = 2.5f).targetHeadroom, 0f)
        assertEquals(4f, decide(max = 8f).targetHeadroom, 0f)
        assertEquals(1f, decide(max = 1f).targetHeadroom, 0f)
    }

    @Test
    fun api34OnlySwitchesTheModeWithoutHeadroom() {
        assertEquals(ViewerColorModePlan(ViewerColorMode.Hdr, 0f), decide(sdk = 34))
    }

    @Test
    fun olderApisKeepWideGamut() {
        assertEquals(ViewerColorMode.WideColorGamut, decide(sdk = 33).mode)
    }

    @Test
    fun everyDisqualifierFallsBackToWideGamut() {
        assertEquals(ViewerColorMode.WideColorGamut, decide(displayHdr = false).mode)
        assertEquals(ViewerColorMode.WideColorGamut, decide(enabled = false).mode)
        assertEquals(ViewerColorMode.WideColorGamut, decide(photo = null).mode)
        assertEquals(ViewerColorMode.WideColorGamut, decide(pip = true).mode)
    }

    @Test
    fun noWideGamutScreenOrFallbackLeavesTheWindowAlone() {
        assertEquals(ViewerColorMode.None, decide(photo = null, wide = false).mode)
        assertEquals(ViewerColorMode.None, decide(photo = null, fallback = false).mode)
    }

    @Test
    fun rampInterpolatesAndClamps() {
        assertEquals(1f, ViewerColorModePolicy.rampHeadroom(1f, 4f, 0f), 0f)
        assertEquals(2.5f, ViewerColorModePolicy.rampHeadroom(1f, 4f, 0.5f), 0.0001f)
        assertEquals(4f, ViewerColorModePolicy.rampHeadroom(1f, 4f, 2f), 0f)
        assertEquals(1f, ViewerColorModePolicy.rampHeadroom(1f, 4f, -1f), 0f)
        assertEquals(3f, ViewerColorModePolicy.rampHeadroom(4f, 2f, 0.5f), 0.0001f)
    }

    @Test
    fun hdrInfoClampsAndRejectsNegligibleRatios() {
        assertNull(HdrInfo.fromDisplayRatio(1f))
        assertNull(HdrInfo.fromDisplayRatio(Float.NaN))
        assertEquals(HdrInfo.MaxHeadroom, HdrInfo.fromDisplayRatio(100f)!!.peakHeadroom, 0f)
        assertEquals(3f, HdrInfo.fromDisplayRatio(3f)!!.peakHeadroom, 0f)
    }
}
