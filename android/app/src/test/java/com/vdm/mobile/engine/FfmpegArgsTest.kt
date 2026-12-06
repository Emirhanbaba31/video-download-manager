package com.vdm.mobile.engine

import com.vdm.mobile.data.VideoContainer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FfmpegArgsTest {

    @Test
    fun `hlsInputArgs includes allowed_extensions and optional extension_picky`() {
        val withPicky = FfmpegArgs.hlsInputArgs(supportsExtensionPicky = true)
        assertTrue(withPicky.contains("-allowed_extensions ALL"))
        assertTrue(withPicky.contains("-extension_picky 0"))
        assertTrue(withPicky.contains("-reconnect 1"))
        assertTrue(withPicky.contains("-reconnect_streamed 1"))
        assertTrue(withPicky.contains("-rw_timeout 30000000"))
        assertTrue(withPicky.contains("+genpts+discardcorrupt"))

        val withoutPicky = FfmpegArgs.hlsInputArgs(supportsExtensionPicky = false)
        assertTrue(withoutPicky.contains("-allowed_extensions ALL"))
        assertFalse(withoutPicky.contains("-extension_picky"))
    }

    @Test
    fun `dashInputArgs omits HLS-only options`() {
        val dash = FfmpegArgs.dashInputArgs()
        assertFalse(dash.contains("allowed_extensions"))
        assertFalse(dash.contains("extension_picky"))
        assertTrue(dash.contains("-reconnect 1"))
        assertTrue(dash.contains("-rw_timeout 30000000"))
    }

    @Test
    fun `remuxArgs builds faststart mp4 and clean mkv commands`() {
        val mp4Args = FfmpegArgs.remuxArgs("/tmp/in.ts", "/tmp/out.mp4", VideoContainer.MP4, forceMpegts = true)
        assertTrue(mp4Args.contains("-f"))
        assertTrue(mp4Args.contains("mpegts"))
        assertTrue(mp4Args.contains("-dn"))
        assertTrue(mp4Args.contains("-sn"))
        assertTrue(mp4Args.contains("-movflags"))
        assertTrue(mp4Args.contains("+faststart"))

        val mkvArgs = FfmpegArgs.remuxArgs("/tmp/in.ts", "/tmp/out.mkv", VideoContainer.MKV, forceMpegts = false)
        assertFalse(mkvArgs.contains("mpegts"))
        assertFalse(mkvArgs.contains("-movflags"))
        assertEquals("/tmp/out.mkv", mkvArgs.last())
    }

    @Test
    fun `classifyFailure distinguishes ffmpeg 183, postprocess, aria2c, and permanent errors`() {
        assertEquals(
            FailureKind.INVALID_DATA,
            FfmpegArgs.classifyFailure("ERROR: ffmpeg exited with code 183")
        )
        assertEquals(
            FailureKind.POSTPROCESS,
            FfmpegArgs.classifyFailure("ERROR: Postprocessing: Conversion failed!")
        )
        assertEquals(
            FailureKind.ARIA2,
            FfmpegArgs.classifyFailure("ERROR: aria2c exited with code 1")
        )
        // Must NOT misclassify generic ffmpeg exit code as ARIA2
        assertNotEquals(
            FailureKind.ARIA2,
            FfmpegArgs.classifyFailure("ERROR: ffmpeg exited with code 1")
        )
        assertEquals(
            FailureKind.PERMANENT,
            FfmpegArgs.classifyFailure("ERROR: unable to download video data: HTTP Error 403: Forbidden")
        )
    }

    @Test
    fun `diagnosticTail preserves ffmpeg hls stderr details alongside yt-dlp error`() {
        val sample = """
            [download] Destination: Dexter S2E6.mp4
            [hls @ 0x7b4c00] Opening 'https://cdn.example/seg041.jpg' for reading
            [hls @ 0x7b4c00] 'seg041.jpg' is not in allowed_extensions
            Invalid data found when processing input
            ERROR: ffmpeg exited with code 183
        """.trimIndent()

        val tail = FfmpegArgs.diagnosticTail(sample, maxChars = 280)
        assertTrue(tail.contains("not in allowed_extensions"))
        assertTrue(tail.contains("Invalid data found"))
        assertTrue(tail.contains("exited with code 183"))
    }

    @Test
    fun `parseBinaryVersion extracts clean version numbers`() {
        assertEquals(
            "7.1.1",
            FfmpegArgs.parseBinaryVersion("ffmpeg version 7.1.1 Copyright (c) 2000-2025 the FFmpeg developers")
        )
        assertEquals(
            "1.37.0",
            FfmpegArgs.parseBinaryVersion("aria2 version 1.37.0")
        )
    }
}
