package com.github.tvbox.osc.mobile.data.apitest

import android.net.Uri
import android.os.Environment
import com.github.catvod.crawler.SpiderNull
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.bean.SourceBean
import com.github.tvbox.osc.server.ControlManager
import com.github.tvbox.osc.mobile.data.ApiLine
import com.github.tvbox.osc.mobile.node.NodeJsApiStore
import com.github.tvbox.osc.util.DirectScriptConfig
import com.github.tvbox.osc.util.HawkConfig
import com.github.tvbox.osc.util.UrlAuth
import com.orhanobut.hawk.Hawk
import java.io.File
import java.io.EOFException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.URLDecoder
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * 接口测试（SYMPL 1.15 新增，管管定版设计）。
 *
 * 规矩：只测不切换当前接口、不影响正在播放；并行测（网络并发高、spider 并发受限防崩）；
 * 单项超时判失败不干等、不重试；取消/销毁后迟到回调按代次丢弃不许崩（照 1.13 守卫）；
 * 结果落 Hawk，重启后保留上次结果带时间。
 *
 * 常规接口默认只测配置本身（拉下配置、站数、耗时），深测才逐站 homeContent；
 * 扫描文件夹测 = 逐源深测；单文件行本身就是源，直接深测。
 * 非当前接口的 jar 站：用配置 spider 地址单独加载（不换主 jar）；
 * spider 缓存键用测试专用 key，不销毁当前正在用的同名 spider。
 */

enum class TestStatus { UNTESTED, RUNNING, OK, SLOW, FAIL }

data class SiteTestResult(
    val key: String,
    val name: String,
    /** PY / JS / JAR / CMS / T4 / NODE */
    val typeLabel: String,
    val status: TestStatus = TestStatus.UNTESTED,
    val elapsedMs: Long = -1,
    /** 失败/慢的原因，写清不笼统 */
    val reason: String = "",
    /** 详细说明（分类数、推荐数等） */
    val detail: String = "",
)

data class LineTestResult(
    val url: String,
    val category: Int,
    val status: TestStatus = TestStatus.UNTESTED,
    val elapsedMs: Long = -1,
    val reason: String = "",
    val siteCount: Int = -1,
    val pyCount: Int = 0,
    val jsCount: Int = 0,
    val jarCount: Int = 0,
    /** 深测完成数 / 正常数（慢也算能出数据，单列 slowCount） */
    val deepTested: Int = 0,
    val deepOk: Int = 0,
    val deepSlow: Int = 0,
    val deepFail: Int = 0,
    val deepDone: Boolean = false,
    val finishedAt: Long = 0,
    val sites: List<SiteTestResult> = emptyList(),
) {
    val badge: String
        get() = when (status) {
            TestStatus.UNTESTED -> ""
            TestStatus.RUNNING -> "测试中…"
            TestStatus.FAIL -> "✕ " + shortReason(reason)
            else -> {
                val secs = if (elapsedMs >= 0) "%.1fs".format(elapsedMs / 1000.0) else ""
                when {
                    deepDone && siteCount > 0 ->
                        "${if (status == TestStatus.SLOW) "△" else "✓"} $deepOk/$siteCount 站正常" +
                            if (deepFail > 0) " · $deepFail 失败" else ""
                    category == 1 && siteCount >= 0 ->
                        "✓ $siteCount 源 · PY $pyCount / JS $jsCount"
                    category == 2 -> "✓ $secs"
                    siteCount >= 0 -> "✓ $secs · $siteCount 站"
                    else -> "✓ $secs"
                }
            }
        }
}

/** 小牌只显示中文短原因：英文原文/括号细节不许截断上小牌。 */
private fun shortReason(reason: String): String {
    val r = reason.trim()
    if (r.isBlank()) return "失败"
    val lower = r.lowercase()
    return when {
        "connection abort" in lower || "connection reset" in lower || "broken pipe" in lower -> "连接中断"
        "unable to resolve host" in lower || "unknownhost" in lower -> "域名解析失败"
        "timed out" in lower || "timeout" in lower -> "超时"
        "failed to connect" in lower || "connection refused" in lower -> "连接失败"
        else -> r.substringBefore("（").substringBefore("(").trim().ifBlank { "失败" }
            .let { if (it.any { c -> c in '\u4e00'..'\u9fff' } || it.startsWith("HTTP")) it else "连接失败" }
    }
}

private data class SiteSpec(
    val key: String,
    val name: String,
    val type: Int,
    val api: String,
    val ext: String,
    val jar: String,
    val hide: Int,
) {
    val typeLabel: String
        get() = when {
            api.startsWith("/spider/") -> "NODE"
            type == 3 && api.contains(".py") -> "PY"
            type == 3 && (api.endsWith(".js") || api.contains(".js?")) -> "JS"
            type == 3 -> "JAR"
            type == 4 -> "T4"
            else -> "CMS"
        }
    val isSpider: Boolean get() = type == 3 || api.startsWith("/spider/")
}

