package com.vdm.mobile.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TsSniffTest {

    @Test
    fun `isMpegTsBytes detects standard 5-packet MPEG-TS buffer`() {
        val buf = ByteArray(188 * 5 + 16)
        for (p in 0 until 5) buf[p * 188] = 0x47
        assertTrue(FfmpegArgs.isMpegTsBytes(buf))
    }

    @Test
    fun `isMpegTsBytes detects MPEG-TS disguised behind a 120-byte PNG prefix`() {
        val prefixLen = 120
        val buf = ByteArray(prefixLen + 188 * 5 + 16)
        // Fake PNG magic header
        val pngMagic = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        System.arraycopy(pngMagic, 0, buf, 0, pngMagic.size)
        // 5 consecutive MPEG-TS packets after disguised header
        for (p in 0 until 5) buf[prefixLen + p * 188] = 0x47
        assertTrue(FfmpegArgs.isMpegTsBytes(buf))
    }

    @Test
    fun `isMpegTsBytes rejects accidental 3-byte 0x47 coincidence`() {
        val buf = ByteArray(188 * 6)
        buf[10] = 0x47
        buf[10 + 188] = 0x47
        buf[10 + 188 * 2] = 0x47
        assertFalse(FfmpegArgs.isMpegTsBytes(buf))
    }

    @Test
    fun `isMpegTsBytes rejects valid ISO BMFF ftyp, styp, and Matroska EBML headers`() {
        val mp4 = ByteArray(2048)
        mp4[4] = 'f'.code.toByte()
        mp4[5] = 't'.code.toByte()
        mp4[6] = 'y'.code.toByte()
        mp4[7] = 'p'.code.toByte()
        for (p in 0 until 5) mp4[100 + p * 188] = 0x47
        assertFalse(FfmpegArgs.isMpegTsBytes(mp4))

        val fmp4 = ByteArray(2048)
        fmp4[4] = 's'.code.toByte()
        fmp4[5] = 't'.code.toByte()
        fmp4[6] = 'y'.code.toByte()
        fmp4[7] = 'p'.code.toByte()
        for (p in 0 until 5) fmp4[100 + p * 188] = 0x47
        assertFalse(FfmpegArgs.isMpegTsBytes(fmp4))

        val mkv = ByteArray(2048)
        mkv[0] = 0x1A
        mkv[1] = 0x45
        mkv[2] = 0xDF.toByte()
        mkv[3] = 0xA3.toByte()
        for (p in 0 until 5) mkv[100 + p * 188] = 0x47
        assertFalse(FfmpegArgs.isMpegTsBytes(mkv))
    }

    @Test
    fun `isMpegTsBytes rejects random non-TS data`() {
        val randomish = ByteArray(2048) { (it % 50).toByte() }
        assertFalse(FfmpegArgs.isMpegTsBytes(randomish))
    }
}
