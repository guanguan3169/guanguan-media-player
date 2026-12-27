package com.github.tvbox.osc.mobile.data.push

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import com.github.catvod.crawler.Spider
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.base.App
import com.github.tvbox.osc.util.DefaultConfig
import com.github.tvbox.osc.util.WebSniffRules
import com.google.gson.JsonParser
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import kotlin.coroutines.resume

/** 独立解析会话：配置快照、子播放器和所有 WebView 随成功、失败或切集取消一起释放。 */
object MobileWebSniffer {
    data class Result(val url: String, val headers: Map<String, String>)

    suspend fun resolve(
        url: String,
        headers: Map<String, String>,
        timeoutMs: Long = 20_000,
        sourceKey: String = "",
        click: String = "",
        allowInteractiveChallenge: Boolean = true,
    ): Result {
        val initialUrl = MobileWebSniffRules.httpUrl(url)
            ?: throw IOException("网页解析只支持 HTTP 或 HTTPS 地址")
        require(timeoutMs > 0) { "网页解析超时必须大于 0" }
        val startedAt = System.nanoTime()
        val rules = WebSniffRules.snapshot()
        val source = if (sourceKey.isEmpty()) null else ApiConfig.get().getSource(sourceKey)
        val sourceClick = source?.clickSelector?.takeIf { it.isNotBlank() } ?: click
        // 加载源及调用插件可能执行 JS/Python，不占用 WebView 主线程。
        val spider = withTimeoutOrNull(minOf(timeoutMs, 2_500)) {
            suspendCancellableCoroutine<Spider?> { continuation ->
                val future = sourceExecutor.submit {
                    val loaded = runCatching {
                        source?.takeIf { it.type == 3 }?.let { ApiConfig.get().getCSP(it) }
                            ?.takeIf { it.manualVideoCheck() }
                    }.getOrNull()
                    continuation.resume(loaded)
                }
                continuation.invokeOnCancellation { future.cancel(true) }
            }
        }
        val initialHeaders = withContext(Dispatchers.Main.immediate) {
            val safe = MobileWebSniffRules.safeHeaders(headers)
            seedCookies(initialUrl, safe)
            MobileWebSniffRules.playbackHeaders(
                initialUrl, initialUrl, initialUrl, safe, emptyMap(),
                safe.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value
                    ?: WebSettings.getDefaultUserAgent(App.getInstance()),
                CookieManager.getInstance().getCookie(initialUrl),
            )
        }
        fun remaining() = timeoutMs - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
        // MIME 探测只读取响应头，跳转时重新计算凭据；源自定义识别拥有最终决定权。
        if (spider == null && remaining() > 0 && !rules.isExcluded(initialUrl, initialUrl)) {
            withTimeoutOrNull(minOf(remaining(), 2_500)) { probeMedia(initialUrl, initialHeaders, rules) }
                ?.let { return it }
        }
        if (remaining() <= 0) throw IOException("视频地址解析超时，请检查地址或网络")
        return withContext(Dispatchers.Main.immediate) {
            coroutineScope {
                val session = Session(this, rules, spider, sourceClick, remaining(), allowInteractiveChallenge)
                try {
                    session.start(initialUrl, initialHeaders)
                    session.result.await()
                } finally {
                    session.close()
                }
            }
        }
    }

    private class Browser(val view: WebView, val initialUrl: String, val headers: Map<String, String>, val detect: Boolean) {
        val page = AtomicReference(initialUrl)
        val checked = ConcurrentHashMap.newKeySet<String>()
        var userAgent = ""
        var generation = 0
        var rulesGeneration = -1
        var failed = false
        var closed = false
        var poll: Job? = null
        var automationCancel: (() -> Unit)? = null
        var dialog: AlertDialog? = null
    }