/** message 是行内短原因（不许截断），detail 是展开详情里的完整说明。 */
private class TestFailure(message: String, val detail: String = "") : Exception(message)

object ApiTestController {
    private const val STORE_KEY = "apiTestResults:v1"
    private const val SLOW_MS = 5_000L
    // 网址型接口（如摸鱼）源站不稳时单次拉取要 ~11 秒才回 504，12 秒总超时
    // 连一次完整重试都跑不完就被掐成「连接中断」；放宽到能跑完 3 次尝试。
    private const val CONFIG_TIMEOUT_MS = 38_000L
    private const val SITE_TIMEOUT_MS = 15_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _results = MutableStateFlow<Map<String, LineTestResult>>(loadStored())
    val results: StateFlow<Map<String, LineTestResult>> = _results.asStateFlow()
    private val _testingTab = MutableStateFlow<Int?>(null)
    val testingTab: StateFlow<Int?> = _testingTab.asStateFlow()
    private val _deepUrl = MutableStateFlow<String?>(null)
    val deepUrl: StateFlow<String?> = _deepUrl.asStateFlow()

    private var job: Job? = null
    @Volatile private var generation = 0

    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    val isTesting: Boolean get() = job?.isActive == true

    fun stop() {
        generation++
        job?.cancel()
        job = null
        _testingTab.value = null
        _deepUrl.value = null
        // 正在转圈的标回未测（已出结果的保留）
        _results.update { map ->
            map.mapValues { (_, r) ->
                if (r.status == TestStatus.RUNNING) r.copy(status = TestStatus.UNTESTED) else r
            }
        }
        persist()
    }

    /** 测当前 tab 的全部行。常规=测配置；扫描/单文件=逐源深测。 */
    fun testTab(tab: Int, lines: List<ApiLine>, activeUrl: String) {
        if (isTesting) return
        val gen = ++generation
        _testingTab.value = tab
        job = scope.launch {
            try {
                val sem = Semaphore(if (tab == 0) 6 else 2)
                coroutineScope {
                    lines.map { line ->
                        async(Dispatchers.IO) {
                            sem.withPermit {
                                if (gen != generation) return@withPermit
                                when (tab) {
                                    0 -> testConfig(line, activeUrl, gen)
                                    else -> deepTestLine(line, activeUrl, gen, onlyFailed = false)
                                }
                            }
                        }
                    }.awaitAll()
                }
            } catch (_: CancellationException) {
            } finally {
                if (gen == generation) {
                    _testingTab.value = null
                    job = null
                    persist()
                }
            }
        }
    }

    /** 深测一行的全部站（常规点小牌/长按、扫描点行都走这里）。 */
    fun deepTest(line: ApiLine, activeUrl: String, onlyFailed: Boolean = false) {
        if (isTesting) return
        val gen = ++generation
        _deepUrl.value = line.url
        job = scope.launch {
            try {
                withContext(Dispatchers.IO) { deepTestLine(line, activeUrl, gen, onlyFailed) }
            } catch (_: CancellationException) {
            } finally {
                if (gen == generation) {
                    _deepUrl.value = null
                    job = null
                    persist()
                }
            }
        }
    }

    // ---- 常规：测配置本身 ----

