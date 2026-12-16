package com.wtv.canais.data

import com.wtv.canais.model.Category
import com.wtv.canais.model.Channel
import com.wtv.canais.model.ChannelQualityOption
import com.wtv.canais.model.QualityTier
import com.wtv.canais.model.VodEpisode
import com.wtv.canais.model.VodItem
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class CachedCatalog(
    val sourceKey: String,
    val savedAtMs: Long,
    val categories: List<Category>,
    val channels: List<Channel>,
    val vods: List<VodItem>,
    val epgUrls: List<String> = emptyList()
)

object CatalogCache {

    private const val LIVE_CACHE_FILE_NAME = "wtv_live_cache_v1.json"
    private const val VOD_CACHE_FILE_NAME = "wtv_vod_cache_v1.json"
    private const val LEGACY_CACHE_FILE_NAME = "wtv_catalog_cache_v1.json"

    fun save(
        cacheDir: File?,
        sourceKey: String,
        categories: List<Category>,
        channels: List<Channel>,
        vods: List<VodItem>,
        epgUrls: List<String> = emptyList()
    ) {
        val dir = cacheDir ?: return
        val now = System.currentTimeMillis()
        runCatching {
            val liveRoot = JSONObject().apply {
                put("sourceKey", sourceKey)
                put("savedAtMs", now)
                put("epgUrls", JSONArray().apply { epgUrls.forEach { put(it) } })
                put("categories", JSONArray().apply {
                    categories.forEach { c ->
                        put(JSONObject().apply {
                            put("id", c.id)
                            put("name", c.name)
                            put("isAdult", c.isAdult)
                            put("isFavorites", c.isFavorites)
                        })
                    }
                })
                put("channels", JSONArray().apply {
                    channels.forEach { ch ->
                        put(JSONObject().apply {
                            put("id", ch.id)
                            put("number", ch.number)
                            put("name", ch.name)
                            put("logoUrl", ch.logoUrl)
                            put("categoryId", ch.categoryId)
                            put("categoryName", ch.categoryName)
                            put("streamUrl", ch.streamUrl)
                            put("epgId", ch.epgId)
                            put("isRadio", ch.isRadio)
                            put("isAdult", ch.isAdult)
                            put("currentShow", ch.currentShow)
                            put("nextShow", ch.nextShow)
                            put("qualities", JSONArray().apply {
                                ch.qualities.forEach { q ->
                                    put(JSONObject().apply {
                                        put("tier", q.tier.name)
                                        put("label", q.label)
                                        put("streamUrl", q.streamUrl)
                                        put("dedicated", q.isDedicatedStream)
                                    })
                                }
                            })
                            put("extraCategoryIds", JSONArray().apply {
                                ch.extraCategoryIds.forEach { put(it) }
                            })
                        })
                    }
                })
            }
            File(dir, LIVE_CACHE_FILE_NAME).writeText(liveRoot.toString(), Charsets.UTF_8)

            val vodRoot = JSONObject().apply {
                put("sourceKey", sourceKey)
                put("savedAtMs", now)
                put("vods", JSONArray().apply {
                    vods.forEach { v ->
                        put(JSONObject().apply {
                            put("id", v.id)
                            put("title", v.title)
                            put("year", v.year)
                            put("genre", v.genre)
                            put("duration", v.duration)
                            put("rating", v.rating)
                            put("synopsis", v.synopsis)
                            put("posterUrl", v.posterUrl)
                            put("backdropUrl", v.backdropUrl)
                            put("streamUrl", v.streamUrl)
                            put("categoryId", v.categoryId)
                            put("categoryName", v.categoryName)
                            put("isSeries", v.isSeries)
                            put("isKids", v.isKids)
                            put("isDualAudio", v.isDualAudio)
                            if (v.trailerYoutubeId != null) put("trailerYoutubeId", v.trailerYoutubeId)
                            if (v.trailerVideoUrl != null) put("trailerVideoUrl", v.trailerVideoUrl)
                        })
                    }
                })
            }
            File(dir, VOD_CACHE_FILE_NAME).writeText(vodRoot.toString(), Charsets.UTF_8)
        }
    }

    fun loadLive(cacheDir: File?, expectedSourceKey: String): CachedCatalog? {
        val dir = cacheDir ?: return null
        val liveFile = File(dir, LIVE_CACHE_FILE_NAME)
        val file = if (liveFile.exists()) liveFile else File(dir, LEGACY_CACHE_FILE_NAME)
        if (!file.exists()) return null
        return parseCatalogJson(file, expectedSourceKey, includeVods = file.name == LEGACY_CACHE_FILE_NAME)
    }

    fun loadVods(cacheDir: File?, expectedSourceKey: String): List<VodItem> {
        val dir = cacheDir ?: return emptyList()
        val vodFile = File(dir, VOD_CACHE_FILE_NAME)
        if (!vodFile.exists()) return emptyList()
        return parseVodsFile(vodFile, expectedSourceKey)
    }

