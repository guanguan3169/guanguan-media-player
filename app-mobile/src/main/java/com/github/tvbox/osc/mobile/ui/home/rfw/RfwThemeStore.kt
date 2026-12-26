package com.github.tvbox.osc.mobile.ui.home.rfw

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Environment
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.util.HawkConfig
import com.github.tvbox.osc.util.HistoryHelper
import com.github.tvbox.osc.mobile.data.HomeUiState
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class RfwThemeKind(val label: String) { Builtin("内置"), User("我的"), External("外部") }

/** 一个可用的主题文件 */
data class RfwTheme(
    val id: String,
    val name: String,
    val builtin: Boolean,
    val source: String,
    val description: String = "",
    val kind: RfwThemeKind = if (builtin) RfwThemeKind.Builtin else RfwThemeKind.User,
    val updatedAt: Long = 0L,
) {
    val editable: Boolean get() = kind == RfwThemeKind.User

    /** 主题头注释里描述的轮播类型，卡片上的小标签 */
    val tags: List<String>
        get() {
            val text = description + "\n" + source.lineSequence().take(6).joinToString("\n")
            val out = ArrayList<String>()
            when {
                text.contains("无轮播") -> out += "无轮播"
                text.contains("层叠") -> out += "层叠轮播"
                text.contains("超高") -> out += "超高轮播"
                text.contains("窄") -> out += "窄轮播"
                text.contains("矮") || text.contains("低矮") -> out += "矮轮播"
                text.contains("胖") -> out += "胖轮播"
                text.contains("纤长") -> out += "纤长轮播"
                source.contains("PeekCarousel") -> out += "轮播"
            }
            if (source.contains("PeekImmersive") || text.contains("取色")) out += "沉浸取色"
            if (source.contains("PeekGlass")) out += "毛玻璃"
            if (RfwTmdbFlags.usedBy(source)) out += "TMDB"
            if (Regex("""widget\s+skins\s*\{""").containsMatchIn(source)) out += "多风格"
            return out
        }
}

/**
 * 主题仓库与启用规则。
 *  - 内置：assets/home_themes，只读（内容与 PeekPro 1.6.3 逐字一致）
 *  - 我的：应用私有目录 files/home_themes，可编辑；导入、新建、复制都存在这里
 *  - 外部：/sdcard/Koreplay/home_themes，只读扫描，方便电脑上改完直接丢进去
 * 规则列表按顺序比较，第一条命中的主题生效；总开关关掉时一律用壳子自带首页。
 */
object RfwThemeStore {

    private const val ASSET_DIR = "home_themes"
    private const val EXTERNAL_DIR = "Koreplay/home_themes"
    private const val USER_DIR = "home_themes"
    private const val KEY_LEGACY_ACTIVE = "home_rfw_theme"
    private const val KEY_RULES = "home_rfw_rules"
    private const val KEY_ENABLED = "home_rfw_enabled"
    private const val KEY_META = "home_rfw_meta"
    /** 调试包专用：adb 写这个文件即可切主题，方便逐套截图比对 */
    private const val DEBUG_OVERRIDE = "rfw_theme_override.txt"

    /** 资源文件名（不含扩展名）→ 显示名，按 PeekPro 内置顺序 */
    private val BUILTIN_ORDER = listOf(
        "霓虹夜航" to "霓虹夜航",
        "雪境玻璃" to "雪境玻璃",
        "赤焰影院" to "赤焰影院",
        "墨白极简" to "墨白极简",
        "银幕杂志" to "银幕杂志",
        "复古录像厅" to "复古录像厅",
        "绿幕终端" to "绿幕终端",
        "柔彩气泡" to "柔彩气泡",
        "横向影廊" to "横向影廊",
        "午夜榜单" to "午夜榜单",
        "极光棱镜" to "极光棱镜",
        "像素街机" to "像素街机",
        "云幕典藏-竖版轮播" to "云幕典藏",
        "暖阳影廊-明亮层叠" to "暖阳影廊",
        "沉浸光影-动态取色" to "沉浸光影",
        "百变Emby-多风格分区" to "百变Emby",
        "ANIBK番组百科" to "ANIBK 番组百科",
        "蓝天白云" to "蓝天白云",
    )

    private val _revision = MutableStateFlow(0)
    /** 主题文件或规则变了就加一，首页和 DIY 页据此重新读取 */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    @Volatile private var themesCache: List<RfwTheme>? = null
    private val compiled = HashMap<String, RfwCompiledTheme>()

    /** 最近一次首页数据，主题预览可选“真实数据” */
    @Volatile var latestHomeState: HomeUiState? = null

