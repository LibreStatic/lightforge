package com.librestatic.lightforge.feature.ownsync

import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OwnSyncIdentityTest {
    private val server =
        RemoteProfile(
            id = "nas", name = "NAS", protocol = RemoteProtocol.SFTP, host = "nas", port = 22, username = "ana",
            root = "/", trustedHostKey = "old",
        )

    private fun job(profile: RemoteProfile) = OwnSyncJob("job", "Camera", "content://tree", profile, OwnSyncPolicy.entries.first())

    @Test
    fun onlyAJobWithTheIdentityAcceptedUntilThenTakesTheNewOne() {
        assertEquals("new", job(server).takingIdentity(server, "new")!!.profile.trustedHostKey)
        assertNull(job(server.copy(trustedHostKey = "another")).takingIdentity(server, "new"))
        assertNull(job(server.copy(host = "elsewhere")).takingIdentity(server, "new"))
    }

    @Test
    fun onlyARunThatStoppedForTheIdentityGoesOn() {
        val stopped = OwnSyncRun("run", "job", status = OwnSyncStatus.NeedsReview, failure = "IDENTITY_CHANGED")
        assertEquals(OwnSyncStatus.Queued, stopped.afterAcceptedIdentity()!!.status)
        assertNull(stopped.afterAcceptedIdentity()!!.failure)
        assertEquals(OwnSyncStatus.Paused, stopped.copy(pauseRequested = true).afterAcceptedIdentity()!!.status)
        assertNull(stopped.copy(failure = "changed").afterAcceptedIdentity())
        assertNull(stopped.copy(status = OwnSyncStatus.Cancelled).afterAcceptedIdentity())
    }
}
