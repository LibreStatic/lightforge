package com.librestatic.lightforge.core.model

/** What an audio file is for. [key] is persisted in the library index and in settings: never rename it. */
enum class AudioKind(val key: String) {
    Music("music"),

    /** Made with a voice recorder app. */
    Recording("recording"),

    /** Received or sent in a messaging app. */
    VoiceNote("voice_note"),

    /** Podcasts and audiobooks. */
    Spoken("spoken"),
    Ringtone("ringtone"),

    /** Notification and alarm sounds. */
    SystemSound("system_sound");

    companion object {
        /** The kinds shown until the person chooses more or fewer. */
        val Default: Set<AudioKind> = setOf(Music, Recording, VoiceNote)

        fun fromKey(key: String?): AudioKind? = entries.firstOrNull { it.key == key }

        /** Unknown keys (from a newer app version) are ignored; the result follows the declaration order. */
        fun fromKeys(keys: Collection<String>): Set<AudioKind> = entries.filterTo(linkedSetOf()) { it.key in keys }
    }
}
