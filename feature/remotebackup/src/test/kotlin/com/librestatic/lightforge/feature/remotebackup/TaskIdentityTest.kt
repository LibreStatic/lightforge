package com.librestatic.lightforge.feature.remotebackup

import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TaskIdentityTest {
    private val server =
        RemoteProfile(
            id = "nas", name = "NAS", protocol = RemoteProtocol.SFTP, host = "nas", port = 22, username = "ana",
            root = "/", trustedHostKey = "old",
        )

    private fun task(profile: RemoteProfile = server, status: RemoteBackupStatus = RemoteBackupStatus.WaitingIdentity) =
        RemoteBackupTask(
            "task", profile, RemoteBackupDirection.Upload, 1, status = status,
            failure = "IDENTITY_CHANGED", observedHostKey = "new",
        )

    @Test
    fun aTaskWaitingForTheAcceptedServerGoesOn() {
        val after = task().takingIdentity(server, "new")!!
        assertEquals("new", after.profile.trustedHostKey)
        assertEquals(RemoteBackupStatus.Queued, after.status)
        assertNull(after.failure)
        assertNull(after.observedHostKey)
        val paused = task().copy(pauseRequested = true).takingIdentity(server, "new")!!
        assertEquals(RemoteBackupStatus.Paused, paused.status)
        // One that stopped for something else keeps waiting for that.
        val other = task(status = RemoteBackupStatus.WaitingCredentials).takingIdentity(server, "new")!!
        assertEquals(RemoteBackupStatus.WaitingCredentials, other.status)
    }

    @Test
    fun anyOtherCopyIsLeftAlone() {
        assertNull(task(server.copy(trustedHostKey = "another")).takingIdentity(server, "new"))
        assertNull(task(server.copy(trustedHostKey = null)).takingIdentity(server, "new"))
        assertNull(task(server.copy(host = "elsewhere")).takingIdentity(server, "new"))
        assertNull(task(server.copy(port = 2222)).takingIdentity(server, "new"))
        assertNull(task(server.copy(id = "other")).takingIdentity(server, "new"))
        assertNull(task(status = RemoteBackupStatus.Completed).takingIdentity(server, "new"))
    }
}
