package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.RemoteAuthKind
import com.librestatic.lightforge.core.remotestorage.RemoteCredentials
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowserFactory
import org.junit.Assert.assertEquals
import org.junit.Test

class RemoteIdentityTest {
    private val profile = RemoteProfile(
        name = "NAS", protocol = RemoteProtocol.SFTP, host = "nas", port = 22, username = "ana", root = "/",
        authKind = RemoteAuthKind.PRIVATE_KEY, trustedHostKey = "before",
    )
    private val given = mutableListOf<String>()

    /** A server that shows [code]: it turns away whoever expects another one, and else the stand-in password. */
    private fun server(code: String, failure: RemoteFailure = RemoteFailure.IDENTITY_CHANGED) = RemoteBrowserFactory { profile, credentials, cancellation ->
        assertEquals(true, cancellation.identityOnly)
        assertEquals(RemoteAuthKind.PASSWORD, profile.authKind)
        given += String((credentials as RemoteCredentials.Password).value)
        if (profile.trustedHostKey != code) throw RemoteStorageException(failure, code)
        throw RemoteStorageException(RemoteFailure.AUTHENTICATION)
    }

    @Test
    fun lookingAtAServerNeverHandsOverWhatThePersonSignsInWith() {
        assertEquals(RemoteIdentity.Different("before", "now"), RemoteIdentity.ask(server("now"), profile))
        assertEquals(RemoteIdentity.Same, RemoteIdentity.ask(server("before"), profile))
        val unconfirmed = profile.copy(trustedHostKey = null)
        assertEquals(RemoteIdentity.Different(null, "now"), RemoteIdentity.ask(server("now", RemoteFailure.IDENTITY_REQUIRED), unconfirmed))
        assertEquals(listOf("-", "-", "-"), given)
    }

    @Test
    fun theCheckLeavesAtOnceAndOpensOnce() {
        val check = RemoteScreen.Identity("nas")
        assertEquals(false, backOnlyDropsSelection(check, selected = true))
        assertEquals(true, backOnlyDropsSelection(null, selected = true))
        assertEquals(false, opensIdentityCheck(check))
        assertEquals(true, opensIdentityCheck(null))
    }

    @Test
    fun aServerThatDoesNotAnswerIsNoNewIdentity() {
        val away = RemoteBrowserFactory { _, _, _ -> throw RemoteStorageException(RemoteFailure.CONNECTION) }
        assertEquals(RemoteIdentity.Failed(RemoteProblem.Connection), RemoteIdentity.ask(away, profile))
    }
}
