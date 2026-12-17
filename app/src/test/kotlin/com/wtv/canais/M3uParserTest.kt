package com.wtv.canais

import com.wtv.canais.data.CatalogCache
import com.wtv.canais.data.ChannelQualityManager
import com.wtv.canais.data.DataRepository
import com.wtv.canais.data.DemoCatalog
import com.wtv.canais.data.M3uParser
import com.wtv.canais.model.LoadProgress
import com.wtv.canais.model.QualityTier
import com.wtv.canais.model.VodItem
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

    @Test
    fun selectsRecentReleaseMoviesExcludingSeriesAndAdult() {
        val sampleVods = listOf(
            VodItem("1", "Clássico Antigo", "1998", "Drama", "1h50", "7.0", "Sinopse", "p1", "b1", "u1", "c1", "Drama", isSeries = false),
            VodItem("2", "Série Nova", "2026", "Ação", "Série", "9.0", "Sinopse", "p2", "b2", "u2", "c2", "Lançamentos", isSeries = true),
            VodItem("3", "Filme Adulto", "2026", "Adulto", "1h30", "5.0", "Sinopse", "p3", "b3", "u3", "c3", "Adultos +18", isSeries = false),
            VodItem("4", "Estreia Cinema (2026)", "", "Ação", "2h05", "8.6", "Sinopse", "p4", "b4", "u4", "c4", "Filmes Lançamentos", isSeries = false),
            VodItem("5", "Novo Sucesso", "2025", "Suspense", "1h55", "8.1", "Sinopse", "p5", "b5", "u5", "c5", "Suspense", isSeries = false),
            VodItem("6", "Estreia Cinema (2026)", "2026", "Ação", "2h05", "8.6", "Sinopse", "p4", "b4", "u6", "c4", "Filmes Lançamentos", isSeries = false)
        )

        val picked = DataRepository.selectRecentReleaseMovies(sampleVods, limit = 5)
        assertEquals(3, picked.size)
        assertEquals("4", picked[0].id)
        assertEquals("5", picked[1].id)
        assertEquals("1", picked[2].id)
    }
}
