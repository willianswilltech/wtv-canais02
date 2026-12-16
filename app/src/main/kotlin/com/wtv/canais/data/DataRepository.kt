package com.wtv.canais.data

import android.content.Context
import com.wtv.canais.model.Category
import com.wtv.canais.model.Channel
import com.wtv.canais.model.EpgProgram
import com.wtv.canais.model.LoadProgress
import com.wtv.canais.model.RealityCamera
import com.wtv.canais.model.SourceMode
import com.wtv.canais.model.SportGame
import com.wtv.canais.model.StandingRow
import com.wtv.canais.model.VodEpisode
import com.wtv.canais.model.VodItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

object DataRepository {
    private var appContext: Context? = null
    private val epgCache = ConcurrentHashMap<String, List<EpgProgram>>()
    private val vodDetailCache = ConcurrentHashMap<String, VodItem>()
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var m3uEpgUrls: List<String> = emptyList()
    @Volatile
    private var xmltvIndex: XmltvIndex? = null
    @Volatile
    private var xmltvLoadedForKey: String = ""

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

    fun currentSourceKey(): String = when (SessionStore.sourceMode) {
        SourceMode.DEMO -> "demo"
        SourceMode.M3U_URL -> "m3u:${SessionStore.m3uUrl}"
        SourceMode.M3U_TEXT -> "m3utext:${SessionStore.m3uText.hashCode()}"
        SourceMode.XTREAM -> "xt:${SessionStore.xtreamServer}|${SessionStore.xtreamUser}"
    }

    suspend fun tryLoadCacheForBoot(onProgress: ((LoadProgress) -> Unit)? = null): Boolean = withContext(Dispatchers.IO) {
        if (SessionStore.sourceMode == SourceMode.DEMO) {
            loadDemo(onProgress)
            return@withContext true
        }
        val cached = CatalogCache.load(appContext?.cacheDir, currentSourceKey()) ?: return@withContext false
        categories = cached.categories
        channels = cached.channels
        vods = cached.vods
        m3uEpgUrls = cached.epgUrls
        preloadXmltvInBackground()
        onProgress?.invoke(
            LoadProgress(
                stage = "Catálogo carregado rapidamente!",
                percent = 100,
                channelsCount = channels.size,
                moviesCount = vods.count { !it.isSeries },
                seriesCount = vods.count { it.isSeries }
            )
        )
        true
    }

    fun refreshInBackground() {
        bgScope.launch {
            loadActiveSource(forceRefresh = true)
        }
    }

