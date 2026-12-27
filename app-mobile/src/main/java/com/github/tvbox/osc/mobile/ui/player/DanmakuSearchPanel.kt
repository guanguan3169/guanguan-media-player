package com.github.tvbox.osc.mobile.ui.player

import android.annotation.SuppressLint
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Numbers
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil3.compose.AsyncImage
import com.github.tvbox.osc.api.DanmakuApi
import com.orhanobut.hawk.Hawk
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import com.github.tvbox.osc.mobile.ui.settings.LogvarSources
import com.github.tvbox.osc.mobile.ui.settings.LogvarSourceManageDialog
import java.io.IOException
import java.net.URLEncoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 弹幕搜索面板：弹幕源多选 chips（内置 LogVar 接口 + 自建接口）→ 搜索结果（source 过滤）→ 左侧窄列表 + 右侧集数网格（30/页、简洁/完整标题切换）→ 点集加载弹幕。
 */
internal data class DanmakuApiSource(val id: String, val name: String, val url: String)

internal data class DanmakuSearchItem(
    val animeId: String,
    val source: String,
    val title: String,
    val pic: String,
    val typeDescription: String,
    val episodeCount: Int,
    val apiName: String,
    val apiUrl: String,
) {
    val vodId: String get() = "${animeId}_$source"

    /** 多个接口允许同名，使用地址区分相同剧目与集数。 */
    val listKey: String get() = "$apiUrl:${animeId}_$source"

    /** 备注格式：类型 · N集 · source · [接口名] */
    val remarks: String
        get() = "${typeDescription.ifBlank { "剧集" }} · ${episodeCount}集 · $source · [$apiName]"
}

internal data class DanmakuSearchEpisode(
    val episodeId: Int,
    val title: String,
    val number: String,
    /** 本地引擎分集 ID（lv2:episode:...），远程接口为空 */
    val rawId: String = "",
)

/** 壳子弹幕搜索条目 */
internal data class ShellDanmakuItem(
    val vodId: String,
    val name: String,
    val pic: String,
    val remarks: String,
) {
    /** 复用自定义 API 的详情布局：映射成 DanmakuSearchItem，接口名显示「壳子源」 */
    fun toSearchItem(source: String, episodeCount: Int) = DanmakuSearchItem(
        animeId = "shell_$vodId",
        source = source,
        title = name,
        pic = pic,
        typeDescription = "",
        episodeCount = episodeCount,
        apiName = "壳子源",
        apiUrl = com.github.tvbox.osc.mobile.ui.settings.DanmakuServiceConfig.danmakuShellBase,
    )
}

/** 壳子弹幕集数（vod_play 的 "1$URL#2$URL"） */
internal data class ShellDanmakuEpisode(val name: String, val url: String)

/**
 * 壳子弹幕服务客户端：
 * /search?source=爱&key=… → /detail?source=…&id=… → /dm?url=…&format=xml
 */
internal object ShellDanmakuApi {

    /** 服务端按 key/名称/单字解析的九个源 */
    val sources = listOf("爱", "酷", "疼", "忙", "碧", "美", "韩", "港", "弹")

    private val client by lazy {
        okhttp3.OkHttpClient.Builder()
            .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
            .build()
    }

    private suspend fun get(url: String): String = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val request = okhttp3.Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
            .header("Accept", "*/*")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body()?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("弹幕服务请求失败 (HTTP ${response.code()})")
            body
        }
    }

    private fun base() = com.github.tvbox.osc.mobile.ui.settings.DanmakuServiceConfig.danmakuShellBase

    private fun enc(text: String) = java.net.URLEncoder.encode(text, "UTF-8")

    private fun errorOf(body: String): String? = runCatching {
        org.json.JSONObject(body).optString("error").takeIf { it.isNotEmpty() }
    }.getOrNull()

    /** GET {base}/search?source=X&key=Y */
    suspend fun search(source: String, keyword: String): List<ShellDanmakuItem> {
        val body = get("${base()}/search?source=${enc(source)}&key=${enc(keyword)}")
        errorOf(body)?.let { throw IOException(it) }
        val json = org.json.JSONObject(body)
        val list = json.optJSONArray("list") ?: return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val obj = list.optJSONObject(i) ?: return@mapNotNull null
            ShellDanmakuItem(
                vodId = when (val id = obj.opt("vod_id")) {
                    is String -> id
                    is Number -> id.toString()
                    else -> id?.toString().orEmpty()
                },
                name = obj.optString("vod_name"),
                pic = obj.optString("vod_pic"),
                remarks = obj.optString("vod_remarks"),
            )
        }
    }

    /** GET {base}/detail?source=X&id=Y → vod_name + 集数列表 */
    suspend fun detail(source: String, id: String): Pair<String, List<ShellDanmakuEpisode>> {
        val body = get("${base()}/detail?source=${enc(source)}&id=${enc(id)}")
        errorOf(body)?.let { throw IOException(it) }
        val json = org.json.JSONObject(body)
        val vodName = json.optString("vod_name")
        val episodes = mutableListOf<ShellDanmakuEpisode>()
        val vodPlay = json.optString("vod_play")
        if (vodPlay.isNotEmpty()) {
            vodPlay.split("#").forEach { episodeStr ->
                if (episodeStr.isBlank()) return@forEach
                val parts = episodeStr.split("$", limit = 2)
                if (parts.size >= 2) {
                    val name = parts[0].trim()
                    val url = parts[1].trim()
                    if (name.isNotEmpty() && url.isNotEmpty()) episodes += ShellDanmakuEpisode(name, url)
                }
            }
        }
        return vodName to episodes
    }

    /** GET {base}/dm?url=…&format=xml */
    suspend fun danmakuXml(episodeUrl: String): String {
        val url = "${base()}/dm?url=${enc(episodeUrl)}&format=xml"
        return get(url)
    }
}

internal object DanmakuSearchApi {

    /** 用户自建接口（仅 LogVar 型） */
    fun sources(): List<DanmakuApiSource> {
        val custom = if (DanmakuApi.isCustomEnabled()) {
            LogvarSources.load().map { DanmakuApiSource(it.id, it.name, it.url) }
        } else {
            emptyList()
        }
        // personal.44: 内置弹幕走本地 LogVar 引擎，排第一；自定义接口跟随
        val builtin = if (DanmakuApi.isBuiltinEnabled()) {
            listOf(DanmakuApiSource("builtin", "内置弹幕", LogvarDanmakuEngine.LOCAL_API_URL))
        } else {
            emptyList()
        }
        return builtin + custom
    }

