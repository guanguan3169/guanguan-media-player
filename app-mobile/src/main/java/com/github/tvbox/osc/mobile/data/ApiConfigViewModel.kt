package com.github.tvbox.osc.mobile.data

import android.app.Activity
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.mobile.data.live.LiveConfigStore
import com.github.tvbox.osc.mobile.node.NodeJsApiStore
import com.github.tvbox.osc.mobile.node.NodeJsSpiderService
import com.github.tvbox.osc.util.HawkConfig
import com.github.tvbox.osc.util.HistoryHelper
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

sealed interface ApiStatus {
    data object Idle : ApiStatus
    data class Loading(val step: String = "正在切换接口...") : ApiStatus
    data class Ok(val message: String) : ApiStatus
    data class Fail(val message: String) : ApiStatus
}

/** 一条已保存的接口，存储格式同 core：名字 + 制表符 + 地址 */
data class ApiLine(val name: String, val url: String, val raw: String) {
    val isNode: Boolean get() = NodeJsApiStore.isNodeUrl(url)
    /** 接口分类：0 常规接口源，1 扫描文件夹，2 单文件导入（地址 scheme 标识） */
    val category: Int get() = com.github.tvbox.osc.util.DirectScriptConfig.categoryOf(url)
    /** 给用户看的地址：扫描/单文件只露原文件夹/原文件路径 */
    val displayUrl: String get() = com.github.tvbox.osc.util.DirectScriptConfig.displayUrl(url)
}

/** 接口配置列表；node 接口与普通接口共用一份列表 */
class ApiConfigViewModel : ViewModel() {
    // Shared across page/view-model recreation. A late stop/rollback must never
    // tear down a service started by a subsequent selection.
    companion object {
        private val activationMutex = Mutex()
        // 只认最后一次切换：新切换取消上一次（排队中的直接取消，进行中的在挂起点停下），
        // 代次校验再兜一层，旧切换的回调/回滚不许覆盖新切换的状态。
        @Volatile private var activationJob: Job? = null
        private val activationGeneration = java.util.concurrent.atomic.AtomicLong(0)
    }

    private val _lines = MutableStateFlow<List<ApiLine>>(emptyList())
    val lines: StateFlow<List<ApiLine>> = _lines.asStateFlow()

    private val _activeUrl = MutableStateFlow("")
    val activeUrl: StateFlow<String> = _activeUrl.asStateFlow()

