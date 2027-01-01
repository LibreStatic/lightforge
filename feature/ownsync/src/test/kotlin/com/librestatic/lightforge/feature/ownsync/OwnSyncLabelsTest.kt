package com.librestatic.lightforge.feature.ownsync

import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OwnSyncLabelsTest {
    private fun server(user: String, root: String) =
        RemoteProfile(name = "10.0.2.2", protocol = RemoteProtocol.SFTP, host = "10.0.2.2", username = user, root = root)

    @Test
    fun serversWithTheSameNameReadDifferently() {
        assertNotEquals(serverDetail(server("ana", "/home/ana")), serverDetail(server("bo", "/home/bo")))
        assertNotEquals(serverDetail(server("ana", "/home/ana/a")), serverDetail(server("ana", "/home/ana/b")))
        assertEquals("ana · /home/ana · SFTP 10.0.2.2:22", serverDetail(server("ana", "/home/ana/")))
    }

    @Test
    fun aPhoneFolderIsItsPathAndNeverTheAddress() {
        assertEquals("Pictures/Trip", phoneFolderPath("com.android.externalstorage.documents", "primary:Pictures/Trip"))
        assertNull(phoneFolderPath("com.android.externalstorage.documents", "primary:"))
        assertNull(phoneFolderPath("com.android.providers.downloads.documents", "msf:123"))
    }

    @Test
    fun onlyTheServersRefusalIsSaidToBeTheServers() {
        assertTrue(OwnSyncRun("r", "j", failure = "PERMISSION").refusedByServer)
        assertFalse(OwnSyncRun("r", "j", failure = "permission").refusedByServer)
    }
}
