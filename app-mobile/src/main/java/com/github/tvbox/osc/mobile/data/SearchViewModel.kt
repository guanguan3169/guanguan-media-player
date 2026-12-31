package com.github.tvbox.osc.mobile.data

import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.LiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.catvod.crawler.JsLoader
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.bean.AbsXml
import com.github.tvbox.osc.bean.Movie
import com.github.tvbox.osc.mobile.data.action.MobileActionHandler
import com.github.tvbox.osc.mobile.data.health.HealthEvent
import com.github.tvbox.osc.mobile.data.health.SourceHealthStore
import com.github.tvbox.osc.mobile.data.search.AggregatedGroup
import com.github.tvbox.osc.mobile.data.search.AggregatedSearch
import com.github.tvbox.osc.util.HawkConfig
import com.github.tvbox.osc.util.HistoryHelper
import com.github.tvbox.osc.viewmodel.SourceViewModel
import com.lzy.okgo.OkGo
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher

// XML 的空 <list/> 会被解析为有 movie、无 videoList，依然属于有效响应；
// searchFailed / 无 movie 才是真失败，健康记账靠它区分（上游 50176c88）。
internal fun AbsXml?.searchVideos(): List<Movie.Video>? =
    this?.takeUnless { it.searchFailed }?.movie?.let { it.videoList.orEmpty() }

/** 一个站源的搜索结果，先返回的先显示 */
data class SourceSearchEntry(
    val key: String,
    val name: String,
    val loading: Boolean = true,
    val items: List<VodItem> = emptyList(),
) {
    val hasResults: Boolean get() = items.isNotEmpty()
}

/** 热榜条目 */
data class TrendingItem(
    val title: String,
    val cover: String,
    val pv: String,
    val comment: String,
    val upinfo: String,
)

data class TrendingGroup(val key: String, val label: String, val items: List<TrendingItem>)

/** 热榜分类：1 电影 / 2 剧集 / 3 综艺 / 4 少儿 */
data class TrendingState(
    val loading: Boolean = true,
    val error: Boolean = false,
    val groups: List<TrendingGroup> = emptyList(),
)

/** 搜索页状态：未搜索时展示热搜，搜索后按站源分栏 */
data class SearchUiState(
    val input: String = "",
    val keyword: String = "",
    val searching: Boolean = false,
    /** 左栏站源页签：第一位是「全部」聚合 */
    val tabs: List<Pair<String, String>> = emptyList(),
    val selectedTab: Int = 0,
    val results: Map<String, SourceSearchEntry> = emptyMap(),
    val aggregated: List<VodItem> = emptyList(),
    /** 「全部」聚合去重后的分组，与 aggregated 一一对应（代表条目） */
    val aggregatedGroups: List<AggregatedGroup> = emptyList(),
    /** 搜索历史，使用 Hawk SEARCH_HISTORY，由 HistoryHelper 维护 */
    val history: List<String> = emptyList(),
    /** 0 网格 / 1 列表 */
    val resultViewMode: Int = Hawk.get("mobile_search_view_mode", 0),
    /** 热榜显示样式：0 网格 / 1 列表 / 2 紧凑 / 3 仅标题 */
    val trendingViewMode: Int = Hawk.get("mobile_trending_view_mode", 0),
    val trendingCat: Int = 1,
    val trendingGroupKey: String = "",
    val trendingSwitching: Boolean = false,
    val trending: TrendingState = TrendingState(),
    val suggestions: List<String> = emptyList(),
    val suggestionsLoading: Boolean = false,
    val showSuggestions: Boolean = false,
    /** 指定搜索源：被屏蔽的源 key（Hawk），以及只搜默认源开关 */
    val blockedSources: Set<String> = emptySet(),
    val onlyDefaultSource: Boolean = false,
) {
    val hasKeyword: Boolean get() = keyword.isNotEmpty()

    fun entryOf(key: String): SourceSearchEntry? = results[key]
}

/**
 * 搜索页：多站源并发搜索走 core 的 SourceViewModel.getSearch。
 * 并发调度为 6 个起步、3 秒让位、15 秒单源超时；
 * 离开搜索页暂停、回来续跑，迟到的回包按 token 丢弃。
 */
class SearchViewModel : ViewModel() {

    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    private var suggestJob: kotlinx.coroutines.Job? = null
    private var trendingJob: kotlinx.coroutines.Job? = null
    private val trendingCache = HashMap<Int, List<TrendingGroup>>()

    private var searchExecutor: ThreadPoolExecutor? = null
    private var searchDispatcher: ExecutorCoroutineDispatcher? = null
    private var searchScheduler: ScheduledExecutorService? = null

