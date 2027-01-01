package com.librestatic.lightforge

import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerIdentityTest {
    private val code = "SHA256:" + "A".repeat(43)
    private val saved =
        RemoteProfile(name = "NAS", protocol = RemoteProtocol.FTP, host = "nas.casa", port = 21, username = "ana", root = "/", tls = false)

    @Test
    fun aConfirmedCodeIsOnlyForTheSameProgramOnTheSameComputer() {
        assertTrue(saved.isSameServer(RemoteProtocol.FTP, "nas.casa", 21))
        assertFalse(saved.isSameServer(RemoteProtocol.FTP, "nas.casa", 2121))
        assertFalse(saved.isSameServer(RemoteProtocol.FTP, "otro.casa", 21))
        assertFalse(saved.isSameServer(RemoteProtocol.SFTP, "nas.casa", 21))
    }

    @Test
    fun theQuestionIsAskedAgainForAnythingElse() {
        assertFalse("A new server", saved.isConfirmed(null))
        assertTrue("Only the password changed", saved.isConfirmed(saved))
        assertTrue("A code that was confirmed", saved.copy(trustedHostKey = code).isConfirmed(null))
        assertFalse("Another port", saved.copy(port = 2121).isConfirmed(saved))
        assertFalse("Another computer", saved.copy(host = "otro.casa").isConfirmed(saved))
        assertFalse("Another protocol", saved.copy(protocol = RemoteProtocol.WEBDAV).isConfirmed(saved))
    }
}