    private suspend fun testConfig(line: ApiLine, activeUrl: String, gen: Int) {
        // 先存上次深测结果再写「测试中」：顺序反了 prevDeep 永远为空，
        // 初步重测会把深测小牌（92/100 站正常）直接刷没、失败就变红。
        val prevDeep = _results.value[line.url]?.takeIf { it.deepDone }
        put(line, LineTestResult(line.url, line.category, TestStatus.RUNNING), gen)
        val started = System.currentTimeMillis()
        val result = try {
            // 当前使用中的接口和深测一样用已加载站列表判定：网址型接口（如摸鱼
            // http://www.y456y.com）正常切换时靠缓存/已加载配置能用，初步测试再
            // raw 拉一遍会拿到落地页 HTML 或 504 误报红。
            val cfg = if (line.url == activeUrl) liveConfig()
                ?: withTimeoutOrNull(CONFIG_TIMEOUT_MS) { fetchSites(line) }
                ?: throw TestFailure("超时", "${CONFIG_TIMEOUT_MS / 1000} 秒没拉下配置")
            else withTimeoutOrNull(CONFIG_TIMEOUT_MS) { fetchSites(line) }
                ?: throw TestFailure("超时", "${CONFIG_TIMEOUT_MS / 1000} 秒没拉下配置")
            val elapsed = System.currentTimeMillis() - started
            LineTestResult(
                url = line.url, category = line.category,
                status = if (elapsed > SLOW_MS) TestStatus.SLOW else TestStatus.OK,
                elapsedMs = elapsed,
                reason = if (elapsed > SLOW_MS) "慢（${"%.1f".format(elapsed / 1000.0)} 秒）" else cfg.note,
                siteCount = cfg.sites.size,
                pyCount = cfg.sites.count { it.typeLabel == "PY" },
                jsCount = cfg.sites.count { it.typeLabel == "JS" },
                jarCount = cfg.sites.count { it.typeLabel == "JAR" },
                finishedAt = System.currentTimeMillis(),
                // 初步重测不抹掉已有的深测结果（站数对得上时保留小牌的 x/y 站正常）
                deepTested = prevDeep?.deepTested ?: 0,
                deepOk = prevDeep?.deepOk ?: 0,
                deepSlow = prevDeep?.deepSlow ?: 0,
                deepFail = prevDeep?.deepFail ?: 0,
                deepDone = prevDeep?.deepDone ?: false,
                sites = prevDeep?.sites?.takeIf { it.isNotEmpty() }
                    ?: cfg.sites.map { SiteTestResult(it.key, it.name, it.typeLabel) },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (prevDeep != null) {
                // 上次深测能测（站大多正常）的接口，这次初步拉配置失败多半是
                // 源站一时不稳，不许把深测结果刷成红；保留深测小牌并注明。
                prevDeep.copy(
                    status = if (prevDeep.deepFail > 0) TestStatus.SLOW else TestStatus.OK,
                    reason = "这次没拉下配置（${describe(e)}），显示上次深测结果",
                )
            } else {
                LineTestResult(
                    url = line.url, category = line.category, status = TestStatus.FAIL,
                    elapsedMs = System.currentTimeMillis() - started,
                    reason = describe(e), finishedAt = System.currentTimeMillis(),
                )
            }
        }
        put(line, result, gen)
    }

    // ---- 深测：逐站 homeContent ----

    private suspend fun deepTestLine(line: ApiLine, activeUrl: String, gen: Int, onlyFailed: Boolean) {
        val previous = _results.value[line.url]
        put(
            line,
            (previous ?: LineTestResult(line.url, line.category)).copy(status = TestStatus.RUNNING),
            gen,
        )
        val started = System.currentTimeMillis()
        val cfg = try {
            // 当前使用中的接口：直接用已加载的站列表测，和首页打开是同一份
            // （api/ext/jar 已被正常加载路径解析好）。1.15 深测自己重拉配置重组
            // SourceBean，本地包 ./ 相对路径没解析，spider 全加载不起来误报无数据。
            if (line.url == activeUrl) liveConfig()
                ?: withTimeoutOrNull(CONFIG_TIMEOUT_MS) { fetchSites(line) }
                ?: throw TestFailure("超时", "${CONFIG_TIMEOUT_MS / 1000} 秒没拉下配置")
            else withTimeoutOrNull(CONFIG_TIMEOUT_MS) { fetchSites(line) }
                ?: throw TestFailure("超时", "${CONFIG_TIMEOUT_MS / 1000} 秒没拉下配置")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            put(
                line,
                LineTestResult(
                    line.url, line.category, TestStatus.FAIL,
                    elapsedMs = System.currentTimeMillis() - started,
                    reason = describe(e), finishedAt = System.currentTimeMillis(),
                ),
                gen,
            )
            return
        }
        val prevByKey = previous?.sites.orEmpty().associateBy { it.key }
        var sites = cfg.sites.map { spec ->
            val old = prevByKey[spec.key]
            if (onlyFailed && old != null && old.status != TestStatus.FAIL) old
            else SiteTestResult(spec.key, spec.name, spec.typeLabel)
        }
        fun publish(running: Boolean) {
            val done = sites.count { it.status != TestStatus.UNTESTED && it.status != TestStatus.RUNNING }
            val ok = sites.count { it.status == TestStatus.OK }
            val slow = sites.count { it.status == TestStatus.SLOW }
            val fail = sites.count { it.status == TestStatus.FAIL }
            put(
                line,
                LineTestResult(
                    url = line.url, category = line.category,
                    status = when {
                        running -> TestStatus.RUNNING
                        fail > 0 && ok + slow == 0 -> TestStatus.FAIL
                        slow > 0 || fail > 0 -> TestStatus.SLOW
                        else -> TestStatus.OK
                    },
                    elapsedMs = System.currentTimeMillis() - started,
                    reason = when {
                        !running && fail > 0 -> "$fail 站失败"
                        !running && slow > 0 -> "$slow 站慢"
                        else -> cfg.note
                    },
                    siteCount = sites.size,
                    pyCount = cfg.sites.count { it.typeLabel == "PY" },
                    jsCount = cfg.sites.count { it.typeLabel == "JS" },
                    jarCount = cfg.sites.count { it.typeLabel == "JAR" },
                    deepTested = done, deepOk = ok + slow, deepSlow = slow, deepFail = fail,
                    deepDone = !running,
                    finishedAt = if (running) previous?.finishedAt ?: 0 else System.currentTimeMillis(),
                    sites = sites,
                ),
                gen,
            )
        }
        publish(running = true)
        val netSem = Semaphore(8)
        val spiderSem = Semaphore(3)
        val isActive = line.url == activeUrl
        coroutineScope {
            cfg.sites.mapIndexed { index, spec ->
                async(Dispatchers.IO) {
                    if (onlyFailed && sites[index].status != TestStatus.UNTESTED) return@async
                    val sem = if (spec.isSpider) spiderSem else netSem
                    sem.withPermit {
                        if (gen != generation) return@withPermit
                        synchronized(this@ApiTestController) {
                            sites = sites.toMutableList().also {
                                it[index] = it[index].copy(status = TestStatus.RUNNING)
                            }
                        }
                        publish(running = true)
                        val r = testSite(spec, cfg.spiderJar, isActive)
                        synchronized(this@ApiTestController) {
                            sites = sites.toMutableList().also { it[index] = r }
                        }
                        publish(running = true)
                    }
                }
            }.awaitAll()
        }
        if (gen == generation) publish(running = false)
    }

    private suspend fun testSite(spec: SiteSpec, configSpiderJar: String, isActiveLine: Boolean): SiteTestResult {
        val started = System.currentTimeMillis()
        fun done(status: TestStatus, reason: String = "", detail: String = "") = SiteTestResult(
            spec.key, spec.name, spec.typeLabel, status,
            System.currentTimeMillis() - started, reason, detail,
        )
        return try {
            val detail = withTimeoutOrNull(SITE_TIMEOUT_MS) {
                when {
                    spec.isSpider -> spiderHome(spec, configSpiderJar, isActiveLine)
                    spec.type == 4 -> httpHome(spec, t4 = true)
                    else -> httpHome(spec, t4 = false)
                }
            } ?: return done(TestStatus.FAIL, "超时 ${SITE_TIMEOUT_MS / 1000} 秒", "首页 ${SITE_TIMEOUT_MS / 1000} 秒没出数据")
            val elapsed = System.currentTimeMillis() - started
            if (elapsed > SLOW_MS) done(TestStatus.SLOW, "慢（${"%.1f".format(elapsed / 1000.0)} 秒）", detail)
            else done(TestStatus.OK, "", detail)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            done(TestStatus.FAIL, describe(e), (e as? TestFailure)?.detail.orEmpty())
        }
    }

    private fun spiderHome(spec: SiteSpec, configSpiderJar: String, isActiveLine: Boolean): String {
        if (spec.api.startsWith("/spider/") && !isActiveLine) {
            throw TestFailure("需切换后深测", "Node 站需切换到该接口后深测（测试不切换当前接口）")
        }
        val bean = SourceBean().apply {
            // 非当前接口用测试专用 key：不销毁/不覆盖正在用的同名 spider
            setKey(if (isActiveLine) spec.key else "apptest_${spec.key}")
            setName(spec.name)
            setType(spec.type)
            setApi(spec.api)
            setExt(spec.ext)
            setJar(spec.jar.ifBlank { configSpiderJar })
        }
        val spider = ApiConfig.get().getCSP(bean)
        // loader 没把 spider 加载起来时回 SpiderNull，homeContent 恒空——这是加载失败，
        // 不能报成站本身无数据（1.15 本地包相对路径没解析就是这么全误报的）
        if (spider is SpiderNull) {
            throw TestFailure("源加载失败", "spider 没加载起来，检查 api/jar 路径：${mask(spec.api)}")
        }
        val json = spider.homeContent(true)
        if (json.isNullOrBlank() || json.trim() == "{}") {
            throw TestFailure("首页无数据", "homeContent 返回空")
        }
        return summarizeHome(json)
    }

    private fun httpHome(spec: SiteSpec, t4: Boolean): String {
        val base = spec.api.trim()
        if (!base.startsWith("http")) throw TestFailure("地址无法直测", "站地址不是 http：${mask(base)}")
        val url = if (t4) {
            val sep = if (base.contains('?')) "&" else "?"
            val ext = spec.ext.takeIf { it.isNotBlank() }
                ?.let { "&extend=" + Uri.encode(it) }.orEmpty()
            "$base${sep}filter=true$ext"
        } else base
        val body = httpGet(url)
        if (body.isBlank()) throw TestFailure("首页无数据", "接口返回空")
        return summarizeHome(body)
    }

    /** 从 homeContent 返回里数分类/推荐，数不出但有内容也算出数据。 */
    private fun summarizeHome(body: String): String {
        val text = body.trim()
        if (text.startsWith("{")) {
            val obj = runCatching { JSONObject(text) }.getOrNull()
                ?: throw TestFailure("返回不合法", "首页返回不是合法 JSON")
            val classes = obj.optJSONArray("class")?.length() ?: 0
            val list = obj.optJSONArray("list")?.length() ?: 0
            if (classes == 0 && list == 0) throw TestFailure("首页无数据", "无分类无推荐")
            return buildList {
                if (classes > 0) add("$classes 个分类")
                if (list > 0) add("$list 条推荐")
            }.joinToString(" · ")
        }
        // CMS XML
        val classes = Regex("<ty\\s").findAll(text).count()
        val videos = Regex("<video>").findAll(text).count()
        if (classes == 0 && videos == 0) throw TestFailure("首页无数据", "无分类无推荐")
        return buildList {
            if (classes > 0) add("$classes 个分类")
            if (videos > 0) add("$videos 条推荐")
        }.joinToString(" · ")
    }

    // ---- 拉配置 / 站列表 ----

    private data class FetchedConfig(
        val sites: List<SiteSpec>,
        val spiderJar: String = "",
        val note: String = "",
    )

    /** 当前接口已加载的站列表（正常路径解析后的 api/ext/jar），没有就返回 null 走重拉。 */
    private fun liveConfig(): FetchedConfig? {
        val beans = runCatching { ApiConfig.get().sourceBeanList }.getOrNull().orEmpty()
        if (beans.isEmpty()) return null
        return FetchedConfig(
            sites = beans.map {
                SiteSpec(it.key, it.name, it.type, it.api, it.ext, it.jar, it.hide)
            },
            spiderJar = runCatching { ApiConfig.get().spider }.getOrDefault(""),
            note = "当前使用中，按已加载站列表测",
        )
    }

    private fun fetchSites(line: ApiLine, depth: Int = 0): FetchedConfig {
        val url = line.url.trim()
        if (DirectScriptConfig.isDirect(url)) {
            val json = DirectScriptConfig.buildConfigJson(url)
            return parseSites(json, url)
        }
        if (NodeJsApiStore.isNodeUrl(url)) return fetchNode(line)
        if (url.substringBefore('?').endsWith(".zip", true)) return fetchZip(line)
        val (requestUrl, configKey) = splitPk(url)
        val raw = when {
            requestUrl.startsWith("clan://localhost/") -> {
                val path = Uri.decode(requestUrl.removePrefix("clan://localhost/").substringBefore('?'))
                readLocalFile(File(Environment.getExternalStorageDirectory(), path))
            }
            requestUrl.startsWith("clan://") -> {
                val rest = requestUrl.removePrefix("clan://")
                val host = rest.substringBefore('/')
                httpGet("http://$host/file/${rest.substringAfter('/', "")}")
            }
            requestUrl.startsWith("file://") ->
                readLocalFile(File(Uri.parse(requestUrl).path ?: throw TestFailure("本地路径无法解析")))
            requestUrl.startsWith("/") -> readLocalFile(File(requestUrl.substringBefore('?')))
            requestUrl.startsWith("http") -> httpGetConfig(requestUrl)
            else -> httpGetConfig("http://$requestUrl")
        }
        val json = ApiConfig.FindResult(raw, configKey)
        // 照正常加载路径对齐（ApiConfig.fetchConfigAsync）：clan/file/本地路径先换成本机
        // 服务地址，内容里的 clan://localhost/、file:// 一并改写，再解析 ./ ../ 相对路径。
        // 1.15 只对 http 配置解析相对路径，本地包的 ./py、./jar/vox.jar 原样喂给 loader，
        // spider 加载不起来返回空，深测全误报「首页无数据」且耗时 0.0 秒。
        val effectiveUrl = effectiveConfigUrl(requestUrl)
        val clanFixed = if (effectiveUrl != requestUrl) clanContentFix(effectiveUrl, json) else json
        val fixed = fixRelative(effectiveUrl, clanFixed)
        val obj = runCatching { JSONObject(fixed.trim()) }.getOrNull()
            ?: throw TestFailure("返回的不是配置", "拉到的内容不是合法 JSON，可能已加密、是落地页或地址不对")
        val urls = obj.optJSONArray("urls")
        if (!obj.has("sites") && urls != null && urls.length() > 0) {
            // 多仓合集：测第一个子接口并注明
            if (depth >= 1) throw TestFailure("多仓合集嵌套过深")
            val first = urls.optJSONObject(0)?.optString("url").orEmpty()
            if (first.isBlank()) throw TestFailure("多仓合集里没有可用子接口")
            val sub = fetchSites(ApiLine(line.name, first, line.raw), depth + 1)
            return sub.copy(note = "多仓合集 ${urls.length()} 个子接口，测的是第一个")
        }
        return parseSites(fixed, effectiveUrl)
    }

    private fun parseSites(json: String, configUrl: String): FetchedConfig {
        val obj = runCatching { JSONObject(json.trim()) }.getOrNull()
            ?: throw TestFailure("配置不是合法 JSON")
        val arr = obj.optJSONArray("sites") ?: throw TestFailure("配置里没有 sites 站点列表")
        val spiderJar = resolveRelative(configUrl, obj.optString("spider").trim())
        val sites = ArrayList<SiteSpec>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val key = o.optString("key").trim()
            val api = o.optString("api").trim()
            if (key.isEmpty() || api.isEmpty() || !o.has("type")) continue
            sites += SiteSpec(
                key = key,
                name = o.optString("name").trim().ifBlank { key },
                type = o.optInt("type"),
                api = resolveRelative(configUrl, api),
                ext = extString(o),
                jar = resolveRelative(configUrl, o.optString("jar").trim()),
                hide = o.optInt("hide", 0),
            )
        }
        if (sites.isEmpty()) throw TestFailure("配置里没有可用站点")
        return FetchedConfig(sites, spiderJar)
    }

