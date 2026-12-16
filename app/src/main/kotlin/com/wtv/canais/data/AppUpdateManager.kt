package com.wtv.canais.data

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.wtv.canais.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.security.MessageDigest

data class AppUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val notes: String,
    val mandatory: Boolean = false,
    val sha256: String? = null
)

sealed class UpdateCheckResult {
    data class UpdateAvailable(val info: AppUpdateInfo) : UpdateCheckResult()
    data object UpToDate : UpdateCheckResult()
    data object NotConfigured : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

object AppUpdateManager {

    private const val AUTO_CHECK_COOLDOWN_MS = 90_000L
    private var lastAutoCheckAtMs = 0L

    fun shouldRunAutoCheckThisSession(): Boolean {
        if (!SessionStore.autoCheckUpdates) return false
        val now = System.currentTimeMillis()
        return (now - lastAutoCheckAtMs) >= AUTO_CHECK_COOLDOWN_MS
    }

    fun markAutoCheckDone() {
        lastAutoCheckAtMs = System.currentTimeMillis()
    }

    fun resetAutoCheckCooldown() {
        lastAutoCheckAtMs = 0L
    }

    suspend fun checkForUpdate(
        manifestUrl: String = SessionStore.updateManifestUrl,
        currentVersionCode: Int = BuildConfig.VERSION_CODE,
        currentVersionName: String = BuildConfig.VERSION_NAME
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val url = manifestUrl.trim()
        if (url.isBlank()) return@withContext UpdateCheckResult.NotConfigured

        runCatching {
            val reqBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", "WTVCanais/${BuildConfig.VERSION_NAME}")
                .header("Cache-Control", "no-cache")
            if (url.contains("api.github.com", ignoreCase = true)) {
                reqBuilder.header("Accept", "application/vnd.github.raw+json")
            }
            val raw = XtreamClient.http.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                resp.body?.string() ?: ""
            }
            val parsed = parseManifest(raw, url)
                ?: throw IllegalStateException("Manifesto de atualização inválido")

            if (isNewerVersion(parsed, currentVersionCode, currentVersionName)) {
                UpdateCheckResult.UpdateAvailable(parsed)
            } else {
                UpdateCheckResult.UpToDate
            }
        }.getOrElse { err ->
            UpdateCheckResult.Error(err.message ?: "Falha ao verificar atualizações")
        }
    }

    fun parseManifest(rawJson: String, manifestUrl: String): AppUpdateInfo? {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return null
        var obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: return null

        // Format 0: GitHub Contents API wrapper (encoding == "base64", content == "...")
        if (obj.optString("encoding") == "base64" && obj.has("content") && !obj.has("apkUrl")) {
            val b64 = obj.optString("content").replace(Regex("""\s+"""), "")
            val decoded = XtreamClient.decodeEpgText(b64)
            obj = runCatching { JSONObject(decoded) }.getOrNull() ?: return null
        }

        // Format 1: Direct version.json manifest
        if (obj.has("apkUrl") || obj.has("apk_url") || obj.has("versionCode") || obj.has("version_code")) {
            val rawApk = obj.optString("apkUrl").ifBlank { obj.optString("apk_url") }
            val resolvedApk = resolveUrl(manifestUrl, rawApk)
            if (resolvedApk.isBlank()) return null

            val vCode = obj.optInt("versionCode", obj.optInt("version_code", 0))
            val vName = obj.optString("versionName")
                .ifBlank { obj.optString("version_name") }
                .ifBlank { if (vCode > 0) vCode.toString() else "Nova versão" }
            val notes = obj.optString("notes")
                .ifBlank { obj.optString("changelog") }
                .ifBlank { "Nova atualização disponível com melhorias e correções." }
            val mandatory = obj.optBoolean("mandatory", false)
            val sha = obj.optString("sha256").trim().ifBlank { null }

            return AppUpdateInfo(
                versionCode = vCode,
                versionName = vName,
                apkUrl = resolvedApk,
                notes = notes,
                mandatory = mandatory,
                sha256 = sha
            )
        }

        // Format 2: GitHub Releases API (/repos/{owner}/{repo}/releases/latest)
        if (obj.has("tag_name") && obj.has("assets")) {
            val tag = obj.optString("tag_name").trim().removePrefix("v").removePrefix("V")
            val assets = obj.optJSONArray("assets") ?: return null
            var apkDownloadUrl = ""
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val assetUrl = asset.optString("browser_download_url")
                val name = asset.optString("name").lowercase()
                if (assetUrl.isNotBlank() && (name.endsWith(".apk") || assetUrl.lowercase().endsWith(".apk"))) {
                    apkDownloadUrl = assetUrl
                    break
                }
            }
            if (apkDownloadUrl.isBlank()) return null

            val body = obj.optString("body").trim()
            val bodyCodeMatch = Regex("""(?i)versionCode\s*[:=]\s*(\d+)""").find(body)
            val vCode = bodyCodeMatch?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val notes = body.ifBlank { "Atualização $tag disponível." }

            return AppUpdateInfo(
                versionCode = vCode,
                versionName = tag.ifBlank { "Nova versão" },
                apkUrl = apkDownloadUrl,
                notes = notes,
                mandatory = false,
                sha256 = null
            )
        }

