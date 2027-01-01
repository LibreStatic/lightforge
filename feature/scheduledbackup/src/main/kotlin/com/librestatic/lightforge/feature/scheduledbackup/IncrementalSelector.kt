package com.librestatic.lightforge.feature.scheduledbackup

import com.librestatic.lightforge.core.remotestorage.RemoteNames

data class BackupCandidate(
    val mediaStoreId: Long,
    val volumeName: String,
    val generationModified: Long,
    val displayName: String?,
    val sizeBytes: Long,
    val bucketId: Long?,
    val trashed: Boolean,
    val mime: String?,
    /** MediaStore media type (1 image, 3 video); picks the content URI when opening. */
    val mediaType: Int = 0,
    /** Date of the file on the phone; it travels in the name, to give it back with the photo. 0 when unknown. */
    val modifiedSeconds: Long = 0,
)

fun BackupCandidate.ledgerKey(): String =
    UploadLedger.ledgerKey(mediaStoreId, generationModified)

/**
 * Items never re-upload unless their generation changed (the ledger key includes it). The first run
 * has an empty ledger, so [BackupScopeKind.NewSinceLast] uploads everything then; [lastSuccessAt] is
 * accepted for callers but the ledger is the source of truth. An entry uploaded without its location
 * counts as not done once [locationGranted] is true, so the original is uploaded again.
 */
@Suppress("UNUSED_PARAMETER")
fun select(
    candidates: List<BackupCandidate>,
    scope: BackupScope,
    ledger: UploadLedger,
    lastSuccessAt: Long?,
    locationGranted: Boolean = false,
): List<BackupCandidate> =
    candidates
        .asSequence()
        .filter { !it.trashed }
        .filter {
            scope.kind != BackupScopeKind.Albums ||
                (it.bucketId != null && it.bucketId in scope.albumIds)
        }
        .filter {
            val entry = ledger[it.ledgerKey()]
            entry == null || (locationGranted && entry.locationStripped)
        }
        .sortedWith(compareBy({ it.mediaStoreId }, { it.generationModified }))
        .toList()

private const val MAX_NAME = 240

/**
 * [withLocation] names the re-upload of an item first sent without its location: the stripped file
 * keeps its "LF-" name (remote files are never replaced or deleted), this one gets "LFL-".
 */
fun remoteName(candidate: BackupCandidate, withLocation: Boolean = false): String {
    val date = ServerCopy.dateInName(candidate.modifiedSeconds)?.let { "$it-" }.orEmpty()
    val prefix = "${if (withLocation) "LFL" else "LF"}-${candidate.mediaStoreId}-${candidate.generationModified}-$date"
    val raw = candidate.displayName.orEmpty()
    val dot = raw.lastIndexOf('.')
    val rawExt = if (dot > 0 && dot < raw.length - 1) raw.substring(dot) else ""
    val rawBase = if (rawExt.isEmpty()) raw else raw.substring(0, dot)
    val ext = sanitize(rawExt).trimEnd('.', ' ').take(16)
    var base = sanitize(rawBase)
    if (base.isBlank()) base = "media"
    val room = MAX_NAME - prefix.length - ext.length
    base = base.take(room.coerceAtLeast(1)).trimEnd('.', ' ').ifEmpty { "media" }
    return RemoteNames.requireChild(prefix + base + ext)
}

private fun sanitize(s: String): String {
    val sb = StringBuilder()
    var i = 0
    while (i < s.length) {
        val cp = s.codePointAt(i)
        i += Character.charCount(cp)
        val ok =
            cp in 32..126 && cp != 127 && cp.toChar() !in "/\\:*?\"<>|" ||
                (cp > 127 && Character.isLetterOrDigit(cp))
        sb.append(if (ok) String(Character.toChars(cp)) else "_")
    }
    return sb.toString()
}
