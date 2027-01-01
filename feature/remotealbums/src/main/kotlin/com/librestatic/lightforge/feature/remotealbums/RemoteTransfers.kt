package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

enum class RemoteTransferKind {
    Upload,
    Download,
    /** Brings the whole file to share it or to edit a copy. */
    Prepare,
    Move,
    Delete,
}

/** Why a file could not be sent, saved or changed. */
enum class RemoteProblem {
    Password,
    /** No password or key file is saved for the server, so nothing was sent to it. */
    PasswordMissing,
    /** As [PasswordMissing], for a server that signs in with a key file. */
    KeyMissing,
    ServerUnconfirmed,
    ServerChanged,
    Permission,
    NotFound,
    AlreadyExists,
    Connection,
    NoSpace,
    /** The server's room, not this device's. */
    ServerFull,
    NotAllowedOnNetwork,
    Unsupported,
    Other;

    companion object {
        fun of(error: Throwable): RemoteProblem =
            when (error) {
                is RemoteNoSpaceException -> NoSpace
                // The server is there, and could not do only this.
                // The one told again after a wait carries the first one as its cause.
                is RemoteStorageException -> {
                    val missing = generateSequence(error.cause) { it.cause }.take(8).filterIsInstance<RemoteSecretMissing>().firstOrNull()
                    if (missing != null) if (missing.keyFile) KeyMissing else PasswordMissing
                    else if (error.answered && error.failure == RemoteFailure.CONNECTION) Other else of(error.failure)
                }
                else -> Other
            }

        fun of(failure: RemoteFailure): RemoteProblem =
            when (failure) {
                RemoteFailure.AUTHENTICATION -> Password
                RemoteFailure.IDENTITY_REQUIRED -> ServerUnconfirmed
                RemoteFailure.IDENTITY_CHANGED -> ServerChanged
                RemoteFailure.PERMISSION -> Permission
                RemoteFailure.NOT_FOUND -> NotFound
                RemoteFailure.ALREADY_EXISTS, RemoteFailure.CONFLICT -> AlreadyExists
                RemoteFailure.CONNECTION, RemoteFailure.CANCELLED -> Connection
                RemoteFailure.UNSUPPORTED -> Unsupported
                RemoteFailure.INVALID_PATH -> Other
                RemoteFailure.NO_SPACE -> ServerFull
            }
    }
}

private class RemoteSecretMissing(val keyFile: Boolean) : Exception()

internal fun secretMissing(keyFile: Boolean = false) =
    RemoteStorageException(RemoteFailure.AUTHENTICATION, cause = RemoteSecretMissing(keyFile))

data class RemoteTransferState(
    val kind: RemoteTransferKind,
    val count: Int,
    val index: Int = 0,
    val name: String = "",
    val doneBytes: Long = 0,
    /** 0 when the size is not known. */
    val totalBytes: Long = 0,
    /** Files that got another name because theirs was taken. */
    val renamed: List<Pair<String, String>> = emptyList(),
    val succeeded: Int = 0,
    val problems: List<Pair<String, RemoteProblem>> = emptyList(),
    val finished: Boolean = false,
    val cancelled: Boolean = false,
)

/** One group of files at a time. It goes on when the screen is left; the app keeps itself awake meanwhile. */
class RemoteTransfers(private val scope: CoroutineScope, private val io: CoroutineDispatcher) {
    private val mutableState = MutableStateFlow<RemoteTransferState?>(null)
    val state: StateFlow<RemoteTransferState?> = mutableState.asStateFlow()
    private var job: Job? = null

    /** What one file of the group may report. */
    inner class Item internal constructor(private val check: () -> Unit) {
        /** Throws when the user cancelled, which stops the file halfway. */
        fun progress(bytes: Long) {
            check()
            change { it.copy(doneBytes = bytes) }
        }

        fun renamed(from: String, to: String) = change { it.copy(renamed = it.renamed + (from to to)) }
    }

    /** False when another group is still running. [onFinish] gets the items that went well, also after a cancel. */
    @Synchronized
    fun <T> start(
        kind: RemoteTransferKind,
        items: List<T>,
        name: (T) -> String,
        size: (T) -> Long,
        onFinish: suspend (List<T>) -> Unit = {},
        each: (T, Item) -> Unit,
    ): Boolean {
        if (job?.isActive == true || items.isEmpty()) return false
        mutableState.value = RemoteTransferState(kind, items.size)
        job =
            scope.launch(io) {
                val done = mutableListOf<T>()
                val context = coroutineContext
                try {
                    items.forEachIndexed { index, item ->
                        context.ensureActive()
                        change {
                            it.copy(index = index, name = name(item), doneBytes = 0, totalBytes = maxOf(0, size(item)))
                        }
                        try {
                            each(item, Item { context.ensureActive() })
                            done += item
                            change { it.copy(succeeded = it.succeeded + 1) }
                        } catch (error: IOException) {
                            context.ensureActive()
                            change { it.copy(problems = it.problems + (name(item) to RemoteProblem.of(error))) }
                        }
                    }
                    change { it.copy(finished = true) }
                } finally {
                    if (!context[Job]!!.isActive) change { it.copy(finished = true, cancelled = true) }
                    // Also after a cancel: what was already done has to be seen on the screen.
                    withContext(NonCancellable) { onFinish(done) }
                }
            }
        return true
    }

    @Synchronized
    fun cancel() {
        job?.cancel()
    }

    /** Closes the summary of a finished group. */
    fun dismiss() {
        if (mutableState.value?.finished == true) mutableState.value = null
    }

    private fun change(next: (RemoteTransferState) -> RemoteTransferState) {
        mutableState.value = mutableState.value?.let(next)
    }
}

internal fun RemotePath.childOrNull(name: String): RemotePath? =
    if (RemotePath.isSafeName(name)) child(name) else null
