package com.github.tvbox.osc.mobile.node

import android.content.Context
import com.google.gson.JsonObject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** UI-facing facade. Merely observing status never requires an installed runtime. */
object NodeJsSpiderService {
    class NodeSpiderException(message: String) : Exception(message)
    private val unavailable = MutableStateFlow(NodeServiceState(step = "Node 运行时不可用"))
    private val engine: NodePlugin? by lazy {
        Class.forName("com.github.tvbox.osc.mobile.node.NodeJsSpiderEngine")
            .getField("INSTANCE").get(null) as NodePlugin
    }
    private fun requireEngine(): NodePlugin = engine ?: throw NodeSpiderException("Node 运行时不可用")
    val state: StateFlow<NodeServiceState> get() = engine?.state ?: unavailable
    val serverBaseUrl: String get() = engine?.serverBaseUrl.orEmpty()
    var onToast: ((String) -> Unit)?
        get() = engine?.onToast
        set(value) { engine?.onToast = value }
    var onOpenWebview: ((String) -> Unit)?
        get() = engine?.onOpenWebview
        set(value) { engine?.onOpenWebview = value }
    var onDanmuPush: ((String) -> Unit)?
        get() = engine?.onDanmuPush
        set(value) { engine?.onDanmuPush = value }
    fun isReady(): Boolean = engine?.isReady() == true
    fun dispatchPendingDanmuPushIfAny() { engine?.dispatchPendingDanmuPushIfAny() }
    fun acknowledgeDanmuPush(url: String) { engine?.acknowledgeDanmuPush(url) }
    fun danmuSearchUrl(): String? = engine?.danmuSearchUrl()
    fun cacheDirFor(context: Context, url: String) = NodeJsApiStore.cacheDirFor(context, url)
    suspend fun warmup(context: Context) { engine?.warmup(context) }
    suspend fun init(context: Context, url: String, forceRefresh: Boolean = false) = requireEngine().init(context, url, forceRefresh)
    suspend fun ensureReady(context: Context) = requireEngine().ensureReady(context)
    suspend fun restart(context: Context) = requireEngine().restart(context)
    suspend fun stop() { engine?.stop() }
    suspend fun stopWorker() { engine?.stopWorker() }
    suspend fun deactivateActive() { engine?.deactivateActive() }
    suspend fun fetchAndMergeSites(context: Context, forceRefresh: Boolean = false) = requireEngine().fetchAndMergeSites(context, forceRefresh)
    suspend fun refreshConfig(context: Context) = requireEngine().refreshConfig(context)
    suspend fun applyCachedSites(context: Context): Int = engine?.applyCachedSites(context) ?: 0
    suspend fun callSpider(key: String, type: Int, method: String, args: Map<String, Any?> = emptyMap(), api: String? = null, expectedUrl: String? = null): JsonObject =
        requireEngine().callSpider(key, type, method, args, api, expectedUrl)
    suspend fun clearCache(context: Context, url: String, resetProfile: Boolean = false) = requireEngine().clearCache(context, url, resetProfile)
    suspend fun logs(context: Context, url: String = NodeJsApiStore.activeUrl()): List<String> = engine?.logs(context, url) ?: listOf("Node 运行时不可用")
}
