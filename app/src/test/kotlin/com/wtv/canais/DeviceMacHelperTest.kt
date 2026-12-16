package com.wtv.canais

import com.wtv.canais.data.DeviceMacHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceMacHelperTest {
    @Test
    fun normalizesAndFormatsMacAddresses() {
        assertEquals("4e8a1fc3902b", DeviceMacHelper.normalizeMac("4E:8A:1F:C3:90:2B"))
        assertEquals("4e8a1fc3902b", DeviceMacHelper.normalizeMac("4e-8a-1f-c3-90-2b"))
        assertEquals("4E:8A:1F:C3:90:2B", DeviceMacHelper.formatMacColon("4e8a1fc3902b"))
    }

    @Test
    fun derivesDeterministicValidMacFromSeed() {
        val m1 = DeviceMacHelper.deriveMacFromSeed("device-123")
        val m2 = DeviceMacHelper.deriveMacFromSeed("device-123")
        assertEquals(m1, m2)
        assertTrue(Regex("""^([0-9A-F]{2}:){5}[0-9A-F]{2}$""").matches(m1))
    }

    @Test
    fun buildsLookupUrlAndParsesJsonOrRawM3u() {
        val url = DeviceMacHelper.buildMacLookupUrl(
            "https://raw.githubusercontent.com/willianswilltech/wtv-canais02/main/dist/mac/{MAC}.json",
            "4E:8A:1F:C3:90:2B"
        )
        assertEquals(
            "https://raw.githubusercontent.com/willianswilltech/wtv-canais02/main/dist/mac/4e8a1fc3902b.json",
            url
        )

        val jsonPayload = DeviceMacHelper.parseRemoteMacJson(
            """{"m3uUrl":"https://iptv.example.com/get.php?user=1","brandName":"Minha TV"}"""
        )
        assertNotNull(jsonPayload)
        assertEquals("https://iptv.example.com/get.php?user=1", jsonPayload!!.m3uUrl)
        assertEquals("Minha TV", jsonPayload.brandName)

        val rawM3uPayload = DeviceMacHelper.parseRemoteMacJson("#EXTM3U\n#EXTINF:-1,Globo\nhttps://x/1.m3u8")
        assertNotNull(rawM3uPayload)
        assertTrue(rawM3uPayload!!.m3uText.startsWith("#EXTM3U"))

        assertNull(DeviceMacHelper.parseRemoteMacJson("{}"))
    }
}
