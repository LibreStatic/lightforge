package com.librestatic.lightforge.feature.viewer

import com.librestatic.lightforge.core.preferences.TrackLanguages
import java.util.Locale

enum class TrackKind { Audio, Text }

/** One audio or subtitle track the player can switch to. */
data class TrackOption(
    /** Format id when the file gives one, otherwise a position-based id; stable for one loaded video. */
    val id: String,
    val kind: TrackKind,
    /** Position of the track's group in the player's track list, and of the track inside that group. */
    val groupIndex: Int,
    val trackIndex: Int,
    val language: String?,
    val label: String?,
    val channelCount: Int = 0,
    val forced: Boolean = false,
    val selected: Boolean = false,
)

/** The audio and subtitle choices of the loaded video, as the picker shows them. */
data class VideoTracks(
    val audio: List<TrackOption> = emptyList(),
    val text: List<TrackOption> = emptyList(),
) {
    val selectedAudio: TrackOption? get() = audio.firstOrNull { it.selected }

    /** The subtitle track being shown; null when subtitles are off. */
    val selectedText: TrackOption? get() = text.firstOrNull { it.selected }

    /** Whether the picker button is worth showing: more than one voice to choose from, or any subtitle. */
    val hasChoice: Boolean get() = audio.size > 1 || text.isNotEmpty()

    companion object {
        val Empty = VideoTracks()
    }
}

/** What the player reports about one track, before it is filtered into [VideoTracks]. */
data class RawTrack(
    val kind: TrackKind,
    val groupIndex: Int,
    val trackIndex: Int,
    val formatId: String?,
    val language: String?,
    val label: String?,
    val channelCount: Int,
    val forced: Boolean,
    val supported: Boolean,
    val selected: Boolean,
)

internal object VideoTrackMapper {
    /**
     * Keeps the tracks the device can play. A text track only counts as selected while subtitles are
     * enabled, because the player keeps reporting the track an override points at even when the text
     * type is switched off.
     */
    fun map(raw: List<RawTrack>, textEnabled: Boolean): VideoTracks {
        fun option(track: RawTrack) = TrackOption(
            id = track.formatId?.takeIf { it.isNotBlank() } ?: "${track.kind.name.lowercase()}:${track.groupIndex}:${track.trackIndex}",
            kind = track.kind,
            groupIndex = track.groupIndex,
            trackIndex = track.trackIndex,
            language = track.language?.takeIf { TrackLanguages.primaryLanguage(it) != null },
            label = track.label?.takeIf { it.isNotBlank() },
            channelCount = track.channelCount.coerceAtLeast(0),
            forced = track.forced,
            selected = track.selected && (track.kind == TrackKind.Audio || textEnabled),
        )
        val usable = raw.filter { it.supported }
        return VideoTracks(
            audio = usable.filter { it.kind == TrackKind.Audio }.map(::option),
            text = usable.filter { it.kind == TrackKind.Text }.map(::option),
        )
    }
}

/** Text shown for a [TrackOption] in the picker. */
object TrackLabels {
    /**
     * "English", "Español · Commentary": the language in [locale] plus the file's own label when it adds
     * something. Null when the file names neither, so the UI can fall back to a numbered title.
     */
    fun title(option: TrackOption, locale: Locale): String? {
        val language = option.language?.let { TrackLanguages.displayName(it, locale) }
        val label = option.label
        return when {
            language == null -> label
            label == null || label.equals(language, ignoreCase = true) || label.contains(language, ignoreCase = true) -> language
            else -> "$language · $label"
        }
    }

    /** "5.1" style layout for an audio track with a recognised channel count, otherwise null. */
    fun detail(option: TrackOption): String? = when (option.channelCount) {
        1 -> "1.0"
        2 -> "2.0"
        6 -> "5.1"
        8 -> "7.1"
        else -> null
    }
}

/** A subtitle file the user picked or that was found next to the video. */
data class ExternalSubtitle(
    val uri: android.net.Uri,
    val id: String,
    val label: String,
    val language: String?,
    val mimeType: String,
)

object SubtitleFiles {
    private val mimeByExtension = mapOf(
        "srt" to "application/x-subrip",
        "vtt" to "text/vtt",
        "ssa" to "text/x-ssa",
        "ass" to "text/x-ssa",
        "ttml" to "application/ttml+xml",
        "xml" to "application/ttml+xml",
    )

    /** Subtitle MIME type for a file called [fileName], or null when it is not a subtitle format we load. */
    fun mimeType(fileName: String): String? = mimeByExtension[fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)]

    /** Language tag in a "movie.es.srt" style name, null when there is none. */
    fun languageOf(fileName: String): String? {
        val stem = fileName.substringBeforeLast('.', "")
        val tag = stem.substringAfterLast('.', "")
        return tag.takeIf { it.isNotEmpty() && TrackLanguages.primaryLanguage(it) != null && it.length <= 6 }
    }

    data class Sidecar(val fileName: String, val language: String?, val mimeType: String)

    /**
     * Subtitle files among [siblings] that belong to [videoFileName]: same base name, optionally followed
     * by a language tag ("movie.srt", "movie.es.srt"), in a stable order with the untagged file first.
     */
    fun sidecars(videoFileName: String, siblings: List<String>): List<Sidecar> {
        val base = videoFileName.substringBeforeLast('.', videoFileName)
        return siblings.mapNotNull { name ->
            val mime = mimeType(name) ?: return@mapNotNull null
            val stem = name.substringBeforeLast('.')
            val language = when {
                stem.equals(base, ignoreCase = true) -> null
                stem.startsWith("$base.", ignoreCase = true) -> {
                    val tag = stem.substring(base.length + 1)
                    if (TrackLanguages.primaryLanguage(tag) == null || tag.length > 6) return@mapNotNull null
                    tag
                }
                else -> return@mapNotNull null
            }
            Sidecar(name, language, mime)
        }.sortedWith(compareBy<Sidecar>({ it.language != null }, { it.fileName.lowercase(Locale.ROOT) }))
    }
}
