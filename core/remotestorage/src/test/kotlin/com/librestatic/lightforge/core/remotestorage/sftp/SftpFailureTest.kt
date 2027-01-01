package com.librestatic.lightforge.core.remotestorage.sftp

import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import java.net.SocketException
import net.schmizz.sshj.common.DisconnectReason
import net.schmizz.sshj.sftp.Response
import net.schmizz.sshj.sftp.SFTPException
import net.schmizz.sshj.transport.TransportException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SftpFailureTest {
    @Test
    fun aNoForOneFileIsNotAServerThatIsAway() {
        val no = sftpFailure(SFTPException(Response.StatusCode.FAILURE, "/fotos/secreta.jpg"))
        assertEquals(RemoteFailure.CONNECTION, no.failure)
        assertTrue(no.answered)
        for (lost in listOf(SFTPException("gone"), SFTPException(Response.StatusCode.CONNECITON_LOST, "gone"), SocketException("Connection reset"))) {
            assertFalse(sftpFailure(lost).answered)
        }
    }

    @Test
    fun theDetailHasNoAddressesNorNames() {
        val error = TransportException(DisconnectReason.CONNECTION_LOST, "ana@casa", SocketException("Connection reset"))
        assertEquals("TransportException CONNECTION_LOST < SocketException Connection reset", sftpFailure(error).detail)
        assertEquals("SocketException", sftpFailure(SocketException("failed to connect to casa/192.168.1.2")).detail)
        assertEquals("SFTPException FAILURE", sftpFailure(SFTPException(Response.StatusCode.FAILURE, "/fotos/secreta.jpg")).detail)
    }
}
