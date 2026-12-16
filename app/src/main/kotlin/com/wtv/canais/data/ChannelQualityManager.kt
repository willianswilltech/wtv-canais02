package com.wtv.canais.data

import com.wtv.canais.model.Channel
import com.wtv.canais.model.ChannelQualityOption
import com.wtv.canais.model.QualityTier
import java.text.Normalizer
import java.util.Locale

data class ParsedChannelTitle(
    val cleanName: String,
    val normalizedKey: String,
    val detectedTier: QualityTier?,
    val extraTag: String?
)

object ChannelQualityManager {

    private val bracketTokenRegex = Regex("""[\[\(\{]\s*([^\]\)\}]+)\s*[\]\)\}]""")
    private val multiSpaceRegex = Regex("""\s+""")
    private val trailingSeparatorRegex = Regex("""[\s\-–—|:/]+$""")

    private val suffixQualities: List<Pair<Regex, QualityTier>> = listOf(
        Regex("""(?i)(?:^|[\s\-–—|:/])(4K\s*UHD|UHD\s*4K|4K|UHD|2160P)(?=$|[\s\-–—|:/])""") to QualityTier.Q4K,
        Regex("""(?i)(?:^|[\s\-–—|:/])(FULL\s*HD|FULLHD|FHD|1080P)(?=$|[\s\-–—|:/])""") to QualityTier.FHD,
        Regex("""(?i)(?:^|[\s\-–—|:/])(HD|720P)(?=$|[\s\-–—|:/])""") to QualityTier.HD,
        Regex("""(?i)(?:^|[\s\-–—|:/])(SD|480P|360P)(?=$|[\s\-–—|:/])""") to QualityTier.SD
    )

    private val codecTagRegex = Regex("""(?i)(?:^|[\s\-–—|:/])(H\.?\s*265|H\.?\s*264|HEVC|AVC|BACKUP|RESERVA|ALT|ALTERNATIVO|OPCAO\s*\d+|OPÇÃO\s*\d+)(?=$|[\s\-–—|:/])""")
    private val qualityOnlyCategoryRegex = Regex("""(?i)\b(4K|UHD|2160P|FULL\s*HD|FHD|1080P|HD|720P|SD|480P|H\.?265|HEVC)\b""")

    fun parseChannelNameAndTier(rawName: String): ParsedChannelTitle {
        var working = rawName.trim()
        var detectedTier: QualityTier? = null
        var extraTag: String? = null

        // Extract quality / codec tokens inside brackets like "[4K]", "(FHD)", "[H265]"
        val brackets = bracketTokenRegex.findAll(working).toList()
        for (match in brackets) {
            val inside = match.groupValues[1].trim()
            val tier = detectTierExact(inside)
            if (tier != null) {
                if (detectedTier == null) detectedTier = tier
                working = working.replace(match.value, " ")
            } else if (inside.matches(Regex("""(?i)(H\.?\s*265|H\.?\s*264|HEVC|ALT|BACKUP|RESERVA|\d+FPS)"""))) {
                extraTag = inside.uppercase(Locale.getDefault())
                working = working.replace(match.value, " ")
            }
        }

        // Strip trailing/delimited codec tags (H265, HEVC, Backup)
        var changed: Boolean
        do {
            changed = false
            val codecMatch = codecTagRegex.findAll(working).lastOrNull()
            if (codecMatch != null && codecMatch.range.last >= working.length - codecMatch.value.length - 1) {
                val tag = codecMatch.groupValues[1].trim().uppercase(Locale.getDefault())
                if (extraTag == null) extraTag = tag
                working = working.removeRange(codecMatch.range).trim()
                changed = true
            }
        } while (changed)

        // Strip quality markers from the title (preferring rightmost occurrence)
        for ((regex, tier) in suffixQualities) {
            val matches = regex.findAll(working).toList()
            if (matches.isNotEmpty()) {
                val last = matches.last()
                val candidate = (working.substring(0, last.range.first) + " " + working.substring(last.range.last + 1)).trim()
                if (candidate.isNotBlank()) {
                    if (detectedTier == null) detectedTier = tier
                    working = candidate
                }
            }
        }

        working = working
            .replace(multiSpaceRegex, " ")
            .replace(trailingSeparatorRegex, "")
            .trim()

        val cleanName = working.ifBlank { rawName.trim() }
        return ParsedChannelTitle(
            cleanName = cleanName,
            normalizedKey = normalizeKey(cleanName),
            detectedTier = detectedTier,
            extraTag = extraTag
        )
    }

