package com.wtv.canais.data

import android.content.Context
import com.wtv.canais.model.Category
import com.wtv.canais.model.Channel
import com.wtv.canais.model.EpgProgram
import com.wtv.canais.model.RealityCamera
import com.wtv.canais.model.SourceMode
import com.wtv.canais.model.SportGame
import com.wtv.canais.model.StandingRow
import com.wtv.canais.model.VodEpisode
import com.wtv.canais.model.VodItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

object DataRepository {
    private var appContext: Context? = null
    private val epgCache = ConcurrentHashMap<String, List<EpgProgram>>()
    private val vodDetailCache = ConcurrentHashMap<String, VodItem>()

    var categories: List<Category> = DemoCatalog.categories
        private set
    var channels: List<Channel> = DemoCatalog.channels
        private set
    var vods: List<VodItem> = DemoCatalog.vods
        private set
    var sportGames: List<SportGame> = DemoCatalog.sportGames
        private set
    var standings: Map<String, List<StandingRow>> = DemoCatalog.standings
        private set
    var realityCameras: List<RealityCamera> = DemoCatalog.realityCameras
        private set

    var lastLoadError: String? = null
        private set

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    suspend fun loadActiveSource(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            lastLoadError = null
            when (SessionStore.sourceMode) {
                SourceMode.DEMO -> loadDemo()
                SourceMode.M3U_URL -> {
                    val url = SessionStore.m3uUrl
                    if (url.isBlank()) throw IllegalStateException("URL M3U não configurada")
                    val text = XtreamClient.fetchText(url)
                    applyM3u(text)
                }
                SourceMode.M3U_TEXT -> {
                    val text = SessionStore.m3uText
                    if (text.isBlank()) throw IllegalStateException("Lista M3U vazia")
                    applyM3u(text)
                }
                SourceMode.XTREAM -> {
                    val srv = SessionStore.xtreamServer
                    val usr = SessionStore.xtreamUser
                    val pwd = SessionStore.xtreamPass
                    if (srv.isBlank() || usr.isBlank()) {
                        throw IllegalStateException("Dados Xtream incompletos")
                    }
                    val res = XtreamClient.loadCatalog(srv, usr, pwd)
                    if (res.channels.isEmpty() && res.vods.isEmpty()) {
                        throw IllegalStateException("Nenhum canal encontrado no servidor Xtream")
                    }
                    categories = res.categories
                    channels = res.channels
                    vods = if (res.vods.isNotEmpty()) res.vods else DemoCatalog.vods
                }
            }
        }.onFailure { err ->
            lastLoadError = err.message ?: "Erro ao carregar catálogo"
            if (channels.isEmpty()) loadDemo()
        }
    }

    private fun applyM3u(raw: String) {
        val parsed = M3uParser.parse(raw)
        if (parsed.channels.isEmpty() && parsed.vods.isEmpty()) {
            throw IllegalStateException("Lista M3U sem canais válidos")
        }
        categories = parsed.categories
        channels = parsed.channels
        vods = if (parsed.vods.isNotEmpty()) parsed.vods else DemoCatalog.vods
    }

    fun loadDemo() {
        categories = DemoCatalog.categories
        channels = DemoCatalog.channels
        vods = DemoCatalog.vods
        sportGames = DemoCatalog.sportGames
        standings = DemoCatalog.standings
        realityCameras = DemoCatalog.realityCameras
    }

    fun channelsForCategory(cat: Category, query: String): List<Channel> {
        val favs = SessionStore.getFavoriteChannelIds()
        val base = when {
            cat.isFavorites -> channels.filter { favs.contains(it.id) }
            cat.id == "all" -> channels.filter { !it.isAdult }
            else -> channels.filter { it.categoryId == cat.id || cat.id in it.extraCategoryIds }
        }
        val q = query.trim().lowercase()
        return if (q.isEmpty()) base else base.filter {
            it.name.lowercase().contains(q) || it.number.toString().contains(q) || it.categoryName.lowercase().contains(q)
        }
    }

    fun getCachedEpg(channelId: String): List<EpgProgram>? = epgCache[channelId]

    suspend fun getEpgForChannel(channel: Channel): List<EpgProgram> = withContext(Dispatchers.IO) {
        val cached = epgCache[channel.id]
        if (!cached.isNullOrEmpty()) return@withContext cached

        if (SessionStore.sourceMode == SourceMode.XTREAM && channel.id.startsWith("xt_")) {
            val remote = runCatching {
                XtreamClient.fetchShortEpg(
                    SessionStore.xtreamServer,
                    SessionStore.xtreamUser,
                    SessionStore.xtreamPass,
                    channel.id
                )
            }.getOrDefault(emptyList())
            if (remote.isNotEmpty()) {
                epgCache[channel.id] = remote
                return@withContext remote
            }
        }
        val demoEpg = DemoCatalog.buildDynamicEpg(channel)
        epgCache[channel.id] = demoEpg
        demoEpg
    }

    suspend fun getEnrichedVod(vod: VodItem): VodItem = withContext(Dispatchers.IO) {
        vodDetailCache[vod.id]?.let { return@withContext it }
        if (!vod.isSeries && SessionStore.sourceMode == SourceMode.XTREAM && vod.id.startsWith("xt_vod_")) {
            val enriched = runCatching {
                XtreamClient.fetchVodDetails(
                    SessionStore.xtreamServer,
                    SessionStore.xtreamUser,
                    SessionStore.xtreamPass,
                    vod
                )
            }.getOrNull()
            if (enriched != null) {
                vodDetailCache[vod.id] = enriched
                return@withContext enriched
            }
        }
        vod
    }

    suspend fun getSeasonsForSeries(vod: VodItem): Map<Int, List<VodEpisode>> = withContext(Dispatchers.IO) {
        if (vod.seasons.isNotEmpty()) return@withContext vod.seasons
        if (SessionStore.sourceMode == SourceMode.XTREAM && vod.id.startsWith("xt_ser_")) {
            return@withContext runCatching {
                XtreamClient.fetchSeriesEpisodes(
                    SessionStore.xtreamServer,
                    SessionStore.xtreamUser,
                    SessionStore.xtreamPass,
                    vod.id
                )
            }.getOrDefault(emptyMap())
        }
        emptyMap()
    }

    fun getMovies(): List<VodItem> = vods.filter { !it.isSeries }
    fun getSeries(): List<VodItem> = vods.filter { it.isSeries }
    fun getKidsItems(): List<VodItem> = vods.filter { it.isKids }
}
