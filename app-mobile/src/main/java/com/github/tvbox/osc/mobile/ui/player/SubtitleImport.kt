package com.github.tvbox.osc.mobile.ui.player

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.github.tvbox.osc.subtitle.SubtitleLoadSuccessResult
import com.github.tvbox.osc.subtitle.SubtitleLoader
import com.github.tvbox.osc.util.OkGoHelper
import java.io.File
import java.io.InputStream
import java.io.IOException
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import org.jsoup.Jsoup

internal data class SubtitleEntry(val name: String, val url: String)
internal data class SubtitlePage(val items: List<SubtitleEntry>, val total: Int)
internal class SubtitleProblem(val reason: String) : Exception(reason)

internal object SubtitleImport {
    private const val base = "https://secure.assrt.net"
    private const val limit = 10 * 1024 * 1024
    private val formats = setOf("srt", "ass", "ssa", "vtt")
    private val filePattern = Regex("""onthefly\("(\d+)","(\d+)","(.+)"\)""")
    private val pagePattern = Regex("""/\s*(\d+)\s*$""")

    private val client by lazy {
        (OkGoHelper.getDefaultClient() ?: OkHttpClient()).newBuilder()
            .followRedirects(true).followSslRedirects(false)
            .callTimeout(25, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
    }

    private suspend fun <T> fetch(url: String, calls: Call.Factory = client, read: suspend (ResponseBody) -> T): T {
        val request = Request.Builder().url(url).header("Referer", "$base/")
            .header("User-Agent", "Mozilla/5.0 (Android) AppleWebKit/537.36 Chrome/124.0 Mobile Safari/537.36").build()
        val call = calls.newCall(request)
        val opened = withTimeoutOrNull(25_000) {
            suspendCancellableCoroutine<Response> { continuation ->
                continuation.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        continuation.resumeWithException(e)
                    }

                    override fun onResponse(call: Call, response: Response) {
                        continuation.resume(response) { _, unused, _ -> unused.close() }
                    }
                })
            }
        } ?: throw SubtitleProblem("请求超时，请重试")
        opened.use { response ->
            if (!response.isSuccessful) throw SubtitleProblem("请求失败（HTTP ${response.code()}），请重试")
            return read(response.body() ?: throw SubtitleProblem("返回内容为空，请重试"))
        }
    }

    suspend fun search(word: String, page: Int): SubtitlePage {
        val url = HttpUrl.Builder().scheme("https").host("secure.assrt.net").addPathSegment("sub")
            .addPathSegment("").addQueryParameter("searchword", word).addQueryParameter("sort", "rank")
            .addQueryParameter("page", page.toString()).addQueryParameter("no_redir", "1").build()
        return fetch(url.toString()) { parsePage(it.string()) }
    }

    fun parsePage(html: String): SubtitlePage {
        val doc = Jsoup.parse(html)
        val entries = doc.select(".resultcard a.introtitle").mapNotNull {
            val path = it.attr("href")
            if (!path.startsWith("/xml/sub/")) return@mapNotNull null
            SubtitleEntry(it.attr("title").ifBlank { it.text() }, base + path)
        }.distinctBy { it.url }
        val pages = pagePattern.find(doc.select(".pagelinkcard").text())?.groupValues?.get(1)?.toIntOrNull()
        return SubtitlePage(entries, pages ?: 1)
    }

    suspend fun files(entry: SubtitleEntry) = fetch(entry.url) { parseFiles(it.string()) }

    fun parseFiles(html: String): List<SubtitleEntry> {
        val doc = Jsoup.parse(html)
        val files = doc.select("#detail-filelist [onclick]").mapNotNull {
            val (id, index, name) = filePattern.find(it.attr("onclick"))?.destructured ?: return@mapNotNull null
            if (name.substringAfterLast('.').lowercase() !in formats) return@mapNotNull null
            val url = HttpUrl.parse("$base/download/$id/-/$index/")!!.newBuilder().addPathSegment(name).build()
            SubtitleEntry(name, url.toString())
        }
        if (files.isNotEmpty()) return files.distinctBy { it.url }
        val path = doc.selectFirst("a#btn_download")?.attr("href") ?: return emptyList()
        if (!path.startsWith("/download/")) return emptyList()
        val url = HttpUrl.parse(base + path) ?: return emptyList()
        val name = url.pathSegments().last()
        return if (name.substringAfterLast('.').lowercase() in formats) listOf(SubtitleEntry(name, url.toString()))
        else emptyList()
    }

    suspend fun download(context: Context, entry: SubtitleEntry, calls: Call.Factory = client) = fetch(entry.url, calls) {
        if (it.contentType()?.subtype() == "html") throw SubtitleProblem("下载未返回字幕文件，请重试")
        prepare(context.cacheDir, entry.name, it.byteStream(), it.contentLength())
    }

    suspend fun local(context: Context, uri: Uri): SubtitleLoadSuccessResult {
        val resolver = context.contentResolver
        val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val (name, size) = resolver.query(uri, columns, null, null, null)?.use {
            if (!it.moveToFirst()) return@use null
            val sizeIndex = it.getColumnIndex(OpenableColumns.SIZE)
            val nameIndex = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (nameIndex < 0) return@use null
            (it.getString(nameIndex) ?: return@use null) to (if (sizeIndex >= 0) it.getLong(sizeIndex) else -1L)
        } ?: throw SubtitleProblem("无法读取字幕文件名")
        return resolver.openInputStream(uri)?.use { prepare(context.cacheDir, name, it, size) }
            ?: throw SubtitleProblem("无法打开字幕文件")
    }

    suspend fun prepare(cache: File, name: String, input: InputStream, size: Long): SubtitleLoadSuccessResult {
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext !in formats) throw SubtitleProblem("请选择 SRT、ASS、SSA 或 VTT 文件")
        if (size > limit) throw SubtitleProblem("字幕文件不能超过 10 MB")
        val dir = File(cache, "subtitles").apply { mkdirs() }
        // 只清理由本功能生成的过期缓存，避免重复导入长期占用空间。
        val cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(7)
        dir.listFiles()?.filter { it.name.startsWith("import-") && it.lastModified() < cutoff }?.forEach { it.delete() }
        val target = File.createTempFile("import-", ".$ext", dir)
        var ready = false
        try {
            target.outputStream().use { out ->
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > limit) throw SubtitleProblem("字幕文件不能超过 10 MB")
                    out.write(buffer, 0, count)
                }
                if (total == 0) throw SubtitleProblem("字幕文件为空")
            }
            val result = try {
                SubtitleLoader.loadFromLocal(target.absolutePath)
            } catch (_: Exception) { null }
            val captions = result?.timedTextObject?.captions ?: throw SubtitleProblem("未解析到字幕，请换一个文件")
            captions.values.removeAll { it.start == null || it.end == null || it.end.mseconds <= it.start.mseconds || it.content.isNullOrBlank() }
            if (captions.isEmpty()) throw SubtitleProblem("未解析到字幕，请换一个文件")
            currentCoroutineContext().ensureActive()
            result.fileName = name
            ready = true
            return result
        } finally {
            if (!ready) target.delete()
        }
    }
}