    fun detectTierFromLabel(label: String?): QualityTier? {
        if (label.isNullOrBlank()) return null
        val upper = label.trim().uppercase(Locale.getDefault())
        return when {
            upper.contains("4K") || upper.contains("UHD") || upper.contains("2160") -> QualityTier.Q4K
            upper.contains("FHD") || upper.contains("FULL HD") || upper.contains("FULLHD") || upper.contains("1080") -> QualityTier.FHD
            upper.contains("720") || Regex("""\bHD\b""").containsMatchIn(upper) -> QualityTier.HD
            upper.contains("SD") || upper.contains("480") || upper.contains("360") -> QualityTier.SD
            else -> null
        }
    }

    private fun detectTierExact(token: String): QualityTier? {
        val clean = token.trim().uppercase(Locale.getDefault())
        return when {
            clean in setOf("4K", "UHD", "4K UHD", "UHD 4K", "2160P") -> QualityTier.Q4K
            clean in setOf("FHD", "FULL HD", "FULLHD", "1080P") -> QualityTier.FHD
            clean in setOf("HD", "720P") -> QualityTier.HD
            clean in setOf("SD", "480P", "360P") -> QualityTier.SD
            else -> null
        }
    }

    fun normalizeKey(name: String): String {
        val noAccents = Normalizer.normalize(name, Normalizer.Form.NFD)
            .replace(Regex("""\p{InCombiningDiacriticalMarks}+"""), "")
        return noAccents
            .lowercase(Locale.ROOT)
            .replace(Regex("""[^a-z0-9\s]"""), " ")
            .replace(multiSpaceRegex, " ")
            .trim()
    }