    /**
     * GET {base}/api/v2/search/anime?keyword=…（dandanplay v2 协议）。
     * 内置弹幕依次轮换镜像组：报错或无结果换下一个，任一有结果即用
     * （条目 apiUrl 记实际命中的镜像，详情/弹幕接着走它）；
     * 全失败抛错写清试了几个接口。自定义源只走自己。
     */
    suspend fun search(source: DanmakuApiSource, keyword: String): List<DanmakuSearchItem> =
        withContext(Dispatchers.IO) {
            if (source.id == "builtin") {
                // 本地引擎直连平台；失败抛错显形，自定义接口仍可手动选
                return@withContext LogvarDanmakuEngine.search(keyword).map { anime ->
                    DanmakuSearchItem(
                        animeId = anime.animeId,
                        source = anime.source,
                        title = anime.title,
                        pic = anime.imageUrl,
                        typeDescription = anime.typeDescription,
                        episodeCount = anime.episodeCount,
                        apiName = source.name,
                        apiUrl = source.url,
                    )
                }
            }
            val urls = listOf(source.url)
            // personal.42: 并行竞速，慢接口（响应 10 秒+）不再串行拖住后面的；
            // 全失败逐条写清哪条地址什么错误
            val outcomes = coroutineScope {
                urls.map { apiUrl ->
                    async {
                        try {
                            Result.success(searchOnce(source, apiUrl, keyword))
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Result.failure(e)
                        }
                    }
                }.awaitAll()
            }
            outcomes.firstOrNull { it.getOrNull()?.isNotEmpty() == true }?.let { return@withContext it.getOrThrow() }
            if (outcomes.any { it.isSuccess }) return@withContext emptyList()
            val errors = urls.zip(outcomes).joinToString("；") { (apiUrl, outcome) ->
                "${hostOf(apiUrl)}：${outcome.exceptionOrNull()?.message ?: "未知错误"}"
            }
            throw IOException(if (urls.size > 1) "试了${urls.size}个接口均失败：$errors" else errors)
        }

    private fun hostOf(url: String): String =
        runCatching { java.net.URL(url).host }.getOrNull()?.ifBlank { url } ?: url

    private suspend fun searchOnce(source: DanmakuApiSource, apiUrl: String, keyword: String): List<DanmakuSearchItem> {
        val url = "${baseOf(apiUrl)}/api/v2/search/anime?keyword=${encode(keyword)}"
        val body = httpGetWithRetry(url)
        val json = JSONObject(body)
        if (!json.optBoolean("success", false)) {
            throw IllegalStateException(json.optString("errorMessage").ifBlank { "搜索失败" })
        }
        val animes = json.optJSONArray("animes") ?: return emptyList()
        val items = mutableListOf<DanmakuSearchItem>()
        for (i in 0 until animes.length()) {
            val anime = animes.optJSONObject(i) ?: continue
            items += DanmakuSearchItem(
                animeId = anime.opt("animeId")?.toString().orEmpty(),
                source = anime.optString("source"),
                title = cleanTitle(anime.optString("animeTitle")),
                pic = anime.optString("imageUrl"),
                typeDescription = anime.optString("typeDescription"),
                episodeCount = anime.optInt("episodeCount", 0),
                apiName = source.name,
                apiUrl = apiUrl,
            )
        }
        return items
    }

    /** GET {base}/api/v2/bangumi/{animeId} → 集数列表 */
    suspend fun detail(item: DanmakuSearchItem): List<DanmakuSearchEpisode> =
        withContext(Dispatchers.IO) {
            if (item.apiUrl == LogvarDanmakuEngine.LOCAL_API_URL) {
                return@withContext LogvarDanmakuEngine.detail(item.animeId, item.title)
                    .mapIndexed { index, ep ->
                        DanmakuSearchEpisode(
                            episodeId = index,
                            title = ep.title,
                            number = ep.number,
                            rawId = ep.episodeId,
                        )
                    }
            }
            val url = "${baseOf(item.apiUrl)}/api/v2/bangumi/${item.animeId}"
            val body = httpGetWithRetry(url)
            val json = JSONObject(body)
            if (!json.optBoolean("success", false)) {
                throw IllegalStateException(json.optString("errorMessage").ifBlank { "获取详情失败" })
            }
            val bangumi = json.optJSONObject("bangumi") ?: return@withContext emptyList()
            val episodes = bangumi.optJSONArray("episodes") ?: return@withContext emptyList()
            val list = mutableListOf<DanmakuSearchEpisode>()
            for (i in 0 until episodes.length()) {
                val episode = episodes.optJSONObject(i) ?: continue
                list += DanmakuSearchEpisode(
                    episodeId = episode.optInt("episodeId"),
                    title = episode.optString("episodeTitle").replace(Regex("【[^】]*】\\s*"), "").trim(),
                    number = episode.opt("episodeNumber")?.toString().orEmpty(),
                )
            }
            list
        }

    /** GET {base}/api/v2/comment/{episodeId}?format=xml → 弹幕 XML；本地引擎走 getCommentsById */
    suspend fun commentXml(item: DanmakuSearchItem, episode: DanmakuSearchEpisode): String =
        if (item.apiUrl == LogvarDanmakuEngine.LOCAL_API_URL) {
            withContext(Dispatchers.IO) {
                val xml = LogvarDanmakuEngine.commentsXml(episode.rawId, item.title, episode.title)
                if (xml.isBlank()) throw IOException("该集 0 条弹幕")
                xml
            }
        } else {
            httpGetWithRetry("${baseOf(item.apiUrl)}/api/v2/comment/${episode.episodeId}?format=xml")
        }

    /** 服务端对连续请求限流（HTTP 429）：按 1s/2s 退避重试两次 */
    private suspend fun httpGetWithRetry(url: String): String {
        var backoffMs = 1_000L
        while (true) {
            try {
                return withContext(Dispatchers.IO) { DanmakuApi.httpGetString(url) }
            } catch (e: IOException) {
                if (backoffMs > 2_000L || !e.message.orEmpty().contains("429")) throw e
                delay(backoffMs)
                backoffMs *= 2
            }
        }
    }

