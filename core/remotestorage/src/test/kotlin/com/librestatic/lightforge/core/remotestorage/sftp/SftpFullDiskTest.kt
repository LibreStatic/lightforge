package com.librestatic.lightforge.core.remotestorage.sftp

import com.librestatic.lightforge.core.remotestorage.RemoteCancellation
import com.librestatic.lightforge.core.remotestorage.RemoteCredentials
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.OwnStorageBrowserFactory
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Against a real server on this computer whose /small has less than a megabyte free; account ana, password clave. */
class SftpFullDiskTest {
    @Test
    fun writingToAFullDiskSaysThereIsNoSpace() {
        val port = System.getenv("LIGHTFORGE_FULL_PORT")?.toInt()
        assumeTrue(port != null)
        val profile =
            RemoteProfile(name = "NAS", protocol = RemoteProtocol.SFTP, host = "127.0.0.1", port = port!!, username = "ana", root = "/small")
        val secret = { RemoteCredentials.Password("clave".toCharArray()) }
        val key = assertThrows(RemoteStorageException::class.java) {
            OwnStorageBrowserFactory().connect(profile, secret(), RemoteCancellation())
        }.observedHostKey!!
        val bytes = ByteArray(2 shl 20)
        OwnStorageBrowserFactory().connect(profile.copy(trustedHostKey = key), secret(), RemoteCancellation()).use { browser ->
            val error = assertThrows(RemoteStorageException::class.java) {
                browser.create(RemotePath.Root.child("small").child("a.bin")).use { it.write(bytes) }
            }
            assertEquals(RemoteFailure.NO_SPACE, error.failure)
        }
    }
}
