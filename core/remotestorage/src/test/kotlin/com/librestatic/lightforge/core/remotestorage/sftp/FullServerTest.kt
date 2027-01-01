package com.librestatic.lightforge.core.remotestorage.sftp

import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.ftp.ftpRefusal
import com.librestatic.lightforge.core.remotestorage.webdav.davFailure
import net.schmizz.sshj.sftp.Response
import net.schmizz.sshj.sftp.SFTPException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FullServerTest {
    private val failed = SFTPException(Response.StatusCode.FAILURE, "Failure")

    @Test
    fun aPlainFailureIsAFullServerOnlyWhenTheServerShowsNoRoom() {
        assertEquals(RemoteFailure.NO_SPACE, sftpFailure(failed) { true }.failure)
        assertEquals(RemoteFailure.CONNECTION, sftpFailure(failed) { false }.failure)
        assertEquals(RemoteFailure.CONNECTION, sftpFailure(failed) { error("cannot tell") }.failure)
        val denied = SFTPException(Response.StatusCode.PERMISSION_DENIED, "no")
        assertEquals(RemoteFailure.PERMISSION, sftpFailure(denied) { true }.failure)
    }

    @Test
    fun roomIsCountedInBytes() {
        assertTrue(noRoom(4096, 50, 100, 10))
        assertTrue(noRoom(4096, 100_000, 100, 0))
        assertFalse(noRoom(4096, 100_000, 100, 10))
        // A server that does not count names, or does not say its block size, is not called full for that.
        assertFalse(noRoom(4096, 100_000, 0, 0))
        assertFalse(noRoom(0, 0, 0, 0))
    }

    @Test
    fun webDavAndFtpSayItWithTheirOwnNumbers() {
        assertEquals(RemoteFailure.NO_SPACE, davFailure(507))
        assertEquals(RemoteFailure.PERMISSION, davFailure(403))
        assertEquals(RemoteFailure.NO_SPACE, ftpRefusal(452))
        assertEquals(RemoteFailure.NO_SPACE, ftpRefusal(552))
        assertEquals(RemoteFailure.PERMISSION, ftpRefusal(553))
    }
}
