package com.wtv.canais.data

import android.util.Base64
import com.wtv.canais.model.Category
import com.wtv.canais.model.Channel
import com.wtv.canais.model.EpgProgram
import com.wtv.canais.model.LoadProgress
import com.wtv.canais.model.VodEpisode
import com.wtv.canais.model.VodItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPInputStream

data class XtreamCatalogResult(
    val categories: List<Category>,
    val channels: List<Channel>,
    val vods: List<VodItem>
)

object XtreamClient {
    val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val longHttp = http.newBuilder()
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private fun getString(url: String): String {
        val req = Request.Builder().url(url).header("User-Agent", "WTVCanais/2.4.15").build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            return resp.body?.string() ?: ""
        }
    }

    fun fetchText(url: String): String = getString(url)

    fun fetchAndParseM3u(
        url: String,
        onProgress: ((LoadProgress) -> Unit)? = null,
        onLiveSnapshotReady: ((M3uParseResult) -> Unit)? = null,
        onVodBatchUpdate: ((M3uParseResult) -> Unit)? = null
    ): M3uParseResult {
        onProgress?.invoke(LoadProgress("Baixando lista M3U…", 20, 0, 0, 0))
        val req = Request.Builder().url(url).header("User-Agent", "WTVCanais/2.4.27").build()
        longHttp.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            val body = resp.body ?: throw IllegalStateException("Lista M3U vazia")
            return body.charStream().use { reader ->
                M3uParser.parseStream(reader, onProgress, onLiveSnapshotReady, onVodBatchUpdate)
            }
        }
    }

    suspend fun loadCatalog(
        server: String,
        user: String,
        pass: String,
        onProgress: ((LoadProgress) -> Unit)? = null
    ): XtreamCatalogResult = loadCatalogProgressive(
        server = server,
        user = user,
        pass = pass,
        onProgress = onProgress,
        onLiveReady = {},
        onMoviesReady = {}
    )

    suspend fun loadCatalogProgressive(
        server: String,
        user: String,
        pass: String,
        onProgress: ((LoadProgress) -> Unit)? = null,
        onLiveReady: (XtreamCatalogResult) -> Unit = {},
        onMoviesReady: (List<VodItem>) -> Unit = {}
    ): XtreamCatalogResult = coroutineScope {
        val base = server.trimEnd('/')
        val auth = "$base/player_api.php?username=$user&password=$pass"
        onProgress?.invoke(LoadProgress("Conectando ao servidor…", 15, 0, 0, 0))
        val authJson = JSONObject(getString(auth))
        val userInfo = authJson.optJSONObject("user_info")
        if (userInfo != null && userInfo.optInt("auth", 1) == 0) {
            throw IllegalStateException("Usuário ou senha inválidos")
        }

        val chCount = AtomicInteger(0)
        val movCount = AtomicInteger(0)
        val serCount = AtomicInteger(0)
        fun notifyProgress(stage: String, pct: Int) {
            onProgress?.invoke(LoadProgress(stage, pct, chCount.get(), movCount.get(), serCount.get()))
        }
        notifyProgress("Baixando canais ao vivo (filmes e séries em segundo plano)…", 30)

        val liveCatDef = async(Dispatchers.IO) { fetchCategoryMap("$auth&action=get_live_categories") }
        val liveStreamsDef = async(Dispatchers.IO) {
            runCatching { JSONArray(getString("$auth&action=get_live_streams")) }.getOrNull() ?: JSONArray()
        }
        val vodCatDef = async(Dispatchers.IO) { fetchCategoryMap("$auth&action=get_vod_categories") }
        val vodStreamsDef = async(Dispatchers.IO) {
            runCatching { JSONArray(getString("$auth&action=get_vod_streams")) }.getOrNull() ?: JSONArray()
        }
        val seriesCatDef = async(Dispatchers.IO) { fetchCategoryMap("$auth&action=get_series_categories") }
        val seriesDef = async(Dispatchers.IO) {
            runCatching { JSONArray(getString("$auth&action=get_series")) }.getOrNull() ?: JSONArray()
        }

        val liveCatMap = liveCatDef.await()
        val liveArr = liveStreamsDef.await()
        val (categories, consolidated) = parseLiveChannels(liveCatMap, liveArr, base, user, pass) { n ->
            chCount.set(n)
            notifyProgress("Carregando canais…", 65)
        }
        chCount.set(consolidated.size)
        notifyProgress("Canais prontos · carregando filmes e séries em segundo plano…", 100)
        onLiveReady(XtreamCatalogResult(categories, consolidated, emptyList()))

        val vodCatMap = vodCatDef.await()
        val vodArr = vodStreamsDef.await()
        val moviesList = parseMovies(vodCatMap, vodArr, base, user, pass) { n ->
            movCount.set(n)
            notifyProgress("Carregando filmes…", 85)
        }
        movCount.set(moviesList.size)
        if (moviesList.isNotEmpty()) onMoviesReady(moviesList)

        val seriesCatMap = seriesCatDef.await()
        val seriesArr = seriesDef.await()
        val seriesList = parseSeries(seriesCatMap, seriesArr) { n ->
            serCount.set(n)
            notifyProgress("Carregando séries…", 95)
        }
        serCount.set(seriesList.size)
        val allVods = moviesList + seriesList
        notifyProgress("Catálogo pronto!", 100)

        XtreamCatalogResult(categories, consolidated, allVods)
    }

    private fun fetchCategoryMap(url: String): Map<String, String> {
        val map = linkedMapOf<String, String>()
        runCatching {
            val arr = JSONArray(getString(url))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                map[o.optString("category_id")] = o.optString("category_name")
            }
        }
        return map
    }

    private fun parseLiveChannels(
        liveCatMap: Map<String, String>,
        liveArr: JSONArray,
        base: String,
        user: String,
        pass: String,
        onBatch: (Int) -> Unit
    ): Pair<List<Category>, List<Channel>> {
        val channels = ArrayList<Channel>(liveArr.length())
        for (i in 0 until liveArr.length()) {
            val o = liveArr.getJSONObject(i)
            val sid = o.optString("stream_id")
            val catId = o.optString("category_id", "0")
            val catName = liveCatMap[catId] ?: "Geral"
            val name = o.optString("name", "Canal ${i + 1}")
            val isAdult = o.optInt("is_adult", 0) == 1 || catName.contains("adult", true) || catName.contains("+18")
            channels.add(
                Channel(
                    id = "xt_$sid",
                    number = o.optInt("num", i + 1),
                    name = name,
                    logoUrl = optCleanString(o, "stream_icon"),
                    categoryId = "xt_cat_$catId",
                    categoryName = catName,
                    streamUrl = "$base/live/$user/$pass/$sid.m3u8",
                    backupUrls = listOf("TS Direct" to "$base/live/$user/$pass/$sid.ts"),
                    epgId = optCleanString(o, "epg_channel_id").ifBlank { sid },
                    isAdult = isAdult,
                    currentShow = "",
                    nextShow = ""
                )
            )
            if ((i + 1) % 250 == 0) onBatch(i + 1)
        }
        val consolidated = ChannelQualityManager.consolidateChannels(channels)
        val categories = buildList {
            add(Category("fav", "★ FAVORITOS", isFavorites = true))
            add(Category("all", "Todos"))
            liveCatMap.forEach { (id, name) ->
                add(Category("xt_cat_$id", name, isAdult = name.contains("adult", true) || name.contains("+18")))
            }
        }
        return categories to consolidated
    }

    private fun parseMovies(
        vodCatMap: Map<String, String>,
        vodArr: JSONArray,
        base: String,
        user: String,
        pass: String,
        onBatch: (Int) -> Unit
    ): List<VodItem> {
        val vodLimit = minOf(vodArr.length(), 1500)
        val moviesList = ArrayList<VodItem>(vodLimit)
        for (i in 0 until vodLimit) {
            val o = vodArr.getJSONObject(i)
            val sid = o.optString("stream_id")
            val ext = o.optString("container_extension", "mp4").ifBlank { "mp4" }
            val catId = o.optString("category_id", "0")
            val catName = vodCatMap[catId] ?: "Filmes"
            val plot = o.optString("plot").ifBlank { o.optString("description") }
                .ifBlank { "Disponível no catálogo sob demanda." }
            val year = o.optString("releaseDate").ifBlank { o.optString("year") }.take(4)
            moviesList.add(
                VodItem(
                    id = "xt_vod_$sid",
                    title = o.optString("name"),
                    year = year,
                    genre = o.optString("genre", catName).ifBlank { catName },
                    duration = o.optString("duration", "Filme").ifBlank { "Filme" },
                    rating = o.optString("rating", "8.0"),
                    synopsis = plot,
                    posterUrl = o.optString("stream_icon"),
                    backdropUrl = o.optString("stream_icon"),
                    streamUrl = "$base/movie/$user/$pass/$sid.$ext",
                    categoryId = "xt_vod_cat_$catId",
                    categoryName = catName,
                    isSeries = false,
                    isKids = catName.contains("kids", true) || catName.contains("infantil", true)
                )
            )
            if ((i + 1) % 250 == 0) onBatch(i + 1)
        }
        return moviesList
    }

    private fun parseSeries(
        seriesCatMap: Map<String, String>,
        seriesArr: JSONArray,
        onBatch: (Int) -> Unit
    ): List<VodItem> {
        val seriesLimit = minOf(seriesArr.length(), 800)
        val seriesList = ArrayList<VodItem>(seriesLimit)
        for (i in 0 until seriesLimit) {
            val o = seriesArr.getJSONObject(i)
            val sid = o.optString("series_id")
            val catId = o.optString("category_id", "0")
            val catName = seriesCatMap[catId] ?: "Séries"
            seriesList.add(
                VodItem(
                    id = "xt_ser_$sid",
                    title = o.optString("name"),
                    year = o.optString("releaseDate").take(4),
                    genre = o.optString("genre", catName),
                    duration = "Série",
                    rating = o.optString("rating", "8.5"),
                    synopsis = o.optString("plot", "Série disponível no catálogo."),
                    posterUrl = o.optString("cover"),
                    backdropUrl = o.optJSONArray("backdrop_path")?.optString(0) ?: o.optString("cover"),
                    streamUrl = "",
                    categoryId = "xt_ser_cat_$catId",
                    categoryName = catName,
                    isSeries = true,
                    isKids = catName.contains("kids", true) || catName.contains("infantil", true)
                )
            )
            if ((i + 1) % 200 == 0) onBatch(i + 1)
        }
        return seriesList
    }

    fun fetchSeriesEpisodes(server: String, user: String, pass: String, seriesId: String): Map<Int, List<VodEpisode>> {
        val rawId = seriesId.removePrefix("xt_ser_")
        val base = server.trimEnd('/')
        val json = JSONObject(getString("$base/player_api.php?username=$user&password=$pass&action=get_series_info&series_id=$rawId"))
        val episodesObj = json.optJSONObject("episodes") ?: return emptyMap()
        val out = sortedMapOf<Int, MutableList<VodEpisode>>()
        val keys = episodesObj.keys()
        while (keys.hasNext()) {
            val sKey = keys.next()
            val sNum = sKey.toIntOrNull() ?: 1
            val arr = episodesObj.optJSONArray(sKey) ?: continue
            val list = out.getOrPut(sNum) { mutableListOf() }
            for (i in 0 until arr.length()) {
                val e = arr.getJSONObject(i)
                val epId = e.optString("id")
                val ext = e.optString("container_extension", "mp4").ifBlank { "mp4" }
                val info = e.optJSONObject("info")
                list.add(
                    VodEpisode(
                        id = "xt_ep_$epId",
                        season = sNum,
                        episodeNumber = e.optInt("episode_num", i + 1),
                        title = e.optString("title", "Episódio ${i + 1}"),
                        durationMin = info?.optInt("duration_secs", 2700)?.div(60) ?: 45,
                        streamUrl = "$base/series/$user/$pass/$epId.$ext",
                        thumbUrl = info?.optString("movie_image") ?: "",
                        synopsis = info?.optString("plot") ?: ""
                    )
                )
            }
        }
        return out
    }

    fun fetchShortEpg(server: String, user: String, pass: String, streamId: String): List<EpgProgram> {
        val rawId = streamId.removePrefix("xt_")
        val base = server.trimEnd('/')
        val json = JSONObject(getString("$base/player_api.php?username=$user&password=$pass&action=get_short_epg&stream_id=$rawId&limit=24"))
        return parseEpgListings(json.optJSONArray("epg_listings"), streamId)
    }

    fun fetchSimpleDataTable(server: String, user: String, pass: String, streamId: String): List<EpgProgram> {
        val rawId = streamId.removePrefix("xt_")
        val base = server.trimEnd('/')
        val json = JSONObject(getString("$base/player_api.php?username=$user&password=$pass&action=get_simple_data_table&stream_id=$rawId"))
        return parseEpgListings(json.optJSONArray("epg_listings"), streamId)
    }

    fun fetchXmltv(xmlUrl: String): XmltvIndex {
        val req = Request.Builder().url(xmlUrl).header("User-Agent", "WTVCanais/2.4.27").build()
        longHttp.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            val body = resp.body ?: return XmltvIndex(emptyMap(), emptyMap())
            val now = System.currentTimeMillis()
            val minEndMs = now - 12L * 3600_000L
            val maxStartMs = now + 48L * 3600_000L
            BufferedInputStream(body.byteStream(), 32 * 1024).use { bis ->
                bis.mark(4)
                val b0 = bis.read()
                val b1 = bis.read()
                bis.reset()
                val isGzip = (b0 == 0x1F && b1 == 0x8B) || xmlUrl.lowercase(Locale.ROOT).endsWith(".gz")
                val stream = if (isGzip) GZIPInputStream(bis) else bis
                return XmltvParser.parseStream(stream, minEndMs, maxStartMs)
            }
        }
    }

    fun parseEpgListings(arr: JSONArray?, channelId: String): List<EpgProgram> {
        if (arr == null) return emptyList()
        val list = ArrayList<EpgProgram>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val titleRaw = optCleanString(o, "title")
            val descRaw = optCleanString(o, "description")
            val title = decodeEpgText(titleRaw)
            val desc = decodeEpgText(descRaw)
            if (title.isBlank()) continue

            var startMs = parseXtreamTimestamp(optCleanString(o, "start_timestamp"))
            var stopMs = parseXtreamTimestamp(optCleanString(o, "stop_timestamp"))
            if (startMs <= 0L) startMs = parseXtreamDateTime(optCleanString(o, "start"))
            if (stopMs <= 0L) stopMs = parseXtreamDateTime(optCleanString(o, "end").ifBlank { optCleanString(o, "stop") })

            if (startMs > 0L && stopMs > startMs) {
                list.add(
                    EpgProgram(
                        id = optCleanString(o, "id").ifBlank { "epg_$i" },
                        channelId = channelId,
                        title = title,
                        description = desc,
                        startMs = startMs,
                        endMs = stopMs
                    )
                )
            }
        }
        return list.distinctBy { "${it.startMs}|${it.title}" }.sortedBy { it.startMs }
    }

    private fun optCleanString(o: JSONObject, key: String): String {
        if (o.isNull(key)) return ""
        val v = o.optString(key, "")
        return if (v == "null") "" else v
    }

    fun decodeEpgText(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.contains(' ') || trimmed.contains(':') || trimmed.length % 4 != 0) {
            return trimmed
        }
        if (!trimmed.matches(Regex("""^[A-Za-z0-9+/]+={0,2}$"""))) {
            return trimmed
        }
        val decodedBytes = decodeBase64Pure(trimmed) ?: return trimmed
        val decoded = runCatching { String(decodedBytes, Charsets.UTF_8) }.getOrNull() ?: return trimmed
        if (decoded.isBlank() || decoded.any { it.code < 0x20 && it != '\n' && it != '\r' && it != '\t' } || decoded.contains('\uFFFD')) {
            return trimmed
        }
        return decoded.trim()
    }

    private fun decodeBase64Pure(input: String): ByteArray? {
        val out = java.io.ByteArrayOutputStream((input.length * 3) / 4)
        var buf = 0
        var bits = 0
        for (c in input) {
            if (c == '=') break
            val v = when (c) {
                in 'A'..'Z' -> c.code - 'A'.code
                in 'a'..'z' -> c.code - 'a'.code + 26
                in '0'..'9' -> c.code - '0'.code + 52
                '+' -> 62
                '/' -> 63
                else -> return null
            }
            buf = (buf shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((buf shr bits) and 0xFF)
            }
        }
        return out.toByteArray()
    }

    private fun parseXtreamTimestamp(raw: String): Long {
        val num = raw.toLongOrNull() ?: return 0L
        if (num <= 0L) return 0L
        return if (num > 10_000_000_000L) num else num * 1000L
    }

    private fun parseXtreamDateTime(raw: String): Long {
        val s = raw.trim()
        if (s.isEmpty()) return 0L
        return runCatching {
            val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
            fmt.timeZone = TimeZone.getDefault()
            fmt.parse(s)?.time ?: 0L
        }.getOrDefault(0L)
    }

    fun fetchVodDetails(server: String, user: String, pass: String, vod: VodItem): VodItem {
        val rawId = vod.id.removePrefix("xt_vod_")
        val base = server.trimEnd('/')
        val json = JSONObject(getString("$base/player_api.php?username=$user&password=$pass&action=get_vod_info&vod_id=$rawId"))
        val info = json.optJSONObject("info") ?: return vod
        val plot = info.optString("plot").ifBlank { info.optString("description") }.trim()
        val genre = info.optString("genre").trim()
        val duration = info.optString("duration").trim()
        val releaseDate = info.optString("releasedate").ifBlank { info.optString("releaseDate") }.trim().take(4)
        val rating = info.optString("rating").trim()
        val backdrop = info.optJSONArray("backdrop_path")?.optString(0).orEmpty()
            .ifBlank { info.optString("movie_image") }
        return vod.copy(
            synopsis = plot.ifBlank { vod.synopsis },
            genre = genre.ifBlank { vod.genre },
            duration = duration.ifBlank { vod.duration },
            year = releaseDate.ifBlank { vod.year },
            rating = rating.ifBlank { vod.rating },
            backdropUrl = backdrop.ifBlank { vod.backdropUrl }
        )
    }
}