    private val _status = MutableStateFlow<ApiStatus>(ApiStatus.Idle)
    val status: StateFlow<ApiStatus> = _status.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        // 旧 generated_configs 引用清单迁移到原路径直读地址后清理（幂等）
        runCatching {
            com.github.tvbox.osc.util.DirectScriptConfig.migrateLegacy(
                com.github.tvbox.osc.base.App.getInstance())
        }
        _activeUrl.value = Hawk.get(HawkConfig.API_URL, "")
        _lines.value = readLines().map {
            ApiLine(HistoryHelper.getApiLineName(it), HistoryHelper.getApiLineUrl(it), it)
        }
    }

    /** 批量导入本地 py/js，并生成聚合的“自定义站源”接口。 */
    fun importLocalScripts(
        activity: Activity,
        uris: List<Uri>,
        onDone: (Int) -> Unit = {},
    ) {
        viewModelScope.launch {
            val count = withContext(Dispatchers.IO) {
                LocalScriptSourceStore.importUris(activity.applicationContext, uris)
            }
            if (count <= 0) {
                onDone(0)
                return@launch
            }
            ensureCustomSourceLine()
            activate(activity, LocalScriptSourceStore.aggregateApi()) {
                onDone(count)
            }
        }
    }

    /** 清除聚合自定义站源及其接口记录。 */
    fun removeCustomSources(activity: Activity, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            val wasActive = _activeUrl.value == LocalScriptSourceStore.aggregateApi()
            withContext(Dispatchers.IO) { LocalScriptSourceStore.deleteAll() }
            val remaining = readLines().filter {
                HistoryHelper.getApiLineUrl(it) != LocalScriptSourceStore.aggregateApi()
            }
            Hawk.put(HawkConfig.API_LINE_LIST, ArrayList(remaining))
            refresh()
            if (wasActive) {
                val next = remaining.firstOrNull()?.let { HistoryHelper.getApiLineUrl(it) }
                if (next.isNullOrBlank()) {
                    Hawk.put(HawkConfig.API_URL, "")
                    ApiConfig.get().clearNodeSites()
                    onDone()
                } else {
                    activate(activity, next, onDone)
                }
            } else {
                onDone()
            }
        }
    }

    fun addCustomHttpSource(
        activity: Activity,
        name: String,
        key: String,
        apiUrl: String,
        siteType: Int = 4,
        ext: String? = null,
        header: String? = null,
        onDone: (Boolean) -> Unit = {},
    ) {
        viewModelScope.launch {
            val added = withContext(Dispatchers.IO) {
                LocalScriptSourceStore.addHttpSource(name, key, apiUrl, siteType, ext, header)
            }
            if (!added) {
                onDone(false)
                return@launch
            }
            ensureCustomSourceLine()
            activate(activity, LocalScriptSourceStore.aggregateApi()) {
                onDone(true)
            }
        }
    }

    fun updateCustomSource(
        activity: Activity,
        record: LocalScriptSourceStore.Record,
        onDone: (Boolean) -> Unit = {},
    ) {
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) {
                LocalScriptSourceStore.updateRecord(record)
            }
            if (!updated) {
                onDone(false)
                return@launch
            }
            ensureCustomSourceLine()
            activate(activity, LocalScriptSourceStore.aggregateApi()) {
                onDone(true)
            }
        }
    }

    fun deleteCustomSource(
        activity: Activity,
        id: String,
        onDone: (Boolean) -> Unit = {},
    ) {
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) { LocalScriptSourceStore.deleteRecord(id) }
            if (!deleted) {
                onDone(false)
                return@launch
            }
            if (LocalScriptSourceStore.records().isEmpty()) {
                removeCustomSources(activity) { onDone(true) }
            } else {
                ensureCustomSourceLine()
                activate(activity, LocalScriptSourceStore.aggregateApi()) { onDone(true) }
            }
        }
    }

    fun reorderCustomSources(
        orderedKeys: List<String>,
        onDone: (Boolean) -> Unit = {},
    ) {
        viewModelScope.launch {
            val changed = withContext(Dispatchers.IO) {
                LocalScriptSourceStore.reorderRecordsByKeys(orderedKeys)
            }
            if (changed && _activeUrl.value == LocalScriptSourceStore.aggregateApi()) {
                ApiConfig.get().reorderSources(orderedKeys)
            }
            onDone(changed)
        }
    }

    /** 扫描本地 SYMPL/peekpro_sources 目录并同步 .py/.js 站源。 */
    fun syncLocalScriptSources(
        activity: Activity,
        activateIfAvailable: Boolean = false,
        reloadIfActive: Boolean = true,
        onDone: (LocalScriptSourceStore.SyncResult) -> Unit = {},
    ) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { LocalScriptSourceStore.syncDirectory() }
            if (!result.readable) {
                onDone(result)
                return@launch
            }
            val aggregateUrl = LocalScriptSourceStore.aggregateApi()
            val wasActive = _activeUrl.value == aggregateUrl
            if (result.total > 0) {
                ensureCustomSourceLine(preservePosition = true)
                val shouldActivate = (wasActive && (reloadIfActive || result.changed)) ||
                    (activateIfAvailable && (_activeUrl.value.isBlank() || wasActive))
                if (shouldActivate) {
                    activate(activity, aggregateUrl) { onDone(result) }
                } else {
                    onDone(result)
                }
            } else {
                val linesNow = readLines()
                if (linesNow.any { HistoryHelper.getApiLineUrl(it) == aggregateUrl }) {
                    val remaining = linesNow.filter { HistoryHelper.getApiLineUrl(it) != aggregateUrl }
                    Hawk.put(HawkConfig.API_LINE_LIST, ArrayList(remaining))
                    refresh()
                }
                if (wasActive) {
                    val next = readLines().firstOrNull()?.let { HistoryHelper.getApiLineUrl(it) }
                    if (next.isNullOrBlank()) {
                        Hawk.put(HawkConfig.API_URL, "")
                        ApiConfig.get().clearNodeSites()
                        refresh()
                        onDone(result)
                    } else {
                        activate(activity, next) { onDone(result) }
                    }
                } else {
                    onDone(result)
                }
            }
        }
    }

    private fun ensureCustomSourceLine(preservePosition: Boolean = false) {
        val url = LocalScriptSourceStore.aggregateApi()
        val line = HistoryHelper.buildApiLine(LocalScriptSourceStore.configName(), url)
        writeLines { list ->
            val existing = list.indexOfFirst { HistoryHelper.getApiLineUrl(it) == url }
            if (preservePosition && existing >= 0) {
                list[existing] = line
            } else {
                list.removeAll { HistoryHelper.getApiLineUrl(it) == url }
                list.add(0, line)
            }
        }
    }

    /** original 为空是新增，否则是编辑那条；useThis = 保存后是否切换到这条接口 */
    fun save(
        original: ApiLine?,
        name: String,
        url: String,
        activity: Activity,
        useThis: Boolean = true,
        onDone: () -> Unit,
    ) {
        // 编辑扫描/单文件接口时地址框里是原路径，保存时还原成直读地址；
        // 改填 http 等普通地址则按常规接口处理
        val normalizedUrl = if (original != null && original.category > 0 && url.trim().startsWith("/")) {
            com.github.tvbox.osc.util.DirectScriptConfig.makeUrl(
                original.category, java.io.File(url.trim()))
        } else url
        if (normalizedUrl != url) {
            save(original, name, normalizedUrl, activity, useThis, onDone)
            return
        }
        if (isZipUrl(url)) {
            resolveZipAndSave(original, name, url, activity, useThis, onDone)
            return
        }
        val wasActive = original != null && original.url == _activeUrl.value
        if (original != null && original.url != url && original.isNode && NodeJsApiStore.isNodeUrl(url)) {
            NodeJsApiStore.setCacheDurationMinutes(url, NodeJsApiStore.cacheDurationMinutes(original.url))
        }
        writeLines { list ->
            val line = HistoryHelper.buildApiLine(name, url)
            if (original == null) {
                list.removeAll { HistoryHelper.getApiLineUrl(it) == url }
                list.add(0, line)
            } else {
                val index = list.indexOfFirst { it == original.raw }
                if (index >= 0) list[index] = line else list.add(0, line)
            }
        }
        when {
            useThis -> activate(activity, url, onDone)
            wasActive -> {
                // 正在用的这条被取消勾选：切到列表里下一条，没有就清空当前接口
                val next = readLines().firstOrNull { HistoryHelper.getApiLineUrl(it) != url }
                if (next == null) {
                    Hawk.put(HawkConfig.API_URL, "")
                    NodeJsApiStore.clearActive()
                    ApiConfig.get().clearNodeSites()
                    refresh()
                    onDone()
                } else {
                    activate(activity, HistoryHelper.getApiLineUrl(next), onDone)
                }
            }
            else -> onDone()
        }
    }

    /** 切换到某条已保存的接口；force 用于失败后原地重试 */
    fun apply(line: ApiLine, activity: Activity, force: Boolean = false, onDone: () -> Unit) {
        if (isZipUrl(line.url)) {
            resolveZipAndSave(line, line.name, line.url, activity, true, onDone)
            return
        }
        if (LocalScriptSourceStore.isAggregate(line.url)) {
            viewModelScope.launch {
                val result = withContext(Dispatchers.IO) { LocalScriptSourceStore.syncDirectory() }
                if (result.readable && result.total == 0) {
                    val wasActive = _activeUrl.value == line.url
                    val remaining = readLines().filter { HistoryHelper.getApiLineUrl(it) != line.url }
                    Hawk.put(HawkConfig.API_LINE_LIST, ArrayList(remaining))
                    refresh()
                    if (wasActive) {
                        val next = remaining.firstOrNull()?.let { HistoryHelper.getApiLineUrl(it) }
                        if (next.isNullOrBlank()) {
                            Hawk.put(HawkConfig.API_URL, "")
                            ApiConfig.get().clearNodeSites()
                            refresh()
                            onDone()
                        } else {
                            activate(activity, next, onDone)
                        }
                    } else {
                        onDone()
                    }
                    return@launch
                }
                if (result.total > 0) ensureCustomSourceLine(preservePosition = true)
                activate(activity, line.url, onDone)
            }
            return
        }
        if (line.url == _activeUrl.value && !force) {
            if (line.isNode &&
                NodeJsSpiderService.state.value.phase != com.github.tvbox.osc.mobile.node.NodePhase.Ready
            ) {
                activate(activity, line.url, onDone)
            }
            else onDone()
            return
        }
        activate(activity, line.url, onDone)
    }

    private fun isZipUrl(url: String): Boolean =
        url.substringBefore('?').substringBefore('#').trim().endsWith(".zip", true)

    /** 本地压缩包接口：解包读包内配置，把这条接口地址换成包内配置后切换。 */
    private fun resolveZipAndSave(
        original: ApiLine?, name: String, url: String, activity: Activity,
        useThis: Boolean, onDone: () -> Unit,
    ) {
        viewModelScope.launch {
            _status.value = ApiStatus.Loading("正在解包压缩包接口...")
            try {
                val file = zipLocalFile(url)
                    ?: throw java.io.IOException("在线压缩包不能直接切换，请先下载到本地，再用添加接口的本地导入选择它")
                val importer = com.github.tvbox.osc.mobile.ui.local.LocalConfigImporter(activity.applicationContext)
                val imported = importer.importZipFile(file)
                val cfg = importer.validateSelection(imported.candidates.first())
                // 先落盘换地址，再走正常保存/切换（cfg.api 不是 zip，不会再进这里）
                save(original, name.ifBlank { cfg.name }, cfg.api, activity, useThis, onDone)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _status.value = ApiStatus.Fail(
                    "压缩包接口加载失败：" + com.github.tvbox.osc.util.UrlAuth.mask(error.message ?: "解包失败"),
                )
            }
        }
    }

    private fun zipLocalFile(url: String): java.io.File? {
        val trimmed = url.trim()
        return when {
            trimmed.startsWith("clan://localhost/", true) -> {
                val path = Uri.decode(trimmed.removePrefix("clan://localhost/").substringBefore('?'))
                java.io.File(android.os.Environment.getExternalStorageDirectory(), path)
            }
            trimmed.startsWith("file://", true) -> Uri.parse(trimmed).path?.let { java.io.File(it) }
            trimmed.startsWith("/") -> java.io.File(trimmed.substringBefore('?'))
            else -> null
        }
    }

    fun remove(line: ApiLine, activity: Activity, onDone: () -> Unit) {
        val remaining = mutableListOf<String>()
        writeLines { list ->
            list.remove(line.raw)
            remaining += list
        }
        // 不留附加物：删接口时清掉 KV 引用清单/压缩包解出的一份
        if (remaining.none { HistoryHelper.getApiLineUrl(it) == line.url }) {
            com.github.tvbox.osc.util.DirectScriptConfig.unregister(line.url)
            viewModelScope.launch(Dispatchers.IO) { cleanupInterfaceFiles(activity, line.url) }
        }
        if (line.url == _activeUrl.value) {
            val next = remaining.firstOrNull()
            if (next == null) {
                Hawk.put(HawkConfig.API_URL, "")
                NodeJsApiStore.clearActive()
                ApiConfig.get().clearNodeSites()
                viewModelScope.launch {
                    activationMutex.withLock {
                        deactivateNode()
                        refresh()
                        onDone()
                    }
                }
                return
            }
            activate(activity, HistoryHelper.getApiLineUrl(next), onDone)
            return
        }
        if (line.isNode) {
            // 删掉的是非当前 node 接口：只清它的运行缓存，不动当前服务
            viewModelScope.launch {
                runCatching { NodeJsSpiderService.clearCache(activity, line.url) }
            }
        }
    }

    private fun cleanupInterfaceFiles(activity: Activity, url: String) {
        runCatching {
            val file = zipLocalFile(url) ?: return
            val external = activity.getExternalFilesDir(null) ?: return
            val managedRoot = java.io.File(external, "local_configs").canonicalFile
            var dir = file.canonicalFile.parentFile ?: return
            // 只删 local_configs/<uuid> 这一层（压缩包/本地包解出的一份），绝不碰原文件；
            // 扫描/单文件不落文件，删接口只清 KV 引用清单（见 remove）
            if (dir.parentFile == managedRoot) {
                runCatching { com.github.tvbox.osc.util.LocalConfigSources.unregister(activity, dir) }
                dir.deleteRecursively()
            }
        }
    }

    /** 拖拽排序，结果立即落盘 */
    fun move(from: Int, to: Int) {
        val list = _lines.value
        if (from !in list.indices || to !in list.indices || from == to) return
        writeLines { raw ->
            val moved = raw.removeAt(from)
            raw.add(to, moved)
        }
    }

    fun clearStatus() {
        _status.value = ApiStatus.Idle
    }

    private fun readLines(): MutableList<String> =
        Hawk.get(HawkConfig.API_LINE_LIST, ArrayList<String>())
            .filter { it.isNotBlank() }
            .toMutableList()

    private fun writeLines(block: (MutableList<String>) -> Unit) {
        val list = readLines()
        block(list)
        Hawk.put(HawkConfig.API_LINE_LIST, ArrayList(list))
        refresh()
    }

    private fun activate(activity: Activity, target: String, onDone: () -> Unit) {
        // SYMPL 1.9：此前 NonCancellable+mutex 排队连切，每次切换都必须跑完
        // （含主线程解析大配置），连点几下就卡死。改为只认最后一次：
        // 新切换取消上一次，旧回调靠代次校验丢弃，不回滚、不改状态。
        val generation = activationGeneration.incrementAndGet()
        activationJob?.cancel()
        activationJob = viewModelScope.launch(Dispatchers.IO) {
            delay(250) // 连切防抖：只让最后一次真正加载，中间点击不排队不解析
            try {
                activationMutex.withLock {
                    if (generation != activationGeneration.get()) return@withLock
                    val previous = Hawk.get(HawkConfig.API_URL, "").orEmpty().trim()
                    rememberHome(previous)
                    restoreHome(target)
                    val isNode = NodeJsApiStore.isNodeUrl(target)
                    _status.value = ApiStatus.Loading(if (isNode) "正在准备 Node 服务..." else "正在切换接口...")
                    Hawk.put(HawkConfig.API_URL, target)
                    HistoryHelper.setApiHistory(target)
                    refresh()

                    val result = if (isNode) activateNodeJs(activity, target) else activateTraditional(activity)
                    if (generation != activationGeneration.get()) return@withLock
                    if (result.first) {
                        _status.value = ApiStatus.Ok(result.second.trim())
                        withContext(Dispatchers.Main) { onDone() }
                    } else {
                        _status.value = ApiStatus.Loading("正在恢复上一个接口...")
                        restorePrevious(activity, previous, target)
                        if (generation != activationGeneration.get()) return@withLock
                        _status.value = ApiStatus.Fail(result.second)
                    }
                }
            } catch (error: CancellationException) {
                // 被更新的切换取代：静默让位，状态由最后一次切换负责
                throw error
            }
        }
    }

    /** 返回 (成功, 失败原因) */
    private suspend fun activateNodeJs(activity: Activity, target: String): Pair<Boolean, String> {
        return try {
            NodeJsApiStore.setActive(target)
            val count = NodeJsSpiderService.fetchAndMergeSites(activity)
            NodeJsApiStore.preferredSource()?.let { ApiConfig.get().setSourceBean(it) }
            true to ""
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            android.util.Log.w("ApiConfigVM", "node activate failed", error)
            false to (error.message ?: "Node 服务启动失败")
        }
    }

    private suspend fun activateTraditional(activity: Activity): Pair<Boolean, String> {
        ApiConfig.get().clearNodeSites()
        NodeJsApiStore.clearActive()
        deactivateNode()
        var loadError = ""
        val ok = suspendCancellableCoroutine { cont ->
            ApiConfig.get().loadConfig(true, object : ApiConfig.LoadConfigCallback {
                override fun success() {
                    if (cont.isActive) cont.resume(true)
                }

                override fun error(msg: String) {
                    loadError = msg
                    if (cont.isActive) cont.resume(false)
                }

                override fun notice(msg: String) = Unit
            }, activity)
        }
        if (!ok) return false to com.github.tvbox.osc.util.UrlAuth.mask(
            when {
                loadError.isBlank() || loadError == "-1" -> "接口地址为空或配置拉取失败"
                else -> loadError
            },
        )
        val spider = ApiConfig.get().spider.orEmpty()
        var jarWarning = ""
        if (spider.isNotEmpty()) {
            val jarReady = suspendCancellableCoroutine { cont ->
                ApiConfig.get().loadJar(true, spider, object : ApiConfig.LoadConfigCallback {
                    override fun success() { if (cont.isActive) cont.resume(true) }
                    override fun error(msg: String) { jarWarning = msg; if (cont.isActive) cont.resume(false) }
                    override fun notice(msg: String) { jarWarning = msg }
                })
            }
            if (!jarReady) return false to com.github.tvbox.osc.util.UrlAuth.mask("站源 Jar 加载失败" + if (jarWarning.isNotBlank()) "：$jarWarning" else "")
        }
        // 接口自带 lives 时自动登记成直播源
        LiveConfigStore.syncFromApiConfig()
        return true to jarWarning
    }

    private suspend fun deactivateNode() = withContext(Dispatchers.IO) {
        // Switching to a traditional source only releases the active binding.
        // Keep already-started Node workers alive so returning to them is instant.
        NodeJsSpiderService.deactivateActive()
    }

    fun clearNodeCache(line: ApiLine, activity: Activity, onFailed: (String) -> Unit, onCleared: () -> Unit) {
        if (!line.isNode) return
        viewModelScope.launch {
            activationMutex.withLock {
                try {
                    NodeJsSpiderService.clearCache(activity, line.url, resetProfile = true)
                    onCleared()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    onFailed("清空缓存失败：${error.message.orEmpty()}")
                }
            }
        }
    }

    private fun rememberHome(url: String) {
        if (url.isNotEmpty()) Hawk.put("api_home_${NodeJsApiStore.md5(url)}", Hawk.get(HawkConfig.HOME_API, ""))
    }

    private fun restoreHome(url: String) {
        Hawk.put(HawkConfig.HOME_API, Hawk.get("api_home_${NodeJsApiStore.md5(url)}", ""))
    }

    /**
     * 切换失败：把当前接口恢复成上一个，并尽量把上一个 node 的缓存站点铺回去，
     * 首页不会因为一次失败切到空列表。
     */
    private suspend fun restorePrevious(activity: Activity, previous: String, failed: String) {
        if (previous.isEmpty() || previous == failed) return
        // 编辑当前接口时旧 URL 已被替换掉，回滚会指向列表里不存在的条目
        val stillListed = readLines().any { HistoryHelper.getApiLineUrl(it) == previous }
        if (!stillListed) return
        Hawk.put(HawkConfig.API_URL, previous)
        restoreHome(previous)
        refresh()
        if (NodeJsApiStore.isNodeUrl(previous)) {
            NodeJsApiStore.setActive(previous)
            runCatching { NodeJsSpiderService.applyCachedSites(activity) }
            runCatching { NodeJsSpiderService.fetchAndMergeSites(activity) }
        } else {
            NodeJsApiStore.clearActive()
            activateTraditional(activity)
        }
    }
}
