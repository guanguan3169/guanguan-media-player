package com.github.tvbox.osc.mobile.data.live

import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.util.HawkConfig
import com.github.tvbox.osc.util.HistoryHelper
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 直播配置列表。
 * 当前项同步写进 LIVE_API_URL / LIVE_API_HISTORY，加载链路走 core 的 ApiConfig。
 */
object LiveConfigStore {
    private const val KEY_CONFIGS = "mobile_live_configs"
    private const val KEY_CURRENT = "mobile_live_current"

    private val gson = Gson()

    private val _configs = MutableStateFlow(read())
    val configs: StateFlow<List<LiveConfigEntry>> = _configs.asStateFlow()

    private val _currentId = MutableStateFlow(readCurrent(_configs.value))
    val currentId: StateFlow<String?> = _currentId.asStateFlow()

    val current: LiveConfigEntry? get() = _configs.value.firstOrNull { it.id == _currentId.value }

    /** 配置页里的显式切换（换当前项、换子配置、改了当前项地址）递增，频道页据此重载 */
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    fun bump() {
        _revision.value++
    }

    /** 新增/编辑。改了当前项的地址或参数才需要频道页重载 */
    fun upsert(entry: LiveConfigEntry) {
        val list = _configs.value.toMutableList()
        val index = list.indexOfFirst { it.id == entry.id }
        val old = list.getOrNull(index)
        if (index >= 0) list[index] = entry else list.add(entry)
        _configs.value = list
        persist()
        when {
            _currentId.value == null -> setCurrent(entry.id)
            _currentId.value == entry.id && old != null &&
                (old.url != entry.url || old.ua != entry.ua || old.epg != entry.epg || old.logo != entry.logo) -> {
                syncTvKeys()
                bump()
            }
        }
    }

    /** 只回写探测结果（格式、子配置名），不触发重载 */
    fun updateMeta(id: String, formatHint: String, variants: List<String>) {
        _configs.value = _configs.value.map {
            if (it.id == id) it.copy(formatHint = formatHint, variants = variants) else it
        }
        persist()
    }

    fun delete(id: String) {
        _configs.value = _configs.value.filterNot { it.id == id }
        if (_currentId.value == id) {
            _currentId.value = _configs.value.firstOrNull()?.id
            Hawk.put(KEY_CURRENT, _currentId.value.orEmpty())
            syncTvKeys()
            bump()
        }
        persist()
    }

    fun setCurrent(id: String) {
        if (_configs.value.none { it.id == id }) return
        if (_currentId.value == id) return
        _currentId.value = id
        Hawk.put(KEY_CURRENT, id)
        syncTvKeys()
        bump()
    }

    /**
     * 接口页新增/切换接口后调用：接口自带 lives 就自动登记成一条直播源，
     * 换了接口就把上一条自动登记的撤掉。
     */
    fun syncFromApiConfig() {
        val url = Hawk.get(HawkConfig.API_URL, "").orEmpty().trim()
        if (url.isEmpty()) return
        val variants = apiLivesVariants()
        pruneApiEntries(url)
        val existing = _configs.value.firstOrNull { it.url == url }
        when {
            variants.isEmpty() -> existing?.takeIf { it.fromApi }?.let { delete(it.id) }
            existing != null -> updateMeta(existing.id, "JSON", variants)
            else -> {
                val entry = LiveConfigEntry(
                    id = "api:$url",
                    name = apiLiveName(url),
                    url = url,
                    formatHint = "JSON",
                    variants = variants,
                    fromApi = true,
                )
                _configs.value = normalizeLiveIds(_configs.value + entry)
                persist()
            }
        }
        // 之前选中的那条已经不在了（换接口/接口撤了直播）就落到这条上
        if (_configs.value.none { it.id == _currentId.value }) {
            (_configs.value.firstOrNull { it.url == url } ?: _configs.value.firstOrNull())
                ?.let { setCurrent(it.id) }
        }
    }

    private fun apiLivesVariants(): List<String> {
        val lives = ApiConfig.get().configLives ?: return emptyList()
        return (0 until lives.size()).map { i ->
            runCatching { lives.get(i).asJsonObject.get("name").asString }.getOrNull() ?: "线路${i + 1}"
        }
    }

    private fun pruneApiEntries(url: String) {
        val keep = _configs.value.filter { !it.fromApi || it.url == url }
        if (keep.size == _configs.value.size) return
        _configs.value = keep
        persist()
    }

