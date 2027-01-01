package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/** What is wrong with a restored album, shown on it until it is fixed. */
enum class RemoteAlbumCheck {
    /** Not looked at yet: nothing is shown. */
    Pending,
    FolderMissing,
    NoAccess,
    NoAnswer,
    PasswordNeeded,
}

/** What a restore could not look at without the server, looked at later. Kept in [file]. */
internal class RemoteAlbumChecks(private val file: File) {
    private val state by lazy { MutableStateFlow(read()) }

    /** The first read touches the disk. */
    val all: StateFlow<Map<String, RemoteAlbumCheck>>
        get() = state.asStateFlow()

    fun add(albumIds: List<String>) = change { it + albumIds.associateWith { RemoteAlbumCheck.Pending } }

    /** The password or key of the server of [albumIds] is here now: they no longer ask for it while they are looked at. */
    fun secretSaved(albumIds: Set<String>) = change { marks ->
        marks.mapValues { (id, check) -> if (id in albumIds && check == RemoteAlbumCheck.PasswordNeeded) RemoteAlbumCheck.Pending else check }
    }

    @Synchronized
    private fun change(change: (Map<String, RemoteAlbumCheck>) -> Map<String, RemoteAlbumCheck>) {
        val next = change(state.value)
        if (next == state.value) return
        state.value = next
        try {
            file.parentFile?.mkdirs()
            file.writeText(JSONObject(next.mapValues { it.value.name }).toString())
        } catch (_: IOException) {
            // The marks are lost after a restart; the albums are not.
        }
    }

    private fun read(): Map<String, RemoteAlbumCheck> =
        try {
            val json = JSONObject(file.readText())
            json.keys().asSequence()
                .mapNotNull { id -> RemoteAlbumCheck.entries.firstOrNull { it.name == json.optString(id) }?.let { id to it } }
                .toMap()
        } catch (_: Exception) {
            emptyMap()
        }

    /**
     * Looks at every marked album. [look] lists its folder and throws when it cannot; [hasSecret] says whether the
     * password of its server is here. Without [connected] only that is checked. Blocking.
     */
    fun run(albums: List<RemoteAlbum>, connected: Boolean, hasSecret: (String) -> Boolean, look: (RemoteAlbum) -> Unit) {
        val byId = albums.associateBy { it.id }
        for (id in all.value.keys) {
            val album = byId[id]
            if (album == null) {
                change { it - id }
                continue
            }
            val result =
                if (!hasSecret(album.connectionId)) RemoteAlbumCheck.PasswordNeeded
                else if (!connected) continue
                else
                    try {
                        look(album)
                        null
                    } catch (error: RemoteStorageException) {
                        when (error.failure) {
                            RemoteFailure.NOT_FOUND -> RemoteAlbumCheck.FolderMissing
                            RemoteFailure.PERMISSION -> RemoteAlbumCheck.NoAccess
                            RemoteFailure.AUTHENTICATION -> RemoteAlbumCheck.PasswordNeeded
                            // The server has to be confirmed again, which its own screen asks for.
                            RemoteFailure.IDENTITY_REQUIRED, RemoteFailure.IDENTITY_CHANGED, RemoteFailure.CANCELLED -> continue
                            else -> RemoteAlbumCheck.NoAnswer
                        }
                    } catch (_: IOException) {
                        RemoteAlbumCheck.NoAnswer
                    }
            change { if (result == null) it - id else it + (id to result) }
        }
    }
}
