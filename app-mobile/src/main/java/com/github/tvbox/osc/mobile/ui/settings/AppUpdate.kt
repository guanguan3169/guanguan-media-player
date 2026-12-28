package com.github.tvbox.osc.mobile.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

internal data class AppRelease(
    val version: String,
    val tag: String,
    val apkUrl: String,
    val apkName: String,
    val apkSize: Long,
    val notes: String,
)

/**
 * 内置在线更新：只认本仓库 sympl-x.y 的 Release 与 SYMPL-x.y.apk 资产，
 * 旧 personal-* 版本不会被误判成新版。
 */
internal object AppUpdate {
    private const val RELEASES_URL =
        "https://api.github.com/repos/guanguan3169/guanguan-media-player/releases?per_page=20"
    private val TAG_PATTERN = Regex("^sympl-(\\d+)\\.(\\d+)(?:\\.(\\d+))?$")

    suspend fun checkLatest(): AppRelease? = withContext(Dispatchers.IO) {
        val body = runCatching {
            val conn = URL(RELEASES_URL).openConnection() as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.requestMethod = "GET"
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("User-Agent", "SYMPL-Android")
            if (conn.responseCode !in 200..299) return@runCatching null
            conn.inputStream.bufferedReader().use { it.readText() }
        }.getOrNull() ?: return@withContext null
        runCatching { parseLatestRelease(JSONArray(body)) }.getOrNull()
    }

    suspend fun download(context: Context, release: AppRelease, onProgress: (Int) -> Unit): File =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "market-apks").apply { mkdirs() }
            val target = File(dir, release.apkName)
            if (target.isFile && release.apkSize > 0 && target.length() == release.apkSize) {
                onProgress(100)
                return@withContext target
            }
            val tmp = File(dir, release.apkName + ".part")
            tmp.delete()
            val conn = URL(release.apkUrl).openConnection() as HttpURLConnection
            conn.connectTimeout = 15000
            conn.readTimeout = 30000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "SYMPL-Android")
            if (conn.responseCode !in 200..299) error("下载失败 HTTP ${conn.responseCode}")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: release.apkSize
            var done = 0L
            var lastPercent = -1
            conn.inputStream.use { input ->
                tmp.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        done += read
                        if (total > 0) {
                            val percent = (done * 100 / total).toInt().coerceIn(0, 100)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                withContext(Dispatchers.Main) { onProgress(percent) }
                            }
                        }
                    }
                }
            }
            if (release.apkSize > 0 && tmp.length() != release.apkSize) {
                tmp.delete()
                error("下载不完整")
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            onProgress(100)
            target
        }

    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun requestInstallPermission(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    internal fun parseLatestRelease(releases: JSONArray): AppRelease? {
        var best: AppRelease? = null
        for (i in 0 until releases.length()) {
            val release = releases.optJSONObject(i) ?: continue
            if (release.optBoolean("draft") || release.optBoolean("prerelease")) continue
            val tag = release.optString("tag_name").trim()
            val match = TAG_PATTERN.matchEntire(tag) ?: continue
            val version = listOfNotNull(
                match.groupValues[1], match.groupValues[2], match.groupValues[3].takeIf { it.isNotEmpty() },
            ).joinToString(".")
            val assets = release.optJSONArray("assets") ?: continue
            var apk: JSONObject? = null
            for (j in 0 until assets.length()) {
                val asset = assets.optJSONObject(j) ?: continue
                val name = asset.optString("name")
                if (!name.endsWith(".apk", ignoreCase = true)) continue
                if (name.equals("SYMPL-$version.apk", ignoreCase = true)) {
                    apk = asset
                    break
                }
                if (apk == null && name.startsWith("SYMPL-", ignoreCase = true)) apk = asset
            }
            val asset = apk ?: continue
            val url = asset.optString("browser_download_url").trim()
            if (!url.startsWith("https://")) continue
            val candidate = AppRelease(
                version = version,
                tag = tag,
                apkUrl = url,
                apkName = asset.optString("name").ifBlank { "SYMPL-$version.apk" },
                apkSize = asset.optLong("size", 0L),
                notes = release.optString("body").trim(),
            )
            if (best == null || compareVersions(candidate.version, best.version) > 0) best = candidate
        }
        return best
    }

    internal fun compareVersions(a: String, b: String): Int {
        fun parts(version: String) = version.split('.').map { it.toIntOrNull() ?: 0 }
        val left = parts(a)
        val right = parts(b)
        for (i in 0 until maxOf(left.size, right.size)) {
            val diff = left.getOrElse(i) { 0 }.compareTo(right.getOrElse(i) { 0 })
            if (diff != 0) return diff
        }
        return 0
    }
}
