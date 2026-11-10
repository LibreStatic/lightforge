package com.librestatic.lightforge.feature.remotebackup

import org.junit.Assert.assertEquals
import org.junit.Test

class RemoteLocationLabelTest {
    @Test
    fun rootWithLeadingSlashHasNoDoubleSlash() {
        assertEquals("nas.local:22/backups", remoteLocationLabel("nas.local:22", "", "/backups"))
    }

    @Test
    fun shareAndRootJoinWithOneSlash() {
        assertEquals("files.lan/archive/lightforge", remoteLocationLabel("files.lan", "archive", "/lightforge"))
        assertEquals("files.lan/archive/lightforge", remoteLocationLabel("files.lan", "archive", "lightforge"))
    }

    @Test
    fun emptyOrSlashOnlyPathLeavesTheHost() {
        assertEquals("nas.local", remoteLocationLabel("nas.local", "", ""))
        assertEquals("nas.local", remoteLocationLabel("nas.local", "", "/"))
    }

    @Test
    fun shareWithoutRoot() {
        assertEquals("files.lan/archive", remoteLocationLabel("files.lan", "archive", ""))
    }

    @Test
    fun trailingSlashesAreDropped() {
        assertEquals("nas.local/a/b", remoteLocationLabel("nas.local", "", "/a/b/"))
    }
}