    private val pendingKeys = Collections.synchronizedSet(HashSet<String>())
    private val waitingTasks = Collections.synchronizedList(ArrayList<SearchTask>())
    private val startedKeys = Collections.synchronizedSet(HashSet<String>())
    private val releasedKeys = Collections.synchronizedSet(HashSet<String>())
    private val runningJobs = Collections.synchronizedMap(HashMap<String, kotlinx.coroutines.Job>())
    /** 正在跑的源，线程池上限即并发上限 */
    private val startedTasks = Collections.synchronizedSet(HashSet<SearchTask>())
    private val searchTokenSeq = AtomicInteger(0)

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    @Volatile
    private var currentToken = ""

    @Volatile
    private var searchPaused = false

    init {
        _state.update {
            it.copy(
                history = searchHistory(),
                blockedSources = blockedSources(),
                onlyDefaultSource = Hawk.get(ONLY_DEFAULT_KEY, false),
            )
        }
        loadTrending()
    }

    // ---- 输入与建议 ----

    fun onInput(text: String) {
        _state.update { it.copy(input = text) }
        if (text.isBlank()) {
            suggestJob?.cancel()
            _state.update { it.copy(suggestions = emptyList(), showSuggestions = false, suggestionsLoading = false) }
            return
        }
        suggestJob?.cancel()
        suggestJob = viewModelScope.launch {
            delay(300)
            fetchSuggestions(text.trim())
        }
    }

    /** 搜索建议：爱奇艺 + 腾讯视频联想词两个公开接口 */
    private suspend fun fetchSuggestions(keyword: String) {
        _state.update { it.copy(suggestionsLoading = true, showSuggestions = true) }
        val merged = LinkedHashSet<String>()
        coroutineScope {
            val iqiyi = async { runCatching { fetchIqiyiSuggestions(keyword) }.getOrDefault(emptyList()) }
            val tencent = async { runCatching { fetchTencentSuggestions(keyword) }.getOrDefault(emptyList()) }
            merged.addAll(iqiyi.await())
            merged.addAll(tencent.await())
        }
        _state.update {
            it.copy(suggestions = merged.take(15), suggestionsLoading = false)
        }
    }

    private suspend fun fetchIqiyiSuggestions(keyword: String): List<String> = withContext(Dispatchers.IO) {
        val url = "https://suggest.video.iqiyi.com/?if=mobile&key=${urlEncode(keyword)}"
        val json = httpGetJson(url, ua = DESKTOP_UA) ?: return@withContext emptyList()
        if (json.optString("code") != "A00000") return@withContext emptyList()
        val data = json.optJSONArray("data") ?: return@withContext emptyList()
        (0 until data.length()).mapNotNull { data.optJSONObject(it)?.optString("name")?.takeIf { s -> s.isNotEmpty() } }
    }

    private suspend fun fetchTencentSuggestions(keyword: String): List<String> = withContext(Dispatchers.IO) {
        val url = "https://tv.aiseet.atianqi.com/i-tvbin/qtv_video/search/get_search_smart_box" +
            "?format=json&page_num=0&page_size=20&key=${urlEncode(keyword)}"
        val json = httpGetJson(url, ua = DESKTOP_UA) ?: return@withContext emptyList()
        if (json.optJSONObject("result")?.optInt("ret", -1) != 0) return@withContext emptyList()
        val groupData = json.optJSONObject("data")
            ?.optJSONObject("search_data")
            ?.optJSONArray("vecGroupData")
            ?.optJSONObject(0)
            ?.optJSONArray("group_data")
            ?: return@withContext emptyList()
        (0 until groupData.length()).mapNotNull { i ->
            groupData.optJSONObject(i)
                ?.optJSONObject("cell_info")
                ?.optString("title")
                ?.replace(Regex("</?hl>"), "")
                ?.takeIf { s -> s.isNotEmpty() }
        }
    }

    fun onSuggestionSelected(text: String) {
        _state.update { it.copy(input = text, showSuggestions = false, suggestions = emptyList()) }
        search(text)
    }

    fun hideSuggestions() {
        _state.update { it.copy(showSuggestions = false) }
    }

    fun clearInput() {
        reset()
        _state.update {
            it.copy(
                input = "", keyword = "", searching = false,
                tabs = emptyList(), selectedTab = 0, results = emptyMap(), aggregated = emptyList(), aggregatedGroups = emptyList(),
                suggestions = emptyList(), showSuggestions = false,
            )
        }
    }

    // ---- 搜索 ----

    /** 一轮搜索里的单个站源任务 */
    private class SearchTask(
        val sourceKey: String,
        val sourceName: String,
        val word: String,
        val token: String,
    )