    fun consolidateChannels(rawChannels: List<Channel>): List<Channel> {
        if (rawChannels.isEmpty()) return emptyList()

        val grouped = linkedMapOf<String, MutableList<Pair<Channel, ParsedChannelTitle>>>()
        for (ch in rawChannels) {
            val parsed = parseChannelNameAndTier(ch.name)
            // Keep adult/radio isolated from normal channels if names ever collide
            val groupKey = "${if (ch.isAdult) "adult:" else if (ch.isRadio) "radio:" else ""}${parsed.normalizedKey}"
            grouped.getOrPut(groupKey) { mutableListOf() }.add(ch to parsed)
        }

        val result = ArrayList<Channel>(grouped.size)
        for ((_, entries) in grouped) {
            if (entries.size == 1 && entries[0].first.qualities.isNotEmpty()) {
                val (ch, parsed) = entries[0]
                result.add(
                    ch.copy(
                        name = parsed.cleanName,
                        qualities = sortQualities(ch.qualities)
                    )
                )
                continue
            }

            // Pick best representative metadata (prefer non-quality-only category and non-empty logo)
            val primaryEntry = entries.firstOrNull { (ch, _) ->
                !qualityOnlyCategoryRegex.containsMatchIn(ch.categoryName)
            } ?: entries.first()
            val primaryChannel = primaryEntry.first
            val cleanName = entries.firstNotNullOfOrNull { it.second.cleanName.takeIf(String::isNotBlank) }
                ?: primaryChannel.name

            val tierMap = linkedMapOf<QualityTier, ChannelQualityOption>()
            val extraBackups = linkedMapOf<String, String>()
            val extraCatIds = linkedSetOf<String>()
            val extraStreamIds = linkedSetOf<String>()
            var resolvedEpgId = primaryChannel.epgId
                .takeIf { it.isNotBlank() && !it.startsWith("m3u_") && it != "null" } ?: ""

            for ((ch, parsed) in entries) {
                extraStreamIds.add(ch.id)
                extraStreamIds.addAll(ch.extraStreamIds)
                if (resolvedEpgId.isBlank() && ch.epgId.isNotBlank() && !ch.epgId.startsWith("m3u_") && ch.epgId != "null") {
                    resolvedEpgId = ch.epgId
                }
                if (ch.categoryId != primaryChannel.categoryId) {
                    extraCatIds.add(ch.categoryId)
                }
                extraCatIds.addAll(ch.extraCategoryIds)

                // Existing explicit qualities on Channel
                for (q in ch.qualities) {
                    if (q.tier != QualityTier.AUTO && q.streamUrl.isNotBlank()) {
                        tierMap.putIfAbsent(q.tier, q)
                    }
                }

                // Channel's main streamUrl mapped by detected tier (default HD if untagged)
                if (ch.streamUrl.isNotBlank()) {
                    val tier = parsed.detectedTier ?: QualityTier.HD
                    val suffix = parsed.extraTag?.let { " · $it" } ?: ""
                    val option = ChannelQualityOption(
                        tier = tier,
                        label = "${tier.shortLabel}$suffix",
                        streamUrl = ch.streamUrl,
                        isDedicatedStream = true
                    )
                    // Prefer H264/standard stream over H265 as primary per tier unless none exists
                    if (!tierMap.containsKey(tier) || parsed.extraTag == null) {
                        tierMap[tier] = option
                    } else {
                        extraBackups.putIfAbsent("${tier.shortLabel}$suffix", ch.streamUrl)
                    }
                }

                // Map backupUrls if they look like quality tiers
                for ((bLabel, bUrl) in ch.backupUrls) {
                    if (bUrl.isBlank()) continue
                    val bTier = detectTierFromLabel(bLabel)
                    if (bTier != null && !tierMap.containsKey(bTier)) {
                        tierMap[bTier] = ChannelQualityOption(
                            tier = bTier,
                            label = bLabel,
                            streamUrl = bUrl,
                            isDedicatedStream = true
                        )
                    } else {
                        extraBackups.putIfAbsent(bLabel, bUrl)
                    }
                }
            }

            // Ensure every channel has selectable options for 4K, FHD, HD, SD inside the player
            // Dedicated stream URLs are used when available; remaining tiers use the best fallback URL
            // combined with ExoPlayer TrackSelection resolution caps.
            val fallbackUrl = tierMap[QualityTier.FHD]?.streamUrl
                ?: tierMap[QualityTier.HD]?.streamUrl
                ?: tierMap[QualityTier.Q4K]?.streamUrl
                ?: tierMap[QualityTier.SD]?.streamUrl
                ?: primaryChannel.streamUrl

            val finalQualities = QualityTier.selectableManualTiers.map { tier ->
                tierMap[tier] ?: ChannelQualityOption(
                    tier = tier,
                    label = tier.shortLabel,
                    streamUrl = fallbackUrl,
                    isDedicatedStream = false
                )
            }

            val bestDefaultUrl = (tierMap[QualityTier.FHD]
                ?: tierMap[QualityTier.HD]
                ?: tierMap[QualityTier.Q4K]
                ?: tierMap[QualityTier.SD])?.streamUrl ?: fallbackUrl

            val mergedBackups = buildList {
                finalQualities.filter { it.isDedicatedStream }.forEach {
                    add(it.label to it.streamUrl)
                }
                extraBackups.forEach { (k, v) -> add(k to v) }
            }.distinctBy { it.second + "|" + it.first }

            val bestLogo = entries.firstNotNullOfOrNull { it.first.logoUrl.takeIf(String::isNotBlank) }
                ?: primaryChannel.logoUrl

            result.add(
                primaryChannel.copy(
                    name = cleanName,
                    logoUrl = bestLogo,
                    streamUrl = bestDefaultUrl,
                    backupUrls = mergedBackups,
                    qualities = finalQualities,
                    extraCategoryIds = extraCatIds - primaryChannel.categoryId,
                    extraStreamIds = extraStreamIds - primaryChannel.id,
                    epgId = resolvedEpgId.ifBlank { primaryChannel.epgId }
                )
            )
        }
        return result
    }

    private fun sortQualities(list: List<ChannelQualityOption>): List<ChannelQualityOption> {
        val order = QualityTier.selectableManualTiers.withIndex().associate { it.value to it.index }
        return list.filter { it.tier != QualityTier.AUTO }
            .sortedBy { order[it.tier] ?: Int.MAX_VALUE }
    }

    fun selectOptionForTier(channel: Channel, desiredTier: QualityTier): ChannelQualityOption {
        val list = channel.qualities.ifEmpty {
            QualityTier.selectableManualTiers.map {
                ChannelQualityOption(it, it.shortLabel, channel.streamUrl, isDedicatedStream = false)
            }
        }
        // Exact match first
        list.firstOrNull { it.tier == desiredTier }?.let { opt ->
            if (opt.isDedicatedStream || list.none { it.isDedicatedStream }) return opt
            // If desired tier does not have a dedicated stream, still return it (TrackSelector caps resolution on fallbackUrl),
            // preferring a fallback >= desired resolution when available.
            val fallback = list.firstOrNull { it.isDedicatedStream && it.tier.maxHeight >= desiredTier.maxHeight }
                ?: list.firstOrNull { it.isDedicatedStream }
            return if (fallback != null) {
                opt.copy(streamUrl = fallback.streamUrl)
            } else opt
        }
        return ChannelQualityOption(desiredTier, desiredTier.shortLabel, channel.streamUrl, isDedicatedStream = false)
    }
}
