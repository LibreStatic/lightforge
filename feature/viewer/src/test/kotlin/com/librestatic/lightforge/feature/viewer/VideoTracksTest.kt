package com.librestatic.lightforge.feature.viewer

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoTracksTest {
    private fun raw(
        kind: TrackKind,
        group: Int,
        language: String? = null,
        label: String? = null,
        channels: Int = 0,
        supported: Boolean = true,
        selected: Boolean = false,
        id: String? = null,
    ) = RawTrack(kind, group, 0, id, language, label, channels, forced = false, supported = supported, selected = selected)

    @Test fun `unsupported tracks are left out and kinds are separated`() {
        val tracks = VideoTrackMapper.map(
            listOf(
                raw(TrackKind.Audio, 0, "en", selected = true),
                raw(TrackKind.Audio, 1, "es"),
                raw(TrackKind.Audio, 2, "ja", supported = false),
                raw(TrackKind.Text, 3, "en"),
            ),
            textEnabled = false,
        )
        assertEquals(listOf("en", "es"), tracks.audio.map { it.language })
        assertEquals(1, tracks.text.size)
        assertEquals("en", tracks.selectedAudio?.language)
    }

    @Test fun `a text track only counts as selected while subtitles are on`() {
        val rawText = listOf(raw(TrackKind.Text, 0, "en", selected = true))
        assertNull(VideoTrackMapper.map(rawText, textEnabled = false).selectedText)
        assertEquals("en", VideoTrackMapper.map(rawText, textEnabled = true).selectedText?.language)
    }

    @Test fun `the picker is offered only when there is something to choose`() {
        assertFalse(VideoTracks.Empty.hasChoice)
        assertFalse(VideoTrackMapper.map(listOf(raw(TrackKind.Audio, 0, "en")), false).hasChoice)
        assertTrue(VideoTrackMapper.map(listOf(raw(TrackKind.Audio, 0, "en"), raw(TrackKind.Audio, 1, "es")), false).hasChoice)
        assertTrue(VideoTrackMapper.map(listOf(raw(TrackKind.Audio, 0, "en"), raw(TrackKind.Text, 1)), false).hasChoice)
    }

    @Test fun `ids fall back to the position and undetermined languages are dropped`() {
        val tracks = VideoTrackMapper.map(
            listOf(raw(TrackKind.Audio, 2, "und"), raw(TrackKind.Text, 5, "en", id = "ext")),
            false,
        )
        assertEquals("audio:2:0", tracks.audio.single().id)
        assertNull(tracks.audio.single().language)
        assertEquals("ext", tracks.text.single().id)
    }

    @Test fun `titles combine language and label`() {
        fun option(language: String?, label: String?) =
            TrackOption("x", TrackKind.Audio, 0, 0, language, label)
        assertEquals("Spanish", TrackLabels.title(option("es", null), Locale.ENGLISH))
        assertEquals("Spanish", TrackLabels.title(option("spa", "Spanish"), Locale.ENGLISH))
        assertEquals("Spanish · Commentary", TrackLabels.title(option("es", "Commentary"), Locale.ENGLISH))
        assertEquals("Director", TrackLabels.title(option(null, "Director"), Locale.ENGLISH))
        assertNull(TrackLabels.title(option(null, null), Locale.ENGLISH))
    }

    @Test fun `channel layouts are named for common counts only`() {
        fun detail(channels: Int) = TrackLabels.detail(TrackOption("x", TrackKind.Audio, 0, 0, null, null, channels))
        assertEquals("2.0", detail(2))
        assertEquals("5.1", detail(6))
        assertEquals("7.1", detail(8))
        assertNull(detail(3))
    }

    @Test fun `subtitle formats are recognised by extension`() {
        assertEquals("application/x-subrip", SubtitleFiles.mimeType("Movie.SRT"))
        assertEquals("text/x-ssa", SubtitleFiles.mimeType("a.ass"))
        assertEquals("text/vtt", SubtitleFiles.mimeType("a.vtt"))
        assertNull(SubtitleFiles.mimeType("movie.mp4"))
        assertNull(SubtitleFiles.mimeType("srt"))
    }

    @Test fun `language comes from a trailing tag in the file name`() {
        assertEquals("es", SubtitleFiles.languageOf("movie.es.srt"))
        assertEquals("pt-BR", SubtitleFiles.languageOf("movie.pt-BR.srt"))
        assertNull(SubtitleFiles.languageOf("movie.srt"))
        assertNull(SubtitleFiles.languageOf("my.holiday.srt"))
    }

    @Test fun `sidecars share the video base name`() {
        val found = SubtitleFiles.sidecars(
            "Holiday.mp4",
            listOf("Holiday.es.srt", "Holiday.srt", "Holiday2.srt", "Other.srt", "holiday.en.vtt", "Holiday.mp4", "Holiday.commentary.srt"),
        )
        assertEquals(listOf("Holiday.srt", "holiday.en.vtt", "Holiday.es.srt"), found.map { it.fileName })
        assertEquals(listOf(null, "en", "es"), found.map { it.language })
    }
}