    fun search(keywordRaw: String? = null, restrictSourceKey: String? = null) {
        val word = (keywordRaw ?: _state.value.input).trim()
        if (word.isEmpty()) return
        suggestJob?.cancel()
        HistoryHelper.setSearchHistory(word)
        _state.update {
            it.copy(
                input = word, keyword = word, searching = true,
                tabs = listOf(ALL_SOURCE to "全部"), selectedTab = 0,
                results = emptyMap(), aggregated = emptyList(), aggregatedGroups = emptyList(),
                history = searchHistory(),
                showSuggestions = false, suggestions = emptyList(),
            )
        }
        beginSearch(word, restrictSourceKey)
    }

    /** 起一轮新搜索：通过 shutdownNow + cancel 停止上一轮后重新排队 */
    private fun beginSearch(word: String, restrictSourceKey: String?) {
        cancelAggregation()
        stopSearchRuntime()
        cancelNetwork()
        synchronized(waitingTasks) { waitingTasks.clear() }
        pendingKeys.clear()
        startedKeys.clear()
        releasedKeys.clear()
        runningJobs.clear()
        startedTasks.clear()
        searchPaused = false

        val beans = runCatching { ApiConfig.get().sourceBeanList.visibleSources() }.getOrDefault(emptyList())
            .filter { it.isSearchable() }
        val current = _state.value
        val toSearch = if (restrictSourceKey != null) {
            // 追剧推荐绑定站源：只在绑定的源里搜
            beans.filter { it.key == restrictSourceKey }
        } else if (current.onlyDefaultSource) {
            val home = ApiConfig.get().homeSourceBean
            beans.filter { home != null && it.key == home.key }
        } else {
            val homeKey = ApiConfig.get().homeSourceBean?.key
            val enabled = beans.filter { it.key !in current.blockedSources }
            // 首页选中的源置顶，其余按健康分降序排队（只排序不丢源，健康的先搜先返回）
            val byKey = enabled.associateBy { it.key }
            SourceHealthStore.sortKeys(enabled.map { it.key }, pinnedKey = homeKey)
                .mapNotNull { byKey[it] }
        }
        if (toSearch.isEmpty()) {
            _state.update { it.copy(searching = false) }
            return
        }
        _state.update {
            it.copy(
                results = toSearch.associate { bean -> bean.key to SourceSearchEntry(bean.key, bean.name) },
                aggregated = emptyList(), aggregatedGroups = emptyList(),
            )
        }
        actionSources = toSearch.filter { MobileActionHandler.isActionApi(it.api) }.map { it.key }.toSet()
        val token = nextToken()
        val tasks = toSearch.map { SearchTask(it.key, it.name, word, token) }
        pendingKeys.addAll(tasks.map { it.sourceKey })
        synchronized(waitingTasks) { waitingTasks.addAll(tasks) }
        ensureSearchRuntime()
        startBatch(token)
    }