    suspend fun loadActiveSource(
        forceRefresh: Boolean = true,
        onProgress: ((LoadProgress) -> Unit)? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            lastLoadError = null
            if (!forceRefresh && tryLoadCacheForBoot(onProgress)) {
                return@runCatching
            }
            when (SessionStore.sourceMode) {
                SourceMode.DEMO -> loadDemo(onProgress)
                SourceMode.M3U_URL -> {
                    val url = SessionStore.m3uUrl
                    if (url.isBlank()) throw IllegalStateException("URL M3U não configurada")
                    val parsed = XtreamClient.fetchAndParseM3u(url, onProgress)
                    applyParsedM3u(parsed, onProgress)
                    CatalogCache.save(appContext?.cacheDir, currentSourceKey(), categories, channels, vods, m3uEpgUrls)
                }
                SourceMode.M3U_TEXT -> {
                    val text = SessionStore.m3uText
                    if (text.isBlank()) throw IllegalStateException("Lista M3U vazia")
                    val parsed = M3uParser.parse(text, onProgress)
                    applyParsedM3u(parsed, onProgress)
                    CatalogCache.save(appContext?.cacheDir, currentSourceKey(), categories, channels, vods, m3uEpgUrls)
                }
                SourceMode.XTREAM -> {
                    val srv = SessionStore.xtreamServer
                    val usr = SessionStore.xtreamUser
                    val pwd = SessionStore.xtreamPass
                    if (srv.isBlank() || usr.isBlank()) {
                        throw IllegalStateException("Dados Xtream incompletos")
                    }
                    val res = XtreamClient.loadCatalog(srv, usr, pwd, onProgress)
                    if (res.channels.isEmpty() && res.vods.isEmpty()) {
                        throw IllegalStateException("Nenhum canal encontrado no servidor Xtream")
                    }
                    categories = res.categories
                    channels = res.channels
                    vods = if (res.vods.isNotEmpty()) res.vods else DemoCatalog.vods
                    CatalogCache.save(appContext?.cacheDir, currentSourceKey(), categories, channels, vods)
                    preloadXmltvInBackground()
                    onProgress?.invoke(
                        LoadProgress(
                            stage = "Catálogo pronto!",
                            percent = 100,
                            channelsCount = channels.size,
                            moviesCount = vods.count { !it.isSeries },
                            seriesCount = vods.count { it.isSeries }
                        )
                    )
                }
            }
        }.onFailure { err ->
            lastLoadError = err.message ?: "Erro ao carregar catálogo"
            if (channels.isEmpty()) loadDemo(onProgress)
        }
    }

    private fun applyParsedM3u(parsed: M3uParseResult, onProgress: ((LoadProgress) -> Unit)? = null) {
        if (parsed.channels.isEmpty() && parsed.vods.isEmpty()) {
            throw IllegalStateException("Lista M3U sem canais válidos")
        }
        categories = parsed.categories
        channels = parsed.channels
        vods = if (parsed.vods.isNotEmpty()) parsed.vods else DemoCatalog.vods
        m3uEpgUrls = parsed.epgUrls
        xmltvIndex = null
        xmltvLoadedForKey = ""
        preloadXmltvInBackground()
        onProgress?.invoke(
            LoadProgress(
                stage = "Catálogo pronto!",
                percent = 100,
                channelsCount = channels.size,
                moviesCount = vods.count { !it.isSeries },
                seriesCount = vods.count { it.isSeries }
            )
        )
    }

    fun loadDemo(onProgress: ((LoadProgress) -> Unit)? = null) {
        categories = DemoCatalog.categories
        channels = DemoCatalog.channels
        vods = DemoCatalog.vods
        sportGames = DemoCatalog.sportGames
        standings = DemoCatalog.standings
        realityCameras = DemoCatalog.realityCameras
        onProgress?.invoke(
            LoadProgress(
                stage = "Catálogo pronto!",
                percent = 100,
                channelsCount = channels.size,
                moviesCount = vods.count { !it.isSeries },
                seriesCount = vods.count { it.isSeries }
            )
        )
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

    internal data class XtreamCreds(val serverBase: String, val username: String, val password: String)

    internal fun parseXtreamCredsFromM3uUrl(m3uUrl: String): XtreamCreds? {
        val trimmed = m3uUrl.trim()
        if (trimmed.isBlank()) return null
        val uri = runCatching { java.net.URI(trimmed) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        val authority = uri.rawAuthority ?: return null
        val serverBase = "$scheme://$authority"

        val query = uri.rawQuery.orEmpty()
        if (query.isNotBlank()) {
            val params = query.split("&").mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx > 0) {
                    val k = part.substring(0, idx).lowercase()
                    val v = runCatching {
                        java.net.URLDecoder.decode(part.substring(idx + 1), "UTF-8")
                    }.getOrDefault(part.substring(idx + 1))
                    k to v
                } else null
            }.toMap()
            val u = params["username"]?.trim().orEmpty()
            val p = params["password"]?.trim().orEmpty()
            if (u.isNotBlank() && p.isNotBlank()) {
                return XtreamCreds(serverBase, u, p)
            }
        }

        val segments = uri.rawPath.orEmpty().trim('/').split('/').filter { it.isNotBlank() }
        if (segments.size >= 3 && segments[0].equals("live", ignoreCase = true)) {
            return XtreamCreds(serverBase, segments[1], segments[2])
        }
        return null
    }

    internal fun extractXtreamStreamIdFromUrl(streamUrl: String): String? {
        val trimmed = streamUrl.trim()
        if (trimmed.isBlank()) return null
        val uri = runCatching { java.net.URI(trimmed) }.getOrNull() ?: return null
        val path = uri.rawPath.orEmpty().trimEnd('/')
        val match = Regex("""/(\d+)(?:\.[a-zA-Z0-9]+)?$""").find(path) ?: return null
        return match.groupValues[1]
    }

    private fun resolveXmltvUrls(): List<String> {
        val urls = mutableListOf<String>()
        when (SessionStore.sourceMode) {
            SourceMode.XTREAM -> {
                val base = SessionStore.xtreamServer.trimEnd('/')
                if (base.isNotBlank() && SessionStore.xtreamUser.isNotBlank()) {
                    urls.add("$base/xmltv.php?username=${SessionStore.xtreamUser}&password=${SessionStore.xtreamPass}")
                }
            }
            SourceMode.M3U_URL -> {
                urls.addAll(m3uEpgUrls)
                parseXtreamCredsFromM3uUrl(SessionStore.m3uUrl)?.let { creds ->
                    urls.add("${creds.serverBase}/xmltv.php?username=${creds.username}&password=${creds.password}")
                }
            }
            SourceMode.M3U_TEXT -> urls.addAll(m3uEpgUrls)
            SourceMode.DEMO -> Unit
        }
        return urls.filter { it.isNotBlank() }.distinct()
    }

    private fun preloadXmltvInBackground() {
        val key = currentSourceKey()
        if (xmltvLoadedForKey == key && xmltvIndex != null) return
        val urls = resolveXmltvUrls()
        if (urls.isEmpty()) return
        bgScope.launch {
            loadXmltvIndexIfNeeded(key, urls)
        }
    }

    @Synchronized
    private fun loadXmltvIndexIfNeeded(expectedKey: String, urls: List<String>): XmltvIndex? {
        if (xmltvLoadedForKey == expectedKey && xmltvIndex != null) return xmltvIndex
        for (url in urls) {
            val idx = runCatching { XtreamClient.fetchXmltv(url) }.getOrNull()
            if (idx != null && (idx.byChannelId.isNotEmpty() || idx.byDisplayName.isNotEmpty())) {
                xmltvIndex = idx
                xmltvLoadedForKey = expectedKey
                return idx
            }
        }
        xmltvLoadedForKey = expectedKey
        return xmltvIndex
    }

    suspend fun getEpgForChannel(channel: Channel): List<EpgProgram> = withContext(Dispatchers.IO) {
        val cached = epgCache[channel.id]
        if (cached != null) return@withContext cached

        if (SessionStore.sourceMode == SourceMode.DEMO) {
            val demoEpg = DemoCatalog.buildDynamicEpg(channel)
            epgCache[channel.id] = demoEpg
            return@withContext demoEpg
        }

        val combined = mutableListOf<EpgProgram>()
        val xtCreds: Triple<String, String, String>?
        val candidateIds: List<String>

        if (SessionStore.sourceMode == SourceMode.XTREAM && channel.id.startsWith("xt_")) {
            xtCreds = Triple(SessionStore.xtreamServer, SessionStore.xtreamUser, SessionStore.xtreamPass)
            candidateIds = (listOf(channel.id) + channel.extraStreamIds.toList()).distinct()
        } else if (SessionStore.sourceMode == SourceMode.M3U_URL) {
            val inferred = parseXtreamCredsFromM3uUrl(SessionStore.m3uUrl)
            if (inferred != null) {
                xtCreds = Triple(inferred.serverBase, inferred.username, inferred.password)
                candidateIds = (listOf(channel.streamUrl) + channel.qualities.map { it.streamUrl })
                    .mapNotNull { extractXtreamStreamIdFromUrl(it) }
                    .distinct()
            } else {
                xtCreds = null
                candidateIds = emptyList()
            }
        } else {
            xtCreds = null
            candidateIds = emptyList()
        }

        if (xtCreds != null && candidateIds.isNotEmpty()) {
            val (srv, usr, pwd) = xtCreds
            for (sid in candidateIds) {
                val table = runCatching {
                    XtreamClient.fetchSimpleDataTable(srv, usr, pwd, sid)
                }.getOrDefault(emptyList())
                if (table.isNotEmpty()) {
                    combined.addAll(table)
                    break
                }
                val shortList = runCatching {
                    XtreamClient.fetchShortEpg(srv, usr, pwd, sid)
                }.getOrDefault(emptyList())
                if (shortList.isNotEmpty()) {
                    combined.addAll(shortList)
                    break
                }
            }
        }

        if (combined.isEmpty()) {
            val xmlUrls = resolveXmltvUrls()
            if (xmlUrls.isNotEmpty()) {
                val idx = loadXmltvIndexIfNeeded(currentSourceKey(), xmlUrls)
                idx?.findForChannel(channel.epgId, channel.name)?.let { combined.addAll(it) }
            }
        }

        val normalized = combined
            .distinctBy { "${it.startMs}|${it.title}" }
            .sortedBy { it.startMs }
        if (normalized.isNotEmpty()) {
            epgCache[channel.id] = normalized
        }
        normalized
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