    private fun bump() {
        themesCache = null
        _revision.value = _revision.value + 1
    }

    // ------------------------------------------------------------ 主题

    fun externalDirectory(): File = File(Environment.getExternalStorageDirectory(), EXTERNAL_DIR)

    private fun userDir(context: Context) = File(context.filesDir, USER_DIR).apply { mkdirs() }

    fun list(context: Context): List<RfwTheme> {
        themesCache?.let { return it }
        val all = builtin(context) + user(context) + external()
        themesCache = all
        return all
    }

    fun find(context: Context, id: String): RfwTheme? = list(context).firstOrNull { it.id == id || it.name == id }

    private fun builtin(context: Context): List<RfwTheme> {
        // 正式包的 home_themes 在 UI 插件里，只有 Application 的 assets 挂到了插件资源
        val assets = context.applicationContext.assets
        val files = assets.list(ASSET_DIR).orEmpty()
            .filter { it.endsWith(".rfwtxt", true) }
            .map { it.removeSuffix(".rfwtxt") }
            .toSet()
        val ordered = BUILTIN_ORDER.filter { it.first in files } +
            (files - BUILTIN_ORDER.map { it.first }.toSet()).sorted().map { it to it }
        return ordered.mapNotNull { (file, name) ->
            runCatching {
                val text = assets.open("$ASSET_DIR/$file.rfwtxt").bufferedReader().use { it.readText() }
                RfwTheme(file, name, true, text, description(text), RfwThemeKind.Builtin)
            }.getOrNull()
        }
    }

    private fun user(context: Context): List<RfwTheme> {
        val meta = readMeta()
        return userDir(context).listFiles().orEmpty()
            .filter { it.isFile && it.name.endsWith(".rfwtxt") }
            .mapNotNull { file ->
                runCatching {
                    val id = file.nameWithoutExtension
                    val text = file.readText()
                    val m = meta.optJSONObject(id)
                    RfwTheme(
                        id = id,
                        name = m?.optString("name")?.takeIf { it.isNotBlank() } ?: id,
                        builtin = false,
                        source = text,
                        description = m?.optString("description")?.takeIf { it.isNotBlank() } ?: description(text),
                        kind = RfwThemeKind.User,
                        updatedAt = file.lastModified(),
                    )
                }.getOrNull()
            }
            .sortedByDescending { it.updatedAt }
    }

    private fun external(): List<RfwTheme> =
        runCatching { externalDirectory().listFiles().orEmpty() }.getOrDefault(emptyArray())
            .filter { it.isFile && (it.name.endsWith(".rfwtxt", true) || it.name.endsWith(".peeklayout", true)) }
            .sortedBy { it.name }
            .mapNotNull { file ->
                runCatching {
                    val text = file.readText()
                    RfwTheme("ext_" + file.nameWithoutExtension, file.nameWithoutExtension, false, text, description(text), RfwThemeKind.External, file.lastModified())
                }.getOrNull()
            }

    private fun readMeta(): JSONObject = runCatching { JSONObject(Hawk.get(KEY_META, "{}")) }.getOrDefault(JSONObject())

    private fun writeMeta(block: (JSONObject) -> Unit) {
        val meta = readMeta()
        block(meta)
        Hawk.put(KEY_META, meta.toString())
    }

    /** 新建/导入/复制：都落到“我的主题” */
    fun createUserTheme(context: Context, name: String, source: String, description: String = ""): RfwTheme {
        val id = "u" + System.currentTimeMillis().toString(36)
        File(userDir(context), "$id.rfwtxt").writeText(RfwCompiledTheme.normalize(source))
        writeMeta { it.put(id, JSONObject().put("name", name.trim().ifEmpty { "未命名主题" }).put("description", description)) }
        bump()
        return find(context, id)!!
    }

    fun saveSource(context: Context, id: String, source: String) {
        val file = File(userDir(context), "$id.rfwtxt")
        if (!file.exists()) return
        file.writeText(RfwCompiledTheme.normalize(source))
        synchronized(compiled) { compiled.keys.removeAll { it.startsWith("$id#") } }
        bump()
    }

    fun rename(id: String, name: String, description: String) {
        writeMeta { it.put(id, JSONObject().put("name", name.trim().ifEmpty { "未命名主题" }).put("description", description.trim())) }
        bump()
    }

    fun delete(context: Context, id: String) {
        File(userDir(context), "$id.rfwtxt").delete()
        writeMeta { it.remove(id) }
        setRules(rules().filterNot { it.themeId == id })
        bump()
    }

