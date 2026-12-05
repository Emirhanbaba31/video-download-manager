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
    fun `parses extensionless HLS master manifest from bodyPrefix with max resolution`() {
        val manifest = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=1500000,RESOLUTION=1280x720
            720.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=4200000,RESOLUTION=1920x1080
            1080.m3u8
        """.trimIndent()
        val hit = MediaSniffer.inspectUrl(
            rawUrl = "https://edge.cdn.net/stream/a9f8c2e1",
            contentType = "text/plain",
            bodyPrefix = manifest
        )
        assertNotNull(hit)
        assertEquals("HLS", hit!!.kind)
        assertTrue(hit.isMasterPlaylist)
        assertEquals("1080p", hit.resolutionLabel)
        assertFalse(hit.isDrmProtected)
    }

    @Test
    fun `detects Widevine DRM in HLS and DASH manifests`() {
        val hlsDrm = "#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://key\",KEYFORMAT=\"com.apple.streamingkeydelivery\""
        val h1 = MediaSniffer.inspectUrl("https://drm.site/master.m3u8", bodyPrefix = hlsDrm)
        assertNotNull(h1)
        assertTrue(h1!!.isDrmProtected)

        val dashDrm = "<MPD><ContentProtection schemeIdUri=\"urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed\"/></MPD>"
        val h2 = MediaSniffer.inspectUrl("https://drm.site/manifest.mpd", bodyPrefix = dashDrm)
        assertNotNull(h2)
        assertEquals("DASH", h2!!.kind)
        assertTrue(h2.isDrmProtected)
    }

    @Test
    fun `mergeDetected hides variant playlist when master playlist exists in same directory`() {
        val variant = MediaSniffer.inspectUrl("https://cdn.site/v1/720p.m3u8")!!
        val master = MediaSniffer.inspectUrl(
            "https://cdn.site/v1/master.m3u8",
            bodyPrefix = "#EXTM3U\n#EXT-X-STREAM-INF:RESOLUTION=1920x1080\n1080p.m3u8"
        )!!
        val list1 = MediaSniffer.mergeDetected(emptyList(), variant)
        val list2 = MediaSniffer.mergeDetected(list1, master)
        assertEquals(1, list2.size)
        assertEquals(master.url, list2.first().url)
        assertEquals("1080p", list2.first().resolutionLabel)
    }

    @Test
    fun `detects extensionless progressive video when Range header is present`() {
        val hit = MediaSniffer.inspectUrl(
            rawUrl = "https://cdn.videohost.net/get_video?id=991823",
            hasRangeHeader = true
        )
        assertNotNull(hit)
        assertEquals("Video", hit!!.kind)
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
    fun `ignores short segments even when video-mp2t or iso-segment contentType is provided`() {
        assertNull(MediaSniffer.inspectUrl("https://cdn.example.com/hls/00012.ts", contentType = "video/mp2t"))
        assertNull(MediaSniffer.inspectUrl("https://cdn.example.com/dash/seg-12.m4s", contentType = "video/iso.segment"))
        assertNull(MediaSniffer.inspectUrl("https://cdn.example.com/hls/seg-0042.ts"))
        assertNull(MediaSniffer.inspectUrl("https://cdn.example.com/dash/chunk-12.m4s"))
        assertNull(MediaSniffer.inspectUrl("https://cdn.example.com/video.mp4?sq=14"))
        assertNull(MediaSniffer.inspectUrl("https://doubleclick.net/ads/promo.mp4"))
        assertNull(MediaSniffer.inspectUrl("blob:https://example.com/uuid-123"))
        assertTrue(MediaSniffer.isAdUrl("https://popads.net/click?x=1"))
        assertFalse(MediaSniffer.isAdUrl("https://www.instagram.com/reel/abc/"))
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