    fun load(cacheDir: File?, expectedSourceKey: String): CachedCatalog? {
        val live = loadLive(cacheDir, expectedSourceKey) ?: return null
        val vods = if (live.vods.isNotEmpty()) live.vods else loadVods(cacheDir, expectedSourceKey)
        return if (live.channels.isEmpty() && vods.isEmpty()) null else live.copy(vods = vods)
    }

    private fun parseCatalogJson(
        file: File,
        expectedSourceKey: String,
        includeVods: Boolean
    ): CachedCatalog? = runCatching {
        val root = JSONObject(file.readText(Charsets.UTF_8))
        if (root.optString("sourceKey") != expectedSourceKey) return@runCatching null

        val catsArr = root.optJSONArray("categories") ?: JSONArray()
        val cats = ArrayList<Category>(catsArr.length())
        for (i in 0 until catsArr.length()) {
            val o = catsArr.getJSONObject(i)
            cats.add(
                Category(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    isAdult = o.optBoolean("isAdult", false),
                    isFavorites = o.optBoolean("isFavorites", false)
                )
            )
        }

        val chArr = root.optJSONArray("channels") ?: JSONArray()
        val channels = ArrayList<Channel>(chArr.length())
        for (i in 0 until chArr.length()) {
            val o = chArr.getJSONObject(i)
            val qArr = o.optJSONArray("qualities") ?: JSONArray()
            val quals = ArrayList<ChannelQualityOption>(qArr.length())
            for (j in 0 until qArr.length()) {
                val qo = qArr.getJSONObject(j)
                val tier = runCatching { QualityTier.valueOf(qo.optString("tier")) }
                    .getOrDefault(QualityTier.HD)
                quals.add(
                    ChannelQualityOption(
                        tier = tier,
                        label = qo.optString("label"),
                        streamUrl = qo.optString("streamUrl"),
                        isDedicatedStream = qo.optBoolean("dedicated", true)
                    )
                )
            }
            val exArr = o.optJSONArray("extraCategoryIds") ?: JSONArray()
            val extras = mutableSetOf<String>()
            for (j in 0 until exArr.length()) {
                extras.add(exArr.optString(j))
            }
            channels.add(
                Channel(
                    id = o.optString("id"),
                    number = o.optInt("number", i + 1),
                    name = o.optString("name"),
                    logoUrl = o.optString("logoUrl"),
                    categoryId = o.optString("categoryId"),
                    categoryName = o.optString("categoryName"),
                    streamUrl = o.optString("streamUrl"),
                    qualities = quals,
                    extraCategoryIds = extras,
                    epgId = o.optString("epgId"),
                    isRadio = o.optBoolean("isRadio", false),
                    isAdult = o.optBoolean("isAdult", false),
                    currentShow = o.optString("currentShow"),
                    nextShow = o.optString("nextShow")
                )
            )
        }

        val vods = if (includeVods) parseVodArray(root.optJSONArray("vods")) else emptyList()

        val epgArr = root.optJSONArray("epgUrls") ?: JSONArray()
        val epgUrls = ArrayList<String>(epgArr.length())
        for (i in 0 until epgArr.length()) {
            val u = epgArr.optString(i)
            if (u.isNotBlank()) epgUrls.add(u)
        }

        if (channels.isEmpty() && vods.isEmpty()) null
        else CachedCatalog(expectedSourceKey, root.optLong("savedAtMs", 0L), cats, channels, vods, epgUrls)
    }.getOrNull()

    private fun parseVodsFile(file: File, expectedSourceKey: String): List<VodItem> = runCatching {
        val root = JSONObject(file.readText(Charsets.UTF_8))
        if (root.optString("sourceKey") != expectedSourceKey) return@runCatching emptyList()
        parseVodArray(root.optJSONArray("vods"))
    }.getOrDefault(emptyList())

    private fun parseVodArray(vArr: JSONArray?): List<VodItem> {
        if (vArr == null) return emptyList()
        val vods = ArrayList<VodItem>(vArr.length())
        for (i in 0 until vArr.length()) {
            val o = vArr.getJSONObject(i)
            vods.add(
                VodItem(
                    id = o.optString("id"),
                    title = o.optString("title"),
                    year = o.optString("year"),
                    genre = o.optString("genre"),
                    duration = o.optString("duration"),
                    rating = o.optString("rating"),
                    synopsis = o.optString("synopsis"),
                    posterUrl = o.optString("posterUrl"),
                    backdropUrl = o.optString("backdropUrl"),
                    streamUrl = o.optString("streamUrl"),
                    categoryId = o.optString("categoryId"),
                    categoryName = o.optString("categoryName"),
                    isSeries = o.optBoolean("isSeries", false),
                    isKids = o.optBoolean("isKids", false),
                    isDualAudio = o.optBoolean("isDualAudio", true),
                    trailerYoutubeId = o.optString("trailerYoutubeId").ifBlank { null },
                    trailerVideoUrl = o.optString("trailerVideoUrl").ifBlank { null },
                    seasons = emptyMap<Int, List<VodEpisode>>()
                )
            )
        }
        return vods
    }
}