    /** /87654321 是 token 段必须保留；裸根地址自动补默认 token 段（旧版剥段存下的地址救回） */
    private fun baseOf(url: String): String {
        val text = url.trim().trimEnd('/')
        val pathStart = text.indexOf('/', text.indexOf("://") + 3)
        return if (pathStart < 0) "$text/87654321" else text
    }

    private fun cleanTitle(raw: String): String = raw
        .replace(Regex("【[^】]*】"), "")
        .replace(Regex("\\s*from\\s+\\w+\\s*$"), "")
        .trim()

    private fun encode(text: String): String = try {
        URLEncoder.encode(text, "UTF-8")
    } catch (_: Exception) {
        text
    }
}

/**
 * 弹幕搜索面板的记忆态：
 * 关闭面板后关键词、结果、选中的剧/集、接口多选、标题格式都保留，
 * 同一部剧再次打开原样恢复；换剧才清空并预填新剧名。
 */
internal object DanmakuSearchMemory {
    var boundShowKey: String? = null
    var keyword: String = ""
    var selectedApiIds: MutableList<String> = mutableListOf()
    var selectedSource: String = ""
    var results: List<DanmakuSearchItem> = emptyList()
    var selectedItem: DanmakuSearchItem? = null
    var episodes: List<DanmakuSearchEpisode>? = null
    var selectedEpisodeKey: String? = null
    var useSimpleTitle: Boolean = false

    // 壳子源分支：tab 和单字源跨剧保留，清空结果时保留 selectedTab/selectedSource，
    // 搜索结果和选中详情同剧保留、换剧清空
    var apiTab: Boolean = true
    var shellTab: Boolean = true
    var shellSource: String = ""
    var shellResults: List<ShellDanmakuItem> = emptyList()
    var shellSelected: ShellDanmakuItem? = null
    var shellEpisodes: List<ShellDanmakuEpisode>? = null
    var shellEpisodeKey: String? = null

    /** 打开面板时绑定当前剧：同一部剧保留状态，换剧清空并回填剧名 */
    fun bind(showKey: String, defaultKeyword: String) {
        if (boundShowKey != showKey) {
            boundShowKey = showKey
            keyword = ""
            results = emptyList()
            selectedItem = null
            episodes = null
            selectedSource = ""
            shellResults = emptyList()
            shellSelected = null
            shellEpisodes = null
        }
        if (keyword.isBlank() && defaultKeyword.isNotBlank()) keyword = defaultKeyword
    }
}

/** 每页集数（DanmakuSearchDetail 分页同值，恢复记忆态时用来定位选中集所在页） */
private const val DANMAKU_EPISODES_PER_PAGE = 30

/** 自定义接口源恢复定位：episodeId 是接口自带 ID，按列表匹配找下标 */
private fun locateEpisodePage(key: String?, episodes: List<DanmakuSearchEpisode>?): Int {
    if (key == null || episodes.isNullOrEmpty()) return 0
    val id = key.substringAfterLast('#').toIntOrNull() ?: return 0
    val index = episodes.indexOfFirst { it.episodeId == id }
    return if (index >= 0) index / DANMAKU_EPISODES_PER_PAGE else 0
}

