package com.librestatic.lightforge.feature.cast.jupnp

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RejectedAnnouncementsTest {
    @Test fun remembersUntilTheEntryExpires() {
        var now = 0L
        val r = RejectedAnnouncements(ttlMs = 100, clock = { now })
        assertFalse(r.isRejected("http://192.168.1.5/d.xml"))
        r.remember("http://192.168.1.5/d.xml")
        assertTrue(r.isRejected("http://192.168.1.5/d.xml"))
        assertTrue(r.isRejected(" http://192.168.1.5/d.xml "))
        now = 100
        assertFalse(r.isRejected("http://192.168.1.5/d.xml"))
    }

    @Test fun staysBoundedAndForgetsTheLeastRecentlyUsed() {
        val r = RejectedAnnouncements(maxEntries = 3, clock = { 0 })
        for (i in 1..3) r.remember("http://192.168.1.$i/d.xml")
        assertTrue(r.isRejected("http://192.168.1.1/d.xml"))
        r.remember("http://192.168.1.4/d.xml")
        assertFalse(r.isRejected("http://192.168.1.2/d.xml"))
        assertTrue(r.isRejected("http://192.168.1.1/d.xml"))
        assertTrue(r.isRejected("http://192.168.1.4/d.xml"))
    }
}
