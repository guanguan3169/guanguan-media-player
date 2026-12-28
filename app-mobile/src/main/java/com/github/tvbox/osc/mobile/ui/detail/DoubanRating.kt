package com.github.tvbox.osc.mobile.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.StarHalf
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.data.httpGetJson
import com.github.tvbox.osc.mobile.data.urlEncode
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
* 详情页豆瓣评分：按剧名 + 年份查豆瓣移动端搜索接口。
* 查不到、接口异常、年份对不上都静默不显示；结果内存 + Hawk 持久缓存，避免重复请求。
*/
internal object DoubanRatingStore {
private const val FOUND_TTL_MS = 7L * 24 * 60 * 60 * 1000
private const val MISSING_TTL_MS = 24L * 60 * 60 * 1000
private const val NO_RATING = -1.0
private val memory = ConcurrentHashMap<String, Double>()
private val inflight = ConcurrentHashMap<String, CompletableDeferred<Double?>>()

fun cached(name: String, year: Int): Double? {
val key = cacheKey(name, year)?: return null
memory[key]?.let { return it.takeIf { value -> value > 0.0}}
val saved = runCatching { Hawk.get<String>(key, null)}.getOrNull()?: return null
val parts = saved.split('|')
val value = parts.getOrNull(0)?.toDoubleOrNull()?: return null
val savedAt = parts.getOrNull(1)?.toLongOrNull()?: return null
val ttl = if (value > 0.0) FOUND_TTL_MS else MISSING_TTL_MS
if (System.currentTimeMillis() - savedAt!in 0 until ttl) return null
memory[key] = value
return value.takeIf { it > 0.0}
}

suspend fun rating(name: String, year: Int): Double? {
val key = cacheKey(name, year)?: return null
cached(name, year)?.let { return it}
if (memory[key] == NO_RATING) return null

val deferred = CompletableDeferred<Double?>()
val existing = inflight.putIfAbsent(key, deferred)
if (existing!= null) return existing.await()
return try {
val result = withContext(Dispatchers.IO) { fetch(name, year)}
val stored = result?: NO_RATING
memory[key] = stored
runCatching { Hawk.put(key, "$stored|${System.currentTimeMillis()}")}
deferred.complete(result)
result
} catch (e: CancellationException) {
deferred.cancel(e)
throw e
} catch (_: Exception) {
deferred.complete(null)
null
} finally {
inflight.remove(key, deferred)
}
}

private fun fetch(name: String, year: Int): Double? {
val query = cleanDoubanTitle(name)
if (query.isBlank()) return null
val encoded = urlEncode(query)
val endpoints = listOf(
"https://m.douban.com/rexxar/api/v2/search/movie?q=$encoded&start=0&count=10",
"https://m.douban.com/rexxar/api/v2/search/subjects?q=$encoded&start=0&count=10",
)
for (url in endpoints) {
val json = httpGetJson(
url,
headers = mapOf("Referer" to "https://m.douban.com/"),
ua = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36",
)?: continue
parseDoubanRating(json, query, year)?.let { return it}
}
return null
}

private fun cacheKey(name: String, year: Int): String? {
val title = normalizeDoubanTitle(cleanDoubanTitle(name))
if (title.isBlank()) return null
val raw = "$title|${year.takeIf { it > 0}?: 0}"
val digest = MessageDigest.getInstance("MD5").digest(raw.toByteArray(Charsets.UTF_8))
return "douban_rating_v1_" + digest.joinToString("") { "%02x".format(it)}
}
}

@Composable
internal fun rememberDoubanRating(name: String, year: Int): Double? {
var rating by remember(name, year) { mutableStateOf(DoubanRatingStore.cached(name, year))}
LaunchedEffect(name, year) {
if (rating == null) rating = DoubanRatingStore.rating(name, year)
}
return rating
}

