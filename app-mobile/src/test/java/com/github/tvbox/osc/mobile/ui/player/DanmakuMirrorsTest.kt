package com.github.tvbox.osc.mobile.ui.player

import com.github.tvbox.osc.api.DanmakuMirrors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DanmakuMirrorsTest {

    @Test
    fun builtinMirrorsRotateInOrderWithKonfanLast() {
        val candidates = DanmakuMirrors.buildCandidates("", true)
        assertEquals(DanmakuMirrors.MIRRORS.toList(), candidates)
        assertEquals(5, candidates.size)
        assertTrue(candidates.last().contains("logvardanmu.konfan.cn"))
    }

    @Test
    fun customApiComesFirstThenMirrors() {
        val candidates = DanmakuMirrors.buildCandidates(" https://example.com/87654321 ", true)
        assertEquals("https://example.com/87654321", candidates.first())
        assertEquals(6, candidates.size)
    }

    @Test
    fun customApiThatIsAMirrorIsNotTriedTwice() {
        // 自定义填的正是某个镜像（带或不带 /87654321 段）时按剥段后地址去重
        val candidates = DanmakuMirrors.buildCandidates("https://dm.taotu.ink", true)
        assertEquals(5, candidates.size)
        assertEquals("https://dm.taotu.ink", candidates.first())
        assertEquals(1, candidates.count { DanmakuMirrors.normalize(it) == "https://dm.taotu.ink/87654321" })
    }

    @Test
    fun builtinOffLeavesOnlyCustom() {
        assertEquals(
            listOf("https://example.com"),
            DanmakuMirrors.buildCandidates("https://example.com", false),
        )
        assertTrue(DanmakuMirrors.buildCandidates("", false).isEmpty())
        assertTrue(DanmakuMirrors.buildCandidates(null, false).isEmpty())
    }

    @Test
    fun multipleCustomApisWithBuiltinOffAllBecomeCandidates() {
        // newbox 自带两条地址一起粘进来、关内置：两条都要进候选
        val raw = "https://danmu1.sym9233.dpdns.org/87654321\nhttps://danmu.7777735.xyz/87654321"
        assertEquals(
            listOf("https://danmu1.sym9233.dpdns.org/87654321", "https://danmu.7777735.xyz/87654321"),
            DanmakuMirrors.buildCandidates(raw, false),
        )
    }

    @Test
    fun normalizeKeepsTokenSegmentAndAppendsBareRoot() {
        for (mirror in DanmakuMirrors.MIRRORS) {
            val normalized = DanmakuMirrors.normalize(mirror)
            assertTrue(normalized, normalized.endsWith("/87654321"))
            assertTrue(normalized, normalized.startsWith("https://"))
        }
        assertEquals("https://example.com/87654321", DanmakuMirrors.normalize(" https://example.com/87654321/ "))
        assertEquals("https://example.com/87654321", DanmakuMirrors.normalize("https://example.com"))
    }
}
