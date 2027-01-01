package com.librestatic.lightforge.feature.ownsync

import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteProfile

/** What tells two saved servers apart when their names are the same: who signs in, which folder, and where. */
internal fun serverDetail(profile: RemoteProfile): String =
    "${profile.username} · ${serverFolder(profile)} · ${profile.protocol} ${profile.host}:${profile.port}"

/** The folder on the server, as the person would write it. */
internal fun serverFolder(profile: RemoteProfile, vararg below: String): String =
    (listOf(profile.share, profile.root) + below)
        .map { it.trim('/') }
        .filter { it.isNotEmpty() }
        .joinToString("/", prefix = "/")

/** The path inside the phone's storage that a chosen folder stands for, or null when only its app can name it. */
internal fun phoneFolderPath(authority: String?, documentId: String): String? =
    if (authority != "com.android.externalstorage.documents") null
    else documentId.substringAfter(':', "").trim('/').ifEmpty { null }

/** Whether the run stopped because its server is not, or not yet, the one the person accepted. */
internal val OwnSyncRun.stoppedForIdentity: Boolean
    get() =
        status == OwnSyncStatus.NeedsReview &&
            (failure == RemoteFailure.IDENTITY_CHANGED.name || failure == RemoteFailure.IDENTITY_REQUIRED.name)

/**
 * The server turned the write down. What this device does not allow, a folder or a network, is stored as
 * "permission" instead, and only that one is solved by choosing the folder again.
 */
internal val OwnSyncRun.refusedByServer: Boolean
    get() = failure == RemoteFailure.PERMISSION.name

/** What the server showed of a temporary file that a run may have left. */
internal enum class Leftover { Gone, There, Unknown }

internal fun look(present: () -> Boolean): Leftover =
    runCatching { if (present()) Leftover.There else Leftover.Gone }.getOrDefault(Leftover.Unknown)

/**
 * [OwnSyncRun.residuals] is every temporary name that may be on the server, written down before the file is made.
 * [OwnSyncRun.found] is the part of it that the server showed to be there.
 */
internal fun OwnSyncRun.settle(residual: String, leftover: Leftover): OwnSyncRun =
    when (leftover) {
        Leftover.Gone -> copy(residuals = residuals - residual, found = found - residual)
        Leftover.There -> copy(found = (found + residual).distinct())
        Leftover.Unknown -> copy(found = found - residual)
    }

/** An upload that stops may or may not have made its temporary file: the server is asked before saying it did. */
internal inline fun <T> uploading(
    noinline present: () -> Boolean,
    settle: (Leftover) -> Unit,
    upload: () -> T,
): T =
    try {
        upload()
    } catch (error: Throwable) {
        runCatching { settle(look(present)) }
        throw error
    }

/** Only names that this app makes for itself are looked for again, and nothing is removed from the server. */
internal fun ownTemporary(residual: String): Boolean {
    val name = residual.substringAfterLast('/')
    return name.startsWith(".lightforge-sync-") && name.endsWith(".partial") && '/' in residual ||
        Regex("\\.lightforge-(sftp|ftp|webdav)-probe-.+").matches(residual)
}
