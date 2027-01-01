package com.librestatic.lightforge.core.mediastore

import com.librestatic.lightforge.core.model.AudioKind
import org.junit.Assert.assertEquals
import org.junit.Test

class AudioKindRulesTest {
    private fun kind(path: String?, name: String? = "file.mp3", flags: AudioFlags = AudioFlags(music = true)) = audioKind(flags, path, name)

    @Test
    fun whatMediaStoreFlagsDecides() {
        assertEquals(AudioKind.Music, kind("Music/Album/"))
        assertEquals(AudioKind.Recording, kind("Recordings/", flags = AudioFlags(recording = true)))
        assertEquals(AudioKind.Spoken, kind("Podcasts/", flags = AudioFlags(podcast = true)))
        assertEquals(AudioKind.Spoken, kind("Audiobooks/", flags = AudioFlags(audiobook = true)))
        assertEquals(AudioKind.Ringtone, kind("Ringtones/", flags = AudioFlags(ringtone = true)))
        assertEquals(AudioKind.SystemSound, kind("Notifications/", flags = AudioFlags(notification = true)))
        assertEquals(AudioKind.SystemSound, kind("Alarms/", flags = AudioFlags(alarm = true)))
    }

    @Test
    fun aFileThatAndroidHasNotScannedYetIsKnownByItsFolder() {
        assertEquals(AudioKind.Ringtone, kind("Ringtones/Mine/", flags = AudioFlags()))
        assertEquals(AudioKind.SystemSound, kind("Notifications/", flags = AudioFlags()))
        assertEquals(AudioKind.SystemSound, kind("Alarms/", flags = AudioFlags()))
        assertEquals(AudioKind.Spoken, kind("Podcasts/", flags = AudioFlags()))
        assertEquals(AudioKind.Spoken, kind("Audiobooks/", flags = AudioFlags()))
    }

    @Test
    fun aSoundOfTheSystemIsNeverTakenForMusicOrARecording() {
        assertEquals(AudioKind.Ringtone, kind("Music/Ringtones/", flags = AudioFlags(music = true, ringtone = true)))
        assertEquals(AudioKind.SystemSound, kind("Recordings/Alarms/", flags = AudioFlags(recording = true, alarm = true)))
    }

    @Test
    fun recordingsAreFoundByFolderBeforeAndroid12() {
        listOf("Recordings/", "Voice Recorder/", "Music/Recordings/2026/", "Sound_recorder/".replace('_', ' ')).forEach {
            assertEquals(it, AudioKind.Recording, kind(it))
        }
        // A whole folder name has to match, not a part of it.
        assertEquals(AudioKind.Music, kind("Music/Live Recordings 1971/"))
    }

    @Test
    fun voiceNotesAreFoundByFolderAndByName() {
        assertEquals(AudioKind.VoiceNote, kind("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Voice Notes/202652/", "PTT-20261230-WA0001.opus"))
        assertEquals(AudioKind.VoiceNote, kind("Download/", "PTT-20261230-WA0001.opus"))
        assertEquals(AudioKind.Music, kind("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Audio/", "AUD-20261230-WA0001.mp3"))
        assertEquals(AudioKind.Music, kind("Download/", "PTT notes.mp3"))
    }

    @Test
    fun aFileNothingIsKnownAboutCountsAsMusic() {
        assertEquals(AudioKind.Music, kind(null, null, AudioFlags()))
        assertEquals(AudioKind.Music, kind("Download/", flags = AudioFlags()))
    }
}
