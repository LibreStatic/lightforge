package com.librestatic.lightforge.core.model

/** Stable identity inside MediaStore. IDs are only unique within a volume. */
data class MediaKey(val volumeName: String, val mediaStoreId: Long) : java.io.Serializable {
    init {
        require(volumeName.isNotBlank())
        require(mediaStoreId >= 0)
    }
}

/** Photos of the server screens. Their numbers start over with the app, so they are never saved. */
const val RemoteVolume = "remote"

/** Photos of a server that the library knows. Their numbers are saved and stay the same. */
const val ServerVolume = "server"

/**
 * Whether the photo is one of the table of server photos. What may get to MediaStore is decided by [isOnDevice], never
 * by this being false. Outside the class, whose saved form would change with one more member.
 */
val MediaKey.isServer: Boolean
    get() = volumeName == RemoteVolume || volumeName == ServerVolume

/**
 * An audio file among the photos of the timeline. Its number is of another table, so nothing that looks for a photo
 * may get this key: it cannot be selected or opened in the viewer, only played.
 */
fun audioKey(volumeName: String, id: Long) = MediaKey("$AudioVolumePrefix$volumeName", id)

val MediaKey.isAudio: Boolean
    get() = volumeName.startsWith(AudioVolumePrefix)

/** The volume of the audio file with this key, or null when it is not one. */
val MediaKey.audioVolume: String?
    get() = if (isAudio) volumeName.removePrefix(AudioVolumePrefix) else null

private const val AudioVolumePrefix = "audio:"

enum class MediaKind { Image, Video }

/** Presentation metadata shared by indexed library media and one-shot external grants. */
interface ViewerMedia {
    val viewerId: String
    val mediaKey: MediaKey?
    val kind: MediaKind
    val generationModified: Long
    val timelineSortMillis: Long
    val width: Int
    val height: Int
    val durationMillis: Long
    val isFavorite: Boolean
    val displayName: String?
}

/** A visible saved stack, after the current Photos filters have been applied. */
data class TimelineStack(val id: String, val revision: String, val count: Int) {
    init { require(id.isNotBlank() && revision.isNotBlank() && count in 2..500) }
}

data class TimelineMedia(
    val key: MediaKey,
    override val kind: MediaKind,
    override val generationModified: Long,
    override val timelineSortMillis: Long,
    override val width: Int,
    override val height: Int,
    override val durationMillis: Long,
    val dateExpiresMillis: Long? = null,
    override val isFavorite: Boolean = false,
    val isTrashed: Boolean = false,
    override val displayName: String? = null,
    val sizeBytes: Long = 0L,
    val dateModifiedSeconds: Long = 0L,
    val stack: TimelineStack? = null,
    /** Advanced storage mode: a hidden item merged into the timeline from the live file scan. It is not in the library, so it can be opened elsewhere but not selected or edited. */
    val isHiddenOverlay: Boolean = false,
    /** Indexed without opening the file: duration, size or the animated flag may still be filled in by the background pass. */
    val detailsPending: Boolean = false,
    /**
     * Set only on the placeholder tile of an edited copy that is still being saved in the background. Never a
     * library row: it cannot be opened, selected or edited, and its [key] cannot match a real item.
     */
    val pendingSaveId: Long? = null,
    /** The folder the item is in ("DCIM/Camera/"), for the order by folder; null when unknown. */
    val relativePath: String? = null,
) : ViewerMedia {
    override val viewerId: String get() = "media:${key.volumeName}:${key.mediaStoreId}"
    override val mediaKey: MediaKey get() = key
}

sealed interface TimelineEntry {
    val stableKey: String

    data class DayHeader(
        val epochDay: Long,
        val granularity: TimelineGrouping = TimelineGrouping.Day,
    ) : TimelineEntry {
        override val stableKey: String = "date:${granularity.name}:$epochDay"
    }

    data class Media(val value: TimelineMedia) : TimelineEntry {
        override val stableKey: String =
            value.pendingSaveId?.let { "pending-save:$it" }
                ?: value.stack?.let { "stack:${it.id}" }
                ?: "${if (value.isHiddenOverlay) "hidden" else "media"}:${value.key.volumeName}:${value.key.mediaStoreId}"
    }
}

enum class TimelineGrouping { Day, Month, Year }

enum class GrantLevel { None, Selected, Full }

data class LibraryAccess(
    val images: GrantLevel,
    val videos: GrantLevel,
    val unredactedLocation: Boolean,
) {
    val isLimited: Boolean get() = images == GrantLevel.Selected || videos == GrantLevel.Selected
}
