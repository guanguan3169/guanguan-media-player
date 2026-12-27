package com.github.tvbox.osc.mobile.ui.settings

import com.github.tvbox.osc.api.DanmakuApi
import com.orhanobut.hawk.Hawk
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.UUID

internal data class LogvarSource(val id: String, val name: String, val url: String)

/** 设置页与弹幕搜索共用；旧版单地址只在尚未保存列表时迁移。 */
internal object LogvarSources {
    private const val KEY = "mobile_logvar_sources"

    fun load(): List<LogvarSource> = decode(
        Hawk.get<String?>(KEY, null),
        Hawk.get<String?>("danmu_api", null).orEmpty(),
    )

    fun save(sources: List<LogvarSource>) {
        Hawk.put(KEY, encode(sources))
        // 自动匹配用全部自定义接口竞速（换行分隔），手动搜索可多选整个列表。
        DanmakuApi.setCustomApi(sources.joinToString("\n") { it.url })
    }

    internal fun decode(raw: String?, legacy: String): List<LogvarSource> {
        if (raw == null) return legacy.split(Regex("[\\s;,]+")).mapNotNull { normalizeUrl(it) }
            .distinct().mapIndexed { i, url -> LogvarSource(if (i == 0) "custom" else "custom-${i + 1}", "自定义接口${if (i == 0) "" else (i + 1).toString()}", url) }
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val item = array.getJSONObject(index)
                val url = normalizeUrl(item.optString("url")) ?: return@mapNotNull null
                val id = item.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                LogvarSource(id, item.optString("name").ifBlank { "LogVar 接口" }, url)
            }.distinctBy { it.url }
        }.getOrDefault(emptyList())
    }

    internal fun encode(sources: List<LogvarSource>): String = JSONArray().apply {
        sources.forEach { source ->
            put(JSONObject().put("id", source.id).put("name", source.name).put("url", source.url))
        }
    }.toString()

    internal fun normalizeUrl(value: String): String? = runCatching {
        // /87654321 段拼 /api/v2 前必须剥掉（与微光一致），带上服务端回 502
        val text = value.trim().trimEnd('/').removeSuffix("/87654321")
        val uri = URI(text)
        text.takeIf {
            uri.scheme?.lowercase() in listOf("http", "https") &&
                !uri.host.isNullOrBlank() && uri.rawQuery == null && uri.rawFragment == null
        }
    }.getOrNull()

    fun create(name: String, url: String) = LogvarSource(UUID.randomUUID().toString(), name, url)
}