    private fun extString(o: JSONObject): String {
        val ext = o.opt("ext") ?: return ""
        return when (ext) {
            is String -> ext.trim()
            is JSONObject, is JSONArray -> ext.toString()
            else -> ext.toString()
        }
    }

    private fun fetchNode(line: ApiLine): FetchedConfig {
        val url = line.url.trim()
        val active = url == Hawk.get(HawkConfig.API_URL, "")
        if (active) {
            val beans = ApiConfig.get().sourceBeanList
                .filter { ApiConfig.isNodeJsSource(it) }
            if (beans.isNotEmpty()) {
                return FetchedConfig(
                    beans.map {
                        SiteSpec(it.key, it.name, it.type, it.api, it.ext, it.jar, it.hide)
                    },
                    note = "Node 接口（当前使用中）",
                )
            }
        }
        // 非当前 Node：只验 index.js.md5 可达，不启动它的服务（不切换当前接口）
        when {
            url.startsWith("http") -> httpGet(url)
            url.startsWith("/") -> readLocalFile(File(url))
            url.startsWith("file://") -> readLocalFile(File(Uri.parse(url).path ?: throw TestFailure("本地路径无法解析")))
            else -> httpGet("http://$url")
        }
        return FetchedConfig(emptyList(), note = "Node 接口可达，站数需切换后深测")
    }

