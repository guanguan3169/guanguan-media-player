package com.github.tvbox.osc.mobile.data.push

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MobilePlayResolverTest {
    private class Backend : MobilePlayResolver.Backend {
        var config = MobilePlayResolver.Configuration()
        val sniffed = mutableListOf<Sniff>()
        val fetched = mutableListOf<Pair<String, Map<String, String>>>()
        val extensions = mutableListOf<Extension>()
        var sniff: suspend (Sniff) -> MobilePlayResolver.Result = { MobilePlayResolver.Result("https://cdn.example/movie.m3u8", it.headers, true) }
        var jsonResult: suspend (String) -> JSONObject = { JSONObject().put("url", "https://cdn.example/movie.mp4") }
        var extensionResult = JSONObject().put("url", "https://cdn.example/movie.mp4")

        override fun configuration() = config
        override fun proxyUrl(url: String) = url.replace("proxy://", "http://127.0.0.1:9978/proxy?")
        override suspend fun sniff(url: String, headers: Map<String, String>, timeoutMs: Long, sourceKey: String, click: String): MobilePlayResolver.Result {
            val request = Sniff(url, headers, sourceKey, click)
            sniffed += request
            return sniff(request)
        }
        override suspend fun json(url: String, headers: Map<String, String>): JSONObject {
            fetched += url to headers
            return jsonResult(url)
        }
        override suspend fun extension(parser: MobilePlayResolver.Parser, parsers: List<MobilePlayResolver.Parser>, flag: String, url: String): JSONObject {
            extensions += Extension(parser, parsers, flag, url)
            return extensionResult
        }
    }

    private data class Sniff(val url: String, val headers: Map<String, String>, val sourceKey: String, val click: String)
    private data class Extension(val parser: MobilePlayResolver.Parser, val parsers: List<MobilePlayResolver.Parser>, val flag: String, val url: String)

    private suspend fun resolve(json: JSONObject, backend: Backend, timeoutMs: Long = 1_000) = MobilePlayResolver.resolve(
        json, "site", "fallback", json.optString("url"), MobilePlayResolver.resultHeaders(json), timeoutMs, backend,
    )

    @Test fun directPlaybackStillUsesPlayUrlAndHeaders() = runBlocking {
        val backend = Backend()
        val result = resolve(JSONObject("""{"parse":0,"playUrl":"https://cdn.example/","url":"movie.mp4","header":{"Referer":"https://page.example"},"format":"hls"}"""), backend)
        assertEquals("https://cdn.example/movie.mp4", result.url)
        assertEquals("https://page.example", result.headers["Referer"])
        assertEquals("hls", result.headers["TVBox-Format"])
        assertFalse(result.parsed)
        assertTrue(backend.sniffed.isEmpty())
        assertTrue(backend.fetched.isEmpty())
    }

    @Test fun jsonPrefixOverridesDefaultParserAndKeepsSignedInputUnencoded() = runBlocking {
        val backend = Backend().apply {
            config = MobilePlayResolver.Configuration(defaultParser = MobilePlayResolver.Parser(url = "https://wrong.example/?url="))
        }
        val input = "https://video.example/watch?id=1&signature=a%2Bb"
        resolve(JSONObject().put("jx", 1).put("playUrl", "json:https://json.example/?url=").put("url", input), backend)
        assertEquals("https://json.example/?url=$input", backend.fetched.single().first)
        assertTrue(backend.sniffed.isEmpty())
    }

    @Test fun namedParserUsesConfiguredHeadersAndPlaybackClick() = runBlocking {
        val parser = MobilePlayResolver.Parser("网页", "https://parse.example/?url=", 0,
            """{"header":{"User-Agent":"Parser UA","X-Parser":"yes"}}""", "parserClick()")
        val backend = Backend().apply { config = MobilePlayResolver.Configuration(parsers = listOf(parser)) }
        resolve(JSONObject("""{"parse":1,"playUrl":"parse:网页","url":"https://video.example/watch","click":"playClick()","header":{"Cookie":"source=secret","User-Agent":"Source UA"}}"""), backend)
        val request = backend.sniffed.single()
        assertEquals(mapOf("User-Agent" to "Parser UA", "X-Parser" to "yes"), request.headers)
        assertEquals("site", request.sourceKey)
        assertEquals("playClick()", request.click)
    }

    @Test fun vipFlagAndJxRouteThroughDefaultParser() = runBlocking {
        val parser = MobilePlayResolver.Parser("默认", "https://parse.example/?url=", 0)
        val backend = Backend().apply { config = MobilePlayResolver.Configuration(defaultParser = parser, vipFlags = listOf("vip")) }
        resolve(JSONObject("""{"parse":1,"flag":"vip","url":"https://video.example/watch"}"""), backend)
        resolve(JSONObject("""{"parse":0,"jx":1,"url":"https://video.example/watch"}"""), backend)
        assertEquals(2, backend.sniffed.size)
        assertTrue(backend.sniffed.all { it.url == "https://parse.example/?url=https://video.example/watch" })
    }

    @Test fun nestedJsonCanReturnAnotherPageWithItsOwnHeaders() = runBlocking {
        val backend = Backend().apply {
            jsonResult = { JSONObject("""{"User-Agent":"Top UA","data":{"url":"video://https://embed.example/watch","header":{"user-agent":"Actual UA"},"Cookie":"media=ok","Referer":"https://video.example","click":"start()"}}""") }
        }
        resolve(JSONObject("""{"parse":1,"playUrl":"json:https://parse.example/?url=","url":"https://video.example/watch"}"""), backend)
        val request = backend.sniffed.single()
        assertEquals("https://embed.example/watch", request.url)
        assertEquals("Actual UA", request.headers.entries.single { it.key.equals("User-Agent", true) }.value)
        assertEquals("media=ok", request.headers["Cookie"])
        assertEquals("start()", request.click)
    }

    @Test fun jsonWithoutHeadersKeepsConfiguredParserHeaders() = runBlocking {
        val parser = MobilePlayResolver.Parser("json", "https://parse.example/?url=", 1, """{"header":{"Referer":"https://parse.example/"}}""")
        val backend = Backend().apply { config = MobilePlayResolver.Configuration(defaultParser = parser) }
        val result = resolve(JSONObject("""{"jx":1,"url":"https://video.example/watch"}"""), backend)
        assertEquals("https://parse.example/", result.headers["Referer"])
    }

    @Test fun formatOnlyJsonKeepsConfiguredHttpHeadersForSecondStageSniffing() = runBlocking {
        val parser = MobilePlayResolver.Parser("json", "https://parse.example/?url=", 1,
            """{"header":{"Referer":"https://parse.example/","User-Agent":"Parser UA"}}""")
        val backend = Backend().apply {
            config = MobilePlayResolver.Configuration(defaultParser = parser)
            jsonResult = { JSONObject("""{"url":"https://video.example/watch","parse":1,"format":"hls"}""") }
        }
        val result = resolve(JSONObject("""{"jx":1,"url":"https://video.example/id"}"""), backend)
        assertEquals(mapOf("Referer" to "https://parse.example/", "User-Agent" to "Parser UA", "TVBox-Format" to "hls"), backend.sniffed.single().headers)
        assertEquals("hls", result.headers["TVBox-Format"])
    }

    @Test fun formatOnlyParserConfigurationKeepsOriginalHttpHeaders() = runBlocking {
        val parser = MobilePlayResolver.Parser("网页", "https://parse.example/?url=", 0, """{"format":"dash"}""")
        val backend = Backend().apply { config = MobilePlayResolver.Configuration(defaultParser = parser) }
        resolve(JSONObject("""{"jx":1,"url":"https://video.example/id","header":{"Referer":"https://source.example/","User-Agent":"Source UA"},"format":"hls"}"""), backend)
        assertEquals(mapOf("Referer" to "https://source.example/", "User-Agent" to "Source UA", "TVBox-Format" to "dash"), backend.sniffed.single().headers)
    }

    @Test fun secondStageSniffInheritsPlaybackOrParserClickUnlessJsonOverridesIt() = runBlocking {
        for (type in listOf(1, 2, 3)) {
            val parser = MobilePlayResolver.Parser("解析", "https://parse.example/?url=", type, click = "#parser-play")
            val backend = Backend().apply {
                config = MobilePlayResolver.Configuration(defaultParser = parser)
                jsonResult = { JSONObject("""{"url":"https://video.example/watch","parse":1}""") }
                extensionResult = JSONObject("""{"url":"https://video.example/watch","parse":1}""")
            }
            val input = JSONObject("""{"jx":1,"url":"https://video.example/id"}""")
            resolve(input, backend)
            assertEquals("#parser-play", backend.sniffed.last().click)
            input.put("click", "#source-play")
            resolve(input, backend)
            assertEquals("#source-play", backend.sniffed.last().click)
            backend.jsonResult = { JSONObject("""{"data":{"url":"https://video.example/watch","parse":1,"click":"#json-play"}}""") }
            backend.extensionResult = JSONObject("""{"data":{"url":"https://video.example/watch","parse":1,"click":"#json-play"}}""")
            resolve(input, backend)
            assertEquals("#json-play", backend.sniffed.last().click)
        }
    }

    @Test fun topLevelJsonUrlTakesPriorityAndJxResultStillSniffs() = runBlocking {
        val backend = Backend().apply {
            jsonResult = { JSONObject("""{"url":"https://correct.example/watch","jx":1,"data":{"url":"https://unused.example/movie.mp4"}}""") }
        }
        resolve(JSONObject("""{"parse":1,"playUrl":"json:https://parse.example/?url=","url":"https://video.example/watch"}"""), backend)
        assertEquals("https://correct.example/watch", backend.sniffed.single().url)
    }

    @Test fun extensionTypesReceiveConfigurationFlagAndCanReturnProxyWebPages() = runBlocking {
        for (type in listOf(2, 3)) {
            val parser = MobilePlayResolver.Parser("插件", "Custom", type)
            val backend = Backend().apply {
                config = MobilePlayResolver.Configuration(parsers = listOf(parser), defaultParser = parser)
                extensionResult = JSONObject("""{"parse":1,"url":"proxy://do=parser","ua":"Extension UA"}""")
            }
            resolve(JSONObject("""{"jx":1,"flag":"vip","url":"https://video.example/watch"}"""), backend)
            assertEquals(type, backend.extensions.single().parser.type)
            assertEquals("vip", backend.extensions.single().flag)
            assertEquals("http://127.0.0.1:9978/proxy?do=parser", backend.sniffed.single().url)
            assertEquals("Extension UA", backend.sniffed.single().headers["User-Agent"])
        }
    }

    @Test fun superParserRacesMatchingJsonAndWebAndCancelsTheLoser() = runBlocking {
        val started = CompletableDeferred<Unit>()
        var webCancelled = false
        val backend = Backend().apply {
            config = MobilePlayResolver.Configuration(defaultParser = MobilePlayResolver.Parser(type = 4), parsers = listOf(
                MobilePlayResolver.Parser("网页", "https://web.example/?url=", 0, """{"flag":["vip"]}""", "play()"),
                MobilePlayResolver.Parser("json", "https://json.example/?url=", 1, """{"flag":["vip"]}"""),
                MobilePlayResolver.Parser("other", "https://unused.example/?url=", 1, """{"flag":["other"]}"""),
            ))
            sniff = {
                started.complete(Unit)
                try { delay(60_000); error("must be cancelled") } finally { webCancelled = true }
            }
            jsonResult = { started.await(); JSONObject().put("url", "https://cdn.example/winner.mp4") }
        }
        val result = resolve(JSONObject("""{"jx":1,"flag":"vip","url":"https://video.example/watch"}"""), backend)
        assertEquals("https://cdn.example/winner.mp4", result.url)
        assertTrue(webCancelled)
        assertEquals(1, backend.fetched.size)
        assertTrue(backend.fetched.single().first.startsWith("https://json.example/"))
        assertEquals("", backend.sniffed.single().sourceKey)
        assertEquals("play()", backend.sniffed.single().click)
    }

    @Test fun superParserFallsBackPerTypeAndWaitsPastIndividualFailures() = runBlocking {
        val backend = Backend().apply {
            config = MobilePlayResolver.Configuration(defaultParser = MobilePlayResolver.Parser(type = 4), parsers = listOf(
                MobilePlayResolver.Parser("网页", "https://web.example/?url=", 0, """{"flag":["other"]}"""),
                MobilePlayResolver.Parser("json", "https://json.example/?url=", 1, """{"flag":["vip"]}"""),
            ))
            jsonResult = { throw IOException("unavailable") }
            sniff = { delay(20); MobilePlayResolver.Result("https://cdn.example/fallback.mp4", emptyMap(), true) }
        }
        val result = resolve(JSONObject("""{"jx":1,"flag":"vip","url":"https://video.example/watch"}"""), backend)
        assertEquals("https://cdn.example/fallback.mp4", result.url)
        assertEquals(1, backend.fetched.size)
        assertEquals(1, backend.sniffed.size)
    }

    @Test fun timeoutIsAPlaybackFailureAndCallerCancellationStillPropagates() = runBlocking {
        val backend = Backend().apply { jsonResult = { delay(60_000); error("unreachable") } }
        val json = JSONObject("""{"parse":1,"url":"https://video.example/watch"}""")
        try {
            resolve(JSONObject(json.toString()).put("playUrl", "json:https://parse.example/?url="), backend, 30)
            error("expected timeout")
        } catch (error: IOException) {
            assertTrue(error.message.orEmpty().contains("超时"))
        }
        val entered = CompletableDeferred<Unit>()
        var cancelled = false
        backend.sniff = { entered.complete(Unit); delay(60_000); error("unreachable") }
        val job = launch {
            try { resolve(json, backend) } catch (error: CancellationException) { cancelled = true; throw error }
        }
        entered.await()
        job.cancelAndJoin()
        assertTrue(cancelled)
    }

    @Test fun verificationCanOutliveNetworkTimeoutWithoutOuterCancellation() = runBlocking {
        val backend = Backend().apply {
            // A real sniff backend pauses its own timer while the verification dialog is open.
            sniff = { delay(80); MobilePlayResolver.Result("https://cdn.example/verified.mp4", emptyMap(), true) }
            jsonResult = { JSONObject("""{"parse":1,"url":"https://verify.example/watch"}""") }
        }
        val result = resolve(JSONObject("""{"parse":1,"playUrl":"json:https://parse.example/?url=","url":"https://video.example/watch"}"""), backend, 20)
        assertEquals("https://cdn.example/verified.mp4", result.url)
    }

    @Test fun parsedResultCarriesTheParserNameForThePlayerToast() = runBlocking {
        val parser = MobilePlayResolver.Parser("默认", "https://parse.example/?url=", 0)
        val backend = Backend().apply { config = MobilePlayResolver.Configuration(defaultParser = parser) }
        assertEquals("默认", resolve(JSONObject("""{"jx":1,"url":"https://video.example/watch"}"""), backend).from)
        assertEquals("", resolve(JSONObject("""{"parse":0,"playUrl":"https://cdn.example/","url":"movie.mp4"}"""), Backend()).from)
    }

    @Test fun reparseRunsTheChosenParserOnTheOriginalPage() = runBlocking {
        val json = MobilePlayResolver.Parser("JSON", "https://json.example/?url=", 1)
        val web = MobilePlayResolver.Parser("网页", "https://web.example/?url=", 0)
        val backend = Backend().apply {
            config = MobilePlayResolver.Configuration(parsers = listOf(json, web), defaultParser = web)
        }
        val result = MobilePlayResolver.reparse(
            pageUrl = "https://video.example/watch", sourceKey = "site", flag = "vip",
            headers = emptyMap(), click = "", target = MobilePlayResolver.ParseTarget.Named("JSON"),
            timeoutMs = 1_000, backend = backend,
        )
        assertEquals("https://json.example/?url=https://video.example/watch", backend.fetched.single().first)
        assertTrue(backend.sniffed.isEmpty())
        assertEquals("JSON", result.from)
        assertTrue(result.parsed)
    }

    @Test fun reparseDefaultUsesTheConfiguredDefaultParser() = runBlocking {
        val web = MobilePlayResolver.Parser("网页", "https://web.example/?url=", 0)
        val backend = Backend().apply { config = MobilePlayResolver.Configuration(parsers = listOf(web), defaultParser = web) }
        val result = MobilePlayResolver.reparse(
            pageUrl = "https://video.example/watch", sourceKey = "site", flag = "",
            headers = mapOf("Referer" to "https://page.example/"), click = "play()",
            target = MobilePlayResolver.ParseTarget.Default, timeoutMs = 1_000, backend = backend,
        )
        val request = backend.sniffed.single()
        assertEquals("https://web.example/?url=https://video.example/watch", request.url)
        assertEquals("https://page.example/", request.headers["Referer"])
        assertEquals("play()", request.click)
        assertEquals("网页", result.from)
    }

    @Test fun onlyParseListPathsAreSwitchableLikeTheTvBar() = runBlocking {
        val web = MobilePlayResolver.Parser("网页", "https://web.example/?url=", 0, """{"flag":["vip"]}""")
        val json = MobilePlayResolver.Parser("JSON", "https://json.example/?url=", 1)
        val backend = Backend().apply {
            config = MobilePlayResolver.Configuration(parsers = listOf(web, json), defaultParser = web, vipFlags = listOf("vip"))
        }
        assertTrue(resolve(JSONObject("""{"jx":1,"url":"https://video.example/watch"}"""), backend).switchable)
        assertTrue(resolve(JSONObject("""{"parse":1,"flag":"vip","url":"https://video.example/watch"}"""), backend).switchable)
        assertFalse(resolve(JSONObject("""{"parse":1,"playUrl":"https://parse.example/?url=","url":"https://video.example/watch"}"""), backend).switchable)
        assertFalse(resolve(JSONObject("""{"parse":1,"playUrl":"json:https://json.example/?url=","url":"https://video.example/watch"}"""), backend).switchable)
        assertFalse(resolve(JSONObject("""{"parse":1,"playUrl":"parse:网页","url":"https://video.example/watch"}"""), backend).switchable)
        assertFalse(resolve(JSONObject("""{"parse":0,"playUrl":"https://cdn.example/","url":"movie.mp4"}"""), backend).switchable)
    }

    @Test fun reparseDirectSkipsParsersAndKeepsThePageAddress() = runBlocking {
        val web = MobilePlayResolver.Parser("网页", "https://web.example/?url=", 0)
        val backend = Backend().apply { config = MobilePlayResolver.Configuration(defaultParser = web) }
        val result = MobilePlayResolver.reparse(
            pageUrl = "video://https://video.example/watch", sourceKey = "site", flag = "",
            headers = emptyMap(), click = "", target = MobilePlayResolver.ParseTarget.Direct,
            timeoutMs = 1_000, backend = backend,
        )
        assertEquals("https://video.example/watch", result.url)
        assertFalse(result.parsed)
        assertEquals("", result.from)
        assertTrue(result.switchable)
        assertTrue(backend.sniffed.isEmpty())
        assertTrue(backend.fetched.isEmpty())
    }

    @Test fun reparseWithoutANamedParserFails() = runBlocking {
        val backend = Backend().apply { config = MobilePlayResolver.Configuration(parsers = listOf(MobilePlayResolver.Parser("网页", "https://web.example/?url=", 0))) }
        val error = runCatching {
            MobilePlayResolver.reparse(
                pageUrl = "https://video.example/watch", sourceKey = "site", flag = "",
                headers = emptyMap(), click = "", target = MobilePlayResolver.ParseTarget.Named("不存在"),
                timeoutMs = 1_000, backend = backend,
            )
        }.exceptionOrNull()
        assertTrue(error is IOException)
        assertTrue(error?.message.orEmpty().contains("不存在"))
    }

    @Test fun optionsListDefaultThenConfiguredParsersThenDirect() {
        val backend = Backend().apply {
            config = MobilePlayResolver.Configuration(
                parsers = listOf(
                    MobilePlayResolver.Parser("JSON", "https://json.example/?url=", 1),
                    MobilePlayResolver.Parser("网页", "https://web.example/?url=", 0),
                    MobilePlayResolver.Parser("JSON", "https://dup.example/?url=", 1),
                    MobilePlayResolver.Parser("", "https://blank.example/?url=", 0),
                ),
                defaultParser = MobilePlayResolver.Parser("默认", "https://default.example/?url=", 0),
            )
        }
        val options = MobilePlayResolver.options(backend.config)
        assertEquals(listOf("自动解析", "JSON", "网页", "直连"), options.map { it.label })
        assertEquals(listOf("壳子解析优先", "接口解析 · JSON", "接口解析 · 网页", "不解析，直接播原始地址"), options.map { it.detail })
        assertEquals(MobilePlayResolver.ParseTarget.Direct, options.last().target)
    }
}
