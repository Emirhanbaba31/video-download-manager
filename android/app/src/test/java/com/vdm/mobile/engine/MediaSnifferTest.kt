package com.vdm.mobile.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaSnifferTest {

    @Test
    fun `detects HLS master playlist and marks isMasterPlaylist`() {
        val hit = MediaSniffer.inspectUrl(
            rawUrl = "https://cdn.example.com/hls/12345/master.m3u8?token=abc",
            pageTitle = "Test Dizi 1. Bölüm",
            referer = "https://example.com/watch/1"
        )
        assertNotNull(hit)
        assertEquals("HLS", hit!!.kind)
        assertTrue(hit.isMasterPlaylist)
        assertEquals("cdn.example.com", hit.host)
        assertEquals("Test Dizi 1. Bölüm", hit.pageTitle)
    }

    @Test
    fun `detects MP4 video and MP3 audio URLs`() {
        val vid = MediaSniffer.inspectUrl("https://media.site.net/files/movie_1080p.mp4")
        assertNotNull(vid)
        assertEquals("Video", vid!!.kind)

        val aud = MediaSniffer.inspectUrl("https://audio.site.net/track/song.mp3")
        assertNotNull(aud)
        assertEquals("Ses", aud!!.kind)
    }

    @Test
    fun `strips bytestart and byteend from Instagram or CDN MP4 requests instead of dropping`() {
        val raw = "https://scontent.cdninstagram.com/v/t50.2886-16/video123.mp4?efg=abc&bytestart=0&byteend=524287"
        val hit = MediaSniffer.inspectUrl(raw, pageTitle = "Instagram Reel")
        assertNotNull(hit)
        assertEquals("Video", hit!!.kind)
        assertEquals(
            "https://scontent.cdninstagram.com/v/t50.2886-16/video123.mp4?efg=abc",
            hit.url
        )
    }

    @Test
    fun `detects masked HLS master txt playlists used by embed players`() {
        val hit = MediaSniffer.inspectUrl("https://stream.cdn.net/hls/abc123/master.txt?s=xyz")
        assertNotNull(hit)
        assertEquals("HLS", hit!!.kind)
        assertTrue(hit.isMasterPlaylist)
    }

    @Test
    fun `ignores short segments, sq chunks, and ad trackers`() {
        assertNull(MediaSniffer.inspectUrl("https://cdn.example.com/hls/seg-0042.ts"))
        assertNull(MediaSniffer.inspectUrl("https://cdn.example.com/dash/chunk-12.m4s"))
        assertNull(MediaSniffer.inspectUrl("https://cdn.example.com/video.mp4?sq=14"))
        assertNull(MediaSniffer.inspectUrl("https://doubleclick.net/ads/promo.mp4"))
        assertNull(MediaSniffer.inspectUrl("blob:https://example.com/uuid-123"))
    }

    @Test
    fun `isStreamUrl distinguishes HLS and DASH from direct MP4`() {
        assertTrue(MediaSniffer.isStreamUrl("https://cdn.site/index.m3u8?e=1"))
        assertTrue(MediaSniffer.isStreamUrl("https://cdn.site/manifest.mpd"))
        assertFalse(MediaSniffer.isStreamUrl("https://cdn.site/video.mp4"))
    }

    @Test
    fun `sanitizeHeaderValue strips CR and LF`() {
        assertEquals("abc=1; def=2", MediaSniffer.sanitizeHeaderValue("abc=1; def=2\r\nX-Evil: 1"))
    }
}
