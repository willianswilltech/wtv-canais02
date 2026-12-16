package com.wtv.canais.data

import com.wtv.canais.model.Category
import com.wtv.canais.model.Channel
import com.wtv.canais.model.LoadProgress
import com.wtv.canais.model.VodItem
import java.io.BufferedReader
import java.io.Reader
import java.io.StringReader

data class M3uParseResult(
    val categories: List<Category>,
    val channels: List<Channel>,
    val vods: List<VodItem>,
    val epgUrls: List<String> = emptyList()
)

object M3uParser {
    private val attrRegex = Regex("""([a-zA-Z0-9_-]+)="([^"]*)"""")
    private val headerEpgRegex = Regex("""(?i)(?:url-tvg|x-tvg-url|tvg-url)="([^"]*)"""")

    fun parse(
        rawText: String,
        onProgress: ((LoadProgress) -> Unit)? = null
    ): M3uParseResult = parseStream(StringReader(rawText), onProgress)

    fun parseStream(
        reader: Reader,
        onProgress: ((LoadProgress) -> Unit)? = null,
        onLiveSnapshotReady: ((M3uParseResult) -> Unit)? = null,
        onVodBatchUpdate: ((M3uParseResult) -> Unit)? = null
    ): M3uParseResult {
        val br = if (reader is BufferedReader) reader else BufferedReader(reader, 32 * 1024)
        val channels = mutableListOf<Channel>()
        val vods = mutableListOf<VodItem>()
        val catNames = linkedSetOf<String>()
        val epgUrls = linkedSetOf<String>()

        var currentTitle = ""
        var attrs = emptyMap<String, String>()
        var chNumber = 1
        var moviesCount = 0
        var seriesCount = 0
        var totalParsed = 0
        var sentLiveSnapshot = false

        br.forEachLine { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEachLine
            if (line.startsWith("#EXTM3U", ignoreCase = true)) {
                headerEpgRegex.findAll(line).forEach { m ->
                    m.groupValues[1].split(',').forEach { u ->
                        val clean = u.trim()
                        if (clean.startsWith("http://", true) || clean.startsWith("https://", true)) {
                            epgUrls.add(clean)
                        }
                    }
                }
                return@forEachLine
            }
            if (line.startsWith("#EXTINF", ignoreCase = true)) {
                val map = HashMap<String, String>(8)
                attrRegex.findAll(line).forEach { m ->
                    map[m.groupValues[1].lowercase()] = m.groupValues[2]
                }
                attrs = map
                val commaIdx = line.lastIndexOf(',')
                currentTitle = if (commaIdx >= 0 && commaIdx + 1 < line.length) {
                    line.substring(commaIdx + 1).trim()
                } else {
                    map["tvg-name"] ?: "Canal $chNumber"
                }
            } else if (!line.startsWith("#")) {
                val url = line
                val name = currentTitle.ifBlank { attrs["tvg-name"] ?: "Canal $chNumber" }
                val logo = attrs["tvg-logo"] ?: ""
                val group = (attrs["group-title"] ?: "Geral").ifBlank { "Geral" }
                val epgId = (attrs["tvg-id"] ?: "").ifBlank { "m3u_$chNumber" }
                val num = attrs["tvg-chno"]?.toIntOrNull() ?: chNumber
                val isAdult = group.contains("adult", true) || group.contains("+18") || name.contains("+18")

                val lowerUrl = url.lowercase()
                val isVod = lowerUrl.endsWith(".mp4") || lowerUrl.endsWith(".mkv") || lowerUrl.endsWith(".avi") ||
                    lowerUrl.contains("/movie/") || lowerUrl.contains("/series/") ||
                    group.contains("filme", true) || group.contains("série", true) || group.contains("serie", true)

                if (isVod) {
                    val isSeries = lowerUrl.contains("/series/") || group.contains("série", true) || group.contains("serie", true)
                    val isKids = group.contains("kids", true) || group.contains("infantil", true) || group.contains("desenho", true)
                    if (isSeries) seriesCount++ else moviesCount++
                    vods.add(
                        VodItem(
                            id = "m3u_vod_${vods.size + 1}",
                            title = name,
                            year = "2025",
                            genre = group,
                            duration = if (isSeries) "Série" else "1h 45min",
                            rating = "8.2",
                            synopsis = "Título importado da lista M3U ($group).",
                            posterUrl = logo,
                            backdropUrl = logo,
                            streamUrl = url,
                            categoryId = "m3u_vod_$group",
                            categoryName = group,
                            isSeries = isSeries,
                            isKids = isKids
                        )
                    )
                } else {
                    catNames.add(group)
                    channels.add(
                        Channel(
                            id = "m3u_ch_$chNumber",
                            number = num,
                            name = name,
                            logoUrl = logo,
                            categoryId = "cat_${group.lowercase().replace(' ', '_')}",
                            categoryName = group,
                            streamUrl = url,
                            epgId = epgId,
                            isRadio = group.contains("rádio", true) || group.contains("radio", true),
                            isAdult = isAdult,
                            currentShow = "Transmissão ao vivo",
                            nextShow = "A seguir: Programação contínua"
                        )
                    )
                    chNumber++
                }

                totalParsed++
                if (onProgress != null && totalParsed % 150 == 0) {
                    onProgress(
                        LoadProgress(
                            stage = "Processando lista M3U…",
                            percent = 65,
                            channelsCount = channels.size,
                            moviesCount = moviesCount,
                            seriesCount = seriesCount
                        )
                    )
                }

                if (onLiveSnapshotReady != null && !sentLiveSnapshot &&
                    ((isVod && channels.size >= 15) || (totalParsed >= 1500 && channels.isNotEmpty()))
                ) {
                    sentLiveSnapshot = true
                    onLiveSnapshotReady(buildSnapshot(catNames, channels, vods, epgUrls))
                } else if (onVodBatchUpdate != null && sentLiveSnapshot && vods.isNotEmpty() && vods.size % 2500 == 0) {
                    onVodBatchUpdate(buildSnapshot(catNames, channels, vods, epgUrls))
                }

                currentTitle = ""
                attrs = emptyMap()
            }
        }

        onProgress?.invoke(
            LoadProgress(
                stage = "Agrupando canais e qualidades…",
                percent = 88,
                channelsCount = channels.size,
                moviesCount = moviesCount,
                seriesCount = seriesCount
            )
        )

        val result = buildSnapshot(catNames, channels, vods, epgUrls)

        onProgress?.invoke(
            LoadProgress(
                stage = "Catálogo pronto!",
                percent = 100,
                channelsCount = result.channels.size,
                moviesCount = moviesCount,
                seriesCount = seriesCount
            )
        )
        return result
    }

    private fun buildSnapshot(
        catNames: Collection<String>,
        channels: List<Channel>,
        vods: List<VodItem>,
        epgUrls: Collection<String>
    ): M3uParseResult {
        val consolidated = ChannelQualityManager.consolidateChannels(channels.toList())
        val categories = buildList {
            add(Category("fav", "★ FAVORITOS", isFavorites = true))
            add(Category("all", "Todos"))
            catNames.toList().forEach { g ->
                val adult = g.contains("adult", true) || g.contains("+18")
                add(Category("cat_${g.lowercase().replace(' ', '_')}", g, isAdult = adult))
            }
        }
        return M3uParseResult(categories, consolidated, vods.toList(), epgUrls.toList())
    }
}
