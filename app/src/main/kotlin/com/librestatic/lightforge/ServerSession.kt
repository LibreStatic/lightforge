package com.librestatic.lightforge

import com.librestatic.lightforge.core.remotestorage.RemoteTrafficCount
import android.content.Context
import com.librestatic.lightforge.core.remotestorage.AndroidRemoteCredentialVault
import com.librestatic.lightforge.core.remotestorage.RemoteCancellation
import com.librestatic.lightforge.core.remotestorage.RemoteCredentials
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.OwnStorageBrowserFactory
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * One connection to a server for reading what it holds. It is made when first needed and again if it
 * was lost; everything goes through it one at a time, which every protocol allows.
 */
internal class ServerSession(
    val profile: RemoteProfile,
    private val credentials: () -> RemoteCredentials?,
    /** Who counts its bytes, when it is not for backups. */
    traffic: RemoteTrafficCount? = null,
) {
    private val mutex = Mutex()
    private var browser: RemoteBrowser? = null
    private val cancellation = RemoteCancellation(traffic)

    /**
     * Whatever goes wrong arrives as a [RemoteStorageException]. A caller that is no longer interested
     * does not break the connection for the next one; only [close] does.
     */
    suspend fun <T> use(block: (RemoteBrowser) -> T): T =
        mutex.withLock {
            withContext(Dispatchers.IO) {
                try {
                    block(connected())
                } catch (error: RemoteStorageException) {
                    if (error.failure == RemoteFailure.CONNECTION) drop()
                    throw error
                } catch (error: IllegalArgumentException) {
                    throw RemoteStorageException(RemoteFailure.INVALID_PATH, cause = error)
                } catch (error: java.io.IOException) {
                    drop()
                    throw RemoteStorageException(RemoteFailure.CONNECTION, cause = error)
                }
            }
        }

    /** The next use connects again, instead of insisting on a connection that broke without a warning. */
    private fun drop() {
        runCatching { browser?.close() }
        browser = null
    }

    private fun connected(): RemoteBrowser {
        cancellation.check()
        browser?.let {
            if (it.connected) return it
            drop()
        }
        val secret = credentials() ?: throw RemoteStorageException(RemoteFailure.AUTHENTICATION)
        return OwnStorageBrowserFactory().connect(profile, secret, cancellation).also { browser = it }
    }

    /** Ends the connection, also in the middle of something. Off the main thread: it uses the network. */
    fun close() {
        cancellation.cancel()
        runCatching { browser?.close() }
    }

    companion object {
        fun saved(context: Context, profile: RemoteProfile): ServerSession {
            val vault = AndroidRemoteCredentialVault(context)
            return ServerSession(profile, { vault.load(profile.id) })
        }
    }
}

