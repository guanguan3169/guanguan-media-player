package com.github.tvbox.osc.mobile.data

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.LiveData
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.bean.AbsSortXml
import com.github.tvbox.osc.bean.Movie
import com.github.tvbox.osc.bean.MovieSort
import com.github.tvbox.osc.mobile.cache.CachePrefs
import com.github.tvbox.osc.mobile.cache.CacheStats
import com.github.tvbox.osc.mobile.data.live.LiveConfigStore
import com.github.tvbox.osc.util.DefaultConfig
import com.github.tvbox.osc.util.HawkConfig
import com.github.tvbox.osc.util.HistoryHelper
import com.github.tvbox.osc.viewmodel.SourceViewModel
import com.google.gson.JsonParser
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** 首页数据与交互状态 */
class HomeViewModel : ViewModel() {

    private var source = SourceViewModel()
    private var homeLoadJob: Job? = null
    private var homeRequestSourceKey: String? = null
    private var loadedApiUrl = ""

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()
    private val _configurationReady = MutableStateFlow(false)
    /** 推送仅等接口/爬虫初始化，不必等首页分类和推荐接口返回。 */
    val configurationReady: StateFlow<Boolean> = _configurationReady.asStateFlow()

    /** spider 扩展动作 actionResult 的 msg 提示，界面负责 Toast 后清掉 */
    private val _actionMessage = MutableStateFlow<String?>(null)
    private var localConfigRefreshMessage: String? = null
    val actionMessage: StateFlow<String?> = _actionMessage.asStateFlow()

    private var sortDataList: List<MovieSort.SortData> = emptyList()
    /** 接口配置里给站源声明的样式；没有时用首页条目自带的 style 兜底 */
    private var declaredStyle: VodStyle? = null
    private var recommend: List<Movie.Video> = emptyList()

    /** 换源或换分类时自增，用来丢掉过期响应 */
    private var homeRequestId = 0
    private var listRequestId = 0
    /** 当前列表上下文的代次；旧分类的补页收尾不能清掉新分类的状态。 */
    private var listGeneration = 0

    private var loadingMore = false

    /** 每次列表请求使用独立的 SourceViewModel，避免共享 listResult 被下一页/后台刷新抢走。 */
    private val activeListSources = LinkedHashSet<SourceViewModel>()

    /** 最近一次接口初始化的失败原因（node 启动错误直接显示在首页错误态） */
    private var initError: String? = null

    /** 下钻前的整层快照，返回时直接还原（TV GridFragment 的 mGrids） */
    private val levelStack = ArrayDeque<LevelSnapshot>()
    /** 当前在这层文件夹上；非空时列表请求按文件夹自己的站源发 */
    private var folderId: String? = null
    private var folderSourceKey = ""

    private data class LevelSnapshot(
        val typeId: String,
        val folderId: String?,
        val folderSourceKey: String,
        val items: List<VodItem>,
        val page: Int,
        val pageCount: Int,
        val sourceStyle: VodStyle?,
    )
    
    /** 分类列表缓存，无筛选时先出缓存 */
    private val categoryCache = HashMap<String, Feed>()

    /** 首页快照里各分类的第一页：先拿来显示，联网拿到新的就替换（先旧后新） */
    private val staleFeeds = HashMap<String, Feed>()
    /** 接口和爬虫已经就绪，可以真正发分类请求；冷启动先铺快照时为 false */
    private var sourcesReady = false
    /** 当前屏幕上铺的是哪个快照（接口|站源），loadHome 据此决定接着用还是重置 */
    private var shownSnapshot: String? = null
    private var snapshotSaveJob: Job? = null
    private var staleNoticeShown = false

    /** 分区预览的加载任务；换源时取消，避免旧源的结果写进新源 */
    private var sectionsJob: Job? = null
    private var sectionsSourceKey = ""

    /** listResult 是共用的，同一时刻只允许一个分类请求在飞 */
    private val listMutex = Mutex()
    /** UI 末尾监听和首屏自动补页可能同时回调，补页入口必须不可重入。 */
    private val loadMoreMutex = Mutex()
    /** 串行落盘自定义站源的排序、置顶和删除，防止连续操作写盘乱序。 */
    private val customSitePersistMutex = Mutex()

    private class Feed(
        val page: Int,
        val pageCount: Int,
        val limit: Int,
        val videos: List<Movie.Video>,
        val lastPageSize: Int = videos.size,
    )

    /** 屏幕上那份快照是什么时候存的；太旧的快照接口就绪后照常换成最新 */
    private var shownSnapshotSavedAt = 0L

    init {
        // 界面挂载时已经在后台预读了快照：读好了就在 ViewModel 创建时直接铺上，首帧就是上次的首页
        if (CachePrefs.homeInstant) {
            val apiUrl = Hawk.get(HawkConfig.API_URL, "")
            HomeSnapshotStore.prefetchedNow(apiUrl)?.let { snapshot ->
                if (ApiConfig.get().sourceBeanList.isEmpty()) applySnapshot(snapshot, emptyList())
            }
        }
    }

    /** force 为真时重新拉取接口配置 */
    fun load(activity: Activity, force: Boolean = false) {
        _configurationReady.value = false
        localConfigRefreshMessage = null
        startHomeLoad load@{
            // 已经铺着快照就别切回加载态，不然会闪一下骨架屏
            val snapshotOnScreen = !force && shownSnapshot != null && _state.value.phase == LoadPhase.Ready
            if (!snapshotOnScreen) _state.update { it.copy(phase = LoadPhase.Loading, message = "") }

            if (Hawk.get(HawkConfig.API_URL, "").isBlank()) {
                _state.update { it.copy(phase = LoadPhase.NeedApi, sites = emptyList(), canManageSites = false) }
                _configurationReady.value = true
                return@load
            }
            if (force || ApiConfig.get().sourceBeanList.isEmpty()) {
                sourcesReady = false
                // 冷启动：接口和爬虫还在初始化，先把上次的首页铺出来
                if (!force) showLatestSnapshot()
                if (!initConfig(activity, useCache = !force)) {
                    // 强制重载失败也可以退回当前接口的快照；配置失败不应遮住已恢复的首页。
                    if (force) showLatestSnapshot()
                    if (!keepSnapshot(Hawk.get(HawkConfig.API_URL, ""))) {
                        shownSnapshot = null
                        _state.update {
                            it.copy(phase = LoadPhase.Error, message = initError ?: "接口加载失败，检查地址或网络", fromSnapshot = false)
                        }
                    }
                    localConfigRefreshMessage?.let { _actionMessage.value = it }
                    _configurationReady.value = true
                    return@load
                }
                // 接口自带 lives 时自动登记成直播源
                LiveConfigStore.syncFromApiConfig()
            }
            loadHome()
            localConfigRefreshMessage?.let { _actionMessage.value = it }
        }
    }

    /** 选中分类，筛选项归零后重拉第一页；重复点当前分类等于刷新 */
    fun selectCategory(typeId: String) {
        val selected = sortDataList.firstOrNull { it.id == typeId }
        // Route URL type_name values before changing category state.
        if (selected?.name?.startsWith("http") == true) {
            com.github.tvbox.osc.mobile.node.NodeUiEvents.emitWebview(selected.name)
            return
        }
        invalidateListRequests()
        levelStack.clear()
        folderId = null
        folderSourceKey = ""
        sortDataList.firstOrNull { it.id == typeId }?.filterSelect = HashMap()
        _state.update {
            it.copy(
                selectedTypeId = typeId,
                canGoBack = false,
                sourceStyle = declaredStyle ?: categoryStyle(typeId),
            )
        }
        applyFilters(typeId)
        viewModelScope.launch { loadList(refresh = true) }
    }

    /** 点文件夹条目：整层压栈，按条目自己的站源再拉一层（TV GridFragment 的 createView） */
    fun openFolder(item: VodItem) {
        val id = item.id
        if (id.isEmpty() || id == folderId) return
        val snapshot = _state.value
        levelStack.addLast(
            LevelSnapshot(
                typeId = snapshot.selectedTypeId,
                folderId = folderId,
                folderSourceKey = folderSourceKey,
                items = snapshot.items,
                page = snapshot.page,
                pageCount = snapshot.pageCount,
                sourceStyle = snapshot.sourceStyle,
            )
        )
        invalidateListRequests()
        folderId = id
        folderSourceKey = item.sourceKey.ifEmpty { snapshot.sourceKey }
        // 文件夹这一层的样式按它自己返回的条目算，不吃被点条目的样式
        _state.update {
            it.copy(
                selectedTypeId = id,
                canGoBack = true,
                filters = emptyList(),
                selectedFilters = emptyMap(),
            )
        }
        viewModelScope.launch { loadList(refresh = true) }
    }

    /** 文件夹里返回上一层：还原进入前的列表，不重新请求（TV GridFragment 的 restoreView） */
    fun closeFolder() {
        val snapshot = levelStack.removeLastOrNull() ?: return
        invalidateListRequests()
        folderId = snapshot.folderId
        folderSourceKey = snapshot.folderSourceKey
        _state.update {
            it.copy(
                selectedTypeId = snapshot.typeId,
                canGoBack = levelStack.isNotEmpty(),
                items = snapshot.items,
                page = snapshot.page,
                pageCount = snapshot.pageCount,
                listPhase = if (snapshot.items.isEmpty()) LoadPhase.Empty else LoadPhase.Ready,
                listMessage = "",
                loadingMore = false,
                sourceStyle = snapshot.sourceStyle,
            )
        }
        applyFilters(snapshot.typeId)
        resumeSections()
    }

