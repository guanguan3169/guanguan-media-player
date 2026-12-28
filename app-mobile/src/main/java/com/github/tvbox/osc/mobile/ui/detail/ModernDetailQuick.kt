package com.github.tvbox.osc.mobile.ui.detail

import com.github.tvbox.osc.mobile.ui.theme.detailTitleFontSize
import com.github.tvbox.osc.mobile.ui.theme.detailTitleLineHeight

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.data.DetailInfo
import com.github.tvbox.osc.mobile.data.DetailUiState
import com.github.tvbox.osc.mobile.data.VodItem
import com.github.tvbox.osc.mobile.ui.modern.ModernChip
import com.github.tvbox.osc.mobile.ui.modern.ModernEmpty
import com.github.tvbox.osc.mobile.ui.modern.ModernIconButton
import com.github.tvbox.osc.mobile.ui.modern.ModernIcons
import com.github.tvbox.osc.mobile.ui.modern.ModernPosterCard
import com.github.tvbox.osc.mobile.ui.modern.ModernSearchField
import com.github.tvbox.osc.mobile.ui.modern.ModernSpinner
import com.github.tvbox.osc.mobile.ui.modern.modernClick
import com.github.tvbox.osc.mobile.ui.modern.modernPalette

/** 快搜：搜索框 + 「搜索」 / 站源胶囊（带结果数，搜索中有转圈）/ 结果网格 */
@Composable
internal fun ModernQuickSearchTab(
    state: DetailUiState,
    onSearch: (String) -> Unit,
    onSelectSource: (Int) -> Unit,
    onOpenItem: (VodItem) -> Unit,
) {
    val palette = modernPalette()
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    var keyword by remember(state.info?.id) { mutableStateOf(state.quickKeyword.ifBlank { state.info?.name.orEmpty() }) }
    val submit = {
        val word = keyword.trim()
        if (word.isNotEmpty()) {
            keyboard?.hide()
            focusManager.clearFocus()
            onSearch(word)
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            ModernSearchField(keyword, { keyword = it }, "输入片名再搜一次", Modifier.weight(1f), onSearch = submit, height = 38.dp)
            Text(
                "搜索",
                color = palette.accent,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.modernClick(onClick = submit).padding(horizontal = 10.dp, vertical = 8.dp),
            )
        }
        if (state.quickSearching || state.quickResults.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                if (state.quickSearching) {
                    CircularProgressIndicator(color = palette.secondary, strokeWidth = 2.dp, modifier = Modifier.padding(start = 16.dp).size(14.dp))
                }
                LazyRow(
                    Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(state.quickResults) { index, result ->
                        ModernChip(result.sourceName, state.quickSelected == index, onClick = { onSelectSource(index) }, count = "${result.items.size}")
                    }
                }
            }
        }
        Box(Modifier.weight(1f)) {
            val selected = state.quickResults.getOrNull(state.quickSelected)
            when {
                state.quickSearching && selected == null -> ModernSpinner()
                selected == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    ModernEmpty(icon = ModernIcons.Search, title = "暂无搜索结果", message = "换个片名试试，结果会按站源分组")
                }
                else -> androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                    // 列数按页签区实际宽度算（横屏分栏后比屏宽窄）
                    val columns = ((maxWidth.value - 32) / 112).toInt().coerceIn(3, 10)
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(columns),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 100.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(selected.items.size) { index ->
                            val item = selected.items[index]
                            ModernPosterCard(item, ratio = 0.72f, onClick = { onOpenItem(item) })
                        }
                    }
                }
            }
        }
    }
}

/** 详情面板正文：粗标题 + 元信息 + 分组卡片（备注 / 简介 / 演员 / 导演），可点超链接 */
@Composable
internal fun ColumnScope.ModernIntroSheetContent(
    info: DetailInfo,
    loading: Boolean,
    onDismiss: () -> Unit,
    onOpenLink: (VodLinkSpan) -> Unit,
    /** 平级显示时不要底部面板那个抓手条 */
    inline: Boolean = false,
) {
    val palette = modernPalette()
    if (!inline) {
        Box(Modifier.fillMaxWidth().padding(top = 7.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(width = 36.dp, height = 5.dp).clip(RoundedCornerShape(999.dp)).background(palette.fillStrong))
        }
    }
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 14.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("详情", color = palette.label, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        ModernIconButton(ModernIcons.Close, "关闭详情", onClick = onDismiss, size = 30.dp, iconSize = 15.dp, tint = palette.secondary)
    }
    Column(
        Modifier
            .weight(1f)
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 100.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Text(
                info.name,
                color = palette.label,
                fontSize = detailTitleFontSize(18),
                lineHeight = detailTitleLineHeight(),
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 4.dp).weight(1f),
            )
            DoubanRatingBadge(info.name, info.year, Modifier.padding(start = 8.dp))
        }
        val meta = listOf(info.type, info.area, info.year.takeIf { it > 0 }?.toString().orEmpty()).filter { it.isNotBlank() }.joinToString(" · ")
        if (meta.isNotBlank()) Text(meta, color = palette.secondary, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, top = 3.dp))
        listOf(
            "备注" to info.remarks,
            "简介" to if (loading) "正在加载简介…" else stripHtml(info.content).ifBlank { "暂无简介" },
            "演职人员" to info.actor,
            "导演" to info.director,
        ).filter { it.second.isNotBlank() }.forEach { (title, content) ->
            Spacer(Modifier.height(14.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(palette.fill).padding(14.dp)) {
                Text(title, color = palette.secondary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                VodLinkText(text = stripHtml(content), fontSize = 14.5.sp, lineHeight = 22.sp, color = palette.label, onOpenLink = onOpenLink)
            }
        }
    }
}