    private class Session(
        val scope: CoroutineScope,
        val rules: WebSniffRules.Snapshot,
        val spider: Spider?,
        val click: String,
        val timeoutMs: Long,
        val allowInteractiveChallenge: Boolean = true,
    ) {
        val result = CompletableDeferred<Result>()
        private val active = AtomicBoolean(true)
        private val handler = Handler(Looper.getMainLooper())
        private val browsers = mutableListOf<Browser>()
        private val children = ConcurrentHashMap.newKeySet<String>()
        private val detectors = Executors.newFixedThreadPool(2) { runnable ->
            Thread(runnable, "mobile-web-detector").apply { isDaemon = true }
        }
        private val timeout = Runnable { fail("未找到可播放的视频，网页可能需要登录、验证或专用推送源") }
        // 网页解析常多档并存（先低档后高档）：首个候选后短暂收集，选最高清晰度档，不拿首个就走
        private var best: Result? = null
        private var bestScore = -1
        private val settle = Runnable {
            best?.let { if (active.get()) result.complete(it) }
        }

        fun start(url: String, headers: Map<String, String>) {
            handler.postDelayed(timeout, timeoutMs)
            createBrowser(url, headers, true)
        }

        private fun fail(message: String) {
            if (!active.get() || result.isCompleted) return
            val found = best
            if (found != null) result.complete(found)
            else result.completeExceptionally(IOException(message))
        }

        private fun isAd(url: String): Boolean = rules.isAd(url)

        private fun offer(browser: Browser, candidate: String, headers: Map<String, String>, media: Boolean = false, page: String = browser.page.get()) {
            if (!active.get() || result.isCompleted || MobileWebSniffRules.mediaUrl(candidate) == null) return
            if (isAd(candidate) || rules.isExcluded(page, candidate)) return
            if (!browser.checked.add("$media\n$page\n$candidate")) return
            try {
                detectors.execute {
                    if (!active.get() || result.isCompleted) return@execute
                    val accepted = try {
                        if (spider != null) spider.isVideoFormat(candidate)
                        else rules.isVideo(page, candidate) ||
                            (MobileWebSniffRules.allowsMediaCandidate(candidate) && (media ||
                                MobileWebSniffRules.hasMediaExtension(candidate) ||
                                DefaultConfig.isVideoFormat(candidate)))
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        rules.isVideo(page, candidate) || MobileWebSniffRules.hasMediaExtension(candidate)
                    }
                    if (!accepted) return@execute
                    handler.post {
                        if (!active.get() || result.isCompleted || browser.failed || browser.closed) return@post
                        val cookie = CookieManager.getInstance().getCookie(candidate)
                        val found = Result(candidate, MobileWebSniffRules.playbackHeaders(
                            browser.initialUrl, candidate, page, browser.headers, headers, browser.userAgent, cookie,
                        ))
                        val score = MobileWebSniffRules.qualityScore(candidate)
                        if (score >= 2160) {
                            handler.removeCallbacks(settle)
                            result.complete(found)
                        } else if (score > bestScore) {
                            best = found
                            bestScore = score
                            if (score > 0) {
                                // 已有明确档位：等 1.5 秒看有没有更高档
                                handler.removeCallbacks(settle)
                                handler.postDelayed(settle, 1_500)
                            } else if (bestScore == 0 && handler.hasCallbacks(settle).not()) {
                                // 看不出档位（多为 master 清单）：短等 600ms，仍无更高档就用它
                                handler.postDelayed(settle, 600)
                            }
                        }
                    }
                }
            } catch (_: RejectedExecutionException) {
                // 会话销毁和并发拦截的交界处，已无调用方等待这个候选。
            }
        }

        @SuppressLint("SetJavaScriptEnabled")
        private fun createBrowser(url: String, headers: Map<String, String>, detect: Boolean) {
            if (!active.get() || result.isCompleted) return
            // provider 初始化失败时放弃这次嗅探，别让播放器进程跟着挂
            val view = runCatching { WebView(App.getInstance().applicationContext) }.getOrElse {
                android.util.Log.e("WebSniffer", "WebView 初始化失败", it)
                return
            }
            val browser = Browser(view, url, headers, detect)
            browsers.add(browser)
            view.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                @Suppress("DEPRECATION")
                allowFileAccessFromFileURLs = false
                @Suppress("DEPRECATION")
                allowUniversalAccessFromFileURLs = false
                javaScriptCanOpenWindowsAutomatically = false
                setSupportMultipleWindows(false)
                mediaPlaybackRequiresUserGesture = false
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                useWideViewPort = true
                loadWithOverviewMode = true
                headers.entries.firstOrNull { it.key.equals("User-Agent", true) }
                    ?.value?.takeIf { it.isNotBlank() }?.let { userAgentString = it }
                browser.userAgent = userAgentString
            }
            CookieManager.getInstance().setAcceptThirdPartyCookies(view, true)
            seedCookies(url, headers)
            view.webChromeClient = WebChromeClient()
            view.setDownloadListener { address, ua, _, mime, _ ->
                if (MobileWebSniffRules.isMediaContentType(mime)) {
                    offer(browser, address, mapOf("User-Agent" to ua), media = true)
                } else offer(browser, address, mapOf("User-Agent" to ua))
            }
            view.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val address = request.url.toString()
                    if (address.startsWith("rtmp", true)) offer(browser, address, request.requestHeaders.orEmpty())
                    return MobileWebSniffRules.httpUrl(address) == null
                }

