package com.vdm.mobile.engine

import com.vdm.mobile.data.MediaType
import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleHelperTest {

    @Test
    fun `subtitleMimeTypeFor maps common subtitle extensions accurately`() {
        assertEquals("text/vtt", SubtitleHelper.subtitleMimeTypeFor("movie.tr.vtt"))
        assertEquals("application/x-subrip", SubtitleHelper.subtitleMimeTypeFor("episode.srt"))
        assertEquals("text/x-ssa", SubtitleHelper.subtitleMimeTypeFor("anime.ass"))
        assertEquals("application/ttml+xml", SubtitleHelper.subtitleMimeTypeFor("stream.ttml"))
    }

    @Test
    fun `parseSubtitleMeta extracts Turkish and English language tags from yt-dlp filenames`() {
        val (trLabel, trLang) = SubtitleHelper.parseSubtitleMeta("Dizi 1. Bölüm [xyz].tr.vtt")
        assertEquals("Türkçe • VTT", trLabel)
        assertEquals("tr", trLang)

        val (enLabel, enLang) = SubtitleHelper.parseSubtitleMeta("clip [123].en-orig.srt")
        assertEquals("İngilizce (Orijinal) • SRT", enLabel)
        assertEquals("en", enLang)
    }

    @Test
    fun `detectMediaType classifies companion audio files separately from videos`() {
        assertEquals(MediaType.AUDIO, SubtitleHelper.detectMediaType("track.m4a", MediaType.VIDEO))
        assertEquals(MediaType.AUDIO, SubtitleHelper.detectMediaType("dub.opus", MediaType.VIDEO))
        assertEquals(MediaType.VIDEO, SubtitleHelper.detectMediaType("movie.mp4", MediaType.AUDIO))
        assertEquals(MediaType.VIDEO, SubtitleHelper.detectMediaType("episode.mkv", MediaType.VIDEO))
    }
}
