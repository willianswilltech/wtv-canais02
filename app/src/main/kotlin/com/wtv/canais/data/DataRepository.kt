package com.wtv.canais.data

import android.content.Context
import android.os.Handler
import android.os.Looper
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

object DataRepository {
    private var appContext: Context? = null
    private val epgCache = ConcurrentHashMap<String, List<EpgProgram>>()
    private val vodDetailCache = ConcurrentHashMap<String, VodItem>()
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val catalogListeners = CopyOnWriteArrayList<() -> Unit>()
    private val epgListeners = CopyOnWriteArrayList<() -> Unit>()
    private val epgPrefetchInFlight: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap())
    private val loadGeneration = AtomicLong(0L)

    @Volatile
    private var m3uEpgUrls: List<String> = emptyList()
    @Volatile
    private var xmltvIndex: XmltvIndex? = null
    @Volatile
    private var xmltvLoadedForKey: String = ""
    @Volatile
    var isVodLoadingInBackground: Boolean = false
        private set

    @Volatile
    var categories: List<Category> = DemoCatalog.categories
        private set
    @Volatile
    var channels: List<Channel> = DemoCatalog.channels
        private set
    @Volatile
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

    fun addCatalogListener(listener: () -> Unit) {
        catalogListeners.addIfAbsent(listener)
    }

    fun removeCatalogListener(listener: () -> Unit) {
        catalogListeners.remove(listener)
    }

    fun addEpgListener(listener: () -> Unit) {
        epgListeners.addIfAbsent(listener)
    }

    fun removeEpgListener(listener: () -> Unit) {
        epgListeners.remove(listener)
    }

    private fun dispatchListeners(listeners: CopyOnWriteArrayList<() -> Unit>) {
        if (listeners.isEmpty()) return
        try {
            Handler(Looper.getMainLooper()).post {
                listeners.forEach { runCatching { it() } }
            }
        } catch (_: Throwable) {
            listeners.forEach { runCatching { it() } }
        }
    }

    private fun notifyCatalogUpdated() = dispatchListeners(catalogListeners)

    private fun notifyEpgUpdated() = dispatchListeners(epgListeners)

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
        val key = currentSourceKey()
        val live = CatalogCache.loadLive(appContext?.cacheDir, key) ?: return@withContext false
        categories = live.categories
        channels = live.channels
        m3uEpgUrls = live.epgUrls
        if (live.vods.isNotEmpty()) {
            vods = live.vods
            isVodLoadingInBackground = false
        } else {
            vods = emptyList()
            isVodLoadingInBackground = true
            bgScope.launch {
                val cachedVods = CatalogCache.loadVods(appContext?.cacheDir, key)
                if (currentSourceKey() == key && cachedVods.isNotEmpty() && vods.isEmpty()) {
                    vods = cachedVods
                    isVodLoadingInBackground = false
                    notifyCatalogUpdated()
                }
            }
        }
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
            loadActiveSourceInternal(forceRefresh = true, preserveExistingVods = true, onProgress = null)
        }
    }

    suspend fun loadActiveSource(
        forceRefresh: Boolean = true,
        onProgress: ((LoadProgress) -> Unit)? = null
    ): Result<Unit> = loadActiveSourceInternal(forceRefresh, preserveExistingVods = false, onProgress = onProgress)

    private suspend fun loadActiveSourceInternal(
        forceRefresh: Boolean,
        preserveExistingVods: Boolean,
        onProgress: ((LoadProgress) -> Unit)?
    ): Result<Unit> = withContext(Dispatchers.IO) {
        lastLoadError = null
        if (!forceRefresh && tryLoadCacheForBoot(onProgress)) {
            return@withContext Result.success(Unit)
        }

        when (SessionStore.sourceMode) {
            SourceMode.DEMO -> {
                isVodLoadingInBackground = false
                loadDemo(onProgress)
                notifyCatalogUpdated()
                return@withContext Result.success(Unit)
            }
            SourceMode.M3U_TEXT -> {
                return@withContext runCatching {
                    val text = SessionStore.m3uText
                    if (text.isBlank()) throw IllegalStateException("Lista M3U vazia")
                    val parsed = M3uParser.parse(text, onProgress)
                    applyParsedM3u(parsed, onProgress)
                    isVodLoadingInBackground = false
                    CatalogCache.save(appContext?.cacheDir, currentSourceKey(), categories, channels, vods, m3uEpgUrls)
                    notifyCatalogUpdated()
                }.onFailure { err ->
                    lastLoadError = err.message ?: "Erro ao carregar catálogo"
                    if (channels.isEmpty()) loadDemo(onProgress)
                }
            }
            SourceMode.M3U_URL, SourceMode.XTREAM -> Unit
        }

        val gen = loadGeneration.incrementAndGet()
        val sourceKey = currentSourceKey()
        val entrySignal = CompletableDeferred<Result<Unit>>()

        bgScope.launch {
            var entryCompleted = false
            try {
                when (SessionStore.sourceMode) {
                    SourceMode.M3U_URL -> {
                        val url = SessionStore.m3uUrl
                        if (url.isBlank()) throw IllegalStateException("URL M3U não configurada")
                        val parsed = XtreamClient.fetchAndParseM3u(
                            url = url,
                            onProgress = onProgress,
                            onLiveSnapshotReady = { snap ->
                                if (loadGeneration.get() != gen) return@fetchAndParseM3u
                                if (snap.channels.isNotEmpty()) {
                                    categories = snap.categories
                                    channels = snap.channels
                                    if (!preserveExistingVods || snap.vods.isNotEmpty()) {
                                        vods = snap.vods
                                    }
                                    m3uEpgUrls = snap.epgUrls
                                    isVodLoadingInBackground = true
                                    xmltvIndex = null
                                    xmltvLoadedForKey = ""
                                    preloadXmltvInBackground()
                                    notifyCatalogUpdated()
                                    if (!entryCompleted) {
                                        entryCompleted = true
                                        entrySignal.complete(Result.success(Unit))
                                    }
                                }
                            },
                            onVodBatchUpdate = { snap ->
                                if (loadGeneration.get() != gen) return@fetchAndParseM3u
                                categories = snap.categories
                                channels = snap.channels
                                vods = snap.vods
                                m3uEpgUrls = snap.epgUrls
                                notifyCatalogUpdated()
                            }
                        )
                        if (loadGeneration.get() != gen) return@launch
                        applyParsedM3u(parsed, onProgress)
                        isVodLoadingInBackground = false
                        CatalogCache.save(appContext?.cacheDir, sourceKey, categories, channels, vods, m3uEpgUrls)
                        notifyCatalogUpdated()
                        if (!entryCompleted) {
                            entryCompleted = true
                            entrySignal.complete(Result.success(Unit))
                        }
                    }
                    SourceMode.XTREAM -> {
                        val srv = SessionStore.xtreamServer
                        val usr = SessionStore.xtreamUser
                        val pwd = SessionStore.xtreamPass
                        if (srv.isBlank() || usr.isBlank()) {
                            throw IllegalStateException("Dados Xtream incompletos")
                        }
                        val res = XtreamClient.loadCatalogProgressive(
                            server = srv,
                            user = usr,
                            pass = pwd,
                            onProgress = onProgress,
                            onLiveReady = { liveRes ->
                                if (loadGeneration.get() != gen) return@loadCatalogProgressive
                                if (liveRes.channels.isNotEmpty()) {
                                    categories = liveRes.categories
                                    channels = liveRes.channels
                                    if (!preserveExistingVods) {
                                        vods = emptyList()
                                    }
                                    isVodLoadingInBackground = true
                                    preloadXmltvInBackground()
                                    notifyCatalogUpdated()
                                    if (!entryCompleted) {
                                        entryCompleted = true
                                        entrySignal.complete(Result.success(Unit))
                                    }
                                }
                            },
                            onMoviesReady = { movies ->
                                if (loadGeneration.get() != gen) return@loadCatalogProgressive
                                if (movies.isNotEmpty() || !preserveExistingVods) {
                                    vods = movies
                                    notifyCatalogUpdated()
                                }
                            }
                        )
                        if (loadGeneration.get() != gen) return@launch
                        if (res.channels.isEmpty() && res.vods.isEmpty()) {
                            throw IllegalStateException("Nenhum canal encontrado no servidor Xtream")
                        }
                        categories = res.categories
                        channels = res.channels
                        vods = if (res.vods.isNotEmpty()) res.vods else DemoCatalog.vods
                        isVodLoadingInBackground = false
                        CatalogCache.save(appContext?.cacheDir, sourceKey, categories, channels, vods)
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
                        notifyCatalogUpdated()
                        if (!entryCompleted) {
                            entryCompleted = true
                            entrySignal.complete(Result.success(Unit))
                        }
                    }
                    else -> Unit
                }
            } catch (err: Throwable) {
                if (loadGeneration.get() == gen) {
                    isVodLoadingInBackground = false
                    lastLoadError = err.message ?: "Erro ao carregar catálogo"
                    if (channels.isEmpty()) loadDemo(onProgress)
                    notifyCatalogUpdated()
                    if (!entryCompleted) {
                        entryCompleted = true
                        entrySignal.complete(Result.failure(err))
                    }
                }
            }
        }

        entrySignal.await()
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

    private fun populateCacheFromXmltv(idx: XmltvIndex): Boolean {
        var added = false
        for (ch in channels) {
            if (epgCache[ch.id].isNullOrEmpty()) {
                val found = idx.findForChannel(ch.epgId, ch.name)
                if (found.isNotEmpty()) {
                    epgCache[ch.id] = found
                    added = true
                }
            }
        }
        return added
    }

    private fun preloadXmltvInBackground() {
        val key = currentSourceKey()
        val existingIdx = xmltvIndex
        if (xmltvLoadedForKey == key && existingIdx != null) {
            if (populateCacheFromXmltv(existingIdx)) notifyEpgUpdated()
            return
        }
        val urls = resolveXmltvUrls()
        if (urls.isEmpty()) return
        bgScope.launch {
            loadXmltvIndexIfNeeded(key, urls)
        }
    }

    @Synchronized
    private fun loadXmltvIndexIfNeeded(expectedKey: String, urls: List<String>): XmltvIndex? {
        val existingIdx = xmltvIndex
        if (xmltvLoadedForKey == expectedKey && existingIdx != null) {
            if (populateCacheFromXmltv(existingIdx)) notifyEpgUpdated()
            return existingIdx
        }
        for (url in urls) {
            val idx = runCatching { XtreamClient.fetchXmltv(url) }.getOrNull()
            if (idx != null && (idx.byChannelId.isNotEmpty() || idx.byDisplayName.isNotEmpty())) {
                xmltvIndex = idx
                xmltvLoadedForKey = expectedKey
                populateCacheFromXmltv(idx)
                notifyEpgUpdated()
                return idx
            }
        }
        return xmltvIndex
    }

    fun prefetchEpgForChannels(targetChannels: List<Channel>, maxFetch: Int = 250) {
        if (targetChannels.isEmpty()) return
        bgScope.launch {
            val idx = xmltvIndex
            if (idx != null && populateCacheFromXmltv(idx)) {
                notifyEpgUpdated()
            }
            val now = System.currentTimeMillis()
            val pending = targetChannels
                .asSequence()
                .filter { ch ->
                    val cached = epgCache[ch.id]
                    val hasFresh = cached != null && cached.any { it.endMs > now }
                    !hasFresh && epgPrefetchInFlight.add(ch.id)
                }
                .take(maxFetch)
                .toList()
            if (pending.isEmpty()) return@launch

            try {
                pending.chunked(6).forEach { chunk ->
                    var anyLoaded = false
                    coroutineScope {
                        chunk.map { ch ->
                            async {
                                val loaded = getEpgForChannel(ch)
                                if (loaded.isNotEmpty()) anyLoaded = true
                            }
                        }.awaitAll()
                    }
                    if (anyLoaded) notifyEpgUpdated()
                }
            } finally {
                pending.forEach { epgPrefetchInFlight.remove(it.id) }
            }
        }
    }

    suspend fun getEpgForChannel(channel: Channel): List<EpgProgram> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val cached = epgCache[channel.id]
        if (cached != null && cached.any { it.endMs > now }) return@withContext cached

        if (SessionStore.sourceMode == SourceMode.DEMO) {
            val demoEpg = DemoCatalog.buildDynamicEpg(channel)
            epgCache[channel.id] = demoEpg
            return@withContext demoEpg
        }

        val combined = mutableListOf<EpgProgram>()
        val existingIdx = xmltvIndex
        if (existingIdx != null && xmltvLoadedForKey == currentSourceKey()) {
            existingIdx.findForChannel(channel.epgId, channel.name).takeIf { it.isNotEmpty() }?.let {
                epgCache[channel.id] = it
                return@withContext it
            }
        }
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

    fun getRecentReleaseMovies(limit: Int = 10): List<VodItem> = selectRecentReleaseMovies(vods, limit)

    internal fun selectRecentReleaseMovies(items: List<VodItem>, limit: Int = 10): List<VodItem> {
        val yearRegex = Regex("""\b(20[0-3]\d|19[89]\d)\b""")
        fun isAdultVod(v: VodItem): Boolean {
            val c = v.categoryName
            return c.contains("adult", true) || c.contains("+18") || c.contains("xxx", true) || v.title.contains("+18")
        }
        fun extractYear(v: VodItem): Int {
            val direct = v.year.trim().take(4).toIntOrNull()
            if (direct != null && direct in 1950..2035) return direct
            val fromTitle = yearRegex.findAll(v.title).lastOrNull()?.value?.toIntOrNull()
            if (fromTitle != null) return fromTitle
            return yearRegex.findAll(v.categoryName).lastOrNull()?.value?.toIntOrNull() ?: 0
        }
        fun isLaunchCategory(v: VodItem): Boolean {
            val c = v.categoryName
            return c.contains("lançament", true) ||
                c.contains("lancament", true) ||
                c.contains("recém", true) ||
                c.contains("recem", true) ||
                c.contains("estreia", true) ||
                c.contains("novidad", true) ||
                c.contains("cinema", true) ||
                c.contains("2025") ||
                c.contains("2026")
        }
        val normalizedSeen = HashSet<String>()
        return items.asSequence()
            .filter { !it.isSeries && it.title.isNotBlank() && !isAdultVod(it) }
            .sortedWith(
                compareByDescending<VodItem> { if (isLaunchCategory(it)) 1 else 0 }
                    .thenByDescending { extractYear(it) }
                    .thenByDescending { if (it.backdropUrl.isNotBlank() || it.posterUrl.isNotBlank()) 1 else 0 }
            )
            .filter { v ->
                val norm = v.title.lowercase().replace(Regex("""[^a-z0-9]"""), "")
                norm.isNotBlank() && normalizedSeen.add(norm)
            }
            .take(limit)
            .toList()
    }
}