/** 壳子源恢复定位：episodeId 就是列表下标 */
private fun locateShellEpisodePage(key: String?, episodes: List<ShellDanmakuEpisode>?): Int {
    if (key == null || episodes.isNullOrEmpty()) return 0
    val index = key.substringAfterLast('#').toIntOrNull() ?: return 0
    return if (index in episodes.indices) index / DANMAKU_EPISODES_PER_PAGE else 0
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DanmakuSearchSheet(
    session: PlayerSession,
    showKey: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    remember { LogvarDanmakuEngine.init(context) }
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current

    // 初次组合先绑定当前剧：下面各 remember 初始化必须读到绑定后的记忆态
    remember(showKey) { DanmakuSearchMemory.bind(showKey, session.title.substringBefore(" · ").trim()) }

    var apiSources by remember { mutableStateOf(DanmakuSearchApi.sources()) }
    val selectedApiIds = remember { mutableStateListOf<String>().also { it += DanmakuSearchMemory.selectedApiIds } }
    var keyword by remember { mutableStateOf(DanmakuSearchMemory.keyword) }
    var searching by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var allResults by remember { mutableStateOf(DanmakuSearchMemory.results) }
    var availableSources by remember {
        mutableStateOf(DanmakuSearchMemory.results.map { it.source }.distinct().sorted())
    }
    var selectedSource by remember { mutableStateOf(DanmakuSearchMemory.selectedSource) }

    var selectedItem by remember { mutableStateOf(DanmakuSearchMemory.selectedItem) }
    var episodes by remember { mutableStateOf(DanmakuSearchMemory.episodes) }
    var selectedEpisodeKey by remember { mutableStateOf(DanmakuSearchMemory.selectedEpisodeKey) }
    var detailLoading by remember { mutableStateOf(false) }
    var episodePage by remember {
        mutableStateOf(locateEpisodePage(DanmakuSearchMemory.selectedEpisodeKey, DanmakuSearchMemory.episodes))
    }
    var useSimpleTitle by remember { mutableStateOf(DanmakuSearchMemory.useSimpleTitle) }
    var manageOpen by remember { mutableStateOf(false) }

    // 接口源：node /config 带 video.danmuSearchUrl 才有
    var apiUrl by remember { mutableStateOf(com.github.tvbox.osc.mobile.node.NodeJsSpiderService.danmuSearchUrl().orEmpty()) }
    val apiAvailable = apiUrl.isNotBlank()
    LaunchedEffect(Unit) {
        if (apiUrl.isBlank()) {
            apiUrl = com.github.tvbox.osc.mobile.node.NodeJsSpiderService.danmuSearchUrl().orEmpty()
        }
    }

    // 壳子源：服务地址配了才有这个 tab，tab/单字源/结果走记忆态
    val shellAvailable = com.github.tvbox.osc.mobile.ui.settings.DanmakuServiceConfig.danmakuShellAvailable
    var apiTab by remember { mutableStateOf(apiAvailable && DanmakuSearchMemory.apiTab) }
    var shellTab by remember {
        mutableStateOf(!apiTab && shellAvailable && DanmakuSearchMemory.shellTab)
    }
    var shellSource by remember {
        mutableStateOf(
            DanmakuSearchMemory.shellSource.takeIf { it in ShellDanmakuApi.sources }
                ?: ShellDanmakuApi.sources.first(),
        )
    }
    var shellResults by remember { mutableStateOf(DanmakuSearchMemory.shellResults) }
    var shellSelected by remember { mutableStateOf(DanmakuSearchMemory.shellSelected) }
    var shellEpisodes by remember { mutableStateOf(DanmakuSearchMemory.shellEpisodes) }
    var shellEpisodeKey by remember { mutableStateOf(DanmakuSearchMemory.shellEpisodeKey) }
    var shellSearching by remember { mutableStateOf(false) }
    var shellDetailLoading by remember { mutableStateOf(false) }
    var shellEpisodePage by remember {
        mutableStateOf(locateShellEpisodePage(DanmakuSearchMemory.shellEpisodeKey, DanmakuSearchMemory.shellEpisodes))
    }

    // 换剧时上面的 remember(showKey) 已在重组中重绑清空记忆态，
    // 这里把本地状态同步回来：面板常驻组合时换剧也要清屏并预填新剧名
    LaunchedEffect(showKey) {
        keyword = DanmakuSearchMemory.keyword
        allResults = DanmakuSearchMemory.results
        availableSources = DanmakuSearchMemory.results.map { it.source }.distinct().sorted()
        selectedSource = DanmakuSearchMemory.selectedSource
        selectedItem = DanmakuSearchMemory.selectedItem
        episodes = DanmakuSearchMemory.episodes
        shellResults = DanmakuSearchMemory.shellResults
        shellSelected = DanmakuSearchMemory.shellSelected
        shellEpisodes = DanmakuSearchMemory.shellEpisodes
        episodePage = locateEpisodePage(DanmakuSearchMemory.selectedEpisodeKey, DanmakuSearchMemory.episodes)
        shellEpisodePage = locateShellEpisodePage(DanmakuSearchMemory.shellEpisodeKey, DanmakuSearchMemory.shellEpisodes)
    }

    // 状态变化即写回记忆态
    LaunchedEffect(keyword) { DanmakuSearchMemory.keyword = keyword }
    LaunchedEffect(allResults) { DanmakuSearchMemory.results = allResults }
    LaunchedEffect(selectedSource) { DanmakuSearchMemory.selectedSource = selectedSource }
    LaunchedEffect(selectedItem, episodes) {
        DanmakuSearchMemory.selectedItem = selectedItem
        DanmakuSearchMemory.episodes = episodes
    }
    LaunchedEffect(selectedEpisodeKey) { DanmakuSearchMemory.selectedEpisodeKey = selectedEpisodeKey }
    LaunchedEffect(useSimpleTitle) { DanmakuSearchMemory.useSimpleTitle = useSimpleTitle }
    LaunchedEffect(selectedApiIds.toList()) {
        DanmakuSearchMemory.selectedApiIds = selectedApiIds.toList().toMutableList()
    }
    LaunchedEffect(shellTab) { DanmakuSearchMemory.shellTab = shellTab }
    LaunchedEffect(apiTab, shellTab) {
        DanmakuSearchMemory.apiTab = apiTab
        DanmakuSearchMemory.shellTab = shellTab
    }
    LaunchedEffect(apiUrl) {
        if (apiUrl.isNotBlank() && DanmakuSearchMemory.apiTab && !shellTab) {
            apiTab = true
        } else if (apiUrl.isBlank()) {
            apiTab = false
        }
    }
    LaunchedEffect(shellSource) { DanmakuSearchMemory.shellSource = shellSource }
    LaunchedEffect(shellResults) { DanmakuSearchMemory.shellResults = shellResults }
    LaunchedEffect(shellSelected, shellEpisodes) {
        DanmakuSearchMemory.shellSelected = shellSelected
        DanmakuSearchMemory.shellEpisodes = shellEpisodes
    }
    LaunchedEffect(shellEpisodeKey) { DanmakuSearchMemory.shellEpisodeKey = shellEpisodeKey }

    LaunchedEffect(apiSources) {
        selectedApiIds.removeAll { id -> apiSources.none { it.id == id } }
        if (selectedApiIds.isEmpty()) selectedApiIds += apiSources.firstOrNull()?.id.orEmpty()
    }

    fun performSearch() {
        val word = keyword.trim()
        if (word.isEmpty()) {
            Toast.makeText(context, "请输入搜索关键词", Toast.LENGTH_SHORT).show()
            return
        }
        keyboard?.hide()
        if (shellTab) {
            shellSearching = true
            errorMessage = null
            scope.launch {
                try {
                    shellResults = ShellDanmakuApi.search(shellSource, word)
                    if (shellResults.isEmpty()) errorMessage = "未找到相关结果"
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errorMessage = e.message ?: "搜索失败"
                } finally {
                    shellSearching = false
                }
            }
            return
        }
        val apis = apiSources.filter { it.id in selectedApiIds }
        if (apis.isEmpty()) {
            Toast.makeText(context, "请至少选择一个弹幕源", Toast.LENGTH_SHORT).show()
            return
        }
        searching = true
        errorMessage = null
        selectedItem = null
        episodes = null
        scope.launch {
            try {
                val outcomes = coroutineScope {
                    apis.map { api ->
                        async { runCatching { DanmakuSearchApi.search(api, word) } }
                    }.awaitAll()
                }
                val results = outcomes.flatMap { it.getOrDefault(emptyList()) }
                val firstError = outcomes.firstNotNullOfOrNull { it.exceptionOrNull()?.message }
                allResults = results
                availableSources = results.map { it.source }.distinct().sorted()
                selectedSource = availableSources.firstOrNull().orEmpty()
                if (results.isEmpty()) errorMessage = firstError?.let { "弹幕搜索失败：$it" } ?: "未找到相关结果"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorMessage = e.message ?: "搜索失败"
            } finally {
                searching = false
            }
        }
    }

    fun openDetail(item: DanmakuSearchItem) {
        selectedItem = item
        episodes = null
        detailLoading = true
        scope.launch {
            try {
                episodes = DanmakuSearchApi.detail(item)
                episodePage = 0
                if (episodes.isNullOrEmpty()) DanmakuToast.show(context, "暂无集数")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DanmakuToast.show(context, "加载详情失败：${e.message}")
                selectedItem = null
            } finally {
                detailLoading = false
            }
        }
    }

    /** 壳子源：点结果取集数 */
    fun openShellDetail(item: ShellDanmakuItem) {
        shellSelected = item
        shellEpisodes = null
        shellDetailLoading = true
        scope.launch {
            try {
                val (_, eps) = ShellDanmakuApi.detail(shellSource, item.vodId)
                shellEpisodes = eps
                shellEpisodePage = 0
                if (eps.isEmpty()) DanmakuToast.show(context, "暂无集数")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DanmakuToast.show(context, "加载详情失败：${e.message}")
                shellSelected = null
            } finally {
                shellDetailLoading = false
            }
        }
    }

    /** 壳子源：点集数拉 /dm XML 并装载 */
    fun loadShellEpisode(item: ShellDanmakuItem, episode: ShellDanmakuEpisode) {
        val index = shellEpisodes?.indexOfFirst { it.url == episode.url } ?: -1
        shellEpisodeKey = "${item.toSearchItem(shellSource, shellEpisodes?.size ?: 0).listKey}#$index"
        scope.launch {
            try {
                DanmakuToast.show(context, "正在加载弹幕...")
                val xml = ShellDanmakuApi.danmakuXml(episode.url)
                // 把弹幕地址存进设置（t4DanmakuUrl）
                Hawk.put(
                    "t4_danmaku_url",
                    "${com.github.tvbox.osc.mobile.ui.settings.DanmakuServiceConfig.danmakuShellBase}/dm?url=" +
                        java.net.URLEncoder.encode(episode.url, "UTF-8") + "&format=xml",
                )
                session.loadDanmakuXml(xml)
                delay(300)
                onDismiss()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DanmakuToast.show(context, "加载弹幕失败：${e.message}")
            }
        }
    }

    fun loadEpisode(item: DanmakuSearchItem, episode: DanmakuSearchEpisode) {
        selectedEpisodeKey = "${item.listKey}#${episode.episodeId}"
        scope.launch {
            try {
                DanmakuToast.show(context, "正在加载弹幕...")
                val xml = DanmakuSearchApi.commentXml(item, episode)
                session.loadDanmakuXml(xml)
                delay(300)
                onDismiss()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DanmakuToast.show(context, "加载弹幕失败：${e.message}")
            }
        }
    }

    val results = if (selectedSource.isBlank()) allResults else allResults.filter { it.source == selectedSource }
    val selectingEpisode = !apiTab && if (shellTab) shellSelected != null else selectedItem != null

    Column(Modifier.fillMaxSize()) {
        // Once a show is selected, give its episode list the panel height. The detail's
        // existing Search back button restores these controls without losing their state.
        if (!selectingEpisode) {
        // 搜索输入行：密集样式（32dp 高、圆角 6、字号 14）；接口源搜在网页里
        if (session.danmakuStatus.isNotBlank()) {
            Text(
                text = session.danmakuStatus,
                fontSize = 12.sp,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 2.dp),
            )
        }
        if (!apiTab) Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .height(34.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(scheme.surfaceContainerHighest.copy(alpha = 0.55f))
                    .border(1.dp, scheme.outlineVariant.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Rounded.Search,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                androidx.compose.foundation.text.BasicTextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(
                        fontSize = 14.sp,
                        color = scheme.onSurface,
                    ),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(scheme.primary),
                    modifier = Modifier.weight(1f),
                )
                if (keyword.isNotEmpty()) {
                    Icon(
                        Icons.Rounded.Clear,
                        contentDescription = "清空",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(18.dp)
                            .clickable { keyword = "" },
                    )
                }
            }
            Spacer(Modifier.width(6.dp))
            androidx.compose.material3.Button(
                onClick = { performSearch() },
                enabled = keyword.isNotBlank() && !searching,
                contentPadding = PaddingValues(horizontal = 12.dp),
                modifier = Modifier.height(32.dp),
            ) {
                if (searching) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(14.dp),
                    )
                } else {
                    Text("搜索", fontSize = 13.sp)
                }
            }
        }

        // Tab 切换：接口源 / 壳子源 / 自定义；可用 tab 多于一个才出现
        if (apiAvailable || shellAvailable) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (apiAvailable) {
                    ShellTabChip("接口源", apiTab) {
                        apiTab = true
                        shellTab = false
                    }
                }
                if (shellAvailable) {
                    ShellTabChip("壳子源", !apiTab && shellTab) {
                        apiTab = false
                        shellTab = true
                    }
                }
                ShellTabChip("自定义", !apiTab && !shellTab) {
                    apiTab = false
                    shellTab = false
                }
            }
        }

        // 壳子源：单字源选择条
        if (shellAvailable && !apiTab && shellTab) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp, bottom = 10.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ShellDanmakuApi.sources.forEach { source ->
                    val selected = source == shellSource
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (selected) scheme.primary.copy(alpha = 0.2f) else scheme.surfaceContainerHighest)
                            .border(1.dp, if (selected) scheme.primary else Color.Transparent, RoundedCornerShape(16.dp))
                            .clickable {
                                shellSource = source
                                if (keyword.isNotBlank()) performSearch()
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = source,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                            color = if (selected) scheme.primary else scheme.onSurface,
                        )
                    }
                }
            }
        }

        // 弹幕源选择区（自定义 tab 才显示）
        if (!apiTab && !shellTab) Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("选择弹幕源", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(8.dp))
                Text("(可多选)", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = { manageOpen = true },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("管理", fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                apiSources.forEach { api ->
                    val selected = api.id in selectedApiIds
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (selected) scheme.primary.copy(alpha = 0.2f) else scheme.surfaceContainerHighest)
                            .border(
                                1.5.dp,
                                if (selected) scheme.primary else Color.Transparent,
                                RoundedCornerShape(16.dp),
                            )
                            .clickable {
                                if (api.id in selectedApiIds) {
                                    // 至少保留一个
                                    if (selectedApiIds.size > 1) selectedApiIds.remove(api.id)
                                } else {
                                    selectedApiIds += api.id
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (selected) {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = scheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                        }
                        Text(
                            text = api.name,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) scheme.primary else scheme.onSurface,
                        )
                    }
                }
            }
        }

        // source 过滤条（自定义结果有多个来源时）
        if (!apiTab && !shellTab && selectedItem == null && availableSources.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                availableSources.forEachIndexed { index, source ->
                    if (index > 0) Spacer(Modifier.width(8.dp))
                    val selected = source == selectedSource
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (selected) scheme.primary.copy(alpha = 0.2f) else scheme.surfaceContainerHighest)
                            .border(1.dp, if (selected) scheme.primary else Color.Transparent, RoundedCornerShape(16.dp))
                            .clickable { selectedSource = source }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = source,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                            color = if (selected) scheme.primary else scheme.onSurface,
                        )
                    }
                }
            }
        }

        }

        // 主内容
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (apiTab && apiAvailable) {
                InterfaceSourceWebView(url = apiUrl, keyword = keyword)
            } else if (shellTab) {
                val shellSel = shellSelected
                when {
                    shellSearching -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }

                    shellSel != null -> DanmakuSearchDetail(
                        item = shellSel.toSearchItem(shellSource, shellEpisodes?.size ?: 0),
                        results = shellResults.map { it.toSearchItem(shellSource, 0) },
                        episodes = shellEpisodes?.mapIndexed { index, ep ->
                            DanmakuSearchEpisode(episodeId = index, title = ep.name, number = ep.name)
                        },
                        selectedEpisodeKey = shellEpisodeKey,
                        loading = shellDetailLoading,
                        page = shellEpisodePage,
                        useSimpleTitle = false,
                        onPageChange = { shellEpisodePage = it },
                        onToggleTitleFormat = {},
                        onBack = {
                            shellSelected = null
                            shellEpisodes = null
                        },
                        onPickResult = { picked ->
                            shellResults.firstOrNull { "shell_${it.vodId}" == picked.animeId }?.let { openShellDetail(it) }
                        },
                        onPickEpisode = { ep ->
                            val real = shellEpisodes?.getOrNull(ep.episodeId)
                            if (real != null) loadShellEpisode(shellSel, real)
                        },
                    )

                    errorMessage != null -> Column(
                        Modifier.fillMaxSize().padding(horizontal = 24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            Icons.Rounded.SearchOff,
                            contentDescription = null,
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(48.dp),
                        )
                        Spacer(Modifier.height(16.dp))
                        Text(errorMessage.orEmpty(), fontSize = 14.sp, color = scheme.onSurfaceVariant)
                    }

                    shellResults.isEmpty() -> Column(
                        Modifier.fillMaxSize().padding(horizontal = 24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            Icons.Rounded.Search,
                            contentDescription = null,
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(48.dp),
                        )
                        Spacer(Modifier.height(16.dp))
                        Text("请输入关键词搜索", fontSize = 14.sp, color = scheme.onSurfaceVariant)
                    }

                    else -> LazyColumn(
                        contentPadding = PaddingValues(top = 7.dp, bottom = 24.dp),
                    ) {
                        items(shellResults, key = { "shell_${it.vodId}" }) { item ->
                            ShellResultRow(item = item, onClick = { openShellDetail(item) })
                        }
                    }
                }
            } else {
            val current = selectedItem
            val currentEpisodes = episodes
            when {
                searching -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }

                current != null -> DanmakuSearchDetail(
                    item = current,
                    results = results,
                    episodes = currentEpisodes,
                    selectedEpisodeKey = selectedEpisodeKey,
                    loading = detailLoading,
                    page = episodePage,
                    useSimpleTitle = useSimpleTitle,
                    onPageChange = { episodePage = it },
                    onToggleTitleFormat = { useSimpleTitle = !useSimpleTitle },
                    onBack = {
                        selectedItem = null
                        episodes = null
                    },
                    onPickResult = { openDetail(it) },
                    onPickEpisode = { loadEpisode(current, it) },
                )

                errorMessage != null -> Column(
                    Modifier.fillMaxSize().padding(horizontal = 24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        Icons.Rounded.SearchOff,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(48.dp),
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(errorMessage.orEmpty(), fontSize = 14.sp, color = scheme.onSurfaceVariant)
                }

                results.isEmpty() -> Column(
                    Modifier.fillMaxSize().padding(horizontal = 24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        Icons.Rounded.Search,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(48.dp),
                    )
                    Spacer(Modifier.height(16.dp))
                    Text("请输入关键词搜索", fontSize = 14.sp, color = scheme.onSurfaceVariant)
                }

                else -> LazyColumn(
                    contentPadding = PaddingValues(top = 7.dp, bottom = 24.dp),
                ) {
                    items(results, key = { it.listKey }) { item ->
                        DanmakuResultRow(item = item, onClick = { openDetail(item) })
                    }
                }
            }
            }
        }
    }

    if (manageOpen) {
        LogvarSourceManageDialog(
            onChanged = {
                apiSources = DanmakuSearchApi.sources()
            },
            onDismiss = { manageOpen = false },
        )
    }
}

