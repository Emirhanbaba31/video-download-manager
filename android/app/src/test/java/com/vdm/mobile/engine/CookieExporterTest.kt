package com.vdm.mobile.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CookieExporterTest {

    @Test
    fun `sharesBaseDomain matches subdomains and rejects different domains`() {
        assertTrue(
            CookieExporter.sharesBaseDomain(
                "https://cdn.instagram.com/v/video.mp4",
                "https://www.instagram.com/reel/abc"
            )
        )
        assertTrue(
            CookieExporter.sharesBaseDomain(
                "https://m.site.com.tr/video",
                "https://cdn.site.com.tr/stream.m3u8"
            )
        )
        assertFalse(
            CookieExporter.sharesBaseDomain(
                "https://othercdn.net/stream.m3u8",
                "https://www.instagram.com/reel/abc"
            )
        )
    }

    @Test
    fun `parseCookieHeader and buildNetscapeText emit valid Netscape format`() {
        val map = linkedMapOf<String, CookieExporter.CookieLine>()
        CookieExporter.parseCookieHeader(
            host = "www.instagram.com",
            isHttps = true,
            cookieHeader = "sessionid=abc123; csrftoken=xyz789",
            out = map
        )
        assertEquals(2, map.size)
        val txt = CookieExporter.buildNetscapeText(map.values.toList())
        assertTrue(txt.startsWith("# Netscape HTTP Cookie File\n"))
        assertTrue(txt.contains(".www.instagram.com\tTRUE\t/\tTRUE\t0\tsessionid\tabc123\n"))
        assertTrue(txt.contains(".www.instagram.com\tTRUE\t/\tTRUE\t0\tcsrftoken\txyz789\n"))
    }
}