    /** value 为空表示取消这个筛选组 */
    fun selectFilter(groupKey: String, value: String) {
        val typeId = _state.value.selectedTypeId
        val sortData = sortDataList.firstOrNull { it.id == typeId } ?: return
        val next = HashMap(selectedFiltersOf(sortData))
        if (value == next[groupKey].orEmpty()) return
        if (value.isEmpty()) next.remove(groupKey) else next[groupKey] = value
        sortData.filterSelect = next
        invalidateListRequests()
        _state.update { it.copy(selectedFilters = next) }
        viewModelScope.launch { loadList(refresh = true) }
    }

    fun toggleFilters() {
        val next = !_state.value.showFilters
        _state.update { it.copy(showFilters = next) }
        val key = _state.value.sourceKey
        if (key.isNotEmpty()) Hawk.put(showFiltersKey(key), next)
    }

    /** 点样式按钮：按枚举顺序切到下一个 */
    fun cycleDisplayStyle() {
        val styles = ListDisplayStyle.entries
        val next = styles[(styles.indexOf(_state.value.displayStyle) + 1) % styles.size]
        setDisplayStyle(next)
    }

    /** 手动切样式只记到当前站源身上，换源回各自上次的选择 */
    fun setDisplayStyle(style: ListDisplayStyle) {
        _state.update { it.copy(displayStyle = style, manualStyle = true) }
        val key = _state.value.sourceKey
        Hawk.put(displayStyleKey(key), style.key)
    }

    /** 下拉刷新：丢掉当前分类的缓存再拉第一页 */
    fun refresh() {
        val typeId = _state.value.selectedTypeId
        if (typeId.isEmpty()) return
        invalidateListRequests()
        _state.update { it.copy(refreshing = true) }
        // 精选没有分页，走自己的重拉
        if (folderId == null && typeId == RECOMMEND_TYPE_ID) {
            viewModelScope.launch { reloadRecommend() }
            return
        }
        if (folderId == null) {
            val filters = selectedFiltersOf(sortDataList.firstOrNull { it.id == typeId })
            categoryCache.remove(cacheKeyOf(typeId, filters))
            staleFeeds.remove(cacheKeyOf(typeId, filters))
        }
        viewModelScope.launch { loadList(refresh = true) }
    }

    /** 按 key 换首页站源 */
    fun switchSiteByKey(key: String) {
        if (key == _state.value.sourceKey) return
        val bean = ApiConfig.get().getSource(key) ?: return
        ApiConfig.get().setSourceBean(bean)
        startHomeLoad { loadHome() }
    }

    /** 站源编辑（经典/现代共用）：按新顺序重排。自定义站源写回记录，常规接口存本地顺序覆盖层，不动远程配置。 */
    fun reorderCustomSites(orderedKeys: List<String>) {
        if (orderedKeys.isEmpty()) return
        if (!ApiConfig.get().reorderSources(orderedKeys)) return
        val snapshotKeys = ApiConfig.get().getSwitchSourceBeanList().map { it.key }
        // personal.30：必须先保存新顺序再刷新列表。sitesOf() 会套覆盖层，
        // 旧顺序未更新时先刷新会把刚置顶/拖动的顺序顶回去，且快照也变成旧顺序。
        if (isCustomAggregate()) {
            viewModelScope.launch {
                customSitePersistMutex.withLock {
                    withContext(Dispatchers.IO) {
                        LocalScriptSourceStore.reorderRecordsByKeys(snapshotKeys)
                    }
                }
            }
        } else {
            saveSiteEditOverlay(order = snapshotKeys)
        }
        _state.update { it.copy(sites = sitesOf(), canManageSites = true) }
    }

    /** 把指定站源置顶到首位。 */
    fun pinCustomSite(key: String) {
        if (key.isBlank()) return
        val current = ApiConfig.get().getSwitchSourceBeanList().map { it.key }
        val index = current.indexOf(key)
        if (index <= 0) return
        val reordered = buildList(current.size) {
            add(key)
            current.forEach { if (it != key) add(it) }
        }
        reorderCustomSites(reordered)
        val name = ApiConfig.get().getSource(key)?.name.orEmpty()
        if (name.isNotBlank()) _actionMessage.value = "已置顶「$name」"
    }

    /**
     * 删除指定站源；删掉当前源自动切到相邻源，删空自动切往其他接口。
     * deleteFile=true（扫描文件夹/单文件导入的「删除源文件」）：真删设备里的源文件；
     * false（「只删列表」/常规接口删除）：只删列表显示，源文件保留。
     */
    fun deleteCustomSite(
        activity: Activity,
        key: String,
        deleteFile: Boolean = false,
        onEmptied: () -> Unit = {},
    ) {
        if (key.isBlank()) return
        if (!isCustomAggregate()) {
            val category = com.github.tvbox.osc.util.DirectScriptConfig.categoryOf(
                Hawk.get(HawkConfig.API_URL, ""))
            if (deleteFile && category > 0) {
                deleteSiteWithFile(activity, key, category, onEmptied)
            } else {
                deleteSiteOverlay(key, onEmptied)
            }
            return
        }
        val currentSites = _state.value.sites
        val removedIndex = currentSites.indexOfFirst { it.key == key }
        val removedName = currentSites.getOrNull(removedIndex)?.name
            ?: ApiConfig.get().getSource(key)?.name
            ?: key
        val wasActive = key == _state.value.sourceKey
        val fallbackKey = if (removedIndex >= 0) {
            currentSites.getOrNull(removedIndex + 1)?.key
                ?: currentSites.getOrNull(removedIndex - 1)?.key
        } else {
            currentSites.firstOrNull { it.key != key }?.key
        }

        viewModelScope.launch {
            val (deleted, remainingCount) = customSitePersistMutex.withLock {
                withContext(Dispatchers.IO) {
                    val ok = LocalScriptSourceStore.deleteRecordByKey(key)
                    ok to LocalScriptSourceStore.records().size
                }
            }
            if (!deleted) return@launch

            if (remainingCount == 0) {
                val aggregateUrl = LocalScriptSourceStore.aggregateApi()
                val remainingLines = Hawk.get(HawkConfig.API_LINE_LIST, ArrayList<String>())
                    .filter { it.isNotBlank() && HistoryHelper.getApiLineUrl(it) != aggregateUrl }
                Hawk.put(HawkConfig.API_LINE_LIST, ArrayList(remainingLines))
                ApiConfig.get().clearAllSources()
                onEmptied()
                val nextUrl = remainingLines.firstOrNull()?.let { HistoryHelper.getApiLineUrl(it) }.orEmpty()
                if (nextUrl.isBlank()) {
                    invalidateHomeLoad()
                    Hawk.put(HawkConfig.API_URL, "")
                    Hawk.put(HawkConfig.HOME_API, "")
                    loadedApiUrl = ""
                    shownSnapshot = null
                    _state.update {
                        it.copy(
                            phase = LoadPhase.NeedApi,
                            message = "",
                            sourceKey = "",
                            sourceName = "",
                            sites = emptyList(),
                            canManageSites = false,
                            classes = emptyList(),
                            items = emptyList(),
                            recommend = emptyList(),
                            sections = emptyMap(),
                        )
                    }
                    _actionMessage.value = "已删除「$removedName」，自定义站源已清空"
                } else {
                    Hawk.put(HawkConfig.API_URL, nextUrl)
                    Hawk.put(
                        HawkConfig.HOME_API,
                        Hawk.get("api_home_${com.github.tvbox.osc.mobile.node.NodeJsApiStore.md5(nextUrl)}", ""),
                    )
                    _actionMessage.value = "已删除「$removedName」，已切换到其他接口"
                    load(activity, force = true)
                }
                return@launch
            }

            ApiConfig.get().removeSource(key)
            val updatedSites = sitesOf()
            if (wasActive) {
                val nextBean = fallbackKey?.let { ApiConfig.get().getSource(it) }
                    ?: ApiConfig.get().getSwitchSourceBeanList().firstOrNull()
                if (nextBean != null) {
                    ApiConfig.get().setSourceBean(nextBean)
                    _state.update { it.copy(sites = updatedSites, canManageSites = canManageCustomSites()) }
                    _actionMessage.value = "已删除「$removedName」，已切换到「${nextBean.name}」"
                    startHomeLoad { loadHome() }
                } else {
                    _state.update {
                        it.copy(
                            phase = LoadPhase.Error,
                            message = "没有可用的首页源",
                            sites = updatedSites,
                            canManageSites = canManageCustomSites(),
                        )
                    }
                    _actionMessage.value = "已删除「$removedName」"
                }
            } else {
                _state.update { it.copy(sites = updatedSites, canManageSites = canManageCustomSites()) }
                _actionMessage.value = "已删除「$removedName」"
            }
        }
    }

    private fun isCustomAggregate(apiUrl: String = Hawk.get(HawkConfig.API_URL, "")): Boolean =
        LocalScriptSourceStore.isAggregate(apiUrl)

    /** 原版站源编辑放回所有接口：有站源即可搜索/置顶/排序/删除。 */
    private fun canManageCustomSites(apiUrl: String = Hawk.get(HawkConfig.API_URL, "")): Boolean =
        ApiConfig.get().getSwitchSourceBeanList().isNotEmpty()

    // ---- 站源编辑覆盖层：顺序与删除只存本机，不改远程/本地包/原文件 ----
    /**
     * personal.30 稳定键：扫描/单文件用「分类+scan/single-<原路径md5>」作键，
     * personal.32 地址改编码原路径后身份段算法不变，旧覆盖层仍套得上；
     * 常规接口用完整地址。旧版 hashCode 键读时回退迁移。
     */
    private fun siteEditKey(): String {
        val url = Hawk.get(HawkConfig.API_URL, "")
        val identity = com.github.tvbox.osc.util.DirectScriptConfig.identityOf(url)
            ?: Regex("""(scan|single)-[0-9a-fA-F]{16,}""").find(url)?.value
        return if (identity != null) {
            val category = if (identity.startsWith("single-")) "single" else "scan"
            "siteEditOverlay:v2:$category:$identity"
        } else {
            "siteEditOverlay:v2:url:$url"
        }
    }

