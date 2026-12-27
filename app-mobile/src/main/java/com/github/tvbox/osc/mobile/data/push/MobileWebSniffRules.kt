package com.github.tvbox.osc.mobile.data.push

import java.net.URI
import java.util.Locale

/** 与 WebView 无关的地址和请求头筛选，避免把网页、分片或嵌套在参数里的视频地址误当成媒体。 */
internal object MobileWebSniffRules {
    private val mediaExtensions = setOf("m3u8", "mpd", "mp4", "m4v", "webm", "flv", "avi", "mkv", "mov", "rm", "rmvb", "wmv", "mpg", "mpeg", "mp3", "m4a", "aac", "ogg", "wav", "flac")
    private val excludedExtensions = setOf("html", "htm", "js", "css", "json", "xml", "jpg", "jpeg", "png", "gif", "webp", "svg", "ico", "woff", "woff2", "ttf", "ts", "m4s", "vtt", "srt", "ass")
    private val blockedHeaders = setOf("host", "connection", "content-length", "transfer-encoding", "accept-encoding", "range", "if-range", "if-none-match", "if-modified-since", "proxy-authorization", "proxy-connection", "keep-alive", "te", "trailer", "upgrade")
    private val headerName = Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+")
    private val mediaMime = Regex("(?:video|audio)/[a-z0-9.+-]+")

    fun isMediaContentType(contentType: String?): Boolean {
        val mime = contentType.orEmpty().substringBefore(';').trim().lowercase(Locale.ROOT)
        return mediaMime.matches(mime) || mime in setOf(
            "application/vnd.apple.mpegurl", "application/x-mpegurl", "application/mpegurl", "application/dash+xml",
        )
    }

    fun httpUrl(value: String): String? {
        val text = value.trim()
        if (text.isEmpty() || text.any { it.code < 32 || it.code == 127 }) return null
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        if (!uri.scheme.equals("http", true) && !uri.scheme.equals("https", true)) return null
        if (uri.host.isNullOrBlank() || uri.rawUserInfo != null) return null
        return text
    }

    fun mediaUrl(value: String): String? {
        httpUrl(value)?.let { return it }
        val text = value.trim()
        if (text.any { it.code < 32 || it.code == 127 }) return null
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        return text.takeIf {
            (uri.scheme.equals("rtmp", true) || uri.scheme.equals("rtmps", true)) &&
                !uri.host.isNullOrBlank() && uri.rawUserInfo == null
        }
    }

    /** 兼容旧站点的 host;script，普通含分号的 JS 不作域名条件截断。 */
    fun pageScript(value: String, pageUrl: String): String? {
        val script = value.trim().removePrefix("javascript:").trim()
        if (script.isEmpty()) return null
        val condition = script.substringBefore(';')
        if (';' in script && condition.matches(Regex("(?:https?://)?[A-Za-z0-9*.-]+(?::[0-9]+)?(?:/[^; ]*)?")) &&
            ('.' in condition || condition == "*" || condition == "localhost")) {
            if (condition != "*" && !pageUrl.contains(condition, ignoreCase = true)) return null
            return script.substringAfter(';').trim().takeIf(String::isNotEmpty)
        }
        return script
    }

    fun isClickSelector(value: String): Boolean =
        !value.contains(';') && !value.contains('{') && !value.contains('}') &&
            !value.startsWith("javascript:") &&
            !Regex("^(?:(?:window|document|location|self|top)\\b|(?:var|let|const|function|return|if)\\s|\\(|[A-Za-z_$][\\w$]*(?:\\.[A-Za-z_$][\\w$]*)*\\s*\\()").containsMatchIn(value.trim())

    fun allowsMediaCandidate(value: String): Boolean {
        val url = mediaUrl(value) ?: return false
        val uri = URI(url)
        val path = uri.path.orEmpty().lowercase(Locale.ROOT)
        if (path.substringAfterLast('/').substringAfterLast('.', "") in excludedExtensions) return false
        // 解析页面中 url=https://...mp4 的参数不能作为播放器直链。
        if (uri.rawQuery.orEmpty().contains(Regex("(?:^|&)(?:url|v|target|redirect|redirect_uri|src)=https?(?::|%3a)", RegexOption.IGNORE_CASE))) return false
        return true
    }

