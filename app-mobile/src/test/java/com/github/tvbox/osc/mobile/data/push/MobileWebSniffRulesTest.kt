package com.github.tvbox.osc.mobile.data.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MobileWebSniffRulesTest {
    @Test fun keepsLegacyPageScriptsAndModernCssSelectorsDistinct() {
        assertEquals("document.querySelector('#play').click();", MobileWebSniffRules.pageScript(
            "example.com;document.querySelector('#play').click();", "https://example.com/watch",
        ))
        assertNull(MobileWebSniffRules.pageScript("example.com;play();", "https://other.test/watch"))
        assertEquals("window.a=1;play();", MobileWebSniffRules.pageScript("window.a=1;play();", "https://other.test/watch"))
        listOf("#play", "[data-id='play']", "button:nth-child(1)", ".player > button").forEach {
            assertTrue(it, MobileWebSniffRules.isClickSelector(it))
        }
        listOf("play()", "player.play()", "document.querySelector('#play').click()", "window.a=1;").forEach {
            assertFalse(it, MobileWebSniffRules.isClickSelector(it))
        }
    }

    @Test fun acceptsRtmpOnlyAsACandidateAndNeverAsAWebDocument() {
        val stream = "rtmp://stream.example/live/channel"
        assertNull(MobileWebSniffRules.httpUrl(stream))
        assertEquals(stream, MobileWebSniffRules.mediaUrl(stream))
        assertTrue(MobileWebSniffRules.hasMediaExtension(stream))
        assertNull(MobileWebSniffRules.mediaUrl("rtmp://user:secret@stream.example/live"))
    }

    @Test
    fun recognizesExplicitMediaResponseTypesWithoutGuessingFromGenericOrPageTypes() {
        listOf("video/mp4", "VIDEO/X-MATROSKA; charset=UTF-8", "audio/aac", "application/vnd.apple.mpegurl", "application/x-mpegurl", "application/dash+xml").forEach {
            assertTrue(it, MobileWebSniffRules.isMediaContentType(it))
        }
        listOf(null, "", "application/octet-stream", "text/html", "application/json", "text/html; type=video/mp4", "video/", "video/mp4 invalid").forEach {
            assertFalse(it, MobileWebSniffRules.isMediaContentType(it))
        }
    }

    @Test
    fun rejectsLocalAndScriptUrlsButKeepsSignedMediaUrls() {
        listOf("file:///sdcard/video.mp4", "content://video/1", "javascript:play()", "blob:https://example.com/1", "https://", "https://user:secret@example.com/video.mp4").forEach {
            assertNull(it, MobileWebSniffRules.httpUrl(it))
        }
        val url = "https://cdn.example.com/video.MP4?token=a%2Bb&expires=123#t=5"
        assertEquals(url, MobileWebSniffRules.httpUrl(" $url "))
        assertTrue(MobileWebSniffRules.hasMediaExtension(url))
    }

    @Test
    fun distinguishesManifestsFromPlayerPagesAndSegments() {
        assertTrue(MobileWebSniffRules.hasMediaExtension("https://cdn.example.com/master.m3u8?token=abc"))
        assertTrue(MobileWebSniffRules.hasMediaExtension("https://cdn.example.com/manifest.mpd"))
        listOf(
            "https://example.com/watch.html?video=movie.mp4",
            "https://example.com/player?url=https%3A%2F%2Fcdn.example.com%2Fmovie.mp4",
            "https://example.com/api.json?type=mp4",
            "https://cdn.example.com/segment.ts",
            "https://cdn.example.com/segment.m4s",
            "https://cdn.example.com/captions.vtt",
        ).forEach { assertFalse(it, MobileWebSniffRules.allowsMediaCandidate(it)) }
        // DOM video.currentSrc 可以是无扩展名的签名媒体地址。
        assertTrue(MobileWebSniffRules.allowsMediaCandidate("https://cdn.example.com/stream?id=123"))
    }

    @Test
    fun doesNotForwardPageCredentialsToAnUnrelatedCdn() {
        val headers = MobileWebSniffRules.playbackHeaders(
            "https://page.example/watch", "https://cdn.example/movie.mp4", "https://page.example/watch",
            mapOf("Cookie" to "login=secret", "Authorization" to "Bearer secret", "X-Token" to "secret", "User-Agent" to "Configured UA"),
            mapOf("referer" to "https://player.example/embed", "Range" to "bytes=0-", "Host" to "cdn.example", "Sec-Fetch-Site" to "cross-site"),
            "Default UA", "cdn=session",
        )
        assertEquals(mapOf("User-Agent" to "Configured UA", "referer" to "https://player.example/embed", "Cookie" to "cdn=session"), headers)
    }

    @Test
    fun preservesSameOriginAuthAndUsesLatestCookieAndActualUserAgent() {
        val headers = MobileWebSniffRules.playbackHeaders(
            "https://page.example/watch", "https://page.example:443/movie.mp4", "https://page.example/redirected",
            mapOf("Cookie" to "old=1", "Authorization" to "Bearer token", "X-Video-Key" to "key", "user-agent" to "Old UA"),
            mapOf("User-Agent" to "Actual UA"), "Default UA", "new=2",
        )
        assertEquals("Bearer token", headers["Authorization"])
        assertEquals("key", headers["X-Video-Key"])
        assertEquals("Actual UA", headers["User-Agent"])
        assertFalse(headers.containsKey("user-agent"))
        assertEquals("new=2", headers["Cookie"])
        assertEquals("https://page.example/redirected", headers["Referer"])
        assertFalse(MobileWebSniffRules.sameOrigin("https://page.example", "http://page.example"))
        assertFalse(MobileWebSniffRules.sameOrigin("https://page.example", "https://page.example:8443"))
    }

    @Test
    fun dropsInjectedAndTransportSpecificHeaders() {
        assertEquals(
            mapOf("Referer" to "https://example.com/", "X-Video-Key" to "ok"),
            MobileWebSniffRules.safeHeaders(mapOf(
                "Referer" to "https://example.com/", "X-Video-Key" to "ok", "Bad Name" to "value",
                "Cookie" to "x=1\r\nInjected: value", "Host" to "old.example", "Content-Length" to "100",
                "Accept-Encoding" to "gzip", "Range" to "bytes=10-", "Connection" to "keep-alive",
            )),
        )
    }

    @Test fun qualityScoreRanksResolutionHints() {
        assertEquals(2160, MobileWebSniffRules.qualityScore("https://cdn.example/2160p/index.m3u8"))
        assertEquals(2160, MobileWebSniffRules.qualityScore("https://cdn.example/movie_4k.m3u8"))
        assertEquals(1440, MobileWebSniffRules.qualityScore("https://cdn.example/2560x1440/index.m3u8"))
        assertEquals(1080, MobileWebSniffRules.qualityScore("https://cdn.example/1080/index.m3u8"))
        assertEquals(0, MobileWebSniffRules.qualityScore("https://cdn.example/master.m3u8"))
        assertEquals(0, MobileWebSniffRules.qualityScore("https://hdcdn.example/master.m3u8"))
    }
}