    /**
     * 追剧推荐绑定站源快搜：
     * 只搜指定源，不走搜索页状态，结果交给调用方（1个直接开详情/多个弹窗选）。
     */
    suspend fun quickSearch(word: String, sourceKey: String): List<VodItem> {
        if (word.isBlank() || sourceKey.isBlank()) return emptyList()
        return try {
            val source = SourceViewModel()
            val xml = source.detailFallbackSearchResult.request {
                withContext(Dispatchers.IO) { source.getDetailFallbackSearch(sourceKey, word, "q${System.currentTimeMillis()}") }
            }
            xml?.movie?.videoList.orEmpty()
                .filter { !it.id.isNullOrBlank() }
                .distinctBy { it.id }
                .map { video ->
                    VodItem(
                        id = video.id.orEmpty(),
                        name = video.name.orEmpty(),
                        pic = video.pic.orEmpty(),
                        note = video.note.orEmpty(),
                        year = video.year,
                        type = video.type.orEmpty(),
                        area = video.area.orEmpty(),
                        sourceKey = sourceKey,
                        tag = video.tag.orEmpty(),
                        action = video.action,
                    )
                }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** 离开搜索页时暂停 */
    fun pauseSearch() {
        if (searchPaused) return
        val running = pendingKeys.isNotEmpty()
        stopSearchRuntime()
        cancelNetwork()
        if (!running) return
        searchPaused = true
        currentToken = ""
        _state.update { it.copy(searching = false) }
    }

    /** 回到搜索页继续跑没搜完的源 */
    fun resumeSearch() {
        if (!searchPaused) return
        searchPaused = false
        val keys = synchronized(pendingKeys) { pendingKeys.toList() }
        if (keys.isEmpty()) {
            _state.update { it.copy(searching = false) }
            return
        }
        val token = nextToken()
        startedKeys.clear()
        releasedKeys.clear()
        startedTasks.clear()
        val word = _state.value.keyword
        synchronized(waitingTasks) {
            waitingTasks.clear()
            keys.forEach { key ->
                waitingTasks.add(SearchTask(key, _state.value.entryOf(key)?.name.orEmpty(), word, token))
            }
        }
        _state.update { it.copy(searching = true) }
        ensureSearchRuntime()
        startBatch(token)
    }

    /** 窗口从 6 个源起步，之后逐个补位 */
    private fun startBatch(token: String) {
        for (i in 0 until SEARCH_BATCH_SIZE) {
            if (!startNextTask(token)) return
        }
    }

    private fun startNextTask(token: String): Boolean {
        if (currentToken != token) return false
        val task = takeNextTask(token) ?: return false
        if (!submitTask(task)) {
            startedKeys.remove(task.sourceKey)
            synchronized(waitingTasks) { waitingTasks.add(0, task) }
            return false
        }
        return true
    }

    private fun takeNextTask(token: String): SearchTask? {
        synchronized(waitingTasks) {
            while (waitingTasks.isNotEmpty()) {
                val task = waitingTasks.removeAt(0)
                if (task.token != token || !pendingKeys.contains(task.sourceKey)) continue
                if (!startedKeys.add(task.sourceKey)) continue
                return task
            }
        }
        return null
    }

    private fun submitTask(task: SearchTask): Boolean {
        if (!pendingKeys.contains(task.sourceKey) || task.token != currentToken) return false
        if (startedTasks.size >= SEARCH_MAX_THREADS) return false
        startedTasks.add(task)
        runningJobs[task.sourceKey] = viewModelScope.launch {
            try {
                runSource(task)
            } finally {
                startedTasks.remove(task)
            }
        }
        scheduleAdvance(task)
        scheduleTimeout(task)
        return true
    }

    /** 单源跑完：丢迟到回包 → 记账 → 出结果 → 补下一个 */
    private suspend fun runSource(task: SearchTask) {
        if (task.token != currentToken || !pendingKeys.contains(task.sourceKey)) return
        val startedAt = System.currentTimeMillis()
        val items = fetchSourceItems(task.sourceKey, task.word, task.token)
        if (task.token != currentToken) return
        if (!markFinished(task.sourceKey, task.token)) return
        // 健康记账：null=源失败，空列表=搜到但没这部片（算成功）
        SourceHealthStore.record(
            task.sourceKey, HealthEvent.SEARCH,
            success = items != null,
            latencyMs = System.currentTimeMillis() - startedAt,
        )
        runningJobs.remove(task.sourceKey)
        startedTasks.remove(task)
        publishResult(task, items.orEmpty())
        startNextTask(task.token)
        finishIfDone(task.token)
    }

    /** 单站源搜索：失败返回 null 与空结果区分，供健康记账 */
    private suspend fun fetchSourceItems(sourceKey: String, word: String, token: String): List<VodItem>? = try {
        val source = SourceViewModel()
        // 爬虫调用放搜索专用线程池，不占 Dispatchers.IO（详情要用那条）
        val crawler = searchDispatcher ?: Dispatchers.IO
        // searchResult 的回包只走 EventBus，LiveData 上没有值；
        // detailFallbackSearchResult 是同一条搜索链路里正经 postValue 的通道
        val xml = source.detailFallbackSearchResult.request {
            withContext(crawler) { source.getDetailFallbackSearch(sourceKey, word, token) }
        }
        xml.searchVideos()
            ?.filter { !it.id.isNullOrBlank() }
            ?.distinctBy { it.id }
            ?.map { video ->
                VodItem(
                    id = video.id.orEmpty(),
                    name = video.name.orEmpty(),
                    pic = video.pic.orEmpty(),
                    note = video.note.orEmpty(),
                    year = video.year,
                    type = video.type.orEmpty(),
                    area = video.area.orEmpty(),
                    sourceKey = sourceKey,
                    tag = video.tag.orEmpty(),
                    action = video.action,
                )
            }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun publishResult(task: SearchTask, items: List<VodItem>) {
        _state.update { st ->
            val results = st.results.toMutableMap()
            results[task.sourceKey] = SourceSearchEntry(task.sourceKey, task.sourceName, loading = false, items = items)
            val tabs = st.tabs.toMutableList()
            // 先返回且有结果的站源先追加，「全部」始终第一位
            if (items.isNotEmpty() && tabs.none { it.first == task.sourceKey }) {
                tabs.add(task.sourceKey to task.sourceName)
            }
            st.copy(results = results, tabs = tabs)
        }
        if (items.isNotEmpty()) scheduleAggregation()
    }

    private var actionSources: Set<String> = emptySet()
    private var aggregationJob: kotlinx.coroutines.Job? = null
    private var aggregationDirty = false

    private fun cancelAggregation() {
        aggregationJob?.cancel()
        aggregationJob = null
        aggregationDirty = false
    }

    // 聚合计算挪后台线程，计算期间到达的回包合并到下一次（上游 50176c88 修聚合卡顿）。
    // 「全部」同作品合并展示代表条目，组内全部条目与各源页签结果完整保留。
    private fun scheduleAggregation() {
        aggregationDirty = true
        if (aggregationJob?.isActive == true) return
        aggregationJob = viewModelScope.launch {
            while (aggregationDirty) {
                aggregationDirty = false
                val snapshot = _state.value
                val actions = actionSources
                val groups = withContext(Dispatchers.Default) {
                    AggregatedSearch.group(
                        items = snapshot.results.values.flatMap { it.items },
                        keyword = snapshot.keyword,
                        actionSources = actions,
                        healthScore = SourceHealthStore::scoreOf,
                    )
                }
                _state.update { it.copy(aggregated = groups.map { g -> g.representative }, aggregatedGroups = groups) }
            }
            if (pendingKeys.isEmpty()) _state.update { it.copy(searching = false) }
        }
    }

    /** 这个源算结束了：已结束或 token 变了都返回 false，回包直接丢 */
    private fun markFinished(sourceKey: String, token: String): Boolean {
        if (token != currentToken || sourceKey.isEmpty()) return false
        return synchronized(pendingKeys) { pendingKeys.remove(sourceKey) }
    }

    /** 3 秒让位：源还在跑，但先把窗口让给下一个 */
    private fun scheduleAdvance(task: SearchTask) {
        val scheduler = searchScheduler ?: return
        runCatching {
            scheduler.schedule({
                if (pendingKeys.contains(task.sourceKey) && releasedKeys.add(task.sourceKey)) {
                    startNextTask(task.token)
                }
            }, SEARCH_ADVANCE_MILLIS, TimeUnit.MILLISECONDS)
        }
    }

    /** 15 秒单源超时：释放窗口、补下一个，回包作废 */
    private fun scheduleTimeout(task: SearchTask) {
        val scheduler = searchScheduler ?: return
        runCatching {
            scheduler.schedule({
                // 定时器线程属于后台线程：runningJobs[...].cancel() 会和 LiveData 观察者/状态更新
                // 发生线程冲突（曾导致 "Cannot invoke removeObserver on a background thread" 闪退）。
                // 统一切回主线程执行超时收尾逻辑。
                mainHandler.post {
                    runCatching {
                        if (markFinished(task.sourceKey, task.token)) {
                            SourceHealthStore.record(task.sourceKey, HealthEvent.SEARCH, success = false)
                            runningJobs.remove(task.sourceKey)?.cancel()
                            startedTasks.remove(task)
                            publishResult(task, emptyList())
                            startNextTask(task.token)
                            finishIfDone(task.token)
                        }
                    }
                }
            }, SEARCH_SITE_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
        }
    }

    private fun finishIfDone(token: String) {
        if (token != currentToken) return
        if (pendingKeys.isNotEmpty()) return
        SourceHealthStore.flush()
        if (aggregationJob?.isActive != true) _state.update { it.copy(searching = false) }
        stopScheduler()
        cancelNetwork()
    }

    private fun nextToken(): String {
        val token = searchTokenSeq.incrementAndGet().toString()
        currentToken = token
        return token
    }

    private fun ensureSearchRuntime() {
        val executor = searchExecutor
        if (executor == null || executor.isShutdown) {
            val created = ThreadPoolExecutor(
                0,
                SEARCH_MAX_THREADS,
                30L,
                TimeUnit.SECONDS,
                SynchronousQueue<Runnable>(),
            ) { runnable -> Thread(runnable, "mobile-search").apply { isDaemon = true } }
            searchExecutor = created
            searchDispatcher = created.asCoroutineDispatcher()
        }
        val scheduler = searchScheduler
        if (scheduler == null || scheduler.isShutdown) {
            searchScheduler = Executors.newSingleThreadScheduledExecutor { runnable ->
                Thread(runnable, "mobile-search-timer").apply { isDaemon = true }
            }
        }
    }

    private fun stopScheduler() {
        searchScheduler?.shutdownNow()
        searchScheduler = null
    }

    private fun stopSearchRuntime() {
        stopScheduler()
        synchronized(runningJobs) { runningJobs.values.toList() }.forEach { runCatching { it.cancel() } }
        runningJobs.clear()
        searchExecutor?.shutdownNow()
        searchExecutor = null
        searchDispatcher?.close()
        searchDispatcher = null
    }

    /** 掐断还挂在网络上的搜索请求和搜索中的 JS 请求，详情/播放不受影响 */
    private fun cancelNetwork() {
        runCatching { OkGo.getInstance().cancelTag(SEARCH_REQUEST_TAG) }
        runCatching { JsLoader.stopSearch() }
    }

    fun selectTab(index: Int) {
        if (index in _state.value.tabs.indices) {
            _state.update { it.copy(selectedTab = index) }
        }
    }

    fun toggleResultViewMode() {
        val mode = if (_state.value.resultViewMode == 0) 1 else 0
        Hawk.put("mobile_search_view_mode", mode)
        _state.update { it.copy(resultViewMode = mode) }
    }

    fun cycleTrendingViewMode() {
        setTrendingViewMode((_state.value.trendingViewMode + 1) % 4)
    }

    fun setTrendingViewMode(mode: Int) {
        Hawk.put("mobile_trending_view_mode", mode)
        _state.update { it.copy(trendingViewMode = mode) }
    }

    // ---- 搜索历史（Hawk SEARCH_HISTORY） ----

    private fun searchHistory(): List<String> =
        Hawk.get<ArrayList<String>>(HawkConfig.SEARCH_HISTORY, ArrayList()) ?: emptyList()

    fun deleteHistoryItem(word: String) {
        val list = ArrayList(searchHistory())
        list.remove(word)
        Hawk.put(HawkConfig.SEARCH_HISTORY, list)
        _state.update { it.copy(history = list) }
    }

    fun clearHistory() {
        HistoryHelper.clearSearchHistory()
        _state.update { it.copy(history = emptyList()) }
    }

    // ---- 热榜（公开源：komect/豆瓣/夸克 → 榜单A/B/C） ----

    fun selectTrendingCat(cat: Int) {
        if (_state.value.trendingCat == cat) return
        _state.update { it.copy(trendingCat = cat, trendingGroupKey = "") }
        loadTrending()
    }

    fun selectTrendingGroup(key: String) {
        if (_state.value.trendingGroupKey == key) return
        _state.update { it.copy(trendingGroupKey = key) }
    }

    fun loadTrending(forceRefresh: Boolean = false) {
        val cat = _state.value.trendingCat
        trendingJob?.cancel()
        val hasData = _state.value.trending.groups.any { it.items.isNotEmpty() }
        trendingJob = viewModelScope.launch {
            _state.update { it.copy(trending = it.trending.copy(loading = !hasData, error = false), trendingSwitching = hasData) }
            val groups = withContext(Dispatchers.IO) {
                trendingCache[cat]?.takeIf { !forceRefresh } ?: run {
                    val fetched = fetchTrending(cat)
                    trendingCache[cat] = fetched
                    fetched
                }
            }
            val visible = groups.filter { it.items.isNotEmpty() }
            _state.update {
                val keepGroup = visible.any { g -> g.key == it.trendingGroupKey }
                it.copy(
                    trending = TrendingState(loading = false, error = visible.isEmpty(), groups = visible),
                    trendingGroupKey = when {
                        keepGroup -> it.trendingGroupKey
                        visible.isNotEmpty() -> visible.first().key
                        else -> ""
                    },
                    trendingSwitching = false,
                )
            }
        }
    }

    private fun fetchTrending(cat: Int): List<TrendingGroup> = runCatching {
        val tasks = listOf(
            "alpha" to { fetchKomectTrending(cat) },
            "beta" to { fetchDoubanTrending(cat) },
            "gamma" to { fetchQuarkTrending(cat) },
        )
        val labels = mapOf("alpha" to "榜单A", "beta" to "榜单B", "gamma" to "榜单C")
        tasks.mapNotNull { (key, fetch) ->
            val items = runCatching(fetch).getOrDefault(emptyList())
            if (items.isEmpty()) null else TrendingGroup(key, labels[key] ?: key, items.take(60))
        }
    }.getOrDefault(emptyList())

    private fun fetchKomectTrending(cat: Int): List<TrendingItem> {
        val contentType = when (cat) {
            1 -> "电影"; 2 -> "电视剧"; 3 -> "综艺"; 4 -> "少儿"; else -> return emptyList()
        }
        val body = JSONObject().apply {
            put("openId", "111")
            put("provCode", "42")
            put("licensedParty", "未来电视")
            put("deviceType", "502090")
            put("contentTypeIndexs", JSONArray().put(JSONObject().apply {
                put("contentType", contentType)
                put("pageNum", 1)
                put("pageSize", 20)
            }))
        }
        val json = httpPostJson(
            "https://msi.nsoap.komect.com/msi/cbiz/dp/contentInfo/homePage/list",
            body.toString(),
            headers = mapOf(
                "auth" to "3637df52d98ce8815fe47bbe49fe6459",
                "Origin" to "https://msi.nsoap.komect.com",
                "Referer" to "https://msi.nsoap.komect.com/minitvH5/index.html",
                "channelId" to "H5",
            ),
        ) ?: return emptyList()
        if (json.optInt("recode", 0) != 1) return emptyList()
        val items = json.optJSONObject("data")
            ?.optJSONArray("items")
            ?.optJSONObject(0)
            ?.optJSONArray("contentInfoList")
            ?: return emptyList()
        val catLabel = trendingCategoryLabel(cat)
        return (0 until items.length()).mapNotNull { i ->
            val raw = items.optJSONObject(i) ?: return@mapNotNull null
            val title = raw.optString("dpContentName")
            if (title.isEmpty()) return@mapNotNull null
            TrendingItem(
                title = title,
                cover = raw.optString("dpContentPicUrl"),
                pv = formatStat("播放", raw.optDouble("dpPlayCount", 0.0)),
                comment = raw.optString("dpContentShortDesc"),
                upinfo = "${catLabel}热榜",
            )
        }
    }

    private fun fetchDoubanTrending(cat: Int): List<TrendingItem> {
        val type = when (cat) {
            1 -> "movie_showing"; 2 -> "tv_hot"; 3 -> "tv_variety_show"; else -> return emptyList()
        }
        val json = httpGetJson(
            "https://m.douban.com/rexxar/api/v2/subject_collection/$type/items?start=0&count=20",
            headers = mapOf("Referer" to "https://movie.douban.com"),
            ua = DESKTOP_UA,
        ) ?: return emptyList()
        val items = json.optJSONArray("subject_collection_items") ?: return emptyList()
        val catLabel = trendingCategoryLabel(cat)
        return (0 until items.length()).mapNotNull { i ->
            val raw = items.optJSONObject(i) ?: return@mapNotNull null
            val title = raw.optString("title")
            if (title.isEmpty()) return@mapNotNull null
            val rating = raw.optJSONObject("rating")
            val value = rating?.optDouble("value", 0.0) ?: 0.0
            val count = rating?.optDouble("count", 0.0) ?: 0.0
            val score = trimZeros(value)
            TrendingItem(
                title = title,
                cover = raw.optJSONObject("cover")?.optString("url").orEmpty()
                    .ifEmpty { raw.optJSONObject("pic")?.optString("large").orEmpty() }
                    .ifEmpty { raw.optJSONObject("pic")?.optString("normal").orEmpty() },
                pv = if (value > 0) "豆瓣 $score" else formatStat("热度", count),
                comment = raw.optString("card_subtitle"),
                upinfo = "${catLabel}热榜",
            )
        }
    }

    private fun fetchQuarkTrending(cat: Int): List<TrendingItem> {
        val channel = when (cat) {
            1 -> "电影"; 2 -> "电视剧"; 3 -> "综艺"; else -> return emptyList()
        }
        val query = linkedMapOf(
            "method" to "yingshi_list.getData",
            "q" to "default",
            "hit" to "20",
            "fi_channel" to channel,
            "vendor" to "100002",
            "belong" to "other",
            "start" to "1",
            "fi_rank_type" to "最新",
            "fi_cate" to "全部",
            "fi_area" to "全部",
            "fi_year" to "全部",
            "second_tag" to "true",
            "_" to System.currentTimeMillis().toString(),
        ).entries.joinToString("&") { (k, v) -> "$k=${urlEncode(v)}" }
        val json = httpGetJson("https://quark.sm.cn/api/rest?$query") ?: return emptyList()
        val items = json.optJSONArray("item") ?: return emptyList()
        val catLabel = trendingCategoryLabel(cat)
        return (0 until items.length()).mapNotNull { i ->
            val raw = items.optJSONObject(i) ?: return@mapNotNull null
            val title = raw.optString("title")
            if (title.isEmpty()) return@mapNotNull null
            TrendingItem(
                title = title,
                cover = raw.optString("src"),
                pv = formatStat("热度", raw.optDouble("hot_score", 0.0)),
                comment = raw.optString("episode_count"),
                upinfo = "${catLabel}热榜",
            )
        }
    }

    // ---- 指定搜索源 ----

    fun toggleSourceBlocked(key: String) {
        val blocked = blockedSources().toMutableSet()
        if (!blocked.add(key)) blocked.remove(key)
        Hawk.put(BLOCKED_SOURCES_KEY, ArrayList(blocked))
        _state.update { it.copy(blockedSources = blocked) }
    }

    fun setAllSourcesBlocked(blocked: Boolean) {
        val keys = runCatching { ApiConfig.get().sourceBeanList.visibleSources().map { it.key } }
            .getOrDefault(emptyList())
        val value = if (blocked) keys else emptyList()
        Hawk.put(BLOCKED_SOURCES_KEY, ArrayList(value))
        _state.update { it.copy(blockedSources = value.toSet()) }
    }

    fun setOnlyDefaultSource(enabled: Boolean) {
        Hawk.put(ONLY_DEFAULT_KEY, enabled)
        _state.update { it.copy(onlyDefaultSource = enabled) }
    }

    fun reset() {
        cancelAggregation()
        searchTokenSeq.incrementAndGet()
        currentToken = ""
        searchPaused = false
        suggestJob?.cancel()
        stopSearchRuntime()
        cancelNetwork()
        synchronized(waitingTasks) { waitingTasks.clear() }
        pendingKeys.clear()
        startedKeys.clear()
        releasedKeys.clear()
        startedTasks.clear()
        _state.update { it.copy(searching = false, showSuggestions = false) }
    }

    override fun onCleared() {
        stopSearchRuntime()
        cancelNetwork()
        super.onCleared()
    }

    // ---- 工具 ----

    private fun blockedSources(): Set<String> =
        Hawk.get<ArrayList<String>>(BLOCKED_SOURCES_KEY, ArrayList())?.toSet() ?: emptySet()

    private fun trendingCategoryLabel(cat: Int) = when (cat) {
        1 -> "电影"; 2 -> "剧集"; 3 -> "综艺"; 4 -> "少儿"; else -> ""
    }

    /** 「播放/热度 1.2万」 */
    private fun formatStat(prefix: String, value: Double): String {
        if (value <= 0.0) return ""
        val text = when {
            value >= 1e8 -> trimZeros(value / 1e8) + "亿"
            value >= 1e4 -> trimZeros(value / 1e4) + "万"
            else -> trimZeros(value)
        }
        return "$prefix $text"
    }

    private fun trimZeros(value: Double): String {
        val rounded = kotlin.math.round(value * 10) / 10
        return if (rounded == rounded.toLong().toDouble()) rounded.toLong().toString() else rounded.toString()
    }

    /** 先注册观察者再发请求（core 的 LiveData 同步回包模式，DetailViewModel 同款） */
    private suspend fun <T> LiveData<T>.request(start: suspend () -> Unit): T? =
        withTimeoutOrNull(25_000L) {
            coroutineScope {
                val result = async(start = CoroutineStart.UNDISPATCHED) { awaitNext() }
                start()
                result.await()
            }
        }

    companion object {
        const val ALL_SOURCE = "__all__"
        private const val BLOCKED_SOURCES_KEY = "mobile_search_blocked_sources"
        private const val ONLY_DEFAULT_KEY = "mobile_search_only_default"
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"

        /** core 搜索请求的 OkGo tag，暂停/换词时按它掐断 */
        private const val SEARCH_REQUEST_TAG = "detail_fallback_search"

        // 并发搜索调度阈值
        private const val SEARCH_BATCH_SIZE = 6
        private const val SEARCH_ADVANCE_MILLIS = 3_000L
        private const val SEARCH_SITE_TIMEOUT_MILLIS = 15_000L
        private val SEARCH_MAX_THREADS = when {
            Build.VERSION.SDK_INT >= 35 -> 24
            Build.VERSION.SDK_INT >= 30 -> 18
            else -> 12
        }
    }
}

// ---- 轻量 HTTP + JSON 工具（热搜/联想词用，主网络栈仍走 core） ----

internal fun urlEncode(value: String): String = URLEncoder.encode(value, "UTF-8")

internal fun httpGetJson(
    url: String,
    headers: Map<String, String> = emptyMap(),
    ua: String = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36",
): JSONObject? = runCatching {
    val conn = URL(url).openConnection() as HttpURLConnection
    conn.connectTimeout = 5000
    conn.readTimeout = 5000
    conn.requestMethod = "GET"
    conn.setRequestProperty("User-Agent", ua)
    headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
    if (conn.responseCode !in 200..299) return null
    conn.inputStream.bufferedReader().use { it.readText() }.let { JSONObject(it) }
}.getOrNull()

internal fun httpPostJson(
    url: String,
    body: String,
    headers: Map<String, String> = emptyMap(),
    ua: String = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36",
): JSONObject? = runCatching {
    val conn = URL(url).openConnection() as HttpURLConnection
    conn.connectTimeout = 5000
    conn.readTimeout = 5000
    conn.requestMethod = "POST"
    conn.doOutput = true
    conn.setRequestProperty("User-Agent", ua)
    conn.setRequestProperty("Content-Type", "application/json")
    headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
    OutputStreamWriter(conn.outputStream).use { it.write(body) }
    if (conn.responseCode !in 200..299) return null
    conn.inputStream.bufferedReader().use { it.readText() }.let { JSONObject(it) }
}.getOrNull()