/** 懒加载的横向滚动 Row 修饰 */

/** 接口源：接口自带的弹幕搜索页，搜索和选剧都在网页里完成 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun InterfaceSourceWebView(url: String, keyword: String) {
    val context = LocalContext.current
    val latestKeyword by androidx.compose.runtime.rememberUpdatedState(keyword)
    val loading = remember(url) { androidx.compose.runtime.mutableStateOf(true) }
    val loadError = remember(url) { androidx.compose.runtime.mutableStateOf<String?>(null) }
    // provider 起不来时（个别机型上会抛 Package not found / Already registered）只降级报错，不能带崩播放页
    val webViewOutcome = remember(url) {
        runCatching {
            WebView(context).apply {
            // 使用容器高度计算 CSS 的百分比和视口单位，避免 WRAP_CONTENT 的零高度视口。
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            settings.mediaPlaybackRequiresUserGesture = false
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            settings.builtInZoomControls = false
            settings.displayZoomControls = false
            // CDN 失败过的脚本会留在 WebView 缓存里，清掉后再走内置副本
            settings.cacheMode = WebSettings.LOAD_NO_CACHE
            clearCache(true)
            isFocusable = true
            isFocusableInTouchMode = true
            setBackgroundColor(android.graphics.Color.WHITE)
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            setOnTouchListener { view, _ ->
                view.requestFocus()
                false
            }
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                    android.util.Log.i(
                        "DanmakuWeb",
                        "console ${message.message()} (${message.sourceId()}:${message.lineNumber()})",
                    )
                    return true
                }
            }
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView, startedUrl: String?, favicon: android.graphics.Bitmap?) {
                    loading.value = true
                    loadError.value = null
                }

                override fun onPageFinished(view: WebView, finishedUrl: String?) {
                    loading.value = false
                    android.util.Log.i("DanmakuWeb", "page finished $finishedUrl")
                    view.evaluateJavascript(DANMAKU_FOCUS_FIX_JS, null)
                    val current = latestKeyword.trim()
                    if (current.isNotEmpty()) view.evaluateJavascript(danmakuPrefillScript(current), null)
                    view.requestFocus()
                    view.evaluateJavascript("(document.body && document.body.innerText || '').trim().length") { length ->
                        if (length == "0") loadError.value = "接口源页面没有内容"
                    }
                }

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) {
                        loading.value = false
                        loadError.value = "接口源加载失败：${error.description}"
                        android.util.Log.w("DanmakuWeb", "page error ${error.description} ${request.url}")
                    }
                }

                override fun onReceivedHttpError(
                    view: WebView,
                    request: WebResourceRequest,
                    errorResponse: WebResourceResponse,
                ) {
                    if (request.isForMainFrame && errorResponse.statusCode >= 400) {
                        loading.value = false
                        loadError.value = "接口源加载失败：HTTP ${errorResponse.statusCode}"
                    }
                }

                // 弹幕接口页和配置中心一样依赖 lib.baomitu.com 的 React/antd，CDN 不可用时走内置副本
                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest,
                ): WebResourceResponse? {
                    val intercepted = com.github.tvbox.osc.mobile.node.NodeWebAssets.intercept(context, request.url)
                    if (intercepted != null) android.util.Log.i("DanmakuWeb", "asset ${request.url}")
                    return intercepted
                }
                }
            }
        }
    }
    val webView = webViewOutcome.getOrNull()
    DisposableEffect(webView) {
        onDispose {
            webView?.let { view ->
                view.stopLoading()
                view.destroy()
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        if (webView == null) {
            Column(
                Modifier.fillMaxSize().padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("WebView 初始化失败，弹幕接口页不可用", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                TextButton(onClick = { loadError.value = null }) { Text("关闭") }
            }
            return@Box
        }
        AndroidView(
            factory = {
                // 等 WebView 真正拿到高度再加载，否则页面按 0 高布局，React 根节点会被裁掉
                webView.post { if (webView.url == null) webView.loadUrl(url) }
                webView
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (loading.value) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        loadError.value?.let { message ->
            Column(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(message, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                TextButton(onClick = {
                    loadError.value = null
                    loading.value = true
                    webView.reload()
                }) { Text("重试") }
            }
        }
    }
}

private const val DANMAKU_FOCUS_FIX_JS = """
(function () {
  if (window.__koreplayDanmakuFocusFix) return;
  window.__koreplayDanmakuFocusFix = true;
  function editable(target) {
    if (!target || !target.closest) return null;
    return target.closest('input, textarea, select, [contenteditable="true"], [contenteditable=""]');
  }
  ['pointerdown', 'mousedown', 'mouseup', 'click', 'touchstart'].forEach(function (name) {
    document.addEventListener(name, function (event) {
      var el = editable(event.target);
      if (!el || typeof el.focus !== 'function') return;
      setTimeout(function () { el.focus(); }, 0);
      setTimeout(function () { el.focus(); }, 80);
    }, true);
  });
})();
"""

/** 把当前剧名填进接口源页面的搜索框，只填空框，避免覆盖用户输入 */
private fun danmakuPrefillScript(keyword: String): String {
    val literal = JSONObject.quote(keyword)
    return """
(function (keyword) {
  if (!keyword) return;
  var selector = [
    'input[type="search"]', 'input[name*="search"]', 'input[name*="Search"]',
    'input[name*="keyword"]', 'input[name*="Keyword"]', 'input[name*="title"]',
    'input[name*="Title"]', 'input[name*="name"]', 'input[name*="Name"]',
    'input[name*="anime"]', 'input[name*="Anime"]', 'input[name="wd"]',
    'input[placeholder*="搜索"]', 'input[placeholder*="剧名"]', 'input[placeholder*="名称"]',
    'input[type="text"]', 'textarea'
  ].join(',');
  function visible(el) {
    if (!el || el.disabled || el.readOnly) return false;
    var style = window.getComputedStyle(el);
    return style.display !== 'none' && style.visibility !== 'hidden' && el.getClientRects().length > 0;
  }
  function setValue(el, value) {
    var proto = el instanceof HTMLTextAreaElement ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
    var descriptor = Object.getOwnPropertyDescriptor(proto, 'value');
    if (descriptor && descriptor.set) descriptor.set.call(el, value); else el.value = value;
  }
  function fill() {
    var fields = document.querySelectorAll(selector);
    for (var i = 0; i < fields.length; i++) {
      var field = fields[i];
      if (!visible(field) || field.dataset.koreplayFilled === '1') continue;
      if ((field.value || '').trim()) continue;
      setValue(field, keyword);
      field.dataset.koreplayFilled = '1';
      field.dispatchEvent(new Event('input', { bubbles: true }));
      field.dispatchEvent(new Event('change', { bubbles: true }));
      return true;
    }
    return false;
  }
  if (fill()) return;
  var observer = new MutationObserver(function () {
    if (fill()) observer.disconnect();
  });
  observer.observe(document.documentElement, { childList: true, subtree: true });
  setTimeout(function () { observer.disconnect(); }, 4000);
})($literal);
"""
}

