package com.librestatic.lightforge.feature.remotebackup

import com.librestatic.lightforge.feature.settings.BackupManifest
import com.librestatic.lightforge.feature.settings.LocalBackupOrganizationReview

/** What "Restore to Gallery" can do for a reviewed backup. */
internal enum class GalleryRestoreChoice {
    /** The files and how they were organized. */
    Everything,
    /** The backup was saved without organization: only its files come back. */
    PhotosOnly,
    /** Part of the organization is missing and the person has not accepted that yet. */
    NeedsConsent,
    /** The backup has organization that this app cannot bring back. */
    Unavailable;

    val allowed: Boolean
        get() = this == Everything || this == PhotosOnly
}

internal fun galleryRestoreChoice(
    manifest: BackupManifest,
    organization: LocalBackupOrganizationReview?,
    allowPartial: Boolean,
): GalleryRestoreChoice =
    when {
        manifest.organization == null -> GalleryRestoreChoice.PhotosOnly
        organization?.canRestore != true -> GalleryRestoreChoice.Unavailable
        organization.partial && !allowPartial -> GalleryRestoreChoice.NeedsConsent
        else -> GalleryRestoreChoice.Everything
    }
