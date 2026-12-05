package com.vdm.mobile.engine

import com.vdm.mobile.data.JobStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ProgressParserTest {

    @Test
    fun `extractFirstUrl pulls clean URL from YouTube share text`() {
        val raw = "Harika bir video! https://youtu.be/dQw4w9WgXcQ?si=abc123. İzle mutlaka!"
        assertEquals("https://youtu.be/dQw4w9WgXcQ?si=abc123", ProgressParser.extractFirstUrl(raw))
    }

    @Test
    fun `extractFirstUrl returns null when no URL present`() {
        assertNull(ProgressParser.extractFirstUrl("sadece düz metin"))
        assertNull(ProgressParser.extractFirstUrl(null))
    }

    @Test
    fun `parseLine handles custom VDM progress template`() {
        val line = "VDM|5242880|10485760|NA|2097152.0|12"
        val parsed = ProgressParser.parseLine(line)
        assertNotNull(parsed)
        assertEquals(JobStatus.DOWNLOADING, parsed!!.status)
        assertEquals(0.5f, parsed.progress!!, 0.001f)
        assertEquals("2.0 MB/s", parsed.speedText)
        assertEquals("00:12", parsed.etaText)
        assertEquals(5242880L, parsed.downloadedBytes)
        assertEquals(10485760L, parsed.totalBytes)
    }

    @Test
    fun `parseLine handles NA fields gracefully using estimate fallback`() {
        val line = "VDM|2500|NA|10000|NA|NA"
        val parsed = ProgressParser.parseLine(line)
        assertNotNull(parsed)
        assertEquals(0.25f, parsed!!.progress!!, 0.001f)
        assertEquals("", parsed.speedText)
        assertEquals("", parsed.etaText)
    }

    @Test
    fun `parseLine parses aria2c progress line`() {
        val line = "[#1a2b3c 18MiB/100MiB(18%) CN:4 DL:4.5MiB ETA:18s]"
        val parsed = ProgressParser.parseLine(line)
        assertNotNull(parsed)
        assertEquals(JobStatus.DOWNLOADING, parsed!!.status)
        assertEquals(0.18f, parsed.progress!!, 0.001f)
        assertEquals("4.5MiB/s", parsed.speedText)
        assertEquals("18s", parsed.etaText)
    }

    @Test
    fun `parseLine detects FFmpeg merge phase as indeterminate`() {
        val parsed = ProgressParser.parseLine("[Merger] Merging formats into \"video.mp4\"")
        assertNotNull(parsed)
        assertEquals(JobStatus.MERGING, parsed!!.status)
        assertEquals(-1f, parsed.progress!!, 0.001f)
    }

    @Test
    fun `parseLine detects after_move final filepath inside workDir`() {
        val dir = "/data/user/0/com.vdm.mobile/no_backup/jobs/abc123"
        val path = "$dir/Test Video [xyz].mp4"
        val parsed = ProgressParser.parseLine(path, expectedWorkDir = dir)
        assertNotNull(parsed)
        assertEquals(path, parsed!!.finalFilePath)
    }

    @Test
    fun `sanitizeFileName strips forbidden filesystem characters`() {
        val safe = ProgressParser.sanitizeFileName("Video: Test / Part*1? <HD>")
        assertEquals("Video_ Test _ Part_1_ _HD_", safe)
    }

    @Test
    fun `formatDuration and formatBytes produce expected human text`() {
        assertEquals("1:02:05", ProgressParser.formatDuration(3725L))
        assertEquals("4:09", ProgressParser.formatDuration(249L))
        assertEquals("1.5 MB", ProgressParser.formatBytes((1.5 * 1024 * 1024).toLong()))
    }
}