    private fun apiLiveName(url: String): String {
        val line = Hawk.get(HawkConfig.API_LINE_LIST, ArrayList<String>())
            .firstOrNull { HistoryHelper.getApiLineUrl(it) == url }
        val name = line?.let { HistoryHelper.getApiLineName(it) }.orEmpty()
        // 接口没填名字时列表里存的就是地址本身
        val label = if (name.startsWith("http")) "" else name
        return if (label.isBlank()) "${defaultName(url)} · 直播" else "$label · 直播"
    }

    /** 各配置当前选中的子配置下标（按地址），界面观察它刷新选中态 */
    private val _variantIndexes = MutableStateFlow<Map<String, Int>>(emptyMap())
    val variantIndexes: StateFlow<Map<String, Int>> = _variantIndexes.asStateFlow()

    /** JSON 根配置里 lives[] 的子项下标，按地址分开存 */
    fun setVariantIndex(entry: LiveConfigEntry, index: Int) {
        if (variantIndex(entry) == index) return
        Hawk.put(HawkConfig.LIVE_GROUP_INDEX + "_" + entry.url, index)
        _variantIndexes.value = _variantIndexes.value + (entry.url to index)
        if (entry.id == _currentId.value) bump()
    }

    fun variantIndex(entry: LiveConfigEntry): Int =
        _variantIndexes.value[entry.url] ?: Hawk.get(HawkConfig.LIVE_GROUP_INDEX + "_" + entry.url, 0)

    /** 频道页里切子配置后回写，配置页的选中态跟着变 */
    fun syncVariantIndex(url: String, index: Int) {
        if (_variantIndexes.value[url] != index) _variantIndexes.value = _variantIndexes.value + (url to index)
    }

    private fun syncTvKeys() {
        val entry = current
        Hawk.put(HawkConfig.LIVE_API_URL, entry?.url.orEmpty())
        if (entry != null) HistoryHelper.setLiveApiHistory(entry.url)
    }

    private fun persist() {
        Hawk.put(KEY_CONFIGS, gson.toJson(_configs.value))
    }

    private fun read(): List<LiveConfigEntry> {
        val raw = Hawk.get<String>(KEY_CONFIGS, "")
        if (!raw.isNullOrBlank()) {
            val type = object : TypeToken<List<LiveConfigEntry>>() {}.type
            runCatching { gson.fromJson<List<LiveConfigEntry>>(raw, type) }.getOrNull()
                ?.filter { it.url.isNotBlank() }
                ?.let { entries ->
                    val repaired = normalizeLiveIds(entries)
                    if (repaired != entries) Hawk.put(KEY_CONFIGS, gson.toJson(repaired))
                    return repaired
                }
        }
        // 首次进入：把已有的直播地址/历史迁成配置项
        val current = Hawk.get(HawkConfig.LIVE_API_URL, "").orEmpty().trim()
        val history = runCatching { Hawk.get(HawkConfig.LIVE_API_HISTORY, ArrayList<String>()) }.getOrNull().orEmpty()
        val urls = (listOf(current) + history).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val migrated = urls.mapIndexed { i, url ->
            LiveConfigEntry(id = "migrated_$i", name = defaultName(url), url = url)
        }
        if (migrated.isNotEmpty()) Hawk.put(KEY_CONFIGS, gson.toJson(migrated))
        return migrated
    }

    private fun readCurrent(list: List<LiveConfigEntry>): String? {
        val saved = Hawk.get<String>(KEY_CURRENT, "")
        if (!saved.isNullOrBlank() && list.any { it.id == saved }) return saved
        val url = Hawk.get(HawkConfig.LIVE_API_URL, "").orEmpty()
        return (list.firstOrNull { it.url == url } ?: list.firstOrNull())?.id
    }

    fun defaultName(url: String): String =
        url.substringBefore('?').trimEnd('/').substringAfterLast('/').substringBeforeLast('.').ifBlank { "直播源" }
}

internal fun normalizeLiveIds(entries: List<LiveConfigEntry>): List<LiveConfigEntry> {
    // 编辑接口源会保留原 ID。沿用首项的选中状态，给后续重名项分配独立 ID。
    val used = mutableSetOf<String>()
    val reserved = entries.mapTo(mutableSetOf()) { it.id }
    return entries.map { entry ->
        if (used.add(entry.id)) return@map entry
        var id: String
        do {
            id = java.util.UUID.randomUUID().toString()
        } while (!reserved.add(id))
        entry.copy(id = id)
    }
}
