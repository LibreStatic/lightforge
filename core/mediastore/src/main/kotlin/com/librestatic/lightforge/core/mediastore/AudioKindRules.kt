package com.librestatic.lightforge.core.mediastore

import com.librestatic.lightforge.core.model.AudioKind

/** What MediaStore says an audio file is for; it derives these from the folder the file is in. */
data class AudioFlags(
    val music: Boolean = false,
    val recording: Boolean = false,
    val podcast: Boolean = false,
    val audiobook: Boolean = false,
    val ringtone: Boolean = false,
    val notification: Boolean = false,
    val alarm: Boolean = false,
)

/**
 * The one kind a file is listed as. MediaStore has no flag for voice notes, and none for recordings before
 * Android 12, so those come from the folder names messaging and recorder apps use. A file nothing is known
 * about counts as music, as MediaStore itself does.
 *
 * The flags are empty from the moment a file is added until Android scans it, and they follow the standard folders. So
 * those folders count too, or a new ringtone would be listed as music until the next change is read.
 */
internal fun audioKind(flags: AudioFlags, relativePath: String?, displayName: String?): AudioKind {
    val folders = relativePath.orEmpty().lowercase().split('/').filter(String::isNotBlank)
    return when {
        folders.any { it in VoiceNoteFolders || it.endsWith("voice notes") } ||
            VoiceNoteName.matches(displayName.orEmpty()) -> AudioKind.VoiceNote
        flags.ringtone || "ringtones" in folders -> AudioKind.Ringtone
        flags.notification || flags.alarm || "notifications" in folders || "alarms" in folders -> AudioKind.SystemSound
        flags.recording || folders.any { it in RecordingFolders } -> AudioKind.Recording
        flags.podcast || flags.audiobook || "podcasts" in folders || "audiobooks" in folders -> AudioKind.Spoken
        else -> AudioKind.Music
    }
}

/** As [audioKind] for a file nobody but its folder and name says anything about, such as one on a server. */
fun audioKindByPlace(relativePath: String?, displayName: String?): AudioKind = audioKind(AudioFlags(), relativePath, displayName)

private val VoiceNoteFolders = setOf("voice notes", "voice messages")

private val RecordingFolders = setOf(
    "recordings", "voice recorder", "sound recorder", "soundrecorder", "voice recordings", "sound recordings", "recorder",
)

/** WhatsApp's own names, also after the file is moved: PTT-20261230-WA0001.opus. */
private val VoiceNoteName = Regex("PTT-\\d{8}-WA\\d+\\..+", RegexOption.IGNORE_CASE)