    private fun fetchZip(line: ApiLine): FetchedConfig {
        val url = line.url.trim()
        val file = when {
            url.startsWith("clan://localhost/") -> File(
                Environment.getExternalStorageDirectory(),
                Uri.decode(url.removePrefix("clan://localhost/").substringBefore('?')),
            )
            url.startsWith("file://") -> File(Uri.parse(url).path ?: throw TestFailure("本地路径无法解析"))
            url.startsWith("/") -> File(url.substringBefore('?'))
            else -> throw TestFailure("在线压缩包需先下载到本地再测")
        }
        if (!file.isFile) throw TestFailure("压缩包不存在：${file.name}")
        ZipFile(file).use { zip ->
            val entries = zip.entries().toList()
                .filter { !it.isDirectory && (it.name.endsWith(".json", true) || it.name.endsWith(".txt", true)) }
                .sortedBy { it.name.count { c -> c == '/' } }
            for (entry in entries) {
                val text = zip.getInputStream(entry).bufferedReader().readText()
                val cfg = runCatching { parseSites(ApiConfig.FindResult(text, null), url) }.getOrNull()
                if (cfg != null) {
                    return cfg.copy(note = "压缩包内配置，深测需切换解包后")
                }
            }
        }
        throw TestFailure("压缩包里没找到带 sites 的配置文件")
    }