/** 壳子源/自定义 tab 按钮：16 圆角 chip，选中 primary */
@Composable
private fun ShellTabChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) scheme.primary.copy(alpha = 0.2f) else scheme.surfaceContainerHighest)
            .border(1.dp, if (selected) scheme.primary else Color.Transparent, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            color = if (selected) scheme.primary else scheme.onSurface,
        )
    }
}

/** 壳子源搜索结果行：58dp 海报 + 标题 + 备注 */
@Composable
private fun ShellResultRow(item: ShellDanmakuItem, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .height(98.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (item.pic.isNotBlank()) {
            Box(
                Modifier
                    .width(58.dp)
                    .height(87.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(scheme.surfaceVariant),
            ) {
                AsyncImage(
                    model = rememberPicModel(item.pic),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = item.name,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.Medium,
            )
            if (item.remarks.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = item.remarks,
                    fontSize = 11.sp,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 搜索结果行：70dp 竖版海报 + 标题 + 备注（[接口名] 徽标） */
@Composable
private fun DanmakuResultRow(item: DanmakuSearchItem, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .height(98.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (item.pic.isNotBlank()) {
            Box(
                Modifier
                    .width(58.dp)
                    .height(87.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(scheme.surfaceVariant),
            ) {
                AsyncImage(
                    model = rememberPicModel(item.pic),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = item.title,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val before = item.remarks.substringBefore(" [")
                Text(
                    text = before.trimEnd('·', ' '),
                    fontSize = 12.sp,
                    color = scheme.outline,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(4.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(scheme.primaryContainer)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = "[${item.apiName}]",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = scheme.onPrimaryContainer,
                    )
                }
            }
        }
    }
}

/** 详情态：左 90dp 结果窄列表 + 右侧集数网格 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DanmakuSearchDetail(
    item: DanmakuSearchItem,
    results: List<DanmakuSearchItem>,
    episodes: List<DanmakuSearchEpisode>?,
    selectedEpisodeKey: String?,
    loading: Boolean,
    page: Int,
    useSimpleTitle: Boolean,
    onPageChange: (Int) -> Unit,
    onToggleTitleFormat: () -> Unit,
    onBack: () -> Unit,
    onPickResult: (DanmakuSearchItem) -> Unit,
    onPickEpisode: (DanmakuSearchEpisode) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxSize()) {
        // 左侧：搜索结果窄列表
        Column(
            Modifier
                .width(90.dp)
                .fillMaxHeight()
                .border(0.5.dp, scheme.outlineVariant.copy(alpha = 0.1f)),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .border(0.5.dp, scheme.outlineVariant.copy(alpha = 0.1f))
                    .padding(start = 6.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(24.dp)) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "返回",
                        modifier = Modifier.size(18.dp),
                    )
                }
                Text("搜索", fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }
            LazyColumn(Modifier.weight(1f)) {
                items(results, key = { it.listKey }) { result ->
                    val selected = result.listKey == item.listKey
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(if (selected) scheme.primary.copy(alpha = 0.12f) else Color.Transparent)
                            .clickable { onPickResult(result) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .width(3.dp)
                                .height(32.dp)
                                .background(if (selected) scheme.primary else Color.Transparent),
                        )
                        Text(
                            text = result.title.take(4),
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) scheme.primary else scheme.onSurface.copy(alpha = 0.9f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 3.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        )
                    }
                }
            }
        }
        // 右侧：集数列表
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onToggleTitleFormat, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = if (useSimpleTitle) Icons.Rounded.TextFields else Icons.Rounded.Numbers,
                        contentDescription = if (useSimpleTitle) "切换完整标题" else "切换简洁标题",
                        modifier = Modifier.size(16.dp),
                        tint = scheme.onSurfaceVariant,
                    )
                }
            }
            Box(Modifier.weight(1f)) {
                when {
                    loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }

                    episodes == null || episodes.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("暂无集数", fontSize = 13.sp, color = scheme.onSurfaceVariant)
                    }

                    else -> {
                        val perPage = DANMAKU_EPISODES_PER_PAGE
                        val pageCount = (episodes.size + perPage - 1) / perPage
                        val pageEpisodes = episodes.drop(page * perPage).take(perPage)
                        // 用 Column 纵向排列：网格占 weight(1f) 可滚动，分页条在下方独立占一行，
                        // 不再用 align(BottomCenter) 悬浮叠加，避免盖住最后一行集数
                        Column(Modifier.fillMaxSize()) {
                            Column(
                                Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                                    .padding(6.dp),
                            ) {
                                EpisodeButtonFlow(
                                    episodes = pageEpisodes,
                                    selectedEpisodeKey = selectedEpisodeKey,
                                    currentItemKey = item.listKey,
                                    useSimpleTitle = useSimpleTitle,
                                    onPick = onPickEpisode,
                                )
                            }
                            if (pageCount > 1) {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .background(scheme.surface)
                                        .border(0.5.dp, scheme.outlineVariant.copy(alpha = 0.1f))
                                        .padding(horizontal = 8.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    IconButton(onClick = { if (page > 0) onPageChange(page - 1) }, enabled = page > 0) {
                                        Icon(Icons.Rounded.ChevronLeft, contentDescription = "上一页", modifier = Modifier.size(24.dp))
                                    }
                                    Text(
                                        text = "${page + 1}/$pageCount",
                                        fontSize = 13.sp,
                                        color = scheme.onSurface,
                                    )
                                    IconButton(
                                        onClick = { if (page < pageCount - 1) onPageChange(page + 1) },
                                        enabled = page < pageCount - 1,
                                    ) {
                                        Icon(Icons.Rounded.ChevronRight, contentDescription = "下一页", modifier = Modifier.size(24.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 集数按钮流：2-6 列自适应，每格最小宽 60，长标题独占一行 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EpisodeButtonFlow(
    episodes: List<DanmakuSearchEpisode>,
    selectedEpisodeKey: String?,
    currentItemKey: String?,
    useSimpleTitle: Boolean,
    onPick: (DanmakuSearchEpisode) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val actualWidth = maxWidth - 12.dp
        val buttonsPerRow = ((actualWidth.value + 5f) / (60f + 5f)).toInt().coerceIn(2, 6)
        val buttonWidth = (actualWidth - 5.dp * (buttonsPerRow - 1)) / buttonsPerRow
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            episodes.forEach { episode ->
                val isLongTitle = episode.title.length > 10
                val display = if (useSimpleTitle && episode.number.isNotBlank()) episode.number else episode.title
                // 记忆态高亮：当前剧 + 当前集
                val isSelected = selectedEpisodeKey != null &&
                    currentItemKey != null &&
                    selectedEpisodeKey == "$currentItemKey#${episode.episodeId}"
                Box(
                    Modifier
                        .then(if (isLongTitle) Modifier.fillMaxWidth() else Modifier.width(buttonWidth))
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            if (isSelected) scheme.primary.copy(alpha = 0.15f)
                            else scheme.surfaceContainerHighest.copy(alpha = 0.6f),
                        )
                        .border(
                            width = if (isSelected) 1.5.dp else 0.5.dp,
                            color = if (isSelected) scheme.primary.copy(alpha = 0.8f)
                            else scheme.outlineVariant.copy(alpha = 0.15f),
                            shape = RoundedCornerShape(6.dp),
                        )
                        .clickable { onPick(episode) }
                        .padding(horizontal = 4.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = display,
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (isSelected) scheme.primary else scheme.onSurface.copy(alpha = 0.85f),
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