                override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                    browser.generation++
                    browser.automationCancel?.invoke()
                    browser.automationCancel = null
                    url?.let(MobileWebSniffRules::httpUrl)?.let { browser.page.set(it) }
                }

                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    if (!active.get() || result.isCompleted) return emptyResponse()
                    val address = request.url.toString()
                    val scheme = request.url.scheme.orEmpty()
                    if (scheme.equals("file", true) || scheme.equals("content", true)) return emptyResponse()
                    val challenge = request.url.host == "challenges.cloudflare.com" || request.url.path.orEmpty().startsWith("/cdn-cgi/")
                    if (!challenge && isAd(address)) return emptyResponse()
                    if (challenge && address.contains("/turnstile/")) handler.post { showChallenge(browser) }
                    if (!request.method.equals("GET", true)) return null
                    val requestHeaders = request.requestHeaders.orEmpty().toMap()
                    if (browser.detect && PLAYER.containsMatchIn(address) && children.size < 5 && children.add(address)) {
                        handler.post {
                            if (!browser.failed) createBrowser(address, MobileWebSniffRules.playbackHeaders(
                                browser.initialUrl, address, browser.page.get(), browser.headers, requestHeaders,
                                browser.userAgent, CookieManager.getInstance().getCookie(address),
                            ), false)
                        }
                    } else if (!request.isForMainFrame || address != browser.initialUrl) {
                        // 带视频参数的入口网页不可直接交给播放器；跳转后的媒体请求仍能识别。
                        offer(browser, address, requestHeaders)
                    }
                    return null
                }

                override fun onPageFinished(view: WebView, url: String) {
                    if (url == "about:blank" || browser.failed || browser.closed) return
                    val generation = browser.generation
                    val current = { active.get() && !result.isCompleted && !browser.closed && !browser.failed && generation == browser.generation }
                    view.evaluateJavascript(CHALLENGE_SCRIPT) { challenge ->
                        if (!current()) return@evaluateJavascript
                        if (challenge == "true") showChallenge(browser)
                        else {
                            finishChallenge(browser)
                            applyRules(browser)
                        }
                    }
                }

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) loadError(browser, "网页加载失败，请检查地址和网络")
                }

                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                    val challenge = response.responseHeaders.orEmpty().any { (key, value) ->
                        key.equals("cf-mitigated", true) && value.equals("challenge", true)
                    }
                    if (challenge) showChallenge(browser)
                    else if (request.isForMainFrame && response.statusCode >= 400) loadError(browser, "网页加载失败：HTTP ${response.statusCode}")
                }

                override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                    handler.cancel()
                    if (error.url == browser.page.get()) loadError(browser, "网页证书验证失败，无法解析")
                }

                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    loadError(browser, "网页解析进程已退出，请重试")
                    destroyBrowser(browser)
                    return true
                }
            }
            view.layout(0, 0, 3840, 2160)
            view.loadUrl(url, headers)
            browser.poll = scope.launch {
                while (isActive && active.get() && !result.isCompleted && !browser.failed && !browser.closed) {
                    if (browser.dialog != null) {
                        val generation = browser.generation
                        view.evaluateJavascript(CHALLENGE_SCRIPT) { challenge ->
                            if (active.get() && !result.isCompleted && !browser.closed && !browser.failed &&
                                browser.generation == generation && challenge == "false") {
                                finishChallenge(browser)
                                applyRules(browser)
                            }
                        }
                    }
                    view.evaluateJavascript(MEDIA_SCRIPT) { value ->
                        if (!active.get() || result.isCompleted || browser.closed) return@evaluateJavascript
                        runCatching {
                            val encoded = JsonParser.parseString(value)
                            if (!encoded.isJsonPrimitive) return@runCatching
                            JsonParser.parseString(encoded.asString).asJsonArray.forEach { element ->
                                val media = element.asJsonObject
                                offer(browser, media.get("url").asString, emptyMap(), true, media.get("page").asString)
                            }
                        }
                    }
                    delay(350)
                }
            }
        }

        private fun loadError(browser: Browser, message: String) {
            browser.failed = true
            browser.poll?.cancel()
            browser.automationCancel?.invoke()
            finishChallenge(browser)
            if (browsers.none { !it.failed && !it.closed }) fail(message)
        }

        private fun applyRules(browser: Browser) {
            if (browser.rulesGeneration == browser.generation) return
            browser.rulesGeneration = browser.generation
            val generation = browser.generation
            val current = { active.get() && !result.isCompleted && !browser.closed && !browser.failed && generation == browser.generation }
            val url = browser.page.get()
            val scripts = rules.scripts(url).toMutableList()
            val clicks = rules.clicks(url).toMutableList()
            MobileWebSniffRules.pageScript(click, url)?.let { custom ->
                if (MobileWebSniffRules.isClickSelector(custom)) clicks.add(0, custom)
                else if (!scripts.contains(custom)) scripts.add(0, custom)
            }
            browser.automationCancel?.invoke()
            browser.automationCancel = MobileWebAutomation.apply(browser.view, scripts, clicks, current)
        }

        private fun finishChallenge(browser: Browser) {
            val dialog = browser.dialog ?: return
            browser.dialog = null
            runCatching { (browser.view.parent as? ViewGroup)?.removeView(browser.view) }
            runCatching { dialog.dismiss() }
            // 验证中的子页失败或崩溃后，仍存活的父页也要恢复超时；整体 close 时不再排队。
            if (active.get() && !result.isCompleted && browsers.any { !it.failed && !it.closed } &&
                browsers.none { it.dialog != null }) {
                handler.removeCallbacks(timeout)
                handler.postDelayed(timeout, timeoutMs)
            }
        }

        private fun showChallenge(browser: Browser) {
            if (!active.get() || result.isCompleted || browser.failed || browser.closed || browser.dialog != null) return
            if (!allowInteractiveChallenge) {
                fail("后台预加载遇到网页验证，已静默跳过")
                return
            }
            val activity = App.getInstance().currentActivity
            if (activity == null || activity.isFinishing || activity.isDestroyed) {
                fail("网页需要验证，请在播放页面重试")
                return
            }
            handler.removeCallbacks(timeout)
            (browser.view.parent as? ViewGroup)?.removeView(browser.view)
            // 验证页可能只有定位元素；显式约束 WebView 高度，避免弹窗按内容反推到零高度。
            val viewportHeight = (activity.resources.displayMetrics.heightPixels * 0.7f).toInt()
            val container = FrameLayout(activity).apply {
                minimumHeight = viewportHeight
                addView(browser.view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, viewportHeight))
            }
            browser.dialog = AlertDialog.Builder(activity)
                .setTitle("请完成网页验证")
                .setView(container)
                .setNegativeButton("取消") { _, _ -> fail("已取消网页验证") }
                .setOnCancelListener { fail("已取消网页验证") }
                .create().also { dialog ->
                    dialog.show()
                    dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                }
        }

        private fun destroyBrowser(browser: Browser) {
            if (browser.closed) return
            browser.closed = true
            browser.poll?.cancel()
            browser.automationCancel?.invoke()
            finishChallenge(browser)
            val view = browser.view
            (view.parent as? ViewGroup)?.removeView(view)
            runCatching { view.stopLoading() }
            runCatching { view.setDownloadListener(null) }
            runCatching { view.webViewClient = WebViewClient() }
            runCatching { view.webChromeClient = null }
            runCatching { view.removeAllViews() }
            runCatching { view.destroy() }
        }

        fun close() {
            handler.removeCallbacks(settle)
            active.set(false)
            result.cancel()
            handler.removeCallbacksAndMessages(null)
            detectors.shutdownNow()
            browsers.forEach(::destroyBrowser)
            browsers.clear()
        }
    }

    private fun seedCookies(url: String, headers: Map<String, String>) {
        val manager = CookieManager.getInstance()
        manager.setAcceptCookie(true)
        headers.entries.firstOrNull { it.key.equals("Cookie", true) }?.value?.split(';')
            ?.map(String::trim)?.filter { it.contains('=') }?.forEach { manager.setCookie(url, "$it; Path=/") }
        manager.flush()
    }

    private val probeClient by lazy {
        OkHttpClient.Builder().connectTimeout(1_500, TimeUnit.MILLISECONDS)
            .readTimeout(1_500, TimeUnit.MILLISECONDS).callTimeout(2_500, TimeUnit.MILLISECONDS)
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build()
    }

    private val sourceExecutor = Executors.newFixedThreadPool(2) { runnable ->
        Thread(runnable, "mobile-web-source").apply { isDaemon = true }
    }

    private data class Probe(val code: Int, val type: String?, val location: String?, val cookies: List<String>)

    private suspend fun probeMedia(initialUrl: String, initialHeaders: Map<String, String>, rules: WebSniffRules.Snapshot): Result? {
        var url = initialUrl
        var headers = initialHeaders
        val visited = mutableSetOf<String>()
        repeat(6) {
            if (!visited.add(url) || rules.isExcluded(initialUrl, url) || rules.isAd(url)) return null
            val response = probe(url, headers) ?: return null
            withContext(Dispatchers.Main.immediate) {
                val cookies = CookieManager.getInstance()
                response.cookies.forEach { cookies.setCookie(url, it) }
            }
            if (response.code in 200..299 && MobileWebSniffRules.isMediaContentType(response.type)) {
                return withContext(Dispatchers.Main.immediate) {
                    Result(url, MobileWebSniffRules.playbackHeaders(initialUrl, url, initialUrl, headers, emptyMap(), "", CookieManager.getInstance().getCookie(url)))
                }
            }
            if (response.code !in setOf(301, 302, 303, 307, 308)) return null
            val next = response.location?.let { runCatching { URI(url).resolve(it).toString() }.getOrNull() }
                ?.let(MobileWebSniffRules::httpUrl) ?: return null
            headers = withContext(Dispatchers.Main.immediate) {
                MobileWebSniffRules.playbackHeaders(initialUrl, next, url, initialHeaders, emptyMap(), "", CookieManager.getInstance().getCookie(next))
            }
            url = next
        }
        return null
    }

    private suspend fun probe(url: String, headers: Map<String, String>): Probe? {
        val call = runCatching {
            val request = Request.Builder().url(url)
            headers.forEach { (name, value) -> request.header(name, value) }
            request.header("Range", "bytes=0-0").header("Accept-Encoding", "identity")
            probeClient.newCall(request.build())
        }.getOrNull() ?: return null
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, error: IOException) {
                    if (continuation.isActive) continuation.resume(null)
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = try {
                        Probe(response.code(), response.header("Content-Type"), response.header("Location"), response.headers("Set-Cookie"))
                    } finally {
                        call.cancel()
                        runCatching { response.close() }
                    }
                    if (continuation.isActive) continuation.resume(result)
                }
            })
        }
    }

    private fun emptyResponse() = WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
    private val PLAYER = Regex("player.*https?(?:://|%3[aA]%2[fF]%2[fF])")
    private val CHALLENGE_SCRIPT = """
        (function() {
          // Managed challenge pages still need to navigate, even if a nested widget already has a token.
          if (document.querySelector('#challenge-running,#challenge-stage,form#challenge-form')) return true;
          var widgets = document.querySelectorAll('.cf-turnstile');
          if (!widgets.length && !document.querySelector('iframe[src*="challenges.cloudflare.com"]')) return false;
          function hasToken(name) {
            var fields = document.getElementsByName(name);
            for (var i = 0; i < fields.length; i++) {
              if (typeof fields[i].value === 'string' && fields[i].value.trim()) return true;
            }
            return false;
          }
          if (hasToken('cf-turnstile-response')) return false;
          for (var i = 0; i < widgets.length; i++) {
            var name = widgets[i].getAttribute('data-response-field-name');
            if (name && hasToken(name)) return false;
          }
          try {
            if (window.turnstile && typeof window.turnstile.getResponse === 'function') {
              var token = window.turnstile.getResponse();
              if (typeof token === 'string' && token.trim()) return false;
            }
          } catch (e) {}
          return true;
        })();
    """.trimIndent()
    private val MEDIA_SCRIPT = """
        (function() {
          var result = [], visited = 0;
          function visit(win) {
            if (++visited > 16) return;
            try {
              var doc = win.document;
              var nodes = doc.querySelectorAll('video,audio');
              for (var i = 0; i < nodes.length; i++) {
                var media = nodes[i];
                var src = media.currentSrc || media.src || '';
                if (/^(https?|rtmps?):\/\//i.test(src)) result.push({url: src, page: doc.location.href});
                if (media.paused) {
                  media.muted = true;
                  var playing = media.play();
                  if (playing && playing.catch) playing.catch(function() {});
                }
              }
              for (var n = 0; n < win.frames.length; n++) visit(win.frames[n]);
            } catch (e) {}
          }
          visit(window);
          return JSON.stringify(result.slice(0, 24));
        })();
    """.trimIndent()
}