    private fun readLocalFile(file: File): String {
        if (!file.isFile) throw TestFailure("源文件不存在：${file.path}")
        if (file.length() == 0L) throw TestFailure("文件是空的：${file.name}")
        return file.readText(Charsets.UTF_8)
    }

    /**
     * 拉配置照正常加载路径（ApiConfig.configRequestBuilder）：不带浏览器 UA，
     * 网址型接口对浏览器 UA 回落地页 HTML、对 okhttp UA 回配置；连接中断/504
     * 这类瞬时失败重试两次（摸鱼源站实测多数时候 ~11 秒回 504、偶尔才回
     * 配置，一次重试不够）；拉到 HTML 落地页再换浏览器 UA 试一次，
     * 哪条能通走哪条，不许一条路失败就报红。
     */
    private fun httpGetConfig(url: String): String {
        var lastError: Exception? = null
        for (attempt in 0..2) {
            try {
                val body = httpGet(url, browserUa = false)
                if (!looksLikeHtml(body)) return body
                val alt = runCatching { httpGet(url, browserUa = true) }.getOrNull()
                if (alt != null && !looksLikeHtml(alt)) return alt
                return body
            } catch (e: Exception) {
                lastError = e
                val retryable = e is IOException ||
                    (e is TestFailure && Regex("HTTP 50[234]").containsMatchIn(e.message.orEmpty()))
                if (!retryable || attempt == 2) throw e
                Thread.sleep(500)
            }
        }
        throw lastError ?: TestFailure("连接失败")
    }

