package com.librestatic.lightforge.core.remotestorage.smb

import com.librestatic.lightforge.core.remotestorage.RemoteCancellation
import com.librestatic.lightforge.core.remotestorage.RemoteCredentials
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import java.net.InetAddress
import java.net.ServerSocket
import javax.net.SocketFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** A pause is not a broken connection; a request without an answer is. OwnServersCheck pauses on real servers. */
class SmbQuietConnectionTest {
    @Test
    fun onlyRequestsHaveATimeLimit() {
        val config = SmbRemoteConnectionFactory(7_000).config(SocketFactory.getDefault())
        assertEquals(0, config.soTimeout)
        assertEquals(7_000L, config.transactTimeout)
        assertEquals(7_000L, config.readTimeout)
        assertEquals(7_000L, config.writeTimeout)
    }

    @Test(timeout = 20_000)
    fun aServerThatNeverAnswersDoesNotKeepThePersonWaiting() {
        // The connection is accepted by the system, and nobody reads it.
        ServerSocket(0, 5, InetAddress.getLoopbackAddress()).use { listener ->
            val error =
                assertThrows(RemoteStorageException::class.java) {
                    SmbRemoteConnectionFactory(1_000).connect(
                        RemoteProfile(
                            name = "NAS", protocol = RemoteProtocol.SMB, host = "127.0.0.1", port = listener.localPort,
                            username = "ana", root = "", share = "fotos",
                        ),
                        RemoteCredentials.Password("clave".toCharArray()),
                        RemoteCancellation(),
                    )
                }
            assertEquals(RemoteFailure.CONNECTION, error.failure)
        }
    }
}
