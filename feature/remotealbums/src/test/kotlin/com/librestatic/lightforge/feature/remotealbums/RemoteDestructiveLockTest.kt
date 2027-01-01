package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Deleting and moving on a server ask who it is, as deleting on the device does. */
@OptIn(ExperimentalCoroutinesApi::class)
class RemoteDestructiveLockTest {
    private val server = FakeServer()
    private val changes = RemoteFileChanges(RemoteSessions { _, _ -> server.connect() }) { true }
    private val photo = RemotePath.parse("/fotos/a.jpg")

    init {
        server.file("$photo")
    }

    private suspend fun delete(lock: RemoteDestructiveLock) {
        lock.pass()?.let { changes.delete(it, "s", photo, directory = false) }
    }

    @Test
    fun nothingIsAskedOfTheServerUntilThePersonConfirms() = runTest {
        val lock = RemoteDestructiveLock { true }
        val delete = start { delete(lock) }
        assertNotNull(lock.request.value)
        assertTrue("$photo" in server.entries && server.asked.isEmpty())
        lock.request.value!!.passed()
        delete.await()
        assertFalse("$photo" in server.entries)
        assertNull(lock.request.value)
    }

    @Test
    fun withoutConfirmingItStays() = runTest {
        val lock = RemoteDestructiveLock { true }
        val delete = start { delete(lock) }
        lock.request.value!!.refused()
        delete.await()
        assertTrue("$photo" in server.entries && server.asked.isEmpty())
        // The next one asks again.
        start { delete(lock) }.cancel()
        runCurrent()
        assertTrue("$photo" in server.entries && server.asked.isEmpty())
    }

    @Test
    fun withoutTheLockItIsDeletedAtOnce() = runTest {
        val lock = RemoteDestructiveLock { false }
        delete(lock)
        assertFalse("$photo" in server.entries)
    }

    private fun TestScope.start(block: suspend () -> Unit) = async(start = CoroutineStart.UNDISPATCHED) { block() }.also { runCurrent() }
}
