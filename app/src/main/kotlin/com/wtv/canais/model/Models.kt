package com.wtv.canais.model

data class LoadProgress(
    val stage: String,
    val percent: Int,
    val channelsCount: Int,
    val moviesCount: Int,
    val seriesCount: Int
)

enum class SourceMode {
    DEMO,
    M3U_URL,
    M3U_TEXT,
    XTREAM
}

enum class NavTabId {
    HOME,
    LIVE,
    MOVIES,
    SERIES,
    SPORTS,
    KIDS,
    REALITY,
    SEARCH
}

data class NavTab(
    val id: NavTabId,
    val label: String
)

data class Category(
    val id: String,
    val name: String,
    val isAdult: Boolean = false,
    val isFavorites: Boolean = false
)

data class EpgProgram(
    val id: String,
    val channelId: String,
    val title: String,
    val description: String,
    val startMs: Long,
    val endMs: Long,
    val catchupUrl: String? = null
) {
    fun isLive(nowMs: Long = System.currentTimeMillis()): Boolean = nowMs in startMs..endMs

    fun isPast(nowMs: Long = System.currentTimeMillis()): Boolean = endMs < nowMs

    fun progressPercent(nowMs: Long = System.currentTimeMillis()): Int {
        val total = (endMs - startMs).coerceAtLeast(1L)
        val elapsed = (nowMs - startMs).coerceIn(0L, total)
        return ((elapsed * 1000L) / total).toInt()
    }
}

enum class QualityTier(
    val shortLabel: String,
    val displayLabel: String,
    val maxWidth: Int,
    val maxHeight: Int,
    val minBandwidthMbps: Double
) {
    AUTO("AUTO", "Automático (Melhor para sua internet)", Int.MAX_VALUE, Int.MAX_VALUE, 0.0),
    Q4K("4K", "4K · Ultra HD (2160p)", 3840, 2160, 20.0),
    FHD("FHD", "FHD · Full HD (1080p)", 1920, 1080, 7.5),
    HD("HD", "HD (720p)", 1280, 720, 3.0),
    SD("SD", "SD (480p · Economia)", 854, 480, 0.0);

    companion object {
        val selectableManualTiers: List<QualityTier> = listOf(Q4K, FHD, HD, SD)

        fun fromPreference(raw: String?): QualityTier {
            return when (raw?.trim()?.uppercase()) {
                "4K", "UHD", "2160P" -> Q4K
                "FHD", "FULL HD", "FULLHD", "1080P" -> FHD
                "HD", "720P" -> HD
                "SD", "480P", "360P" -> SD
                else -> AUTO
            }
        }
    }
}

data class ChannelQualityOption(
    val tier: QualityTier,
    val label: String,
    val streamUrl: String,
    val isDedicatedStream: Boolean = true
)

data class Channel(
    val id: String,
    val number: Int,
    val name: String,
    val logoUrl: String,
    val categoryId: String,
    val categoryName: String,
    val streamUrl: String,
    val backupUrls: List<Pair<String, String>> = emptyList(),
    val qualities: List<ChannelQualityOption> = emptyList(),
    val extraCategoryIds: Set<String> = emptySet(),
    val extraStreamIds: Set<String> = emptySet(),
    val epgId: String = id,
    val isRadio: Boolean = false,
    val isAdult: Boolean = false,
    val currentShow: String = "",
    val nextShow: String = ""
)

data class VodEpisode(
    val id: String,
    val season: Int,
    val episodeNumber: Int,
    val title: String,
    val durationMin: Int,
    val streamUrl: String,
    val thumbUrl: String,
    val synopsis: String = ""
)

data class VodItem(
    val id: String,
    val title: String,
    val year: String,
    val genre: String,
    val duration: String,
    val rating: String,
    val synopsis: String,
    val posterUrl: String,
    val backdropUrl: String,
    val streamUrl: String,
    val categoryId: String,
    val categoryName: String,
    val isSeries: Boolean = false,
    val isKids: Boolean = false,
    val isDualAudio: Boolean = true,
    val trailerYoutubeId: String? = null,
    val trailerVideoUrl: String? = null,
    val seasons: Map<Int, List<VodEpisode>> = emptyMap()
)

data class SportGame(
    val id: String,
    val league: String,
    val homeTeam: String,
    val awayTeam: String,
    val score: String,
    val status: String,
    val channelId: String,
    val channelName: String,
    val isLive: Boolean = true
)

data class StandingRow(
    val pos: Int,
    val team: String,
    val points: Int,
    val played: Int,
    val wins: Int,
    val diff: String
)

data class RealityCamera(
    val id: String,
    val index: Int,
    val title: String,
    val streamUrl: String
)

data class UserProfile(
    val id: String,
    val name: String,
    val avatarKey: String,
    val isKids: Boolean = false
)

data class ContinueItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val thumbUrl: String,
    val positionMs: Long,
    val durationMs: Long,
    val isChannel: Boolean = false,
    val isSeries: Boolean = false,
    val season: Int = 1,
    val episode: Int = 1
) {
    val progressPercent: Int
        get() = if (durationMs > 0) ((positionMs * 100L) / durationMs).toInt().coerceIn(0, 100) else 0
}
