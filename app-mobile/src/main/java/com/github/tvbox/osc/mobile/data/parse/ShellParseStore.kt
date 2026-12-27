package com.github.tvbox.osc.mobile.data.parse

import com.orhanobut.hawk.Hawk
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** 壳子自带解析（personal.34）：不依赖接口配置里的 parses，存本机 Hawk。 */
data class ShellParser(
    val id: String,
    val name: String,
    val url: String,
    /** 0 网页嗅探 1 JSON，与接口 parses 的 type 同义 */
    val type: Int = 0,
    val enabled: Boolean = true,
    /** 与接口 parses 的 ext 同义：JSON，可含 flag 与 header（UA/Referer 等），决定解析服务给的清晰度 */
    val ext: String = "",
    /** 与接口 parses 的 click 同义：网页解析要点的选择器/脚本 */
    val click: String = "",
)

/** 壳子解析与接口解析的调用先后 */
enum class ParsePriority(val label: String) {
    SHELL_FIRST("壳子解析优先"),
    CONFIG_FIRST("接口解析优先"),
    SHELL_ONLY("只用壳子解析"),
}

object ShellParseStore {
    private const val KEY_LIST = "shell_parsers"
    private const val KEY_PRIORITY = "shell_parse_priority"

    fun load(): List<ShellParser> = runCatching {
        val raw = Hawk.get<String?>(KEY_LIST, null) ?: return emptyList()
        val array = JSONArray(raw)
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val url = item.optString("url").trim()
            if (url.isEmpty()) return@mapNotNull null
            ShellParser(
                id = item.optString("id").ifBlank { UUID.randomUUID().toString() },
                name = item.optString("name").trim().ifBlank { "解析${index + 1}" },
                url = url,
                type = item.optInt("type", 0).coerceIn(0, 1),
                enabled = item.optBoolean("enabled", true),
                ext = item.optString("ext"),
                click = item.optString("click"),
            )
        }
    }.getOrDefault(emptyList())

    fun save(parsers: List<ShellParser>) {
        val array = JSONArray()
        parsers.forEach { parser ->
            array.put(
                JSONObject()
                    .put("id", parser.id)
                    .put("name", parser.name)
                    .put("url", parser.url)
                    .put("type", parser.type)
                    .put("enabled", parser.enabled)
                    .put("ext", parser.ext)
                    .put("click", parser.click),
            )
        }
        Hawk.put(KEY_LIST, array.toString())
    }

    var priority: ParsePriority
        get() = runCatching {
            ParsePriority.valueOf(Hawk.get(KEY_PRIORITY, ParsePriority.SHELL_FIRST.name))
        }.getOrDefault(ParsePriority.SHELL_FIRST)
        set(value) {
            Hawk.put(KEY_PRIORITY, value.name)
        }

    fun create(name: String, url: String, type: Int, ext: String = "", click: String = "") =
        ShellParser(UUID.randomUUID().toString(), name, url, type, enabled = true, ext = ext, click = click)
}
