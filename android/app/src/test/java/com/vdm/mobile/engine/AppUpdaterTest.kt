package com.vdm.mobile.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {

    @Test
    fun `parseSemver and isNewer handle multi-digit versions, prefixes, and debug suffixes`() {
        assertEquals(listOf(1, 4, 0), AppUpdater.parseSemver("mobile-v1.4.0"))
        assertEquals(listOf(1, 3, 0), AppUpdater.parseSemver("1.3.0-debug"))
        assertNull(AppUpdater.parseSemver("v2.2"))
        assertNull(AppUpdater.parseSemver("not-a-version"))

        assertTrue(AppUpdater.isNewer(listOf(1, 10, 0), listOf(1, 9, 0)))
        assertFalse(AppUpdater.isNewer(listOf(1, 4, 0), listOf(1, 4, 0)))
        assertFalse(AppUpdater.isNewer(listOf(1, 3, 9), listOf(1, 4, 0)))
    }

    @Test
    fun `pickLatestMobileRelease skips desktop tags, drafts, and prereleases`() {
        val json = """
            [
              {
                "tag_name": "v2.2.0",
                "draft": false,
                "prerelease": false,
                "body": "Desktop release",
                "assets": [
                  {"name": "VDM-Setup-2.2.0.exe", "browser_download_url": "https://example.com/setup.exe", "size": 1000}
                ]
              },
              {
                "tag_name": "mobile-v1.6.0",
                "draft": true,
                "prerelease": false,
                "body": "Draft",
                "assets": [
                  {"name": "VDM-Mobile-1.6.0-arm64-v8a.apk", "browser_download_url": "https://example.com/160.apk", "size": 5000}
                ]
              },
              {
                "tag_name": "mobile-v1.5.0",
                "draft": false,
                "prerelease": true,
                "body": "Beta",
                "assets": [
                  {"name": "VDM-Mobile-1.5.0-arm64-v8a.apk", "browser_download_url": "https://example.com/150.apk", "size": 5000}
                ]
              },
              {
                "tag_name": "mobile-v1.4.0",
                "draft": false,
                "prerelease": false,
                "body": "Stable 1.4.0",
                "assets": [
                  {"name": "VDM-Mobile-1.4.0-arm64-v8a.apk", "browser_download_url": "https://example.com/140-arm64.apk", "size": 60000000},
                  {"name": "VDM-Mobile-1.4.0-universal.apk", "browser_download_url": "https://example.com/140-uni.apk", "size": 210000000},
                  {"name": "VDM-Mobile-1.4.0-SHA256SUMS.txt", "browser_download_url": "https://example.com/140-sha.txt", "size": 200}
                ]
              },
              {
                "tag_name": "mobile-v1.3.0",
                "draft": false,
                "prerelease": false,
                "body": "Old 1.3.0",
                "assets": [
                  {"name": "VDM-Mobile-1.3.0-arm64-v8a.apk", "browser_download_url": "https://example.com/130-arm64.apk", "size": 59000000}
                ]
              }
            ]
        """.trimIndent()

        val arm64Picked = AppUpdater.pickLatestMobileRelease(json, listOf("arm64-v8a", "armeabi-v7a"))
        assertNotNull(arm64Picked)
        assertEquals("mobile-v1.4.0", arm64Picked!!.tagName)
        assertEquals("1.4.0", arm64Picked.versionName)
        assertEquals("VDM-Mobile-1.4.0-arm64-v8a.apk", arm64Picked.apkAsset.name)
        assertEquals("VDM-Mobile-1.4.0-SHA256SUMS.txt", arm64Picked.sha256Asset?.name)

        val x86Picked = AppUpdater.pickLatestMobileRelease(json, listOf("x86_64", "armeabi-v7a"))
        assertNotNull(x86Picked)
        assertEquals("VDM-Mobile-1.4.0-universal.apk", x86Picked!!.apkAsset.name)
    }

    @Test
    fun `parseSha256ForFile supports double-space, binary-star, CRLF, and case insensitivity`() {
        val hashA = "26a5ebe6f720ba9bdc661590fa8b06d4a48bca4e93ba65c598fe7cdbd22442f2"
        val hashB = "6F4F943EDBFF3A4EA440578D47D4105E3FCBC83990A2FAD85C21A6F1B36D30A1"
        val text = "$hashA  VDM-Mobile-1.4.0-arm64-v8a.apk\r\n$hashB *VDM-Mobile-1.4.0-universal.apk\r\n"

        assertEquals(hashA, AppUpdater.parseSha256ForFile(text, "VDM-Mobile-1.4.0-arm64-v8a.apk"))
        assertEquals(hashB.lowercase(), AppUpdater.parseSha256ForFile(text, "VDM-Mobile-1.4.0-universal.apk"))
        assertNull(AppUpdater.parseSha256ForFile(text, "VDM-Mobile-1.4.0-missing.apk"))
    }
}
