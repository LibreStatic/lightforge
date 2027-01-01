package com.librestatic.lightforge.feature.settings

import java.io.InputStream
import java.util.UUID

/**
 * Backups without organization identify their files by position, while the Gallery restore journal
 * needs a UUID for each one. The derived id is the same every time [operationId] is resumed.
 */
fun BackupManifest.Entry.forGalleryRestore(operationId: String): BackupManifest.Entry =
    copy(
        sourceId =
            UUID.nameUUIDFromBytes("photos-restore-v1|$operationId|$path".toByteArray(Charsets.UTF_8))
                .toString()
    )

/** Hands [delegate] every manifest entry under its [forGalleryRestore] id. */
class PhotosOnlyRestoreSession(
    private val operationId: String,
    private val delegate: LocalRestoreGallerySession,
) : LocalRestoreGallerySession by delegate {
    override suspend fun stage(entry: BackupManifest.Entry, input: InputStream) =
        delegate.stage(entry.forGalleryRestore(operationId), input)

    override suspend fun verifyBeforeAbort(entry: BackupManifest.Entry, input: InputStream) =
        delegate.verifyBeforeAbort(entry.forGalleryRestore(operationId), input)
}

/** Opens the restore that fits the backup: everything, or only its files when it has no organization. */
internal suspend fun LocalBackupDurableOrganizationPort.resumeGalleryRestore(
    operationId: String,
    manifest: BackupManifest,
    options: LocalRestoreOrganizationOptions,
    readOrganization: () -> ByteArray,
): LocalRestoreGallerySession =
    if (manifest.organization == null) resumePhotosRestore(operationId, manifest)
    else resumeRestore(operationId, readOrganization(), manifest, options)
