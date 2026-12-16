package com.wtv.canais

import com.wtv.canais.data.CatalogCache
import com.wtv.canais.data.ChannelQualityManager
import com.wtv.canais.data.DemoCatalog
import com.wtv.canais.data.M3uParser
import com.wtv.canais.model.LoadProgress
import com.wtv.canais.model.QualityTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class M3uParserTest {
    @Test
    fun parsesAndGroupsQualityVariantsIntoSingleChannel() {
        val sample = """
            #EXTM3U
            #EXTINF:-1 tvg-id="globo" tvg-chno="10" tvg-logo="https://img/1.png" group-title="Canais Abertos",Globo SP 4K
            https://stream.example.com/globo_4k.m3u8
            #EXTINF:-1 tvg-id="globo" tvg-chno="10" tvg-logo="https://img/1.png" group-title="Canais Abertos",Globo SP FHD
            https://stream.example.com/globo_fhd.m3u8
            #EXTINF:-1 tvg-id="globo" tvg-chno="10" tvg-logo="https://img/1.png" group-title="Canais Abertos",Globo SP HD
            https://stream.example.com/globo_hd.m3u8
            #EXTINF:-1 tvg-id="globo" tvg-chno="10" tvg-logo="https://img/1.png" group-title="Canais Abertos",Globo SP SD
            https://stream.example.com/globo_sd.m3u8
            #EXTINF:-1 tvg-logo="https://img/2.png" group-title="Filmes",Filme Teste
            https://stream.example.com/movie/filme.mp4
        """.trimIndent()

        val res = M3uParser.parse(sample)
        assertEquals(1, res.channels.size)
        val ch = res.channels[0]
        assertEquals(10, ch.number)
        assertEquals("Globo SP", ch.name)
        assertEquals("Canais Abertos", ch.categoryName)
        assertEquals(4, ch.qualities.size)
        assertEquals("https://stream.example.com/globo_4k.m3u8", ChannelQualityManager.selectOptionForTier(ch, QualityTier.Q4K).streamUrl)
        assertEquals("https://stream.example.com/globo_fhd.m3u8", ChannelQualityManager.selectOptionForTier(ch, QualityTier.FHD).streamUrl)
        assertEquals("https://stream.example.com/globo_hd.m3u8", ChannelQualityManager.selectOptionForTier(ch, QualityTier.HD).streamUrl)
        assertEquals("https://stream.example.com/globo_sd.m3u8", ChannelQualityManager.selectOptionForTier(ch, QualityTier.SD).streamUrl)
        assertEquals(1, res.vods.size)
        assertEquals("Filme Teste", res.vods[0].title)
    }

    @Test
    fun consolidatesBracketedAndCodecChannelVariants() {
        val sample = """
            #EXTM3U
            #EXTINF:-1 group-title="Esportes",SporTV 2 [FHD]
            https://stream.example.com/sportv2_fhd.m3u8
            #EXTINF:-1 group-title="Esportes",SporTV 2 HD H265
            https://stream.example.com/sportv2_hd.m3u8
            #EXTINF:-1 group-title="Esportes",SporTV 2 (SD)
            https://stream.example.com/sportv2_sd.m3u8
        """.trimIndent()

        val res = M3uParser.parse(sample)
        assertEquals(1, res.channels.size)
        assertEquals("SporTV 2", res.channels[0].name)
        assertEquals(4, res.channels[0].qualities.size)
        assertEquals("https://stream.example.com/sportv2_fhd.m3u8", ChannelQualityManager.selectOptionForTier(res.channels[0], QualityTier.FHD).streamUrl)
        assertEquals("https://stream.example.com/sportv2_hd.m3u8", ChannelQualityManager.selectOptionForTier(res.channels[0], QualityTier.HD).streamUrl)
        assertEquals("https://stream.example.com/sportv2_sd.m3u8", ChannelQualityManager.selectOptionForTier(res.channels[0], QualityTier.SD).streamUrl)
    }

    @Test
    fun demoCatalogIsPopulatedWithGroupedQualities() {
        assertTrue(DemoCatalog.channels.isNotEmpty())
        assertEquals("Globo SP", DemoCatalog.channels.first().name)
        assertEquals(4, DemoCatalog.channels.first().qualities.size)
        assertTrue(DemoCatalog.vods.isNotEmpty())
        assertTrue(DemoCatalog.sportGames.isNotEmpty())
        val epg = DemoCatalog.buildDynamicEpg(DemoCatalog.channels.first())
        assertEquals(6, epg.size)
    }

    @Test
    fun reportsProgressCountsAndCachesCatalogOnDisk() {
        val sample = """
            #EXTM3U
            #EXTINF:-1 group-title="Abertos",Globo SP HD
            https://stream.example.com/globo.m3u8
            #EXTINF:-1 group-title="Filmes",Filme Teste
            https://stream.example.com/movie/filme.mp4
            #EXTINF:-1 group-title="Séries",Serie Teste
            https://stream.example.com/series/serie.mp4
        """.trimIndent()

        var lastProgress: LoadProgress? = null
        val res = M3uParser.parse(sample) { lp -> lastProgress = lp }
        assertNotNull(lastProgress)
        assertEquals(1, lastProgress!!.channelsCount)
        assertEquals(1, lastProgress!!.moviesCount)
        assertEquals(1, lastProgress!!.seriesCount)

        val tempDir = Files.createTempDirectory("wtv_cache_test").toFile()
        try {
            CatalogCache.save(tempDir, "m3u:test", res.categories, res.channels, res.vods)
            val liveOnly = CatalogCache.loadLive(tempDir, "m3u:test")
            assertNotNull(liveOnly)
            assertEquals(1, liveOnly!!.channels.size)
            assertEquals(0, liveOnly.vods.size)

            val vodsOnly = CatalogCache.loadVods(tempDir, "m3u:test")
            assertEquals(2, vodsOnly.size)

            val loaded = CatalogCache.load(tempDir, "m3u:test")
            assertNotNull(loaded)
            assertEquals(1, loaded!!.channels.size)
            assertEquals(2, loaded.vods.size)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun emitsEarlyLiveSnapshotBeforeFinishingSeriesInM3uStream() {
        val sb = StringBuilder("#EXTM3U\n")
        for (i in 1..20) {
            sb.append("#EXTINF:-1 group-title=\"Canais\",Canal $i\n")
            sb.append("https://stream.example.com/live/$i.m3u8\n")
        }
        for (i in 1..5) {
            sb.append("#EXTINF:-1 group-title=\"Séries\",Serie Ep $i\n")
            sb.append("https://stream.example.com/series/ep$i.mp4\n")
        }

        var earlyChannels = -1
        var earlyVods = -1
        val finalRes = M3uParser.parseStream(
            reader = java.io.StringReader(sb.toString()),
            onLiveSnapshotReady = { snap ->
                earlyChannels = snap.channels.size
                earlyVods = snap.vods.size
            }
        )

        assertEquals(20, earlyChannels)
        assertEquals(1, earlyVods)
        assertEquals(20, finalRes.channels.size)
        assertEquals(5, finalRes.vods.size)
    }
}
