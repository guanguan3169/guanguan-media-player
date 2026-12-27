package com.github.tvbox.osc.mobile.ui.settings

import org.junit.Assert.*
import org.junit.Test

class LogvarSourcesTest {
    @Test
    fun legacyAddressRetainsItsSelectionId() {
        assertEquals(
            listOf(LogvarSource("custom", "自定义接口", "https://example.com/token")),
            LogvarSources.decode(null, " https://example.com/token/ "),
        )
    }

    @Test
    fun deletingAllAddressesDoesNotMigrateTheLegacyAddressAgain() {
        assertTrue(LogvarSources.decode(LogvarSources.encode(emptyList()), "https://old.example.com").isEmpty())
    }

    @Test
    fun manyAddressesAndIdenticalNamesSurviveReloadWithStableIds() {
        val sources = (1..150).map { LogvarSource("source-$it", "同名接口", "https://example.com/service-$it") }
        assertEquals(sources, LogvarSources.decode(LogvarSources.encode(sources), "https://old.example.com"))
        val edited = sources.drop(1).mapIndexed { index, source ->
            if (index == 0) source.copy(name = "已编辑", url = "https://new.example.com") else source
        }
        assertEquals(edited, LogvarSources.decode(LogvarSources.encode(edited), ""))
    }

    @Test
    fun invalidAddressesAreRejectedAndBasePathsArePreserved() {
        for (value in listOf("", "example.com", "file:///sdcard/test", "https://", "https://exa mple.com", "https://example.com/search?keyword=x")) {
            assertNull(value, LogvarSources.normalizeUrl(value))
        }
        assertEquals("https://example.com/token", LogvarSources.normalizeUrl(" https://example.com/token/// "))
        assertEquals("https://example.com/87654321", LogvarSources.normalizeUrl("https://example.com/87654321/"))
    }

    @Test
    fun duplicateAddressesDoNotCreateDuplicateSearchSources() {
        val entries = listOf(LogvarSource("first", "一", "https://example.com/"), LogvarSource("second", "二", "https://example.com"))
        assertEquals(listOf(entries.first().copy(url = "https://example.com")), LogvarSources.decode(LogvarSources.encode(entries), ""))
    }
}