    private fun looksLikeHtml(body: String): Boolean {
        val t = body.trimStart().lowercase()
        return t.startsWith("<!doctype") || t.startsWith("<html")
    }

    private fun httpGet(url: String, browserUa: Boolean = true): String {
        val httpUrl = HttpUrl.parse(url) ?: throw TestFailure("地址无法解析", mask(url))
        val builder = Request.Builder().url(httpUrl)
            .header(
                "User-Agent",
                if (browserUa) "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36"
                else "okhttp/3.12.12",
            )
        val user = httpUrl.username()
        if (user.isNotEmpty()) {
            val u = runCatching { URLDecoder.decode(user, "UTF-8") }.getOrDefault(user)
            val p = runCatching { URLDecoder.decode(httpUrl.password(), "UTF-8") }.getOrDefault(httpUrl.password())
            builder.header("Authorization", Credentials.basic(u, p))
        }
        http.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful()) {
                throw TestFailure(
                    when {
                        resp.code() == 401 && url.contains("jianguoyun.com") ->
                            "HTTP 401 坚果云认证失败，检查账号和应用密码"
                        resp.code() == 403 -> "HTTP 403 被拒绝"
                        resp.code() == 404 -> "HTTP 404 地址不存在"
                        resp.code() in 502..504 -> "HTTP ${resp.code()} 服务器没响应"
                        else -> "HTTP ${resp.code()}"
                    },
                )
            }
            return resp.body()?.string() ?: throw TestFailure("返回空内容")
        }
    }

    private fun splitPk(url: String): Pair<String, String?> {
        val pk = ";pk;"
        if (!url.contains(pk)) return url to null
        val parts = url.split(pk, limit = 2)
        return parts[0] to parts.getOrNull(1)
    }

    /**
     * 配置地址换成正常加载路径实际用的地址（照 ApiConfig.clanToAddress）：
     * clan://localhost/X、file://X、/本地路径 -> 本机服务 http://127.0.0.1:端口/file/X；
     * clan://host/X -> http://host/file/X；http 原样。
     */
    private fun effectiveConfigUrl(requestUrl: String): String {
        val localBase = runCatching { ControlManager.get().getAddress(true) }
            .getOrNull().orEmpty().let { if (it.isBlank() || it.endsWith("/")) it else "$it/" }
        return when {
            requestUrl.startsWith("clan://localhost/") && localBase.isNotBlank() ->
                localBase + "file/" + requestUrl.removePrefix("clan://localhost/")
            requestUrl.startsWith("file://") && localBase.isNotBlank() ->
                // 照正常路径 file:// 先换 clan://localhost/ 再换本机服务地址（file//storage 双斜杠是原样）
                localBase + "file/" + requestUrl.removePrefix("file://")
            requestUrl.startsWith("/") && localBase.isNotBlank() ->
                localBase + "file/" + requestUrl
            requestUrl.startsWith("clan://") -> {
                val rest = requestUrl.removePrefix("clan://")
                "http://${rest.substringBefore('/')}/file/${rest.substringAfter('/', "")}"
            }
            else -> requestUrl
        }
    }

    /** 照 ApiConfig.clanContentFix：内容里的 clan://localhost/、file:// 换成本机服务 file/ 前缀。 */
    private fun clanContentFix(effectiveUrl: String, content: String): String {
        val idx = effectiveUrl.indexOf("/file/")
        if (idx < 0) return content
        val fix = effectiveUrl.substring(0, idx + 6)
        return content.replace("clan://localhost/", fix).replace("file://", fix)
    }

    /** 配置里 "./lib/x.js" 这类相对路径按配置地址解析（照 ApiConfig.fixContentPath 的规矩）。 */
    private fun fixRelative(configUrl: String, content: String): String {
        if (!content.contains("\"./") && !content.contains("\"../")) return content
        val base = httpBaseOf(configUrl) ?: return content
        return content
            .replace("../", resolveRelative(base, "../"))
            .replace("./", resolveRelative(base, "./"))
    }

    private fun httpBaseOf(configUrl: String): String? {
        val (u, _) = splitPk(configUrl)
        return when {
            u.startsWith("http") -> u
            u.startsWith("clan://") && !u.startsWith("clan://localhost/") -> {
                val rest = u.removePrefix("clan://")
                "http://${rest.substringBefore('/')}/file/${rest.substringAfter('/', "")}"
            }
            else -> null
        }
    }

    private fun resolveRelative(configUrl: String, value: String): String {
        if (value.isBlank()) return value
        if (!value.startsWith("./") && !value.startsWith("../")) return value
        val base = httpBaseOf(configUrl) ?: return value
        val baseUrl = HttpUrl.parse(base) ?: return value
        return baseUrl.resolve(value)?.toString() ?: value
    }

    // ---- 结果存取 ----

    private fun put(line: ApiLine, result: LineTestResult, gen: Int) {
        if (gen != generation) return
        _results.update { it + (line.url to result) }
        if (result.status != TestStatus.RUNNING) persist()
    }

    private fun persist() {
        runCatching {
            val root = JSONObject()
            for ((url, r) in _results.value) {
                if (r.status == TestStatus.RUNNING || r.status == TestStatus.UNTESTED) continue
                root.put(url, JSONObject().apply {
                    put("cat", r.category); put("st", r.status.name)
                    put("ms", r.elapsedMs); put("reason", r.reason)
                    put("sites", r.siteCount); put("py", r.pyCount)
                    put("js", r.jsCount); put("jar", r.jarCount)
                    put("dt", r.deepTested); put("dok", r.deepOk)
                    put("dslow", r.deepSlow); put("dfail", r.deepFail)
                    put("ddone", r.deepDone); put("at", r.finishedAt)
                    put("list", JSONArray().apply {
                        r.sites.forEach { s ->
                            put(JSONObject().apply {
                                put("k", s.key); put("n", s.name); put("t", s.typeLabel)
                                put("st", s.status.name); put("ms", s.elapsedMs)
                                put("reason", s.reason); put("detail", s.detail)
                            })
                        }
                    })
                })
            }
            Hawk.put(STORE_KEY, root.toString())
        }
    }

    private fun loadStored(): Map<String, LineTestResult> = runCatching {
        val raw = Hawk.get<String>(STORE_KEY) ?: return emptyMap()
        val root = JSONObject(raw)
        buildMap {
            for (url in root.keys()) {
                val o = root.optJSONObject(url) ?: continue
                val list = o.optJSONArray("list")
                val sites = buildList {
                    if (list != null) for (i in 0 until list.length()) {
                        val s = list.optJSONObject(i) ?: continue
                        add(
                            SiteTestResult(
                                key = s.optString("k"), name = s.optString("n"),
                                typeLabel = s.optString("t"),
                                status = runCatching { TestStatus.valueOf(s.optString("st")) }
                                    .getOrDefault(TestStatus.UNTESTED)
                                    .let { if (it == TestStatus.RUNNING) TestStatus.UNTESTED else it },
                                elapsedMs = s.optLong("ms", -1),
                                reason = s.optString("reason"), detail = s.optString("detail"),
                            ),
                        )
                    }
                }
                put(
                    url,
                    LineTestResult(
                        url = url, category = o.optInt("cat"),
                        status = runCatching { TestStatus.valueOf(o.optString("st")) }
                            .getOrDefault(TestStatus.UNTESTED),
                        elapsedMs = o.optLong("ms", -1), reason = o.optString("reason"),
                        siteCount = o.optInt("sites", -1), pyCount = o.optInt("py"),
                        jsCount = o.optInt("js"), jarCount = o.optInt("jar"),
                        deepTested = o.optInt("dt"), deepOk = o.optInt("dok"),
                        deepSlow = o.optInt("dslow"), deepFail = o.optInt("dfail"),
                        deepDone = o.optBoolean("ddone"), finishedAt = o.optLong("at"),
                        sites = sites,
                    ),
                )
            }
        }
    }.getOrDefault(emptyMap())

    private fun describe(e: Exception): String {
        if (e is TestFailure) return mask(e.message.orEmpty())
        var cause: Throwable? = e
        while (cause?.cause != null && cause.cause !== cause) cause = cause.cause
        val msg = cause?.message.orEmpty()
        return mask(
            when (cause) {
                is UnknownHostException -> "域名解析失败"
                is SocketTimeoutException -> "超时"
                is SocketException, is EOFException -> "连接中断"
                is ConnectException -> "连接失败"
                is SSLException -> "SSL 证书失败"
                else -> when {
                    msg.contains("源文件不存在") || msg.contains("不存在或无法读取") -> msg
                    msg.contains("空的") -> msg
                    msg.contains("没有可用的") -> msg
                    // 英文原文不许上小牌（会截断成 Software caused conne…），统一中文短原因
                    msg.isNotBlank() && msg.any { it in '\u4e00'..'\u9fff' } -> msg.take(40)
                    msg.isNotBlank() -> "连接失败"
                    else -> "失败（${cause?.javaClass?.simpleName ?: "未知"}）"
                }
            },
        )
    }

    private fun mask(text: String): String = UrlAuth.mask(text)
}
