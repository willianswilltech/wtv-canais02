package com.wtv.canais.data

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import com.wtv.canais.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.MessageDigest
import java.util.Locale

data class MacIncomingPayload(
    val m3uUrl: String = "",
    val m3uText: String = "",
    val xtreamServer: String = "",
    val xtreamUser: String = "",
    val xtreamPass: String = "",
    val brandName: String = ""
) {
    fun hasValidSource(): Boolean {
        return m3uUrl.isNotBlank() ||
            m3uText.isNotBlank() ||
            (xtreamServer.isNotBlank() && xtreamUser.isNotBlank())
    }
}

sealed class MacFetchResult {
    data class Found(val payload: MacIncomingPayload) : MacFetchResult()
    data object NotFound : MacFetchResult()
    data object NotConfigured : MacFetchResult()
    data class Error(val message: String) : MacFetchResult()
}

object DeviceMacHelper {

    @SuppressLint("HardwareIds")
    fun resolveOrGenerateDeviceMac(context: Context): String {
        // 1. Check real hardware MAC from eth0 / wlan0 (often exposed on Android TV Boxes)
        val hardwareMac = readHardwareInterfaceMac()
        if (hardwareMac != null) return hardwareMac

        // 2. Fallback: deterministic locally administered MAC (XX:XX:XX:XX:XX:XX) from ANDROID_ID
        val androidId = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty().ifBlank { java.util.UUID.randomUUID().toString() }

        return deriveMacFromSeed(androidId)
    }

    private fun readHardwareInterfaceMac(): String? {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            val preferred = interfaces.sortedBy { iface ->
                when {
                    iface.name.startsWith("eth", true) -> 0
                    iface.name.startsWith("wlan", true) -> 1
                    else -> 2
                }
            }
            for (iface in preferred) {
                if (iface.isLoopback) continue
                val bytes = iface.hardwareAddress ?: continue
                if (bytes.size != 6) continue
                val formatted = bytes.joinToString(":") { "%02X".format(it) }
                if (formatted != "02:00:00:00:00:00" && formatted != "00:00:00:00:00:00") {
                    return formatted
                }
            }
            null
        }.getOrNull()
    }

    fun deriveMacFromSeed(seed: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest("wtv-mac-$seed".toByteArray(Charsets.UTF_8))
        val bytes = digest.copyOfRange(0, 6)
        // Set locally-administered unicast bit so it's always a valid non-placeholder MAC
        bytes[0] = ((bytes[0].toInt() and 0xFE) or 0x02).toByte()
        return bytes.joinToString(":") { "%02X".format(it) }
    }

    fun normalizeMac(raw: String): String {
        return raw.trim().replace(Regex("""[^0-9A-Fa-f]"""), "").lowercase(Locale.ROOT)
    }

    fun formatMacColon(raw: String): String {
        val hex = normalizeMac(raw).uppercase(Locale.ROOT)
        if (hex.length != 12) return raw.trim().uppercase(Locale.ROOT)
        return hex.chunked(2).joinToString(":")
    }

    fun getLocalIpv4Address(): String? {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            for (iface in interfaces) {
                if (iface.isLoopback || !iface.isUp) continue
                for (addr in iface.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val host = addr.hostAddress ?: continue
                        if (!host.startsWith("169.254.")) return host
                    }
                }
            }
            null
        }.getOrNull()
    }

    fun buildMacLookupUrl(template: String, macCode: String): String {
        val t = template.trim()
        if (t.isBlank()) return ""
        val cleanHex = normalizeMac(macCode)
        val colonMac = formatMacColon(macCode)
        return t.replace("{MAC}", cleanHex)
            .replace("{mac}", cleanHex)
            .replace("{MAC_COLON}", colonMac)
    }

    fun parseRemoteMacJson(rawJson: String): MacIncomingPayload? {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return null
        // Support plain M3U directly if someone hosts raw #EXTM3U per MAC
        if (trimmed.startsWith("#EXTM3U", ignoreCase = true)) {
            return MacIncomingPayload(m3uText = trimmed)
        }
        val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: return null
        val payload = MacIncomingPayload(
            m3uUrl = obj.optString("m3uUrl").ifBlank { obj.optString("m3u_url").ifBlank { obj.optString("url") } }.trim(),
            m3uText = obj.optString("m3uText").ifBlank { obj.optString("m3u_text") },
            xtreamServer = obj.optString("xtreamServer").ifBlank { obj.optString("xtream_server").ifBlank { obj.optString("server") } }.trim(),
            xtreamUser = obj.optString("xtreamUser").ifBlank { obj.optString("xtream_user").ifBlank { obj.optString("user") } }.trim(),
            xtreamPass = obj.optString("xtreamPass").ifBlank { obj.optString("xtream_pass").ifBlank { obj.optString("pass") } },
            brandName = obj.optString("brandName").ifBlank { obj.optString("brand") }.trim()
        )
        return if (payload.hasValidSource()) payload else null
    }

    suspend fun fetchPlaylistForMac(
        macCode: String,
        templateUrl: String = SessionStore.macApiUrlTemplate
    ): MacFetchResult = withContext(Dispatchers.IO) {
        val url = buildMacLookupUrl(templateUrl, macCode)
        if (url.isBlank()) return@withContext MacFetchResult.NotConfigured

        runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "WTVCanais/${BuildConfig.VERSION_NAME}")
                .header("Cache-Control", "no-cache")
                .build()
            XtreamClient.http.newCall(req).execute().use { resp ->
                if (resp.code == 404) return@withContext MacFetchResult.NotFound
                if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                val body = resp.body?.string() ?: ""
                val parsed = parseRemoteMacJson(body) ?: return@withContext MacFetchResult.NotFound
                MacFetchResult.Found(parsed)
            }
        }.getOrElse { err ->
            MacFetchResult.Error(err.message ?: "Erro ao buscar lista para o MAC")
        }
    }
}
