package com.wtv.canais

import com.wtv.canais.data.DataRepository
import com.wtv.canais.data.M3uParser
import com.wtv.canais.data.XmltvParser
import com.wtv.canais.data.XtreamClient
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class XmltvAndEpgTest {
    @Test
    fun extractsM3uHeaderEpgUrls() {
        val m3u = """
            #EXTM3U url-tvg="https://epg.example.com/br.xml.gz,https://backup.example.com/epg.xml"
            #EXTINF:-1 tvg-id="GloboSP.br" group-title="Abertos",Globo SP
            https://stream.example.com/globo.m3u8
        """.trimIndent()

        val res = M3uParser.parse(m3u)
        assertEquals(2, res.epgUrls.size)
        assertEquals("https://epg.example.com/br.xml.gz", res.epgUrls[0])
        assertEquals("GloboSP.br", res.channels[0].epgId)
    }

    @Test
    fun parsesXmltvAndMatchesByIdOrDisplayName() {
        val xml = """
            <tv>
              <channel id="GloboSP.br">
                <display-name>Globo SP</display-name>
              </channel>
              <programme start="20261216140000 -0300" stop="20261216150000 -0300" channel="GloboSP.br">
                <title>Jornal Hoje</title>
                <desc>Noticiário nacional ao vivo.</desc>
              </programme>
              <programme start="20261216150000 -0300" stop="20261216163000 -0300" channel="GloboSP.br">
                <title>Sessão da Tarde</title>
                <desc>Filme de aventura.</desc>
              </programme>
            </tv>
        """.trimIndent()

        val index = XmltvParser.parse(xml)
        val byId = index.findForChannel("GloboSP.br", "Qualquer Nome")
        assertEquals(2, byId.size)
        assertEquals("Jornal Hoje", byId[0].title)
        assertEquals("Noticiário nacional ao vivo.", byId[0].description)

        val byName = index.findForChannel("m3u_1", "Globo SP")
        assertEquals(2, byName.size)
        assertEquals("Sessão da Tarde", byName[1].title)

        val byChannelIdPrefix = XmltvParser.parse(
            """
            <tv>
              <programme start="20261216140000 -0300" stop="20261216150000 -0300" channel="SporTV 2 HD">
                <title>Tá na Área</title>
              </programme>
            </tv>
            """.trimIndent()
        ).findForChannel("m3u_2", "SporTV 2")
        assertEquals(1, byChannelIdPrefix.size)
        assertEquals("Tá na Área", byChannelIdPrefix[0].title)
    }

    @Test
    fun decodesBothBase64AndPlainTextXtreamEpgListings() {
        val b64Title = Base64.getEncoder().encodeToString("Jornal Nacional".toByteArray(Charsets.UTF_8))
        val b64Desc = Base64.getEncoder().encodeToString("Principais notícias do dia.".toByteArray(Charsets.UTF_8))

        val arr = JSONArray().apply {
            put(JSONObject().apply {
                put("id", "1")
                put("title", b64Title)
                put("description", b64Desc)
                put("start_timestamp", "1765900000")
                put("stop_timestamp", "1765903600")
            })
            put(JSONObject().apply {
                put("id", "2")
                put("title", "Jornal da Globo")
                put("description", "Edição da madrugada")
                put("start", "2026-12-16 23:00:00")
                put("end", "2026-12-17 00:00:00")
            })
        }

        val parsed = XtreamClient.parseEpgListings(arr, "xt_10")
        assertEquals(2, parsed.size)
        assertTrue(parsed.any { it.title == "Jornal Nacional" && it.description == "Principais notícias do dia." })
        assertTrue(parsed.any { it.title == "Jornal da Globo" && it.description == "Edição da madrugada" })
    }

    @Test
    fun infersXtreamCredsAndStreamIdFromM3uUrls() {
        val creds = DataRepository.parseXtreamCredsFromM3uUrl(
            "http://painel.exemplo.com:8080/get.php?username=cliente123&password=segredo456&type=m3u_plus&output=ts"
        )
        assertNotNull(creds)
        assertEquals("http://painel.exemplo.com:8080", creds?.serverBase)
        assertEquals("cliente123", creds?.username)
        assertEquals("segredo456", creds?.password)

        assertEquals(
            "98765",
            DataRepository.extractXtreamStreamIdFromUrl("http://painel.exemplo.com:8080/live/cliente123/segredo456/98765.ts")
        )
        assertEquals(
            "1234",
            DataRepository.extractXtreamStreamIdFromUrl("http://painel.exemplo.com:8080/cliente123/segredo456/1234")
        )
        assertNull(DataRepository.parseXtreamCredsFromM3uUrl("https://cdn.exemplo.com/lista.m3u"))
    }
}
