package com.librestatic.lightforge.core.jxl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JxlSniffAndSizeTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    @Test fun nakedCodestreamIsJxl() {
        assertTrue(JxlSniffer.isJxl(bytes(0xFF, 0x0A, 0x00, 0x01)))
    }

    @Test fun isobmffContainerIsJxl() {
        val header = bytes(0, 0, 0, 0x0C, 'J'.code, 'X'.code, 'L'.code, ' '.code, 0x0D, 0x0A, 0x87, 0x0A, 1, 2)
        assertTrue(JxlSniffer.isJxl(header))
    }

    @Test fun otherFormatsAreNotJxl() {
        assertFalse(JxlSniffer.isJxl(bytes(0xFF, 0xD8, 0xFF, 0xE0))) // JPEG
        assertFalse(JxlSniffer.isJxl(bytes(0xFF)))
        assertFalse(JxlSniffer.isJxl(ByteArray(0)))
        // ISOBMFF but a different brand (HEIC ftyp).
        assertFalse(JxlSniffer.isJxl(bytes(0, 0, 0, 0x18, 'f'.code, 't'.code, 'y'.code, 'p'.code, 'h'.code, 'e'.code, 'i'.code, 'c'.code)))
    }

    @Test fun truncatedContainerSignatureIsNotJxl() {
        val header = bytes(0, 0, 0, 0x0C, 'J'.code, 'X'.code, 'L'.code, ' '.code, 0x0D)
        assertFalse(JxlSniffer.isJxl(header))
    }

    @Test fun lengthLimitsWhatIsInspected() {
        assertFalse(JxlSniffer.isJxl(bytes(0xFF, 0x0A), length = 1))
    }

    @Test fun mimeTypeIsCaseInsensitive() {
        assertTrue(JxlSniffer.isJxlMimeType("image/jxl"))
        assertTrue(JxlSniffer.isJxlMimeType("IMAGE/JXL"))
        assertFalse(JxlSniffer.isJxlMimeType("image/jpeg"))
        assertFalse(JxlSniffer.isJxlMimeType(null))
    }

    @Test fun infoParsesNativeLayoutAndOrientsSize() {
        val info = JxlInfo.fromNative(intArrayOf(400, 200, 6, 2 or 8, 16, 0, 16, 1, 10000))!!
        assertEquals(200, info.orientedWidth)
        assertEquals(400, info.orientedHeight)
        assertTrue(info.hasAlpha)
        assertTrue(info.hasIccProfile)
        assertFalse(info.hasAnimation)
        assertEquals(JxlTransfer.Pq, info.transfer)
        assertTrue(info.isHdr)
        assertEquals(10000, info.intensityTargetNits)
    }

    @Test fun infoRejectsMalformedNativeArrays() {
        assertNull(JxlInfo.fromNative(null))
        assertNull(JxlInfo.fromNative(intArrayOf(1, 2, 3)))
        assertNull(JxlInfo.fromNative(intArrayOf(0, 5, 1, 0, 8, 0, 13, 1, 255)))
    }

    @Test fun infoNormalisesOrientationAndUnknownTransfer() {
        val info = JxlInfo.fromNative(intArrayOf(10, 20, 99, 1, 8, 0, 2, 1, 255))!!
        assertEquals(1, info.orientation)
        assertTrue(info.hasAnimation)
        assertEquals(JxlTransfer.Unknown, info.transfer)
        assertFalse(info.isHdr)
        assertEquals(10, info.orientedWidth)
    }

    @Test fun fitNeverUpscales() {
        assertEquals(JxlTargetSize.Size(100, 50), JxlTargetSize.fit(100, 50, 4000, 4000, 1_000_000))
    }

    @Test fun fitPreservesAspectInsideBox() {
        assertEquals(JxlTargetSize.Size(256, 128), JxlTargetSize.fit(4096, 2048, 256, 256, 100_000_000))
    }

    @Test fun fitHonoursPixelBudget() {
        val size = JxlTargetSize.fit(8000, 6000, Int.MAX_VALUE, Int.MAX_VALUE, 12_000_000)
        assertTrue(size.width.toLong() * size.height <= 12_000_000)
        assertEquals(8000.0 / 6000.0, size.width.toDouble() / size.height, 0.01)
    }

    @Test fun fitNeverReturnsZero() {
        assertEquals(JxlTargetSize.Size(1, 1), JxlTargetSize.fit(10000, 1, 1, 1, 1_000_000))
    }

    @Test fun dcPreviewOnlyForSmallTargets() {
        assertTrue(JxlTargetSize.canUseDcPreview(4096, 3072, JxlTargetSize.Size(256, 192)))
        assertFalse(JxlTargetSize.canUseDcPreview(4096, 3072, JxlTargetSize.Size(1024, 768)))
        assertFalse(JxlTargetSize.canUseDcPreview(4096, 3072, JxlTargetSize.Size(4096, 3072)))
    }
}