    fun refresh() {
        apiOptionsMemo = null
        siteOptionsMemo = null
        bump()
    }

    /** 后台预热：读主题文件 + 解析，进入 DIY 或首页切主题时不再卡主线程 */
    suspend fun prewarm(context: Context) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        val themes = list(context)
        apiOptions()
        siteOptions()
        themes.forEach { runCatching { compile(it) } }
        // 主题文件没了的规则顺手清掉，规则页不再出现「已删除的主题」
        pruneOrphanRules(context)
    }

    /** 解析结果按主题 id + 源码哈希缓存，首页切站源、转屏都不再重复解析 */
    fun compile(theme: RfwTheme): RfwCompiledTheme? {
        val key = "${theme.id}#${theme.source.hashCode()}"
        synchronized(compiled) { compiled[key]?.let { return it } }
        val result = RfwCompiledTheme.compile(theme) ?: return null
        synchronized(compiled) { compiled[key] = result }
        return result
    }

    // ------------------------------------------------------------ 规则

    fun enabled(): Boolean = Hawk.get(KEY_ENABLED, true)

    // ------------------------------------------------------------ 多风格

    /** 主题里选中的风格 id；没选过是空串（用第一套） */
    fun skin(themeId: String): String = Hawk.get("home_rfw_skin_$themeId", "").orEmpty()

    fun setSkin(themeId: String, skinId: String) = Hawk.put("home_rfw_skin_$themeId", skinId)

    /** 规则命中的主题 id（[themes] 里找不到的忽略） */
    fun activeIds(): Set<String> = rules().filter { it.enabled }.map { it.themeId }.toSet()

    fun setEnabled(value: Boolean) {
        Hawk.put(KEY_ENABLED, value)
        bump()
    }

    @Volatile private var rulesCache: List<RfwThemeRule>? = null

    fun rules(): List<RfwThemeRule> {
        rulesCache?.let { return it }
        migrateLegacy()
        val list = runCatching {
            val arr = JSONArray(Hawk.get(KEY_RULES, "[]"))
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(RfwThemeRule::fromJson) }
        }.getOrDefault(emptyList()).distinctBy { it.themeId }
        rulesCache = list
        return list
    }

    fun setRules(rules: List<RfwThemeRule>) {
        val list = rules.distinctBy { it.themeId }
        Hawk.put(KEY_RULES, JSONArray(list.map { it.toJson() }).toString())
        rulesCache = list
        bump()
    }

    fun rule(themeId: String): RfwThemeRule? = rules().firstOrNull { it.themeId == themeId }

    /** 新增或更新一条规则；新规则按精确度插入，越精确越靠前 */
    fun upsertRule(rule: RfwThemeRule) {
        val list = rules().toMutableList()
        val index = list.indexOfFirst { it.themeId == rule.themeId }
        if (index >= 0) {
            list[index] = rule
        } else {
            val at = list.indexOfFirst { it.specificity < rule.specificity }.let { if (it < 0) list.size else it }
            list.add(at, rule)
        }
        setRules(list)
    }

    fun removeRule(themeId: String) = setRules(rules().filterNot { it.themeId == themeId })

    /**
     * 主题已经不在的规则：用户在外置目录删了文件、换版本改了名字、覆盖导入换了 id 都会留下这种。
     * 读不到外置目录时不判外置主题的死活，免得好好的规则被一次权限问题清空。
     */
    fun pruneOrphanRules(context: Context): Int {
        // 旧版规则里存的是显示名，id 和名字都算数
        val known = list(context).flatMap { listOf(it.id, it.name) }.toSet()
        val readable = externalReadable()
        val all = rules()
        val kept = all.filterNot { isOrphanRule(it, known, readable) }
        if (kept.size == all.size) return 0
        setRules(kept)
        return all.size - kept.size
    }

    fun isOrphanRule(rule: RfwThemeRule, knownThemes: Set<String>, externalReadable: Boolean = true): Boolean =
        rule.themeId !in knownThemes && (externalReadable || !rule.themeId.startsWith("ext_"))

    private fun externalReadable(): Boolean =
        runCatching { externalDirectory().listFiles() }.getOrNull() != null

    fun moveRule(themeId: String, delta: Int) {
        val list = rules().toMutableList()
        val from = list.indexOfFirst { it.themeId == themeId }
        if (from < 0) return
        val to = (from + delta).coerceIn(0, list.lastIndex)
        if (to == from) return
        list.add(to, list.removeAt(from))
        setRules(list)
    }

    /** 按精确度重新排序（稳定排序，同精确度保持原顺序） */
    fun sortRulesBySpecificity() = setRules(rules().sortedByDescending { it.specificity })

    /** 当前环境下生效的规则与主题；总开关关闭、没有命中时返回 null */
    fun resolve(context: Context, ctx: RfwContext): Pair<RfwThemeRule, RfwTheme>? {
        debugOverride(context)?.let { id ->
            if (id == "-") return null
            val theme = find(context, id) ?: return null
            return RfwThemeRule(theme.id) to theme
        }
        if (!enabled()) return null
        val themes = list(context)
        rules().forEach { rule ->
            if (rule.matches(ctx)) {
                val theme = themes.firstOrNull { it.id == rule.themeId } ?: return@forEach
                return rule to theme
            }
        }
        return null
    }

    /** 规则 [index] 会不会被前面一条“无条件”规则整个挡住 */
    fun shadowedBy(rules: List<RfwThemeRule>, index: Int): RfwThemeRule? =
        rules.take(index).firstOrNull { it.enabled && it.isUnconditional }

    /** 兼容旧版“只能启用一个”的设置：转成一条全局规则 */
    private fun migrateLegacy() {
        val legacy = Hawk.get<String>(KEY_LEGACY_ACTIVE, "").orEmpty()
        if (legacy.isBlank()) return
        Hawk.delete(KEY_LEGACY_ACTIVE)
        if (!Hawk.contains(KEY_RULES)) {
            Hawk.put(KEY_RULES, JSONArray(listOf(RfwThemeRule(legacy).toJson())).toString())
        }
    }

    private fun debugOverride(context: Context): String? {
        if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return null
        val file = File(context.getExternalFilesDir(null), DEBUG_OVERRIDE)
        return runCatching { file.takeIf { it.isFile }?.readText()?.trim()?.takeIf { it.isNotEmpty() } }.getOrNull()
    }

    private fun description(source: String): String =
        source.lineSequence()
            .firstOrNull { it.trimStart().startsWith("//") }
            ?.trimStart()?.removePrefix("//")?.trim()
            ?.substringAfter("：")?.trim()
            .orEmpty()

    // ------------------------------------------------------------ 接口与站源（规则编辑器用）

    data class Option(val key: String, val name: String, val detail: String = "")

    // DIY 每张卡片的规则摘要都要查接口名、站源名，Hawk 每次读都要反序列化，按 2 秒缓存
    private class Memo<T>(val value: T, val at: Long)
    @Volatile private var apiOptionsMemo: Memo<List<Option>>? = null
    @Volatile private var siteOptionsMemo: Memo<List<Option>>? = null
    private fun <T> Memo<T>?.fresh(): T? = this?.takeIf { android.os.SystemClock.uptimeMillis() - it.at < 2000 }?.value
    private fun now() = android.os.SystemClock.uptimeMillis()

    fun currentApiUrl(): String = Hawk.get(HawkConfig.API_URL, "").orEmpty().trim()

    fun apiOptions(): List<Option> = apiOptionsMemo.fresh() ?: loadApiOptions().also { apiOptionsMemo = Memo(it, now()) }

    private fun loadApiOptions(): List<Option> {
        val lines: List<String> = runCatching { Hawk.get(HawkConfig.API_LINE_LIST, ArrayList<String>()) }.getOrNull().orEmpty()
        val out = lines.map { Option(HistoryHelper.getApiLineUrl(it), HistoryHelper.getApiLineName(it).ifBlank { com.github.tvbox.osc.util.DirectScriptConfig.displayUrl(HistoryHelper.getApiLineUrl(it)) }, com.github.tvbox.osc.util.DirectScriptConfig.displayUrl(HistoryHelper.getApiLineUrl(it))) }
            .filter { it.key.isNotBlank() }
            .toMutableList()
        val current = currentApiUrl()
        if (current.isNotEmpty() && out.none { it.key == current }) out.add(0, Option(current, "当前接口", com.github.tvbox.osc.util.DirectScriptConfig.displayUrl(current)))
        return out.distinctBy { it.key }
    }

    fun siteOptions(): List<Option> = siteOptionsMemo.fresh() ?: loadSiteOptions().also { siteOptionsMemo = Memo(it, now()) }

    private fun loadSiteOptions(): List<Option> = runCatching {
        ApiConfig.get().sourceBeanList.orEmpty().map { Option(it.key, it.name.orEmpty().ifBlank { it.key }, it.key) }
    }.getOrDefault(emptyList()).distinctBy { it.key }

    fun apiName(url: String): String = apiOptions().firstOrNull { it.key == url }?.name ?: url
    fun siteName(key: String): String = siteOptions().firstOrNull { it.key == key }?.name ?: key
}
