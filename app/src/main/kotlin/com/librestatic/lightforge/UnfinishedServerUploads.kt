package com.librestatic.lightforge

import android.content.Context
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath

/** Deletes files by the exact names this phone gave them; returns the ones that are gone. */
internal suspend fun removeUnfinished(context: Context, profile: RemoteProfile, names: List<String>): List<String> {
    val folder = RemotePath.parse(profile.root)
    val session = ServerSession.saved(context, profile)
    try {
        return names.filter { name ->
            try {
                session.use { it.delete(folder.child(name), directory = false) }
                true
            } catch (error: RemoteStorageException) {
                // Without a connection the rest would fail the same way, one wait after another.
                if (error.failure == RemoteFailure.CONNECTION) throw error
                error.failure == RemoteFailure.NOT_FOUND
            }
        }
    } finally {
        session.close()
    }
}
