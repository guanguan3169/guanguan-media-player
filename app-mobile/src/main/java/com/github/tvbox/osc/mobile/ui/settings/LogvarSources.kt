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
        // 自动匹配仍使用第一个自定义接口，手动搜索可多选整个列表。
        DanmakuApi.setCustomApi(sources.firstOrNull()?.url.orEmpty())
    }

    internal fun decode(raw: String?, legacy: String): List<LogvarSource> {
        if (raw == null) return normalizeUrl(legacy)?.let {
            listOf(LogvarSource("custom", "自定义接口", it))
        }.orEmpty()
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
        // 与旧版 DanmakuApi 保持一致，兼容带历史 /87654321 后缀的链接。
        val text = value.trim().trimEnd('/').removeSuffix("/87654321").trimEnd('/')
        val uri = URI(text)
        text.takeIf {
            uri.scheme?.lowercase() in listOf("http", "https") &&
                !uri.host.isNullOrBlank() && uri.rawQuery == null && uri.rawFragment == null
        }
    }.getOrNull()

    fun create(name: String, url: String) = LogvarSource(UUID.randomUUID().toString(), name, url)
}