    private fun legacySiteEditKey(): String =
        "siteEditOverlay:" + Hawk.get(HawkConfig.API_URL, "").hashCode().toString()

    private data class SiteEditOverlay(
        val order: List<String> = emptyList(),
        val hidden: Set<String> = emptySet(),
        val names: Map<String, String> = emptyMap(),
    )

    private fun siteEditOverlay(): SiteEditOverlay {
        return try {
            var raw = Hawk.get<String>(siteEditKey(), "").orEmpty()
            if (raw.isBlank()) raw = Hawk.get<String>(legacySiteEditKey(), "").orEmpty()
            if (raw.isBlank()) return SiteEditOverlay()
            val obj = org.json.JSONObject(raw)
            val orderArr = obj.optJSONArray("order")
            val hiddenArr = obj.optJSONArray("hidden")
            val namesObj = obj.optJSONObject("names")
            val order = buildList { if (orderArr != null) for (i in 0 until orderArr.length()) add(orderArr.optString(i)) }
            val hidden = buildSet { if (hiddenArr != null) for (i in 0 until hiddenArr.length()) add(hiddenArr.optString(i)) }
            val names = buildMap {
                if (namesObj != null) {
                    val keys = namesObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = namesObj.optString(k)
                        if (v.isNotBlank()) put(k, v)
                    }
                }
            }
            SiteEditOverlay(order, hidden, names)
        } catch (_: Exception) {
            SiteEditOverlay()
        }
    }

    private fun saveSiteEditOverlay(
        order: List<String>? = null,
        hidden: Set<String>? = null,
        names: Map<String, String>? = null,
    ) {
        val old = siteEditOverlay()
        val obj = org.json.JSONObject()
        obj.put("order", org.json.JSONArray(order ?: old.order))
        obj.put("hidden", org.json.JSONArray((hidden ?: old.hidden).toList()))
        obj.put("names", org.json.JSONObject(names ?: old.names))
        Hawk.put(siteEditKey(), obj.toString())
    }

    /** 配置每次加载后把本机顺序/删除/改名覆盖层套回去（幂等）。 */
    private fun applySiteEditOverlay() {
        val overlay = siteEditOverlay()
        // 改名所有类别都套（不改源文件和配置，只改本机显示名）
        if (overlay.names.isNotEmpty()) {
            overlay.names.forEach { (key, name) ->
                ApiConfig.get().getSource(key)?.name = name
            }
        }
        if (isCustomAggregate()) return
        if (overlay.hidden.isNotEmpty()) {
            val activeKey = ApiConfig.get().homeSourceBean?.key.orEmpty()
            overlay.hidden.forEach { if (it != activeKey) ApiConfig.get().removeSource(it) }
        }
        if (overlay.order.isNotEmpty()) ApiConfig.get().reorderSources(overlay.order)
    }

    /** 笔图标改单个源名字：存本机覆盖层，重启保持，不改源文件和配置。 */
    fun renameSite(key: String, newName: String) {
        val name = newName.trim()
        if (key.isBlank() || name.isBlank()) return
        val names = siteEditOverlay().names + (key to name)
        saveSiteEditOverlay(names = names)
        ApiConfig.get().getSource(key)?.name = name
        _state.update {
            it.copy(
                sites = sitesOf(),
                sourceName = if (key == it.sourceKey) name else it.sourceName,
            )
        }
        _actionMessage.value = "已改名为「$name」"
    }

    /**
     * 扫描/单文件的「删除源文件」：真删设备里的源文件。
     * 扫描：删文件后按只删列表走（隐藏+切相邻）；单文件：源文件没了接口也一并移除，
     * 切到其他接口。删失败不隐藏，报错显形可重试。
     */
    private fun deleteSiteWithFile(
        activity: Activity,
        key: String,
        category: Int,
        onEmptied: () -> Unit,
    ) {
        val bean = ApiConfig.get().getSource(key)
        val api = bean?.api.orEmpty()
        val removedName = bean?.name ?: key
        val file = if (api.startsWith("file://")) {
            java.io.File(android.net.Uri.decode(api.removePrefix("file://")))
        } else null
        if (file == null || !(file.name.endsWith(".py", true) || file.name.endsWith(".js", true))) {
            _actionMessage.value = "找不到「$removedName」的源文件，未删除"
            return
        }
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) {
                !file.exists() || file.delete()
            }
            if (!deleted) {
                _actionMessage.value = "源文件删除失败：${file.absolutePath}"
                return@launch
            }
            if (category == 2) {
                // 单文件接口的源文件已删：接口一并移除，切到其他接口
                val activeUrl = Hawk.get(HawkConfig.API_URL, "")
                val lines = Hawk.get(HawkConfig.API_LINE_LIST, ArrayList<String>())
                val remaining = lines.filter { HistoryHelper.getApiLineUrl(it) != activeUrl }
                Hawk.put(HawkConfig.API_LINE_LIST, ArrayList(remaining))
                com.github.tvbox.osc.util.DirectScriptConfig.unregister(activeUrl)
                onEmptied()
                val nextUrl = remaining.firstOrNull()?.let { HistoryHelper.getApiLineUrl(it) }.orEmpty()
                if (nextUrl.isBlank()) {
                    Hawk.put(HawkConfig.API_URL, "")
                    loadedApiUrl = ""
                    _state.update {
                        it.copy(
                            phase = LoadPhase.NeedApi, message = "", sourceKey = "",
                            sourceName = "", sites = emptyList(), canManageSites = false,
                            classes = emptyList(), items = emptyList(),
                            recommend = emptyList(), sections = emptyMap(),
                        )
                    }
                    _actionMessage.value = "已删除源文件「$removedName」"
                } else {
                    Hawk.put(HawkConfig.API_URL, nextUrl)
                    _actionMessage.value = "已删除源文件「$removedName」，已切换到其他接口"
                    load(activity, force = true)
                }
            } else {
                deleteSiteOverlay(key, onEmptied)
                _actionMessage.value = "已删除源文件「$removedName」"
            }
        }
    }

    private fun deleteSiteOverlay(key: String, onEmptied: () -> Unit) {
        val currentSites = _state.value.sites
        val removedIndex = currentSites.indexOfFirst { it.key == key }
        val removedName = currentSites.getOrNull(removedIndex)?.name ?: key
        val wasActive = key == _state.value.sourceKey
        val fallbackKey = currentSites.getOrNull(removedIndex + 1)?.key
            ?: currentSites.getOrNull(removedIndex - 1)?.key
            ?: currentSites.firstOrNull { it.key != key }?.key
        val hidden = siteEditOverlay().hidden
        saveSiteEditOverlay(hidden = hidden + key)
        ApiConfig.get().removeSource(key)
        val remaining = sitesOf()
        if (remaining.isEmpty()) {
            _state.update {
                it.copy(phase = LoadPhase.Error, message = "没有可用的首页源", sites = remaining, canManageSites = false)
            }
            onEmptied()
            _actionMessage.value = "已删除「$removedName」"
            return
        }
        _state.update { it.copy(sites = remaining, canManageSites = true) }
        _actionMessage.value = "已删除「$removedName」"
        if (wasActive && fallbackKey != null) {
            val bean = ApiConfig.get().getSource(fallbackKey)
            if (bean != null) {
                ApiConfig.get().setSourceBean(bean)
                startHomeLoad { loadHome() }
            }
        }
    }

    /** Refresh a running source list after editing its web configuration.
     * Initial loading and interface activation already own loadHome(); starting
     * it again here duplicates the first source's home request.
     */
    fun onNodeSitesMerged() {
        val active = com.github.tvbox.osc.mobile.node.NodeJsApiStore.activeUrl()
        if (active.isEmpty()) return
        val sites = sitesOf()
        if (loadedApiUrl != active || _state.value.phase == LoadPhase.Loading) {
            _state.update { it.copy(sites = sites, canManageSites = sites.isNotEmpty()) }
            return
        }
        val currentKey = _state.value.sourceKey
        val current = ApiConfig.get().getSource(currentKey)
        if (current != null && ApiConfig.isNodeJsSource(current) && loadedApiUrl == active) {
            ApiConfig.get().setSourceBean(current)
            _state.update { it.copy(sites = sites, canManageSites = sites.isNotEmpty()) }
            return
        }
        val nodeSite = com.github.tvbox.osc.mobile.node.NodeJsApiStore.preferredSource() ?: return
        ApiConfig.get().setSourceBean(nodeSite)
        _state.update { it.copy(sites = sites, canManageSites = sites.isNotEmpty()) }
        startHomeLoad { loadHome() }
    }

    /** Match the TV home behavior: consume Back while loading and stop the active source request. */
    fun cancelHomeLoading(): Boolean {
        if (_state.value.phase != LoadPhase.Loading && homeLoadJob?.isActive != true) return false
        invalidateHomeLoad()
        _configurationReady.value = true
        _state.update {
            it.copy(
                phase = LoadPhase.Error,
                message = "首页加载已取消",
                listPhase = LoadPhase.Empty,
                listMessage = "",
                loadingMore = false,
                refreshing = false,
            )
        }
        return true
    }

    private fun startHomeLoad(block: suspend () -> Unit) {
        invalidateHomeLoad()
        homeLoadJob = viewModelScope.launch { block() }
    }

    private fun invalidateHomeLoad() {
        ++homeRequestId
        invalidateListRequests()
        homeRequestSourceKey?.let { source.cancelHomeRequests(it) }
        homeRequestSourceKey = null
        homeLoadJob?.cancel()
        homeLoadJob = null
    }

    /** 让旧列表请求失效，并释放属于旧列表的补页占用。 */
    private fun invalidateListRequests() {
        // 分区预览和分类列表共用一条请求通道（listMutex），先让用户这次请求插队
        pauseSections()
        ++listRequestId
        ++listGeneration
        loadingMore = false
        _state.value.sourceKey.takeIf { it.isNotEmpty() }?.let { source.cancelList(it) }
        // 独立请求源也要中断；否则旧分类可能一直占着 listMutex 到超时，
        // 新分类看起来就像“切过去不能翻页”。
        val keys = LinkedHashSet<String>()
        _state.value.sourceKey.takeIf { it.isNotEmpty() }?.let(keys::add)
        folderSourceKey.takeIf { it.isNotEmpty() }?.let(keys::add)
        activeListSources.toList().forEach { requestSource ->
            keys.forEach(requestSource::cancelList)
        }
        _state.update { if (it.loadingMore) it.copy(loadingMore = false) else it }
    }

    fun clearActionMessage() {
        _actionMessage.value = null
    }

    fun loadMore() {
        val snapshot = _state.value
        if (snapshot.phase != LoadPhase.Ready) return
        if (!sourcesReady) return
        if (snapshot.selectedTypeId.isEmpty()) return
        if (folderId == null && snapshot.selectedTypeId == RECOMMEND_TYPE_ID) return
        if (snapshot.page >= snapshot.pageCount) return
        if (snapshot.loadingMore || loadingMore) return
        viewModelScope.launch { loadMoreInternal() }
    }

    private suspend fun loadHome() {
        _configurationReady.value = true
        val requestId = ++homeRequestId
        invalidateListRequests()
        val requestApiUrl = Hawk.get(HawkConfig.API_URL, "")
        loadedApiUrl = requestApiUrl
        sourcesReady = true
        // Results from the previous interface cannot enter this request's LiveData.
        val requestSource = SourceViewModel()
        source = requestSource

        val bean = ApiConfig.get().homeSourceBean
        homeRequestSourceKey = bean.key
        val sites = sitesOf()
        val manageable = canManageCustomSites(requestApiUrl)
        if (bean.key.isBlank()) {
            sourcesReady = false
            if (keepSnapshot(requestApiUrl)) return
            shownSnapshot = null
            _state.update { it.copy(phase = LoadPhase.Error, message = "没有可用的首页源", sites = sites, canManageSites = manageable) }
            return
        }

        var fromSnapshot = shownSnapshot == snapshotIdOf(requestApiUrl, bean.key) &&
            _state.value.phase == LoadPhase.Ready && _state.value.sourceKey == bean.key
        if (fromSnapshot) {
            // 冷启动先铺的正好是这个站源：接着用；快照期间点进的文件夹不保留
            levelStack.clear()
            folderId = null
            folderSourceKey = ""
            _state.update {
                it.copy(
                    sites = sites,
                    canManageSites = manageable,
                    sourceName = bean.name,
                    apiLogo = ApiConfig.get().logo.orEmpty().ifEmpty { it.apiLogo },
                    canGoBack = false,
                )
            }
        } else {
            val snapshot = if (CachePrefs.homeInstant) {
                withContext(Dispatchers.IO) { runCatching { HomeSnapshotStore.read(requestApiUrl, bean.key) }.getOrNull() }
            } else null
            if (requestId != homeRequestId) return
            fromSnapshot = snapshot != null && applySnapshot(snapshot, sites)
            if (!fromSnapshot) resetForSource(bean.key, bean.name, bean.style, sites)
        }

        val xml = requestSource.sortResult.request { requestSource.getSort(bean.key) }
        if (requestId != homeRequestId || requestApiUrl != Hawk.get(HawkConfig.API_URL, "")) return

        if (xml == null || xml.requestFailed) {
            if (fromSnapshot) {
                // 没网或源挂了：上次的首页留着，能看能点
                keepSnapshot(requestApiUrl)
                return
            }
            _state.update { it.copy(phase = LoadPhase.Error, message = "首页接口没有返回数据" + (xml?.errorMessage?.takeIf { it.isNotBlank() }?.let { "：$it" } ?: "")) }
            return
        }

        val nextSorts = DefaultConfig.adjustSort(bean.key, xml.classes?.sortList.orEmpty(), false)
        val responseRecommend = homeVideosOf(xml)
        // 先校验原始响应，不能让下面兜底的旧推荐掩盖整份响应为空。
        if (fromSnapshot && nextSorts.isEmpty() && responseRecommend.isEmpty() && keepSnapshot(requestApiUrl)) return
        // 分类可能来自源内的固定配置，而推荐请求仍然失败。只更新成功的部分。
        val nextRecommend = if (xml.recommendFailed && fromSnapshot) recommend else responseRecommend
        val classes = classesOf(nextSorts, nextRecommend)

        if (classes.isEmpty()) {
            // 有些爬虫会吞掉网络异常返回 {}，校验完成前不能覆盖快照及其分类缓存。
            if (fromSnapshot && keepSnapshot(requestApiUrl)) return
            shownSnapshot = null
            _state.update {
                it.copy(
                    phase = LoadPhase.Empty, message = "这个源没有返回分类", listPhase = LoadPhase.Empty,
                    classes = emptyList(), items = emptyList(), recommend = emptyList(),
                )
            }
            return
        }

        sortDataList = nextSorts
        declaredStyle = parseSourceStyle(bean.style)
        recommend = nextRecommend
        categoryCache.clear()
        val recommendItems = recommend.map(::toVodItem)
        val snapshotTypeId = _state.value.selectedTypeId
        val keepOnScreen = fromSnapshot && folderId == null &&
            classes.any { it.id == snapshotTypeId } &&
            System.currentTimeMillis() - shownSnapshotSavedAt in 0 until KeepSnapshotMs
        if (keepOnScreen) {
            // 冷启动铺的上次首页原样留着，接口就绪后不再整页换一遍（那一下刷新只会让人觉得卡）。
            // 最新数据悄悄进缓存和下次的快照：下拉刷新、重新点分类、切到别的分类时才用上。
            _state.update { s ->
                s.copy(
                    classes = if (s.classes.map { it.id } == classes.map { it.id }) s.classes else classes,
                    fromSnapshot = false,
                )
            }
            applyFilters(snapshotTypeId)
            refreshQuietly(snapshotTypeId)
        } else if (fromSnapshot) {
            // 停在用户正在看的分类；分区预览留着旧内容并标成待更新，后面逐个换新
            val current = _state.value.selectedTypeId
            val keep = classes.firstOrNull { it.id == current }?.id ?: classes.first().id
            _state.update { s ->
                s.copy(
                    phase = LoadPhase.Ready,
                    classes = classes,
                    selectedTypeId = keep,
                    recommend = recommendItems,
                    sections = s.sections.mapValues { (_, section) -> section.copy(phase = LoadPhase.Loading) },
                    fromSnapshot = false,
                )
            }
            applyFilters(keep)
            loadList(refresh = true, revalidatingSnapshot = true)
        } else {
            val first = classes.first().id
            _state.update { it.copy(phase = LoadPhase.Ready, classes = classes, selectedTypeId = first, recommend = recommendItems) }
            applyFilters(first)
            loadList(refresh = true)
        }
        shownSnapshot = null
        markLive()
        scheduleSnapshotSave()
        resumeSections()
    }

    /**
     * 冷启动快照留在屏幕上时，把当前分类的第一页在后台拉一遍：只进分类缓存和下一次的快照，
     * 屏幕上的条目不动。翻页照常按当前列表往下接，下拉刷新才整体换成最新。
     */
    private fun refreshQuietly(typeId: String) {
        if (typeId == RECOMMEND_TYPE_ID) return // 精选的最新数据已经在 recommend 里，快照随后会存
        val sort = sortDataList.firstOrNull { it.id == typeId } ?: return
        if (selectedFiltersOf(sort).isNotEmpty()) return
        val sourceKey = _state.value.sourceKey
        viewModelScope.launch {
            val movie = try {
                fetchList(sort, 1)
            } catch (e: Throwable) {
                android.util.Log.w("HomeVM", "quiet refresh failed", e)
                null
            } ?: return@launch
            if (_state.value.sourceKey != sourceKey) return@launch
            val key = cacheKeyOf(typeId, emptyMap())
            // 这期间用户自己刷新过，以那次为准
            if (categoryCache.containsKey(key)) return@launch
            val page = loadedPageOf(if (movie.page > 0) movie.page else 0, 1)
            val videos = movie.videoList.orEmpty()
            val feed = Feed(page, pageCountOf(movie.pagecount, page, videos.isEmpty()), movie.pagesize, videos, videos.size)
            categoryCache[key] = feed
            staleFeeds.remove(key)
            // 快照存的总页数可能过时，翻页按最新的走
            if (_state.value.selectedTypeId == typeId && folderId == null) {
                _state.update { it.copy(pageCount = maxOf(it.pageCount, feed.pageCount, 1)) }
            }
            scheduleSnapshotSave()
        }
    }

    /** 有推荐数据但源没给推荐分类时补一个「精选」 */
    private fun classesOf(
        sorts: List<MovieSort.SortData> = sortDataList,
        videos: List<Movie.Video> = recommend,
    ): List<CategoryItem> {
        val classes = ArrayList<CategoryItem>(sorts.size + 1)
        if (videos.isNotEmpty() && sorts.none { it.name == "推荐" || it.name == "精选" }) {
            classes.add(CategoryItem(RECOMMEND_TYPE_ID, "精选"))
        }
        sorts.forEach { classes.add(CategoryItem(it.id, it.name)) }
        return classes
    }

    /** 没有快照可用：清空成加载态，等首页接口 */
    private fun resetForSource(key: String, name: String, style: String?, sites: List<SiteItem>) {
        sortDataList = emptyList()
        declaredStyle = parseSourceStyle(style)
        levelStack.clear()
        folderId = null
        folderSourceKey = ""
        recommend = emptyList()
        categoryCache.clear()
        staleFeeds.clear()
        shownSnapshot = null
        sectionsJob?.cancel()
        sectionsJob = null
        sectionsSourceKey = ""
        _state.update {
            it.copy(
                phase = LoadPhase.Loading,
                message = "",
                sites = sites,
                canManageSites = canManageCustomSites(),
                sourceKey = key,
                sourceName = name,
                apiLogo = ApiConfig.get().logo.orEmpty(),
                sourceStyle = parseSourceStyle(style),
                displayStyle = styleOf(key),
                manualStyle = manualStyleOf(key),
                classes = emptyList(),
                selectedTypeId = "",
                canGoBack = false,
                filters = emptyList(),
                selectedFilters = emptyMap(),
                showFilters = showFiltersOf(key),
                items = emptyList(),
                recommend = emptyList(),
                sections = emptyMap(),
                listPhase = LoadPhase.Loading,
                listMessage = "",
                page = 1,
                pageCount = 1,
                loadingMore = false,
                fromSnapshot = false,
            )
        }
    }

    /** 冷启动：按接口找最近一次的快照先铺出来 */
    private suspend fun showLatestSnapshot() {
        if (!CachePrefs.homeInstant) return
        val apiUrl = Hawk.get(HawkConfig.API_URL, "")
        if (apiUrl.isBlank()) return
        // ViewModel 创建时已经铺上预读的快照了，不用再读
        if (shownSnapshot == snapshotIdOf(apiUrl, _state.value.sourceKey) && _state.value.phase == LoadPhase.Ready) return
        // 界面挂载时已经开始预读，这里只是等它读完（没有预读才现读）
        val snapshot = withContext(Dispatchers.IO) { runCatching { HomeSnapshotStore.takePrefetched(apiUrl) }.getOrNull() } ?: return
        if (apiUrl != Hawk.get(HawkConfig.API_URL, "")) return
        applySnapshot(snapshot, emptyList())
    }

    /**
     * 把快照铺成一个可用的首页：分类、精选、首个分类的列表都有，各分类第一页进 [staleFeeds]。
     * 接口没就绪前点别的分类照样秒出（[loadListRequest] 先用 staleFeeds），就绪后逐个换成最新。
     */
    private fun applySnapshot(snapshot: HomeSnapshotStore.Snapshot, sites: List<SiteItem>): Boolean {
        if (snapshot.sorts.isEmpty() && snapshot.recommend.isEmpty()) return false
        sortDataList = snapshot.sorts
        declaredStyle = parseSourceStyle(snapshot.sourceStyle)
        levelStack.clear()
        folderId = null
        folderSourceKey = ""
        recommend = snapshot.recommend
        categoryCache.clear()
        staleFeeds.clear()
        snapshot.feeds.forEach { (typeId, feed) ->
            staleFeeds[cacheKeyOf(typeId, emptyMap())] =
                Feed(1, maxOf(feed.pageCount, 1), feed.limit, feed.videos, feed.videos.size)
        }
        sectionsJob?.cancel()
        sectionsJob = null
        sectionsSourceKey = ""
        val classes = classesOf()
        if (classes.isEmpty()) return false
        val first = classes.first().id
        // toVodItem 用 state 里的站源给条目兜底，先把站源换过来
        _state.update { it.copy(sourceKey = snapshot.sourceKey, selectedTypeId = first) }
        val firstFeed = staleFeeds[cacheKeyOf(first, emptyMap())]
        val items = (if (first == RECOMMEND_TYPE_ID) recommend else firstFeed?.videos.orEmpty()).map(::toVodItem)
        val recommendItems = recommend.map(::toVodItem)
        _state.update {
            it.copy(
                phase = LoadPhase.Ready,
                message = "",
                sites = sites,
                canManageSites = canManageCustomSites(snapshot.apiUrl),
                sourceKey = snapshot.sourceKey,
                sourceName = snapshot.sourceName,
                apiLogo = snapshot.apiLogo,
                displayStyle = styleOf(snapshot.sourceKey),
                manualStyle = manualStyleOf(snapshot.sourceKey),
                classes = classes,
                selectedTypeId = first,
                canGoBack = false,
                filters = emptyList(),
                selectedFilters = emptyMap(),
                showFilters = showFiltersOf(snapshot.sourceKey),
                items = items,
                recommend = recommendItems,
                sections = emptyMap(),
                listPhase = if (items.isEmpty()) LoadPhase.Loading else LoadPhase.Ready,
                listMessage = "",
                page = 1,
                pageCount = if (first == RECOMMEND_TYPE_ID) 1 else maxOf(firstFeed?.pageCount ?: 1, 1),
                loadingMore = false,
                refreshing = false,
                fromSnapshot = true,
            )
        }
        _state.update { it.copy(sourceStyle = listStyle(items)) }
        applyFilters(first)
        shownSnapshot = snapshotIdOf(snapshot.apiUrl, snapshot.sourceKey)
        shownSnapshotSavedAt = snapshot.savedAt
        markInstant()
        return true
    }

    private fun snapshotIdOf(apiUrl: String, sourceKey: String) = "$apiUrl|$sourceKey"

    /** 联网失败只结束启动等待，已经恢复的当前接口快照继续可见。 */
    private fun keepSnapshot(apiUrl: String): Boolean {
        val current = _state.value
        if (current.phase != LoadPhase.Ready || shownSnapshot != snapshotIdOf(apiUrl, current.sourceKey)) return false
        _state.update { it.copy(fromSnapshot = false, refreshing = false, loadingMore = false) }
        if (!staleNoticeShown && localConfigRefreshMessage == null) {
            staleNoticeShown = true
            _actionMessage.value = "首页暂未更新，已保留上次的内容"
        }
        resumeSections()
        return true
    }

    /**
     * 首页有新内容就记一份快照：分类、精选、各分类第一页。
     * 连续几次变化（首页、分区预览、下拉刷新）合并成一次写，写盘在后台。
     */
    private fun scheduleSnapshotSave() {
        val st = _state.value
        if (!sourcesReady || st.phase != LoadPhase.Ready || st.sourceKey.isEmpty() || loadedApiUrl.isEmpty()) return
        if (sortDataList.isEmpty() && recommend.isEmpty()) return
        val feeds = LinkedHashMap<String, HomeSnapshotStore.Feed>()
        sortDataList.forEach { sort ->
            val feed = categoryCache[sort.id] ?: staleFeeds[sort.id] ?: return@forEach
            feeds[sort.id] = HomeSnapshotStore.Feed(feed.pageCount, feed.limit, feed.videos.toList())
        }
        val snapshot = HomeSnapshotStore.Snapshot(
            apiUrl = loadedApiUrl,
            sourceKey = st.sourceKey,
            sourceName = st.sourceName,
            sourceStyle = runCatching { ApiConfig.get().getSource(st.sourceKey)?.style }.getOrNull().orEmpty(),
            apiLogo = st.apiLogo,
            savedAt = System.currentTimeMillis(),
            sorts = sortDataList.toList(),
            recommend = recommend.toList(),
            feeds = feeds,
        )
        snapshotSaveJob?.cancel()
        snapshotSaveJob = snapshotIo.launch {
            delay(1500)
            runCatching { HomeSnapshotStore.write(snapshot) }
                .onFailure { android.util.Log.w("HomeVM", "snapshot save failed", it) }
        }
    }

    /** 冷启动计时：快照出现的时间（进程起算） */
    private fun markInstant() {
        if (startupRecorded || instantAtMs >= 0) return
        instantAtMs = sinceProcessStart()
    }

    /** 冷启动计时：最新内容到齐，本次进程只记一次 */
    private fun markLive() {
        if (startupRecorded) return
        startupRecorded = true
        val live = sinceProcessStart()
        runCatching { CacheStats.recordHomeStartup(instantAtMs, live) }
    }

    private fun sinceProcessStart(): Long =
        android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()

    /**
     * 分区首页：按分类顺序把每个分类的第一页拉下来做预览（主题用到 data.home.sections 时才调）。
     * 和分类列表共用缓存：拉过的分区再点进去秒开，点进去过的分类分区也直接用。
     * 一次一个请求（和分类列表共用互斥锁），拉到一个刷新一个，不用等全部完成。
     */
    fun ensureSections() {
        val snapshot = _state.value
        if (snapshot.phase != LoadPhase.Ready || snapshot.sourceKey.isEmpty()) return
        if (sectionsSourceKey == snapshot.sourceKey && sectionsJob?.isActive == true) return
        val pending = sortDataList.filter { sort ->
            !sort.name.orEmpty().startsWith("http") &&
                (snapshot.sections[sort.id]?.phase.let { it == null || it == LoadPhase.Loading || it == LoadPhase.Error } ||
                    (sourcesReady && staleFeeds.containsKey(cacheKeyOf(sort.id, emptyMap()))))
        }
        if (pending.isEmpty()) return
        sectionsSourceKey = snapshot.sourceKey
        val sourceKey = snapshot.sourceKey
        // 已经有内容的分区在重拉期间保持原样，没内容的显示加载中
        _state.update { s ->
            s.copy(sections = s.sections + pending.associate { sort ->
                val old = s.sections[sort.id]
                val stale = staleFeeds[cacheKeyOf(sort.id, emptyMap())]
                val section = when {
                    old != null && old.items.isNotEmpty() -> old
                    stale != null -> {
                        val items = stale.videos.map(::toVodItem)
                        HomeSection(sort.id, items, if (items.isEmpty()) LoadPhase.Empty else LoadPhase.Ready)
                    }
                    else -> old?.copy(phase = LoadPhase.Loading) ?: HomeSection(sort.id)
                }
                sort.id to section
            })
        }
        sectionsJob = viewModelScope.launch {
            for (sort in pending) {
                if (_state.value.sourceKey != sourceKey) return@launch
                val cacheKey = cacheKeyOf(sort.id, emptyMap())
                // 所有分区的快照已一起铺好，不依赖配置初始化与主题挂载的先后顺序。
                if (!sourcesReady) continue
                val feed = categoryCache[cacheKey] ?: run {
                    val movie = try {
                        fetchList(sort, 1)
                    } catch (e: Throwable) {
                        android.util.Log.w("HomeVM", "section request failed", e)
                        null
                    }
                    if (_state.value.sourceKey != sourceKey) return@launch
                    movie?.let {
                        val page = loadedPageOf(if (it.page > 0) it.page else 0, 1)
                        val videos = it.videoList.orEmpty()
                        Feed(page, pageCountOf(it.pagecount, page, videos.isEmpty()), it.pagesize, videos, videos.size)
                            .also { f ->
                                categoryCache[cacheKey] = f
                                staleFeeds.remove(cacheKey)
                                scheduleSnapshotSave()
                            }
                    }
                }
                val items = feed?.videos.orEmpty().map(::toVodItem)
                val phase = when {
                    feed == null -> LoadPhase.Error
                    items.isEmpty() -> LoadPhase.Empty
                    else -> LoadPhase.Ready
                }
                _state.update { s ->
                    val old = s.sections[sort.id]
                    // 刷新失败时保留原来的内容
                    val next = if (feed == null && old != null && old.items.isNotEmpty()) old.copy(phase = LoadPhase.Ready)
                    else HomeSection(sort.id, items, phase)
                    s.copy(sections = s.sections + (sort.id to next))
                }
            }
        }
    }

    /** 拉当前层第一页或下一页；分类走 sortData，文件夹走条目自己的源 + id */
    private suspend fun loadList(refresh: Boolean, requestedPage: Int? = null, revalidatingSnapshot: Boolean = false) {
        val requestId = ++listRequestId
        try {
            loadListRequest(refresh, requestId, requestedPage, revalidatingSnapshot)
        } finally {
            // 被后面的一次请求顶掉时交给那次收尾，别提前关掉新一代的转圈
            if (requestId == listRequestId) {
                _state.update { it.copy(refreshing = false) }
                resumeSections()
            }
        }
    }

    /** 用户的分类 / 筛选 / 刷新请求优先：分区预览先让路，用户请求结束后接着拉 */
    private fun pauseSections() {
        sectionsJob?.cancel()
        sectionsJob = null
    }

    private fun resumeSections() {
        if (_state.value.sections.isNotEmpty()) ensureSections()
    }

    private suspend fun loadListRequest(refresh: Boolean, requestId: Int, requestedPage: Int?, revalidatingSnapshot: Boolean) {
        // 旧请求不能在新分类已经开始加载后清空新分类的 state。
        if (requestId != listRequestId) return
        val currentFolder = folderId
        val typeId = _state.value.selectedTypeId

        // 快照里有这个分类的第一页：先显示出来，下面照常联网，新的到了再整体替换
        var showedStale = false
        if (refresh && currentFolder == null && typeId != RECOMMEND_TYPE_ID) {
            val staleKey = cacheKeyOf(typeId, emptyMap())
            val staleSort = sortDataList.firstOrNull { it.id == typeId }
            val stale = staleFeeds[staleKey]
            if (staleSort != null && stale != null && selectedFiltersOf(staleSort).isEmpty() && !categoryCache.containsKey(staleKey)) {
                val mapped = stale.videos.map(::toVodItem)
                if (mapped.isNotEmpty()) {
                    showedStale = true
                    _state.update {
                        it.copy(
                            listPhase = LoadPhase.Ready,
                            listMessage = "",
                            items = mapped,
                            sourceStyle = listStyle(mapped),
                            page = 1,
                            pageCount = maxOf(stale.pageCount, 1),
                        )
                    }
                }
            }
        }

        // 下拉刷新 / 快照换新：旧内容留在屏幕上，新的一页到了再整体替换，不闪成空白
        val keepWhileRefreshing = refresh && (_state.value.refreshing || revalidatingSnapshot || showedStale) &&
            _state.value.items.isNotEmpty() && _state.value.listPhase == LoadPhase.Ready
        if (refresh && !keepWhileRefreshing) {
            _state.update {
                it.copy(
                    page = 1,
                    pageCount = 1,
                    listPhase = LoadPhase.Loading,
                    listMessage = "",
                    items = emptyList(),
                    // 条目样式只属于当前分类，切换分类时不能沿用上一分类的圆形状态。
                    sourceStyle = listStyle(emptyList()),
                )
            }
        }

        // 精选直接用首页带的推荐，没有分页
        if (currentFolder == null && typeId == RECOMMEND_TYPE_ID) {
            if (requestId != listRequestId) return
            val mapped = recommend.map(::toVodItem)
            _state.update {
                it.copy(
                    listPhase = if (mapped.isEmpty()) LoadPhase.Empty else LoadPhase.Ready,
                    items = mapped,
                    sourceStyle = listStyle(mapped),
                    page = 1,
                    pageCount = 1,
                )
            }
            return
        }

        val sortData = if (currentFolder == null) sortDataList.firstOrNull { it.id == typeId } else null
        if (currentFolder == null && sortData == null) {
            _state.update { it.copy(listPhase = LoadPhase.Error, listMessage = "这个分类已经不存在了") }
            return
        }

        val filters = selectedFiltersOf(sortData)
        val cacheKey = cacheKeyOf(typeId, filters)

        if (sortData != null && refresh && filters.isEmpty()) {
            val cached = categoryCache[cacheKey]
            if (cached != null) {
                if (requestId != listRequestId) return
                val mapped = cached.videos.map(::toVodItem)
                android.util.Log.i(
                    "HomeVM/list",
                    "cache hit type=$typeId page=${cached.page}/${cached.pageCount} videos=${mapped.size}",
                )
                _state.update {
                    it.copy(
                        listPhase = if (mapped.isEmpty()) LoadPhase.Empty else LoadPhase.Ready,
                        items = mapped,
                        sourceStyle = listStyle(mapped),
                        page = cached.page,
                        pageCount = maxOf(cached.pageCount, 1),
                    )
                }
                // 缓存第一页本身不足一页时，直接补下一页，避免切回分类后要等滚动监听重新触发。
                val shouldFillCachedPage = cached.page == 1 &&
                    cached.limit in 1..MaxTrustedPageSize &&
                    cached.lastPageSize < cached.limit &&
                    cached.page < cached.pageCount
                if (shouldFillCachedPage) {
                    loadMoreInternal()
                }
                return
            }
        }

        if (!sourcesReady) {
            // 接口还没就绪：有快照的已经铺上了，没有的先转圈，loadHome 就绪后会重拉当前分类
            if (!keepWhileRefreshing) _state.update { it.copy(listPhase = LoadPhase.Loading) }
            return
        }

        // 补页使用调用方锁定的页码；不要先把 page 写进 state，再等请求回来。
        // 请求被取消/失败时，state 仍保持最后一页，下一次会重试正确的页码。
        val page = if (refresh) 1 else (requestedPage ?: _state.value.page)
        // 源里抛异常也算这一次请求失败，别把 listPhase 留在 Loading
        val movie = try {
            when {
                currentFolder != null -> fetchFolderList(folderSourceKey, currentFolder, page)
                sortData != null -> fetchList(sortData, page)
                else -> null
            }
        } catch (e: Throwable) {
            android.util.Log.w("HomeVM", "list request failed", e)
            null
        }
        if (requestId != listRequestId) return

        if (movie == null) {
            if (refresh && keepWhileRefreshing) {
                // Failed background revalidation of one category does not invalidate the homepage.
                if (!revalidatingSnapshot) _actionMessage.value = "分类刷新失败，已保留上次的内容"
            } else if (refresh) {
                _state.update { it.copy(listPhase = LoadPhase.Error, listMessage = "分类内容加载失败") }
            } else {
                // 补页失败按到底处理，已经出来的条目留着
                _state.update {
                    it.copy(
                        listPhase = if (it.items.isEmpty()) LoadPhase.Empty else LoadPhase.Ready,
                        pageCount = it.page,
                    )
                }
            }
            return
        }

        val loadedPage = loadedPageOf(if (movie.page > 0) movie.page else 0, page)
        val videos = movie.videoList.orEmpty()
        val feed = Feed(
            page = loadedPage,
            pageCount = pageCountOf(movie.pagecount, loadedPage, videos.isEmpty()),
            limit = movie.pagesize,
            videos = videos,
            lastPageSize = videos.size,
        )
        if (sortData != null && refresh && filters.isEmpty()) {
            categoryCache[cacheKey] = feed
            staleFeeds.remove(cacheKey)
            scheduleSnapshotSave()
            // 首页分区里有这个分类的话一起换成新的
            if (_state.value.sections.containsKey(typeId)) {
                val preview = feed.videos.map(::toVodItem)
                _state.update { s ->
                    s.copy(sections = s.sections + (typeId to HomeSection(typeId, preview, if (preview.isEmpty()) LoadPhase.Empty else LoadPhase.Ready)))
                }
            }
        }

        if (refresh) {
            val mapped = feed.videos.map(::toVodItem)
            _state.update {
                it.copy(
                    listPhase = if (feed.videos.isEmpty()) LoadPhase.Empty else LoadPhase.Ready,
                    items = mapped,
                    sourceStyle = listStyle(mapped),
                    page = feed.page,
                    pageCount = maxOf(feed.pageCount, 1),
                )
            }
            // 不满一屏又还有下一页时列表滚不动，主动补一页；limit 是假值时不补
            if (requestId == listRequestId && mapped.isNotEmpty() && feed.limit in 1..MaxTrustedPageSize &&
                feed.videos.size < feed.limit && feed.page < feed.pageCount
            ) {
                loadMoreInternal()
            }
        } else {
            val previous = _state.value.items
            val merged = mergeItems(previous, feed.videos.map(::toVodItem))
            // 源重复返回同一页时，当前列表和切回分类使用的缓存都记为已到底。
            val pageCount = if (merged.size == previous.size) feed.page else feed.pageCount
            android.util.Log.i(
                "HomeVM/list",
                "page merged type=$typeId page=${feed.page}/$pageCount previous=${previous.size} incoming=${feed.videos.size} total=${merged.size}",
            )
            if (sortData != null && filters.isEmpty()) {
                val cached = categoryCache[cacheKey]
                val cachedVideos = mergeVideos(cached?.videos.orEmpty(), feed.videos)
                categoryCache[cacheKey] = Feed(
                    page = feed.page,
                    pageCount = pageCount,
                    limit = feed.limit.takeIf { it > 0 } ?: cached?.limit ?: 0,
                    videos = cachedVideos,
                    lastPageSize = feed.lastPageSize,
                )
            }
            _state.update {
                it.copy(
                    listPhase = if (merged.isEmpty()) LoadPhase.Empty else LoadPhase.Ready,
                    items = merged,
                    page = feed.page,
                    pageCount = pageCount,
                )
            }
        }
    }

    /** 精选没有分页：下拉时按当前站源重拉一次首页推荐 */
    private suspend fun reloadRecommend() {
        val requestId = ++listRequestId
        val bean = ApiConfig.get().homeSourceBean
        if (bean.key.isBlank()) {
            _state.update { it.copy(refreshing = false) }
            return
        }
        try {
            val requestSource = SourceViewModel()
            // 首页内容按站源缓存，不清掉就一直拿到上次那份
            SourceViewModel.clearSortCache(bean.key)
            val xml = requestSource.sortResult.request { requestSource.getSort(bean.key) }
            if (requestId != listRequestId) return
            if (xml == null || xml.requestFailed || xml.recommendFailed ||
                (xml.classes?.sortList.isNullOrEmpty() && homeVideosOf(xml).isEmpty() && recommend.isNotEmpty())) {
                _actionMessage.value = "精选刷新失败，已保留上次的内容"
                return
            }
            recommend = homeVideosOf(xml)
            val mapped = recommend.map(::toVodItem)
            scheduleSnapshotSave()
            _state.update {
                it.copy(
                    listPhase = if (mapped.isEmpty()) LoadPhase.Empty else LoadPhase.Ready,
                    items = mapped,
                    recommend = mapped,
                    sourceStyle = listStyle(mapped),
                    page = 1,
                    pageCount = 1,
                )
            }
        } finally {
            if (requestId == listRequestId) {
                _state.update { it.copy(refreshing = false) }
                resumeSections()
            }
        }
    }

    private suspend fun loadMoreInternal() {
        if (!loadMoreMutex.tryLock()) return
        try {
            if (loadingMore) return
            val generation = listGeneration
            val snapshot = _state.value
            if (snapshot.loadingMore || snapshot.page >= snapshot.pageCount) return
            val nextPage = snapshot.page + 1
            loadingMore = true
            _state.update { it.copy(loadingMore = true) }
            try {
                loadList(refresh = false, requestedPage = nextPage)
            } finally {
                if (generation == listGeneration) {
                    loadingMore = false
                    _state.update { it.copy(loadingMore = false) }
                }
            }
        } finally {
            loadMoreMutex.unlock()
        }
    }

    private suspend fun fetchList(sortData: MovieSort.SortData, page: Int): Movie? = listMutex.withLock {
        val requestSource = SourceViewModel()
        activeListSources += requestSource
        try {
            requestSource.listResult.request {
                withContext(Dispatchers.IO) { requestSource.getList(sortData, page) }
            }?.movie
        } finally {
            activeListSources -= requestSource
        }
    }

    /** 文件夹按条目自己的站源和 id 拉，不能拿首页分类的 sortData 去问 */
    private suspend fun fetchFolderList(sourceKey: String, id: String, page: Int): Movie? = listMutex.withLock {
        val requestSource = SourceViewModel()
        activeListSources += requestSource
        try {
            requestSource.listResult.request {
                withContext(Dispatchers.IO) { requestSource.getList(sourceKey, id, page, emptyMap()) }
            }?.movie
        } finally {
            activeListSources -= requestSource
        }
    }

    /** 先注册观察者再发请求，避免同步回调在 awaitNext 注册前丢失。 */
    private suspend fun <T> LiveData<T>.request(start: suspend () -> Unit): T? =
        withTimeoutOrNull(RequestTimeoutMs) {
            coroutineScope {
                val result = async(start = CoroutineStart.UNDISPATCHED) { awaitNext() }
                start()
                result.await()
            }
        }

    private fun applyFilters(typeId: String) {
        val sortData = sortDataList.firstOrNull { it.id == typeId }
        _state.update {
            it.copy(filters = filterGroupsOf(sortData), selectedFilters = selectedFiltersOf(sortData))
        }
    }

    /** 接口里给源配了 hide:1 的不进首页源列表；正在用的那个例外，不然弹窗里选不中当前源 */
    private fun sitesOf(): List<SiteItem> {
        applySiteEditOverlay()
        val activeKey = ApiConfig.get().homeSourceBean.key
        return ApiConfig.get().getSwitchSourceBeanList()
            .filter { it.hide != 1 || it.key == activeKey }
            .map { SiteItem(it.key, it.name, it.isSearchable()) }
    }

    /** 空 id 不参与跨页去重 */
    private fun mergeItems(previous: List<VodItem>, incoming: List<VodItem>): List<VodItem> {
        val merged = ArrayList<VodItem>(previous.size + incoming.size)
        val seen = HashSet<String>(previous.size + incoming.size)
        for (item in previous) if (item.id.isEmpty() || seen.add(item.id)) merged.add(item)
        for (item in incoming) if (item.id.isEmpty() || seen.add(item.id)) merged.add(item)
        return merged
    }

    private fun mergeVideos(previous: List<Movie.Video>, incoming: List<Movie.Video>): List<Movie.Video> {
        val merged = ArrayList<Movie.Video>(previous.size + incoming.size)
        val seen = HashSet<String>(previous.size + incoming.size)
        for (video in previous) {
            val id = video.id.orEmpty()
            if (id.isEmpty() || seen.add(id)) merged.add(video)
        }
        for (video in incoming) {
            val id = video.id.orEmpty()
            if (id.isEmpty() || seen.add(id)) merged.add(video)
        }
        return merged
    }

    private fun selectedFiltersOf(sortData: MovieSort.SortData?): Map<String, String> {
        val raw = sortData?.filterSelect ?: return emptyMap()
        val out = HashMap<String, String>()
        raw.forEach { (key, value) -> if (!value.isNullOrEmpty()) out[key] = value }
        return out
    }

    private fun filterGroupsOf(sortData: MovieSort.SortData?): List<FilterGroup> {
        // 部分源会给出重复的筛选 key（如 cate_id），Compose 的 key 会崩；同 key 合并选项
        val merged = LinkedHashMap<String, FilterGroup>()
        sortData?.filters.orEmpty().forEach { filter ->
            val key = filter.key.orEmpty()
            if (key.isEmpty()) return@forEach
            val options = filter.values.orEmpty()
                .map { (name, value) -> FilterOption(name, value) }
                .distinctBy { it.value }
            val existing = merged[key]
            merged[key] = if (existing == null) {
                FilterGroup(key, filter.name.orEmpty(), options)
            } else {
                existing.copy(
                    name = existing.name.ifEmpty { filter.name.orEmpty() },
                    options = (existing.options + options).distinctBy { it.value },
                )
            }
        }
        return merged.values.toList()
    }

    private fun cacheKeyOf(typeId: String, filters: Map<String, String>): String =
        if (filters.isEmpty()) typeId else "$typeId:${filters.toSortedMap()}"

    private fun homeVideosOf(xml: AbsSortXml): List<Movie.Video> {
        val merged = ArrayList<Movie.Video>()
        xml.videoList?.let(merged::addAll)
        xml.list?.videoList?.let(merged::addAll)
        return merged.distinctBy { it.id }
    }

    private fun toVodItem(video: Movie.Video): VodItem {
        val id = video.id.orEmpty()
        return VodItem(
            id = id,
            name = video.name.orEmpty(),
            pic = video.pic.orEmpty(),
            note = video.note.orEmpty(),
            year = video.year,
            type = video.type.orEmpty(),
            area = video.area.orEmpty(),
            sourceKey = video.sourceKey.orEmpty().ifEmpty { _state.value.sourceKey },
            tag = video.tag.orEmpty(),
            yearText = video.yearText.orEmpty(),
            action = video.action,
            style = parseSourceStyle(video.style),
        )
    }

    /** 按当前分类读取 class.style；条目 style 只作为该分类的兜底。 */
    private fun categoryStyle(typeId: String, items: List<VodItem> = emptyList()): VodStyle? {
        val raw = sortDataList.firstOrNull { it.id == typeId }?.style
        return parseSourceStyle(raw) ?: items.firstOrNull { it.style != null }?.style
    }

    /** 当前层的样式按三级取：首条目 style → 站源 style → 分类 style；不吃上一层文件夹的样式 */
    private fun listStyle(items: List<VodItem>): VodStyle? =
        items.firstOrNull()?.style
            ?: declaredStyle
            ?: categoryStyle(_state.value.selectedTypeId, items)

    private fun showFiltersKey(sourceKey: String) = "t4ProShowFilters_$sourceKey"

    private fun displayStyleKey(sourceKey: String) = "t4ProDisplayStyle_" + sourceKey
    private fun styleOf(sourceKey: String): ListDisplayStyle =
        ListDisplayStyle.of(Hawk.get(displayStyleKey(sourceKey), "grid"))
    /** 该站源有没有手动切过样式（没切过就让源声明的 style 生效） */
    private fun manualStyleOf(sourceKey: String): Boolean = Hawk.contains(displayStyleKey(sourceKey))

    /** 站源声明可能是 {"type":"rect","ratio":1.33} 也可能直接是 "list"。圆形默认正方形。 */
    private fun parseSourceStyle(raw: String?): VodStyle? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        if (!text.startsWith("{")) {
            val type = if (text.equals("circle", true)) "oval" else text.lowercase()
            return VodStyle(type, if (type == "oval") 1f else 0f)
        }
        return runCatching {
            val obj = JsonParser.parseString(text).asJsonObject
            var type = obj.get("type")?.asString?.lowercase().orEmpty()
            val circle = obj.get("circle")?.asInt == 1
            val land = obj.get("land")?.asInt == 1
            if (type.equals("circle", true)) type = "oval"
            if (type.isEmpty() && circle) type = "oval"
            if (type.isEmpty()) type = "rect"
            val ratio = obj.get("ratio")?.asFloat?.takeIf { it > 0f }
                ?: when {
                    type == "oval" -> 1f
                    land -> 1.33f
                    else -> 0f
                }
            VodStyle(type, ratio)
        }.getOrNull()
    }

    /** 筛选默认展开，展开状态按站源记住 */
    private fun showFiltersOf(sourceKey: String): Boolean =
        Hawk.get<Boolean>(showFiltersKey(sourceKey), true) ?: true

    /** 先 loadConfig，再 loadJar，都完成才能拉首页 */
    private suspend fun initConfig(activity: Activity, useCache: Boolean): Boolean {
        initError = null
        // NodeJS 接口（index.js.md5）：站点由 node 服务 /config 提供，不走 TVBox 配置解析
        val apiUrl = Hawk.get(HawkConfig.API_URL, "")
        var refreshedLiveUrl: String? = null
        if (!useCache) {
            val refreshedApiRoot: String?
            try {
                refreshedApiRoot = withContext(Dispatchers.IO) {
                    com.github.tvbox.osc.util.LocalConfigSources.find(activity, apiUrl)?.let { source ->
                        com.github.tvbox.osc.mobile.ui.local.LocalConfigImporter(activity).refreshPackage(source.root)
                        source.root.canonicalPath
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                initError = "本地配置刷新失败，已保留原副本：${failure.message ?: "请重新选择原文件授权"}"
                localConfigRefreshMessage = initError
                _actionMessage.value = initError
                return false
            }
            val liveUrl = Hawk.get<String>(HawkConfig.LIVE_API_URL, "")
            if (liveUrl.isNotBlank()) {
                try {
                    refreshedLiveUrl = withContext(Dispatchers.IO) {
                        com.github.tvbox.osc.util.LocalConfigSources.find(activity, liveUrl)?.let { source ->
                            if (source.root.canonicalPath != refreshedApiRoot) {
                                com.github.tvbox.osc.mobile.ui.local.LocalConfigImporter(activity).refreshPackage(source.root)
                            }
                            liveUrl
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    // An independent live source must not prevent the point-source refresh.
                    localConfigRefreshMessage = "直播配置刷新失败，已保留原副本：${failure.message ?: "请重新选择原文件授权"}"
                    _actionMessage.value = localConfigRefreshMessage
                }
            }
        }
        if (com.github.tvbox.osc.mobile.node.NodeJsApiStore.isNodeUrl(apiUrl)) {
            com.github.tvbox.osc.mobile.node.NodeJsApiStore.setActive(apiUrl)
            // 上次成功的站点先铺出来，node 启动期间首页不空白
            val cached = com.github.tvbox.osc.mobile.node.NodeJsSpiderService.applyCachedSites(activity)
            val ready = try {
                initError = null
                val count = if (useCache) {
                    com.github.tvbox.osc.mobile.node.NodeJsSpiderService.fetchAndMergeSites(activity)
                } else if (com.github.tvbox.osc.mobile.node.NodeJsApiStore.isLocal(apiUrl)) {
                    // A local package may have changed above. Re-read its files and restart the
                    // worker; fetching /config alone would keep executing the previous index.js.
                    com.github.tvbox.osc.mobile.node.NodeJsSpiderService.fetchAndMergeSites(activity, forceRefresh = true)
                } else {
                    com.github.tvbox.osc.mobile.node.NodeJsSpiderService.refreshConfig(activity)
                }
                if (count > 0) {
                    com.github.tvbox.osc.mobile.node.NodeJsApiStore.preferredSource()
                        ?.let { ApiConfig.get().setSourceBean(it) }
                }
                count > 0
            } catch (e: Throwable) {
                android.util.Log.w("HomeVM", "node init failed", e)
                initError = e.message
                if (cached > 0) {
                    _actionMessage.value = "Node 服务未就绪，已显示缓存站点"
                    true
                } else {
                    false
                }
            }
            if (ready) reloadRefreshedLiveConfig(refreshedLiveUrl)
            return ready
        }
        if (LocalScriptSourceStore.isAggregate(apiUrl)) {
            val sync = withContext(Dispatchers.IO) { LocalScriptSourceStore.syncDirectory() }
            if (sync.readable && sync.total == 0) {
                initError = "自定义站源目录中暂无可用的 .py/.js 站源"
                return false
            }
        }
        if (!loadConfig(activity, useCache)) return false
        val spider = ApiConfig.get().spider.orEmpty()
        if (spider.isNotEmpty()) loadJar(useCache, spider)
        reloadRefreshedLiveConfig(refreshedLiveUrl)
        return true
    }

    /** A stable local URL can keep both core and the channel screen on the previous parsed data. */
    private suspend fun reloadRefreshedLiveConfig(url: String?) {
        if (url == null || Hawk.get<String>(HawkConfig.LIVE_API_URL, "") != url) return
        val error = withContext(Dispatchers.IO) {
            suspendCancellableCoroutine<String?> { cont ->
                ApiConfig.get().loadLiveConfig(false, object : ApiConfig.LoadConfigCallback {
                    override fun success() {
                        if (cont.isActive) cont.resume(null)
                    }

                    override fun error(msg: String) {
                        if (cont.isActive) cont.resume(msg.ifBlank { "直播配置加载失败" })
                    }

                    override fun notice(msg: String) = Unit
                })
            }
        }
        if (Hawk.get<String>(HawkConfig.LIVE_API_URL, "") != url) return
        if (error == null) LiveConfigStore.bump()
        else {
            localConfigRefreshMessage = "直播配置已更新，但频道重新加载失败：$error"
            _actionMessage.value = localConfigRefreshMessage
        }
    }

    /**
     * 有本地缓存时 ApiConfig 会在调用线程上直接读文件、解析整份配置（大接口几百毫秒），
     * 放在主线程上会把刚铺好的快照首页卡住、图片也回不来，所以挪到 IO 线程。
     */
    private suspend fun loadConfig(activity: Activity, useCache: Boolean): Boolean = withContext(Dispatchers.IO) {
        suspendCancellableCoroutine { cont ->
            ApiConfig.get().loadConfig(useCache, object : ApiConfig.LoadConfigCallback {
                override fun success() {
                    if (cont.isActive) cont.resume(true)
                }

                override fun error(msg: String) {
                    initError = msg
                    if (cont.isActive) cont.resume(false)
                }

                override fun notice(msg: String) = Unit
            }, activity)
        }
    }

    /** jar 加载失败也继续 */
    private suspend fun loadJar(useCache: Boolean, spider: String): Boolean =
        suspendCancellableCoroutine { cont ->
            ApiConfig.get().loadJar(useCache, spider, object : ApiConfig.LoadConfigCallback {
                override fun success() {
                    if (cont.isActive) cont.resume(true)
                }

                override fun error(msg: String) {
                    if (cont.isActive) cont.resume(false)
                }

                override fun notice(msg: String) {
                    if (msg.isNotBlank() && localConfigRefreshMessage == null) _actionMessage.value = msg
                }
            })
        }

    private companion object {
        /** 分类请求的最长等待：源不回包时放掉互斥锁，别把后面所有分类一起卡住 */
        const val RequestTimeoutMs = 30_000L

        /** 一天内的快照冷启动后原样保留；再旧的接口就绪后照常换成最新 */
        const val KeepSnapshotMs = 24L * 60 * 60 * 1000

        /** 快照写盘不跟 ViewModel 走：页面关了也要写完 */
        val snapshotIo = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** 冷启动计时只记进程里的第一次首页 */
        @Volatile var startupRecorded = false
        @Volatile var instantAtMs = -1L
    }
}