    /** 地址里能看出的清晰度档位（高为好）；看不出记 0。网页解析多档并存时选最高档。 */
    fun qualityScore(value: String): Int {
        val text = value.lowercase(Locale.ROOT)
        return when {
            Regex("(?:^|[^0-9])(?:2160|3840)(?:[^0-9]|$)|(?<![a-z0-9])(?:4k|uhd)(?![a-z0-9])").containsMatchIn(text) -> 2160
            Regex("(?:^|[^0-9])(?:1440|2560)(?:[^0-9]|$)|(?<![a-z0-9])(?:2k|qhd)(?![a-z0-9])").containsMatchIn(text) -> 1440
            Regex("(?:^|[^0-9])(?:1080|1920)(?:[^0-9]|$)|(?<![a-z0-9])fhd(?![a-z0-9])").containsMatchIn(text) -> 1080
            Regex("(?:^|[^0-9])(?:720|1280)(?:[^0-9]|$)|(?<![a-z0-9])hd(?![a-z0-9])").containsMatchIn(text) -> 720
            Regex("(?:^|[^0-9])(?:480|854)(?:[^0-9]|$)|(?<![a-z0-9])sd(?![a-z0-9])").containsMatchIn(text) -> 480
            else -> 0
        }
    }

    fun hasMediaExtension(value: String): Boolean {
        if (!allowsMediaCandidate(value)) return false
        if (value.startsWith("rtmp://", true) || value.startsWith("rtmps://", true)) return true
        val path = URI(value.trim()).path.orEmpty().lowercase(Locale.ROOT)
        return path.substringAfterLast('/').substringAfterLast('.', "") in mediaExtensions
    }

    fun sameOrigin(first: String, second: String): Boolean {
        val a = httpUrl(first)?.let(::URI) ?: return false
        val b = httpUrl(second)?.let(::URI) ?: return false
        fun port(uri: URI) = if (uri.port >= 0) uri.port else if (uri.scheme.equals("https", true)) 443 else 80
        return a.scheme.equals(b.scheme, true) && a.host.equals(b.host, true) && port(a) == port(b)
    }

    fun safeHeaders(headers: Map<String, String>): Map<String, String> = buildMap {
        headers.forEach { (rawName, value) ->
            val name = rawName.trim()
            if (!headerName.matches(name) || value.any { it == '\r' || it == '\n' || it.code == 0 }) return@forEach
            if (name.lowercase(Locale.ROOT) in blockedHeaders || name.startsWith("sec-", true)) return@forEach
            keys.firstOrNull { it.equals(name, true) }?.let(::remove)
            put(name, value)
        }
    }

    fun playbackHeaders(
        initialUrl: String,
        mediaUrl: String,
        pageUrl: String,
        initialHeaders: Map<String, String>,
        requestHeaders: Map<String, String>,
        userAgent: String,
        cookie: String?,
    ): Map<String, String> {
        val output = linkedMapOf<String, String>()
        fun put(name: String, value: String) {
            output.keys.firstOrNull { it.equals(name, true) }?.let(output::remove)
            output[name] = value
        }
        val sameOrigin = sameOrigin(initialUrl, mediaUrl)
        safeHeaders(initialHeaders).forEach { (name, value) ->
            // 页面登录凭据和自定义令牌只传给原站；跨站媒体以浏览器实际发送的请求头为准。
            if (sameOrigin || name.equals("User-Agent", true) || name.equals("Referer", true) || name.equals("Origin", true)) put(name, value)
        }
        safeHeaders(requestHeaders).forEach { (name, value) -> put(name, value) }
        if (output.keys.none { it.equals("User-Agent", true) } && userAgent.isNotBlank()) put("User-Agent", userAgent)
        if (output.keys.none { it.equals("Referer", true) }) httpUrl(pageUrl)?.let { put("Referer", it) }
        if (!cookie.isNullOrBlank()) safeHeaders(mapOf("Cookie" to cookie))["Cookie"]?.let { put("Cookie", it) }
        return output
    }
}
