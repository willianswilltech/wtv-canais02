package com.wtv.canais.data

import android.content.Context
import android.content.SharedPreferences
import com.wtv.canais.BuildConfig
import com.wtv.canais.R
import com.wtv.canais.model.ContinueItem
import com.wtv.canais.model.QualityTier
import com.wtv.canais.model.SourceMode
import com.wtv.canais.model.UserProfile
import org.json.JSONArray
import org.json.JSONObject

object SessionStore {
    private const val PREF_NAME = "wtv_canais_prefs"
    private lateinit var prefs: SharedPreferences

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        if (!prefs.contains("profiles_json")) {
            val defaults = listOf(
                UserProfile("p1", "Principal", "arara_azul", false),
                UserProfile("p2", "Kids", "pinguim", true)
            )
            saveProfiles(defaults)
            setActiveProfileId("p1")
        }
        if (!prefs.contains("device_mac_code")) {
            prefs.edit().putString("device_mac_code", DeviceMacHelper.resolveOrGenerateDeviceMac(context)).apply()
        }
    }

    var brandName: String
        get() = prefs.getString("brand_name", "WTV CANAIS") ?: "WTV CANAIS"
        set(v) = prefs.edit().putString("brand_name", v.ifBlank { "WTV CANAIS" }).apply()

    var planLabel: String
        get() = prefs.getString("plan_label", "VIP") ?: "VIP"
        set(v) = prefs.edit().putString("plan_label", v).apply()

    var isActivated: Boolean
        get() = prefs.getBoolean("is_activated", false)
        set(v) = prefs.edit().putBoolean("is_activated", v).apply()

    val deviceMacCode: String
        get() = prefs.getString("device_mac_code", "02:00:00:00:00:01") ?: "02:00:00:00:00:01"

    var macApiUrlTemplate: String
        get() {
            val saved = prefs.getString("mac_api_url_template", null)
            return if (!saved.isNullOrBlank()) saved else BuildConfig.DEFAULT_MAC_API_URL
        }
        set(v) = prefs.edit().putString("mac_api_url_template", v.trim()).apply()

    fun applyMacPayload(payload: MacIncomingPayload) {
        if (payload.brandName.isNotBlank()) {
            brandName = payload.brandName
        }
        when {
            payload.m3uUrl.isNotBlank() -> {
                m3uUrl = payload.m3uUrl
                sourceMode = SourceMode.M3U_URL
            }
            payload.m3uText.isNotBlank() -> {
                m3uText = payload.m3uText
                sourceMode = SourceMode.M3U_TEXT
            }
            payload.xtreamServer.isNotBlank() && payload.xtreamUser.isNotBlank() -> {
                xtreamServer = payload.xtreamServer
                xtreamUser = payload.xtreamUser
                xtreamPass = payload.xtreamPass
                sourceMode = SourceMode.XTREAM
            }
        }
        planLabel = "VIP"
        isActivated = true
    }

    var activationCode: String
        get() = prefs.getString("activation_code", "DEMO-WTV-2026") ?: ""
        set(v) = prefs.edit().putString("activation_code", v).apply()

    var sourceMode: SourceMode
        get() = runCatching {
            SourceMode.valueOf(prefs.getString("source_mode", SourceMode.DEMO.name) ?: SourceMode.DEMO.name)
        }.getOrDefault(SourceMode.DEMO)
        set(v) = prefs.edit().putString("source_mode", v.name).apply()

    var m3uUrl: String
        get() = prefs.getString("m3u_url", "") ?: ""
        set(v) = prefs.edit().putString("m3u_url", v.trim()).apply()

    var m3uText: String
        get() = prefs.getString("m3u_text", "") ?: ""
        set(v) = prefs.edit().putString("m3u_text", v).apply()

    var xtreamServer: String
        get() = prefs.getString("xtream_server", "") ?: ""
        set(v) = prefs.edit().putString("xtream_server", v.trim().trimEnd('/')).apply()

    var xtreamUser: String
        get() = prefs.getString("xtream_user", "") ?: ""
        set(v) = prefs.edit().putString("xtream_user", v.trim()).apply()

    var xtreamPass: String
        get() = prefs.getString("xtream_pass", "") ?: ""
        set(v) = prefs.edit().putString("xtream_pass", v).apply()

    var parentalPin: String
        get() = prefs.getString("parental_pin", "0000") ?: "0000"
        set(v) = prefs.edit().putString("parental_pin", v).apply()

    var audioPreference: String
        get() = prefs.getString("audio_pref", "Dublado") ?: "Dublado"
        set(v) = prefs.edit().putString("audio_pref", v).apply()

    var subtitleSizeSp: Int
        get() = prefs.getInt("sub_size_sp", 18)
        set(v) = prefs.edit().putInt("sub_size_sp", v).apply()

    var subtitleColorHex: String
        get() = prefs.getString("sub_color", "#FFFFFF") ?: "#FFFFFF"
        set(v) = prefs.edit().putString("sub_color", v).apply()

    var defaultQuality: String
        get() = QualityTier.fromPreference(prefs.getString("default_quality", "Auto")).let {
            if (it == QualityTier.AUTO) "Auto" else it.shortLabel
        }
        set(v) = prefs.edit().putString("default_quality", v).apply()

    fun getChannelQualityPref(channelId: String): QualityTier {
        val raw = prefs.getString("channel_quality_${getActiveProfileId()}_$channelId", null)
        return if (raw.isNullOrBlank()) QualityTier.fromPreference(defaultQuality) else QualityTier.fromPreference(raw)
    }

    fun setChannelQualityPref(channelId: String, tier: QualityTier) {
        val value = if (tier == QualityTier.AUTO) "Auto" else tier.shortLabel
        prefs.edit().putString("channel_quality_${getActiveProfileId()}_$channelId", value).apply()
    }

    var diagnosticsEnabled: Boolean
        get() = prefs.getBoolean("diagnostics_enabled", false)
        set(v) = prefs.edit().putBoolean("diagnostics_enabled", v).apply()

    var updateManifestUrl: String
        get() {
            val saved = prefs.getString("update_manifest_url", null)
            return if (!saved.isNullOrBlank()) saved else BuildConfig.DEFAULT_UPDATE_URL
        }
        set(v) = prefs.edit().putString("update_manifest_url", v.trim()).apply()

    var autoCheckUpdates: Boolean
        get() = prefs.getBoolean("auto_check_updates", true)
        set(v) = prefs.edit().putBoolean("auto_check_updates", v).apply()

    var dismissedUpdateVersionCode: Int
        get() = prefs.getInt("dismissed_update_version_code", 0)
        set(v) = prefs.edit().putInt("dismissed_update_version_code", v).apply()

    var lastChannelId: String?
        get() = prefs.getString("last_channel_${getActiveProfileId()}", null)
        set(v) = prefs.edit().putString("last_channel_${getActiveProfileId()}", v).apply()

    fun getActiveProfileId(): String = prefs.getString("active_profile_id", "p1") ?: "p1"

    fun setActiveProfileId(id: String) {
        prefs.edit().putString("active_profile_id", id).apply()
    }

    fun getActiveProfile(): UserProfile {
        val list = getProfiles()
        return list.firstOrNull { it.id == getActiveProfileId() } ?: list.first()
    }

    fun getProfiles(): List<UserProfile> {
        val raw = prefs.getString("profiles_json", "[]") ?: "[]"
        val arr = JSONArray(raw)
        val out = mutableListOf<UserProfile>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(
                UserProfile(
                    id = o.optString("id", "p$i"),
                    name = o.optString("name", "Perfil"),
                    avatarKey = o.optString("avatarKey", "arara_azul"),
                    isKids = o.optBoolean("isKids", false)
                )
            )
        }
        return out
    }

    fun saveProfiles(list: List<UserProfile>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("avatarKey", p.avatarKey)
                put("isKids", p.isKids)
            })
        }
        prefs.edit().putString("profiles_json", arr.toString()).apply()
    }

    fun avatarDrawable(key: String): Int = when (key) {
        "arara_azul" -> R.drawable.avatar_arara_azul
        "astronauta" -> R.drawable.avatar_astronauta
        "capivara" -> R.drawable.avatar_capivara
        "dj" -> R.drawable.avatar_dj
        "dragao" -> R.drawable.avatar_dragao
        "exploradora" -> R.drawable.avatar_exploradora
        "onca" -> R.drawable.avatar_onca
        "pinguim" -> R.drawable.avatar_pinguim
        "robo_ceramica" -> R.drawable.avatar_robo_ceramica
        else -> R.drawable.avatar_arara_azul
    }

    val avatarKeys = listOf(
        "arara_azul" to "Arara Azul",
        "astronauta" to "Astronauta",
        "capivara" to "Capivara",
        "dj" to "DJ",
        "dragao" to "Dragão",
        "exploradora" to "Exploradora",
        "onca" to "Onça-pintada",
        "pinguim" to "Pinguim",
        "robo_ceramica" to "Robô Cerâmica"
    )

    // Favorites per profile
    fun getFavoriteChannelIds(): Set<String> {
        return prefs.getStringSet("fav_channels_${getActiveProfileId()}", emptySet()) ?: emptySet()
    }

    fun toggleFavoriteChannel(id: String): Boolean {
        val set = getFavoriteChannelIds().toMutableSet()
        val added = if (set.contains(id)) {
            set.remove(id); false
        } else {
            set.add(id); true
        }
        prefs.edit().putStringSet("fav_channels_${getActiveProfileId()}", set).apply()
        return added
    }

    fun getFavoriteVodIds(): Set<String> {
        return prefs.getStringSet("fav_vod_${getActiveProfileId()}", emptySet()) ?: emptySet()
    }

    fun toggleFavoriteVod(id: String): Boolean {
        val set = getFavoriteVodIds().toMutableSet()
        val added = if (set.contains(id)) {
            set.remove(id); false
        } else {
            set.add(id); true
        }
        prefs.edit().putStringSet("fav_vod_${getActiveProfileId()}", set).apply()
        return added
    }

    // Continue watching per profile
    fun getContinueWatching(): List<ContinueItem> {
        val raw = prefs.getString("cw_${getActiveProfileId()}", "[]") ?: "[]"
        val arr = JSONArray(raw)
        val out = mutableListOf<ContinueItem>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(
                ContinueItem(
                    id = o.optString("id"),
                    title = o.optString("title"),
                    subtitle = o.optString("subtitle"),
                    thumbUrl = o.optString("thumbUrl"),
                    positionMs = o.optLong("positionMs"),
                    durationMs = o.optLong("durationMs"),
                    isChannel = o.optBoolean("isChannel"),
                    isSeries = o.optBoolean("isSeries"),
                    season = o.optInt("season", 1),
                    episode = o.optInt("episode", 1)
                )
            )
        }
        return out
    }

    fun upsertContinueWatching(item: ContinueItem) {
        val list = getContinueWatching().filterNot { it.id == item.id }.toMutableList()
        list.add(0, item)
        val trimmed = list.take(20)
        val arr = JSONArray()
        trimmed.forEach { c ->
            arr.put(JSONObject().apply {
                put("id", c.id)
                put("title", c.title)
                put("subtitle", c.subtitle)
                put("thumbUrl", c.thumbUrl)
                put("positionMs", c.positionMs)
                put("durationMs", c.durationMs)
                put("isChannel", c.isChannel)
                put("isSeries", c.isSeries)
                put("season", c.season)
                put("episode", c.episode)
            })
        }
        prefs.edit().putString("cw_${getActiveProfileId()}", arr.toString()).apply()
    }

    fun getVodProgress(vodId: String): ContinueItem? =
        getContinueWatching().firstOrNull { it.id == vodId }

    fun clearContinueWatching() {
        prefs.edit().remove("cw_${getActiveProfileId()}").apply()
    }
}