        return null
    }

    fun isNewerVersion(
        remote: AppUpdateInfo,
        currentVersionCode: Int,
        currentVersionName: String
    ): Boolean {
        if (remote.versionCode > 0) {
            return remote.versionCode > currentVersionCode
        }
        return compareSemVer(remote.versionName, currentVersionName) > 0
    }

    fun compareSemVer(a: String, b: String): Int {
        val pa = a.split(Regex("""[^0-9]+""")).filter { it.isNotBlank() }.map { it.toIntOrNull() ?: 0 }
        val pb = b.split(Regex("""[^0-9]+""")).filter { it.isNotBlank() }.map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(pa.size, pb.size)
        for (i in 0 until maxLen) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }

    fun resolveUrl(baseUrl: String, targetUrl: String): String {
        val t = targetUrl.trim()
        if (t.isBlank()) return ""
        if (t.startsWith("http://", ignoreCase = true) || t.startsWith("https://", ignoreCase = true)) {
            return t
        }
        return runCatching {
            URI(baseUrl).resolve(t).toString()
        }.getOrDefault(t)
    }

    suspend fun downloadApk(
        apkUrl: String,
        expectedSha256: String?,
        cacheDir: File,
        onProgress: (Int) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(cacheDir, "updates").apply { mkdirs() }
            val outFile = File(dir, "wtv_update.apk")
            if (outFile.exists()) outFile.delete()

            val req = Request.Builder()
                .url(apkUrl)
                .header("User-Agent", "WTVCanais/${BuildConfig.VERSION_NAME}")
                .build()

            val digest = if (!expectedSha256.isNullOrBlank()) MessageDigest.getInstance("SHA-256") else null

            XtreamClient.http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("Erro HTTP ${resp.code} ao baixar APK")
                val body = resp.body ?: throw IllegalStateException("Resposta vazia ao baixar APK")
                val total = body.contentLength()
                var downloaded = 0L
                val buf = ByteArray(16 * 1024)
                var lastPct = -1

                body.byteStream().use { input ->
                    FileOutputStream(outFile).use { output ->
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            digest?.update(buf, 0, read)
                            downloaded += read
                            if (total > 0) {
                                val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onProgress(pct)
                                }
                            }
                        }
                        output.flush()
                    }
                }
            }

            if (digest != null && !expectedSha256.isNullOrBlank()) {
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actual.equals(expectedSha256.trim(), ignoreCase = true)) {
                    outFile.delete()
                    throw IllegalStateException("Verificação SHA-256 falhou. Download corrompido.")
                }
            }
            onProgress(100)
            outFile
        }
    }

    fun canInstallPackages(activity: Activity): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            activity.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openInstallPermissionSettings(activity: Activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${activity.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            activity.startActivity(intent)
        }
    }

    fun installApk(activity: Activity, apkFile: File) {
        val uri = FileProvider.getUriForFile(
            activity,
            "${activity.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        activity.startActivity(intent)
    }
}
