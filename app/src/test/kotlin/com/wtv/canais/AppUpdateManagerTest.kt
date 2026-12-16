package com.wtv.canais

import com.wtv.canais.data.AppUpdateManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateManagerTest {
    @Test
    fun parsesVersionJsonAndResolvesRelativeApkUrl() {
        val json = """
            {
              "versionCode": 127,
              "versionName": "2.4.17",
              "apkUrl": "WTV-CANAIS-v2.4.17.apk",
              "notes": "Correções no player e novas qualidades.",
              "mandatory": false,
              "sha256": "abc123"
            }
        """.trimIndent()

        val info = AppUpdateManager.parseManifest(json, "https://cdn.example.com/wtv/version.json")
        assertNotNull(info)
        info!!
        assertEquals(127, info.versionCode)
        assertEquals("2.4.17", info.versionName)
        assertEquals("https://cdn.example.com/wtv/WTV-CANAIS-v2.4.17.apk", info.apkUrl)
        assertEquals("abc123", info.sha256)
        assertTrue(AppUpdateManager.isNewerVersion(info, 126, "2.4.16"))
        assertFalse(AppUpdateManager.isNewerVersion(info, 127, "2.4.17"))
    }

    @Test
    fun parsesGitHubReleasesLatestJson() {
        val ghJson = """
            {
              "tag_name": "v2.5.0",
              "body": "Novidades:\n- Qualidade adaptativa\nversionCode: 130",
              "assets": [
                {
                  "name": "WTV-CANAIS-v2.5.0.apk",
                  "browser_download_url": "https://github.com/user/wtv/releases/download/v2.5.0/WTV-CANAIS-v2.5.0.apk"
                }
              ]
            }
        """.trimIndent()

        val info = AppUpdateManager.parseManifest(ghJson, "https://api.github.com/repos/user/wtv/releases/latest")
        assertNotNull(info)
        info!!
        assertEquals(130, info.versionCode)
        assertEquals("2.5.0", info.versionName)
        assertEquals("https://github.com/user/wtv/releases/download/v2.5.0/WTV-CANAIS-v2.5.0.apk", info.apkUrl)
        assertTrue(AppUpdateManager.isNewerVersion(info, 126, "2.4.16"))
    }

    @Test
    fun parsesGitHubContentsApiBase64Manifest() {
        val inner = """{"versionCode":132,"versionName":"2.4.22","apkUrl":"https://raw.githubusercontent.com/willianswilltech/wtv-canais02/main/dist/update/WTV-CANAIS-v2.4.22.apk","notes":"Instant OTA"}"""
        val b64 = java.util.Base64.getEncoder().encodeToString(inner.toByteArray(Charsets.UTF_8))
        val wrapped = """{"name":"version.json","encoding":"base64","content":"$b64"}"""

        val info = AppUpdateManager.parseManifest(wrapped, "https://api.github.com/repos/willianswilltech/wtv-canais02/contents/dist/update/version.json?ref=main")
        assertNotNull(info)
        info!!
        assertEquals(132, info.versionCode)
        assertEquals("2.4.22", info.versionName)
        assertTrue(AppUpdateManager.isNewerVersion(info, 131, "2.4.21"))
    }
}
