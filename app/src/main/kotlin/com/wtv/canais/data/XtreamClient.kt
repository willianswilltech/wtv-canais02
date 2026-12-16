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
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

data class XtreamCatalogResult(
    val categories: List<Category>,
    val channels: List<Channel>,
    val vods: List<VodItem>
)

object XtreamClient {
    val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private fun getString(url: String): String {
        val req = Request.Builder().url(url).header("User-Agent", "WTVCanais/2.4.15").build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            return resp.body?.string() ?: ""
        }
    }

    fun fetchText(url: String): String = getString(url)

    fun fetchAndParseM3u(url: String, onProgress: ((LoadProgress) -> Unit)? = null): M3uParseResult {
        onProgress?.invoke(LoadProgress("Baixando lista M3U…", 20, 0, 0, 0))
        val req = Request.Builder().url(url).header("User-Agent", "WTVCanais/2.4.19").build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            val body = resp.body ?: throw IllegalStateException("Lista M3U vazia")
            return body.charStream().use { reader ->
                M3uParser.parseStream(reader, onProgress)
            }
        }
    }

    suspend fun loadCatalog(
        server: String,
        user: String,
        pass: String,
        onProgress: ((LoadProgress) -> Unit)? = null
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
        notifyProgress("Baixando catálogo ao vivo, filmes e séries…", 30)

        val liveCatDef = async(Dispatchers.IO) {
            val map = linkedMapOf<String, String>()
            runCatching {
                val arr = JSONArray(getString("$auth&action=get_live_categories"))
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    map[o.optString("category_id")] = o.optString("category_name")
                }
            }
            map
        }
        val liveStreamsDef = async(Dispatchers.IO) {
            runCatching { JSONArray(getString("$auth&action=get_live_streams")) }.getOrNull() ?: JSONArray()
        }
        val vodCatDef = async(Dispatchers.IO) {
            val map = linkedMapOf<String, String>()
            runCatching {
                val arr = JSONArray(getString("$auth&action=get_vod_categories"))
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    map[o.optString("category_id")] = o.optString("category_name")
                }
            }
            map
        }
        val vodStreamsDef = async(Dispatchers.IO) {
            runCatching { JSONArray(getString("$auth&action=get_vod_streams")) }.getOrNull() ?: JSONArray()
        }
        val seriesCatDef = async(Dispatchers.IO) {
            val map = linkedMapOf<String, String>()
            runCatching {
                val arr = JSONArray(getString("$auth&action=get_series_categories"))
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    map[o.optString("category_id")] = o.optString("category_name")
                }
            }
            map
        }
        val seriesDef = async(Dispatchers.IO) {
            runCatching { JSONArray(getString("$auth&action=get_series")) }.getOrNull() ?: JSONArray()
        }

        val liveCatMap = liveCatDef.await()
        val liveArr = liveStreamsDef.await()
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
                    logoUrl = o.optString("stream_icon"),
                    categoryId = "xt_cat_$catId",
                    categoryName = catName,
                    streamUrl = "$base/live/$user/$pass/$sid.m3u8",
                    backupUrls = listOf("TS Direct" to "$base/live/$user/$pass/$sid.ts"),
                    epgId = o.optString("epg_channel_id", sid),
                    isAdult = isAdult,
                    currentShow = "Programação ao vivo",
                    nextShow = "Acompanhe a grade ao vivo"
                )
            )
            if ((i + 1) % 250 == 0) {
                chCount.set(i + 1)
                notifyProgress("Carregando canais…", 50)
            }
        }
        val consolidated = ChannelQualityManager.consolidateChannels(channels)
        chCount.set(consolidated.size)
        notifyProgress("Canais carregados · processando filmes…", 65)

        val categories = buildList {
            add(Category("fav", "★ FAVORITOS", isFavorites = true))
            add(Category("all", "Todos"))
            liveCatMap.forEach { (id, name) ->
                add(Category("xt_cat_$id", name, isAdult = name.contains("adult", true) || name.contains("+18")))
            }
        }

        val vodCatMap = vodCatDef.await()
        val vodArr = vodStreamsDef.await()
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
            if ((i + 1) % 250 == 0) {
                movCount.set(i + 1)
                notifyProgress("Carregando filmes…", 80)
            }
        }
        movCount.set(moviesList.size)
        notifyProgress("Filmes carregados · processando séries…", 88)

        val seriesCatMap = seriesCatDef.await()
        val seriesArr = seriesDef.await()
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
            if ((i + 1) % 200 == 0) {
                serCount.set(i + 1)
                notifyProgress("Carregando séries…", 95)
            }
        }
        serCount.set(seriesList.size)
        val allVods = moviesList + seriesList
        notifyProgress("Catálogo pronto!", 100)

        XtreamCatalogResult(categories, consolidated, allVods)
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
        val json = JSONObject(getString("$base/player_api.php?username=$user&password=$pass&action=get_short_epg&stream_id=$rawId&limit=12"))
        val arr = json.optJSONArray("epg_listings") ?: return emptyList()
        val list = mutableListOf<EpgProgram>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val titleRaw = o.optString("title")
            val descRaw = o.optString("description")
            val title = runCatching { String(Base64.decode(titleRaw, Base64.DEFAULT)) }.getOrDefault(titleRaw)
            val desc = runCatching { String(Base64.decode(descRaw, Base64.DEFAULT)) }.getOrDefault(descRaw)
            val startSec = o.optLong("start_timestamp", 0L)
            val stopSec = o.optLong("stop_timestamp", 0L)
            if (startSec > 0 && stopSec > startSec) {
                list.add(
                    EpgProgram(
                        id = o.optString("id", "epg_$i"),
                        channelId = streamId,
                        title = title,
                        description = desc,
                        startMs = startSec * 1000L,
                        endMs = stopSec * 1000L
                    )
                )
            }
        }
        return list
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
