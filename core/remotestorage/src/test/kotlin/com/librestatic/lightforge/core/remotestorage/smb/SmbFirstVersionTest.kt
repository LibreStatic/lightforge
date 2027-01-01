package com.librestatic.lightforge.core.remotestorage.smb

import com.librestatic.lightforge.core.remotestorage.RemoteCancellation
import com.librestatic.lightforge.core.remotestorage.RemoteCredentials
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.core.remotestorage.RemoteRefusal
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SmbFirstVersionTest {
    private fun answer(dialect: Int = 0, mark: Int = 0xFF, status: Int = 0) =
        ByteArray(37).also {
            it[0] = mark.toByte(); it[1] = 'S'.code.toByte(); it[2] = 'M'.code.toByte(); it[3] = 'B'.code.toByte()
            it[4] = 0x72; it[5] = status.toByte(); it[32] = 17
            it[33] = dialect.toByte(); it[34] = (dialect shr 8).toByte()
        }

    /** Hangs up on SMB 2, as such a server does, and gives [reply] to the question about SMB 1. */
    private fun server(reply: ByteArray?, block: (Int) -> Unit) =
        ServerSocket(0, 5, InetAddress.getLoopbackAddress()).use { listener ->
            thread(isDaemon = true) {
                runCatching {
                    while (true) listener.accept().use { socket ->
                        val input = java.io.DataInputStream(socket.getInputStream())
                        val message = ByteArray(input.readInt()).also(input::readFully)
                        if (message[0] == 0xFF.toByte() && reply != null)
                            socket.getOutputStream().run { write(byteArrayOf(0, 0, 0, reply.size.toByte()) + reply); flush() }
                    }
                }
            }
            block(listener.localPort)
        }

    private fun failure(port: Int, tls: Boolean = true) =
        assertThrows(RemoteStorageException::class.java) {
            SmbRemoteConnectionFactory(3_000).connect(
                RemoteProfile(
                    name = "NAS", protocol = RemoteProtocol.SMB, host = "127.0.0.1", port = port,
                    username = "ana", root = "", share = "fotos", tls = tls,
                ),
                RemoteCredentials.Password("clave".toCharArray()),
                RemoteCancellation(),
            )
        }

    @Test
    fun aServerThatOnlySpeaksItIsNamedAsSuchAndNeverUsed() {
        server(answer()) { port ->
            for (tls in listOf(true, false)) {
                val error = failure(port, tls)
                assertEquals(RemoteFailure.UNSUPPORTED, error.failure)
                assertEquals(RemoteRefusal.OUTDATED, error.refusal)
            }
        }
    }

    @Test
    fun anyOtherSilenceIsStillAConnectionProblem() {
        server(null) { port ->
            val error = failure(port)
            assertEquals(RemoteFailure.CONNECTION, error.failure)
            assertNull(error.refusal)
        }
    }

    @Test
    fun onlyAYesCounts() {
        assertTrue(SmbFirstVersion.accepts(answer()))
        assertFalse(SmbFirstVersion.accepts(answer(dialect = 0xFFFF)))
        assertFalse(SmbFirstVersion.accepts(answer(mark = 0xFE)))
        assertFalse(SmbFirstVersion.accepts(answer(status = 0xBB)))
        assertFalse(SmbFirstVersion.accepts(ByteArray(10)))
    }
}