@Composable
internal fun DoubanRatingBadge(name: String, year: Int, modifier: Modifier = Modifier) {
val rating = rememberDoubanRating(name, year)?: return
// newbox 形态：大数字评分 + 下方小星级，不写来源名。
// 数字与星级同宽居中：星行居中于评分数下方
Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
Text(
text = "%.1f".format(Locale.US, rating),
color = MaterialTheme.colorScheme.onSurface,
fontSize = 28.sp,
lineHeight = 30.sp,
fontWeight = FontWeight.Bold,
maxLines = 1,
)
Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
for (index in 0 until 5) {
val filled = rating / 2.0
Icon(
imageVector = when {
filled >= index + 1 -> Icons.Rounded.Star
filled > index + 0.25 -> Icons.Rounded.StarHalf
else -> Icons.Rounded.StarBorder
},
contentDescription = null,
tint = if (filled > index + 0.25) Color(0xFFFFA000)
else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
modifier = Modifier.size(13.dp),
)
}
}
}
}

/** 去掉源标题里常见的年份、画质和括号标签，保留季数等真正区分条目的信息。 */
internal fun cleanDoubanTitle(name: String): String = name
.replace(Regex("[【\\[][^】\\]]*[】\\]]"), " ")
.replace(Regex("[（(]\\s*(?:19|20)\\d{2}\\s*[）)]"), " ")
.replace(Regex("(?i)\\b(?:4K|8K|1080P|720P|HDR|WEB[-]?DL|BluRay)\\b"), " ")
.replace(Regex("\\s+"), " ")
.trim(' ', '-', '·', ':', '：')

internal fun normalizeDoubanTitle(name: String): String = name
.lowercase(Locale.ROOT)
.replace(Regex("[\\s·・:：,，.。!！?？'\"“”‘’\\-—_()（）\\[\\]]"), "")

/**
* 解析豆瓣搜索响应。兼容 search/movie 的 subjects 数组与 search/subjects 的
* subjects.items[].target 两种形态；标题须相符，年份已知时相差超过 1 年拒绝。
*/
internal fun parseDoubanRating(json: JSONObject, title: String, year: Int): Double? {
val wanted = normalizeDoubanTitle(title)
if (wanted.isBlank()) return null
var bestScore = Int.MIN_VALUE
var bestRating: Double? = null

fun consider(raw: JSONObject) {
val item = raw.optJSONObject("target")?: raw
val candidateTitle = item.optString("title").ifBlank { item.optString("name")}
val normalized = normalizeDoubanTitle(candidateTitle)
if (normalized.isBlank()) return
val titleScore = when {
normalized == wanted -> 100
normalized.startsWith(wanted) || wanted.startsWith(normalized) -> 80
normalized.contains(wanted) || wanted.contains(normalized) -> 60
else -> return
}
val candidateYear = listOf(
item.optString("year"),
item.optString("card_subtitle"),
item.optString("subtitle"),
raw.optString("card_subtitle"),
).firstNotNullOfOrNull { Regex("(?:19|20)\\d{2}").find(it)?.value?.toIntOrNull()}
if (year > 0 && candidateYear!= null && abs(year - candidateYear) > 1) return
val yearScore = when {
year <= 0 || candidateYear == null -> 0
year == candidateYear -> 30
else -> 10
}
val ratingObject = item.optJSONObject("rating")
val rating = listOf(
ratingObject?.optDouble("value", 0.0)?: 0.0,
ratingObject?.optDouble("average", 0.0)?: 0.0,
item.optDouble("rating", 0.0),
item.optDouble("score", 0.0),
).firstOrNull { it > 0.0 && it <= 10.0}?: return
val votes = ratingObject?.optLong("count", 0L)?: 0L
val score = titleScore + yearScore + if (votes > 0) 1 else 0
if (score > bestScore) {
bestScore = score
bestRating = rating
}
}

fun visitArray(array: JSONArray?) {
if (array == null) return
for (i in 0 until array.length()) array.optJSONObject(i)?.let(::consider)
}

visitArray(json.optJSONArray("subjects"))
visitArray(json.optJSONArray("items"))
json.optJSONObject("subjects")?.let { subjects ->
visitArray(subjects.optJSONArray("items"))
visitArray(subjects.optJSONArray("subjects"))
}
json.optJSONObject("data")?.let { data ->
visitArray(data.optJSONArray("subjects"))
visitArray(data.optJSONArray("items"))
}
return bestRating
}
