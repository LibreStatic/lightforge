package com.librestatic.lightforge.feature.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DlnaTest {
    @Test fun didlEscapesTitleAndIsWellFormed() {
        val meta = DidlLite.build("A & <B>", "http://h:1/t/x.mp4?a=1&b=2", "video/mp4", CastKind.Video)
        assertTrue(meta.contains("<dc:title>A &amp; &lt;B&gt;</dc:title>"))
        assertTrue(meta.contains("http://h:1/t/x.mp4?a=1&amp;b=2"))
        assertTrue(meta.contains("DLNA.ORG_OP=01;DLNA.ORG_CI=0"))
        DescriptorGuard.parse(meta)
    }

    @Test fun imageProtocolInfo() {
        val meta = DidlLite.build("p", "http://h/p.jpg", "image/jpeg", CastKind.Image)
        assertTrue(meta.contains("http-get:*:image/jpeg:DLNA.ORG_OP=00"))
        assertTrue(meta.contains("object.item.imageItem"))
    }

    @Test fun timeFormatAndParse() {
        assertEquals("0:00:00", DlnaTime.format(-5))
        assertEquals("10:00:59", DlnaTime.format(36_059_999))
        assertEquals(3_723_000L, DlnaTime.parse("1:02:03"))
        assertEquals(3_723_500L, DlnaTime.parse("01:02:03.5"))
        assertEquals(3_723_042L, DlnaTime.parse("1:02:03.042"))
        assertEquals(-1000L, DlnaTime.parse("-0:00:01"))
        assertEquals(5000L, DlnaTime.parse("0:00:05.0/2"))
        assertNull(DlnaTime.parse("NOT_IMPLEMENTED"))
        assertNull(DlnaTime.parse("1:99:00"))
        assertNull(DlnaTime.parse(null))
    }
}
