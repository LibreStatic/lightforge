package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.feature.photos.PhotosSort

/**
 * The orders to choose from in a list of folders, which have no date taken. The app found them by itself, so their number
 * does not matter.
 */
internal fun folderSorts(sftp: Boolean): List<RemoteMediaSort> =
    remoteSorts(sftp, RemoteServerSort.Unknown, files = 0) - setOf(RemoteMediaSort.TakenNewest, RemoteMediaSort.TakenOldest)

/** The orders to choose from in "All files", where the photos come from many folders. */
internal fun offeredPhotoSorts(protocol: RemoteProtocol?): List<PhotosSort> =
    if (protocol != RemoteProtocol.SFTP) PhotosSort.entries
    else PhotosSort.entries - setOf(PhotosSort.Folder, PhotosSort.FolderDescending, PhotosSort.Random)

internal fun PhotosSort.nearest(offered: List<PhotosSort>): PhotosSort =
    if (this in offered) this
    else
        when (this) {
            PhotosSort.Folder -> PhotosSort.Name
            PhotosSort.FolderDescending -> PhotosSort.NameDescending
            else -> PhotosSort.Newest
        }.takeIf { it in offered } ?: offered.first()

/** When photos were taken, as far as it was read from them. Equal only to itself: it can hold a hundred thousand. */
class RemoteTaken internal constructor(private val read: Map<RemoteMediaRef, Long> = emptyMap()) {
    /** By what the photo says, or else the date of the file. */
    fun of(ref: RemoteMediaRef): Long = read[ref] ?: ref.modifiedMillis

    companion object {
        val Unread = RemoteTaken()
    }
}
