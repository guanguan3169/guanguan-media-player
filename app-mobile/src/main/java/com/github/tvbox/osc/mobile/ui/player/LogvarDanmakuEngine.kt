package com.github.tvbox.osc.mobile.ui.player

import android.content.Context
import android.util.Log
import com.whl.quickjs.wrapper.JSCallFunction
import com.whl.quickjs.wrapper.JSFunction
import com.whl.quickjs.wrapper.JSObject
import com.whl.quickjs.wrapper.QuickJSContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Timer
import java.util.TimerTask
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
* 本地 LogVar 弹幕引擎（personal.44 根治）：
* 引擎 assets/logvar/logvar.js 来自 maoxiaoc/LogVar（AGPL-3.0，个人自用），
* 进程内直连腾讯/爱奇艺/芒果/B站/优酷等平台，不再靠远程接口猜拼法。
* 宿主桥：Widget.http.get/post（OkHttp 异步 + JS Promise）、Widget.storage（SharedPreferences）、
* Widget.tmdb 不提供（引擎自带降级回退标题搜索）。setTimeout/clearTimeout/console 一并补齐。
* 所有 JS 调用串行在单线程 executor 上，HTTP 回调回投同一线程 resolve。
*/
internal object LogvarDanmakuEngine {

private const val TAG = "LogvarEngine"
const val LOCAL_API_URL = "local://logvar"

data class Anime(
val animeId: String,
val title: String,
val source: String,
val typeDescription: String,
val episodeCount: Int,
val imageUrl: String,
)

data class Episode(
val episodeId: String,
val title: String,
val number: String,
)

private val executor = Executors.newSingleThreadExecutor { r ->
Thread(r, "logvar-engine").apply { isDaemon = true}
}
private val timer = Timer("logvar-timer", true)
private val timerSeq = AtomicInteger(0)
private val timerTasks = mutableMapOf<Int, TimerTask>()

@Volatile
private var appContext: Context? = null

@Volatile
private var ctx: QuickJSContext? = null

@Volatile
private var loadError: String? = null

private val httpClient: OkHttpClient by lazy {
OkHttpClient.Builder()
.connectTimeout(15, TimeUnit.SECONDS)
.readTimeout(30, TimeUnit.SECONDS)
.writeTimeout(15, TimeUnit.SECONDS)
.build()
}
private val noRedirectClient: OkHttpClient by lazy {
httpClient.newBuilder().followRedirects(false).followSslRedirects(false).build()
}

fun init(context: Context) {
if (appContext == null) appContext = context.applicationContext
}

/** 引擎是否可用（首次调用时懒加载，加载失败记原因） */
fun isAvailable(): Boolean {
ensureLoaded()
return ctx!= null
}

fun lastError(): String? = loadError

@Synchronized
private fun ensureLoaded() {
val context = appContext
if (context == null) {
loadError = "引擎未初始化"
return
}
val latch = CountDownLatch(1)
executor.execute {
try {
// executor 线程若曾因异常被替换，旧 ctx 绑死旧线程不可用，丢弃重建
val existing = ctx
if (existing != null && existing.currentThreadId != Thread.currentThread().id) {
Log.w(TAG, "engine thread changed, rebuilding context")
ctx = null
loadError = null
}
if (ctx == null && loadError == null) {
val context2 = QuickJSContext.create()
ctx = context2
context2.setConsole(object: QuickJSContext.Console {
override fun log(s: String) { Log.i(TAG, s)}
override fun info(s: String) { Log.i(TAG, s)}
override fun warn(s: String) { Log.w(TAG, s)}
override fun error(s: String) { Log.e(TAG, s)}
})
bindHost(context2)
context2.evaluate(HOST_SHIM)
val script = context.assets.open("logvar/logvar.js").bufferedReader(Charsets.UTF_8).readText()
context2.evaluate(script)
val kind = context2.evaluate("typeof searchDanmu")?.toString()
if (kind != "function") throw IOException("searchDanmu 未定义（typeof=$kind）")
Log.i(TAG, "logvar engine loaded, ${script.length} chars")
}
} catch (t: Throwable) {
loadError = "引擎加载失败：${t.javaClass.simpleName}: ${t.message}"
Log.e(TAG, "load failed", t)
runCatching { ctx?.destroy()}
ctx = null
} finally {
latch.countDown()
}
}
if (!latch.await(30, TimeUnit.SECONDS) && ctx == null && loadError == null) {
loadError = "引擎加载超时（30秒）"
}
}

private fun bindHost(context: QuickJSContext) {
val global = context.globalObject
// __hostHttp(method, url, optionsJson, body, resolve, reject)
context.setProperty(global, "__hostHttp", object: JSCallFunction {
override fun call(vararg args: Any?): Any? {
val method = args.getOrNull(0)?.toString()?: "GET"
val url = args.getOrNull(1)?.toString()?: ""
val optionsJson = args.getOrNull(2)?.toString()?: "{}"
val body = args.getOrNull(3)?.toString()?: ""
val resolve = args.getOrNull(4) as? JSFunction
val reject = args.getOrNull(5) as? JSFunction
resolve?.hold()
reject?.hold()
httpRequest(method, url, optionsJson, body, resolve, reject)
return null
}
})
context.setProperty(global, "__hostStorageGet", object: JSCallFunction {
override fun call(vararg args: Any?): Any? {
val key = args.getOrNull(0)?.toString()?: return null
return prefs().getString(key, null)
}
})
context.setProperty(global, "__hostStorageSet", object: JSCallFunction {
override fun call(vararg args: Any?): Any? {
val key = args.getOrNull(0)?.toString()?: return null
val value = args.getOrNull(1)?.toString()
prefs().edit().putString(key, value).apply()
return null
}
})
context.setProperty(global, "setTimeout", object: JSCallFunction {
override fun call(vararg args: Any?): Any? {
val func = args.getOrNull(0) as? JSFunction?: return 0
val delay = (args.getOrNull(1) as? Number)?.toLong() ?: args.getOrNull(1)?.toString()?.toDoubleOrNull()?.toLong() ?: 0L
func.hold()
val id = timerSeq.incrementAndGet()
val task = object: TimerTask() {
override fun run() {
synchronized(timerTasks) { timerTasks.remove(id)}
executor.execute {
runCatching { func.call()}
runCatching { func.release()}
}
}
}
synchronized(timerTasks) { timerTasks[id] = task}
timer.schedule(task, delay.coerceAtLeast(0L))
return id
}
})
context.setProperty(global, "clearTimeout", object: JSCallFunction {
override fun call(vararg args: Any?): Any? {
val id = (args.getOrNull(0) as? Number)?.toInt() ?: args.getOrNull(0)?.toString()?.toDoubleOrNull()?.toInt() ?: return null
synchronized(timerTasks) { timerTasks.remove(id)}?.cancel()
return null
}
})
}

private fun prefs() = appContext!!.getSharedPreferences("logvar_storage", Context.MODE_PRIVATE)

private fun httpRequest(
method: String,
url: String,
optionsJson: String,
body: String,
resolve: JSFunction?,
reject: JSFunction?,
) {
fun fail(message: String) {
executor.execute {
runCatching { reject?.call(message)}
runCatching { resolve?.release()}
runCatching { reject?.release()}
}
}
try {
val options = runCatching { JSONObject(optionsJson)}.getOrNull()?: JSONObject()
var finalUrl = url
val params = options.optJSONObject("params")
if (params != null && params.length() > 0) {
val pairs = mutableListOf<String>()
val pkeys = params.keys()
while (pkeys.hasNext()) {
val k = pkeys.next()
pairs += java.net.URLEncoder.encode(k, "UTF-8") + "=" +
java.net.URLEncoder.encode(params.optString(k), "UTF-8")
}
finalUrl += (if (finalUrl.contains('?')) "&" else "?") + pairs.joinToString("&")
}
val builder = Request.Builder().url(sanitizeUrl(finalUrl))
val headers = options.optJSONObject("headers")
if (headers!= null) {
val keys = headers.keys()
while (keys.hasNext()) {
val key = keys.next()
val value = headers.optString(key)
if (value.isNotEmpty()) runCatching { builder.header(key, value)}
}
}
if (builder.build().header("User-Agent") == null) {
builder.header(
"User-Agent",
"Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
)
}
if (method.equals("POST", ignoreCase = true)) {
val contentType = headers?.optString("Content-Type")?.takeIf { it.isNotBlank()}
?: "application/json; charset=utf-8"
builder.post(RequestBody.create(MediaType.parse(contentType), body))
} else {
builder.get()
}
val timeoutMs = options.optLong("timeout", 0L)
var client = if (options.optBoolean("allow_redirects", true)) httpClient else noRedirectClient
if (timeoutMs > 0) {
client = client.newBuilder()
.connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
.readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
.writeTimeout(timeoutMs, TimeUnit.MILLISECONDS)
.build()
}
client.newCall(builder.build()).enqueue(object: Callback {
override fun onFailure(call: Call, e: IOException) {
fail(e.message?: "网络错误")
}

override fun onResponse(call: Call, response: Response) {
val data = runCatching { response.body()?.string()}.getOrNull()?: ""
val result = JSONObject()
result.put("status", response.code())
result.put("data", data)
val headersJson = JSONObject()
for (name in response.headers().names()) {
headersJson.put(name.lowercase(), response.header(name)?: "")
}
result.put("headers", headersJson)
executor.execute {
if (resolve!= null) {
runCatching { resolve.call(result.toString())}
.onFailure { Log.w(TAG, "http resolve failed: ${it.message}") }
}
runCatching { resolve?.release()}
runCatching { reject?.release()}
}
}
})
} catch (t: Throwable) {
fail(t.message?: "请求失败")
}
}

/** OkHttp 对空格/竖线/花括号等字符直接抛错，逐字百分号编码救回（中文 query 同样编码） */
private fun sanitizeUrl(url: String): String {
val sb = StringBuilder()
for (ch in url) {
if (ch.code > 127 || ch == ' ' || ch == '|' || ch == '{' || ch == '}' || ch == '"' || ch == '<' || ch == '>' || ch == '\\' || ch == '^' || ch == '`') {
for (b in ch.toString().toByteArray(Charsets.UTF_8)) {
sb.append('%').append(String.format("%02X", b.toInt() and 0xFF))
}
} else {
sb.append(ch)
}
}
return sb.toString()
}

/** 调用引擎函数并等 Promise 结果，返回 JSON 字符串；失败抛异常带原因 */
private fun callEngine(name: String, params: JSONObject, timeoutSeconds: Long = 90): String {
ensureLoaded()
val context = ctx?: throw IOException(loadError?: "本地弹幕引擎不可用")
val latch = CountDownLatch(1)
var resultJson: String? = null
var error: String? = null
executor.execute {
try {
val function = context.globalObject.getJSFunction("__callEngine")
?: throw IOException("引擎桥缺少 __callEngine")
val onOk = object: JSCallFunction {
override fun call(vararg args: Any?): Any? {
resultJson = args.getOrNull(0)?.toString() ?: "null"
latch.countDown()
return null
}
}
val onErr = object: JSCallFunction {
override fun call(vararg args: Any?): Any? {
error = args.getOrNull(0)?.toString()?.ifBlank { null } ?: "引擎错误"
latch.countDown()
return null
}
}
try {
function.call(name, params.toString(), onOk, onErr)
} finally {
function.release()
}
} catch (t: Throwable) {
error = "${t.javaClass.simpleName}: ${t.message}"
latch.countDown()
}
}
if (!latch.await(timeoutSeconds, TimeUnit.SECONDS)) {
throw IOException("本地引擎超时（${timeoutSeconds}秒，$name）")
}
error?.let { throw IOException(it)}
return resultJson?: "null"
}

private fun baseParams(title: String, episodeName: String): JSONObject {
val params = JSONObject()
params.put("title", title)
params.put("seriesName", title)
if (episodeName.isNotBlank()) {
params.put("episode", episodeName)
params.put("episodeName", episodeName)
episodeNumberOf(episodeName)?.let { params.put("episodeNumber", it)}
}
return params
}

/** 集号：先认「第N集/期/话」，摘日期再取数字，避免 2026-11-05 第4期上 拼成大数 */
internal fun episodeNumberOf(name: String): Int? {
Regex("""第\s*(\d+)\s*[集期话話回]""").find(name)?.let {
return it.groupValues[1].toIntOrNull()
}
Regex("""\bS\d+E(\d+)\b""", RegexOption.IGNORE_CASE).find(name)?.let {
return it.groupValues[1].toIntOrNull()
}
val stripped = name.replace(Regex("""\d{4}[-/.]\d{1,2}[-/.]\d{1,2}"""), " ")
return Regex("""\d+""").find(stripped)?.value?.toIntOrNull()
}

fun search(title: String, episodeName: String = ""): List<Anime> {
val json = JSONObject(callEngine("searchDanmu", baseParams(title, episodeName)))
val animes = json.optJSONArray("animes")?: return emptyList()
val list = mutableListOf<Anime>()
for (i in 0 until animes.length()) {
val obj = animes.optJSONObject(i)?: continue
val id = obj.opt("animeId")?.toString().orEmpty()
if (id.isBlank() || obj.optString("animeTitle").contains("未匹配到资源")) continue
list += Anime(
animeId = id,
title = cleanTitle(obj.optString("animeTitle")),
source = obj.optString("source"),
typeDescription = obj.optString("typeDescription").ifBlank { obj.optString("type")},
episodeCount = obj.optInt("episodeCount", 0),
imageUrl = obj.optString("imageUrl"),
)
}
return list
}

fun detail(animeId: String, title: String, episodeName: String = ""): List<Episode> {
val params = baseParams(title, episodeName)
params.put("animeId", animeId)
val text = callEngine("getDetailById", params)
val array = runCatching { JSONArray(text)}.getOrNull()?: return emptyList()
val list = mutableListOf<Episode>()
for (i in 0 until array.length()) {
val obj = array.optJSONObject(i)?: continue
list += Episode(
episodeId = obj.opt("episodeId")?.toString().orEmpty(),
title = obj.optString("episodeTitle").replace(Regex("【[^】]*】\\s*"), "").trim(),
number = obj.opt("episodeNumber")?.toString().orEmpty(),
)
}
return list
}

/** 取弹幕并转羊壳 XML 格式；0 条返回空串 */
fun commentsXml(episodeId: String, title: String, episodeName: String = ""): String {
val params = baseParams(title, episodeName)
params.put("commentId", episodeId)
val json = JSONObject(callEngine("getCommentsById", params, timeoutSeconds = 120))
val comments = json.optJSONArray("comments")?: return ""
return commentsToXml(comments)
}

internal fun commentsToXml(comments: JSONArray): String {
val sb = StringBuilder()
sb.append("""<?xml version="1.0" encoding="UTF-8"?><i>""")
var count = 0
for (i in 0 until comments.length()) {
val obj = comments.optJSONObject(i)?: continue
val p = obj.optString("p")
val m = obj.optString("m")
if (p.isBlank() || m.isBlank()) continue
val time = p.substringBefore(',').toDoubleOrNull()?: continue
if (time < 0) continue
// p 形态：时间,模式,颜色,[来源] → 羊壳认 时间,模式,字号,颜色,时间戳,池,用户,行号
val parts = p.split(',')
val mode = parts.getOrNull(1)?.trim()?.toIntOrNull()?: 1
val color = parts.getOrNull(2)?.trim()?.toLongOrNull()?: 16777215L
sb.append("<d p=\"")
.append(time).append(',').append(mode).append(",25,").append(color)
.append(",0,0,logvar,").append(count)
.append("\">").append(escapeXml(m)).append("</d>")
count++
if (count >= 30000) break
}
sb.append("</i>")
return if (count == 0) "" else sb.toString()
}

private fun escapeXml(text: String): String = text
.replace("&", "&amp;")
.replace("<", "&lt;")
.replace(">", "&gt;")
.replace("\"", "&quot;")

private fun cleanTitle(raw: String): String = raw
.replace(Regex("【[^】]*】"), "")
.replace(Regex("\\s*from\\s+\\S+\\s*$"), "")
.replace(Regex("\\(\\d{4}\\)\\s*$"), "")
.trim()

/**
* 自动匹配：搜索 → 选番（标题相似）→ 选集（日期/期数/上下期打分）→ 取弹幕 XML。
* 成功返回 XML，失败抛异常带原因（上层落远程兜底并提示）。
*/
fun autoMatch(title: String, episodeName: String): String {
val animes = search(title, episodeName)
if (animes.isEmpty()) throw IOException("本地引擎未搜到「$title」")
val anime = animes.maxByOrNull { titleScore(title, it.title)}?: animes.first()
val episodes = detail(anime.animeId, title, episodeName)
if (episodes.isEmpty()) throw IOException("本地引擎无分集（${anime.title}）")
val episode = pickEpisode(episodes, episodeName)
?: throw IOException("本地引擎集数对不上（共${episodes.size}集）")
val xml = commentsXml(episode.episodeId, title, episodeName)
if (xml.isBlank()) throw IOException("本地引擎该集 0 条弹幕（${episode.title}）")
Log.i(TAG, "autoMatch ok title=$title ep=${episode.title} xml=${xml.length}")
return xml
}

internal fun titleScore(query: String, candidate: String): Int {
val q = query.replace(Regex("[\\s·:：\\-—_()（）]"), "")
val c = candidate.replace(Regex("[\\s·:：\\-—_()（）]"), "")
return when {
q.isEmpty() || c.isEmpty() -> 0
q == c -> 100
c.startsWith(q) || q.startsWith(c) -> 80
c.contains(q) || q.contains(c) -> 60
else -> q.count { c.contains(it)} * 10 / q.length.coerceAtLeast(1)
}
}

internal fun pickEpisode(episodes: List<Episode>, episodeName: String): Episode? {
if (episodes.size == 1) return episodes.first()
val date = Regex("""(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})""").find(episodeName)?.let {
"%04d-%02d-%02d".format(it.groupValues[1].toInt(), it.groupValues[2].toInt(), it.groupValues[3].toInt())
}
val number = episodeNumberOf(episodeName)
val part = when {
episodeName.contains("上") -> "上"
episodeName.contains("中") -> "中"
episodeName.contains("下") -> "下"
else -> null
}
fun score(ep: Episode): Int {
var s = 0
if (date!= null && ep.title.contains(date)) s += 100
val epNumber = episodeNumberOf(ep.title)
if (number!= null && epNumber == number) s += 50
if (part!= null && ep.title.contains("期$part")) s += 30
if (part!= null && ep.title.contains(part)) s += 5
// 电视剧集号：episodeNumber 顺序号与集号相等
if (number!= null && ep.number.toIntOrNull() == number) s += 40
return s
}
val best = episodes.maxByOrNull { score(it)}?: return null
if (score(best) > 0) return best
// 都对不上：集号最接近一集（差≤2）兜底
if (number!= null) {
val near = episodes.minByOrNull { ep ->
val n = ep.number.toIntOrNull()?: episodeNumberOf(ep.title)?: Int.MAX_VALUE
kotlin.math.abs(n - number)
}
val nearNumber = near?.number?.toIntOrNull()?: near?.let { episodeNumberOf(it.title)}
if (near!= null && nearNumber!= null && kotlin.math.abs(nearNumber - number) <= 2) return near
}
return null
}

private const val HOST_SHIM = """
function __normalizeOptions(options) {
var o = options || {};
var headers = {};
var h = o.headers;
if (h) {
if (typeof h.forEach === 'function') { h.forEach(function(v, k) { headers[k] = v; }); }
else { for (var k in h) headers[k] = h[k]; }
}
var out = { headers: headers };
if (o.timeout != null) out.timeout = o.timeout;
if (o.allow_redirects != null) out.allow_redirects = o.allow_redirects;
if (o.params != null) out.params = o.params;
return out;
}
function __bodyText(body, options) {
if (body == null) return '';
if (typeof body === 'string') return body;
var ct = '';
var h = (options && options.headers) || {};
for (var k in h) { if (k.toLowerCase() === 'content-type') ct = String(h[k]); }
if (ct.indexOf('application/x-www-form-urlencoded') >= 0) {
var pairs = [];
for (var key in body) pairs.push(encodeURIComponent(key) + '=' + encodeURIComponent(body[key] == null ? '' : body[key]));
return pairs.join('&');
}
return JSON.stringify(body);
}
var Widget = {
http: {
get: function(url, options) {
return new Promise(function(resolve, reject) {
__hostHttp('GET', String(url), JSON.stringify(__normalizeOptions(options)), '',
function(text) { try { resolve(JSON.parse(text)); } catch (e) { reject(e); } }, reject);
});
},
post: function(url, body, options) {
return new Promise(function(resolve, reject) {
__hostHttp('POST', String(url), JSON.stringify(__normalizeOptions(options)), __bodyText(body, options),
function(text) { try { resolve(JSON.parse(text)); } catch (e) { reject(e); } }, reject);
});
}
},
storage: {
get: function(key) { return __hostStorageGet(String(key));},
set: function(key, value) { __hostStorageSet(String(key), value == null? null: String(value));}
}
};
function __callEngine(name, paramsJson, onOk, onErr) {
try {
var fn = globalThis[name];
if (typeof fn !== 'function') throw new Error('引擎缺少 ' + name);
var value = fn(JSON.parse(paramsJson));
Promise.resolve(value).then(
function(v) { onOk(JSON.stringify(v === undefined ? null : v)); },
function(e) { onErr(String((e && (e.stack || e.message)) || e)); });
} catch (e) {
onErr(String((e && (e.stack || e.message)) || e));
}
}
if (typeof globalThis.TextEncoder === 'undefined') {
globalThis.TextEncoder = class TextEncoder {
encode(text) {
var s = unescape(encodeURIComponent(String(text)));
var out = new Uint8Array(s.length);
for (var i = 0; i < s.length; i++) out[i] = s.charCodeAt(i) & 255;
return out;
}
};
}
if (typeof globalThis.TextDecoder === 'undefined') {
globalThis.TextDecoder = class TextDecoder {
decode(bytes) {
var view = bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes || []);
var s = '';
for (var i = 0; i < view.length; i++) s += String.fromCharCode(view[i]);
try { return decodeURIComponent(escape(s)); } catch (e) { return s; }
}
};
}
if (typeof globalThis.btoa === 'undefined') {
globalThis.btoa = function(text) {
var chars = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';
var s = String(text), out = '';
for (var i = 0; i < s.length; i += 3) {
var a = s.charCodeAt(i), b = i + 1 < s.length ? s.charCodeAt(i + 1) : 0, c = i + 2 < s.length ? s.charCodeAt(i + 2) : 0;
out += chars[a >> 2] + chars[((a & 3) << 4) | (b >> 4)] +
(i + 1 < s.length ? chars[((b & 15) << 2) | (c >> 6)] : '=') +
(i + 2 < s.length ? chars[c & 63] : '=');
}
return out;
};
}
if (typeof globalThis.structuredClone === 'undefined') {
globalThis.structuredClone = function(value) { return JSON.parse(JSON.stringify(value)); };
}
if (!globalThis.crypto || typeof globalThis.crypto.getRandomValues !== 'function') {
globalThis.crypto = globalThis.crypto || {};
globalThis.crypto.getRandomValues = function(array) {
for (var i = 0; i < array.length; i++) array[i] = Math.floor(Math.random() * 256);
return array;
};
}
"""
}
