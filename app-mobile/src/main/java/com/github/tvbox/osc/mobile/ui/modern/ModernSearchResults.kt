package com.github.tvbox.osc.mobile.ui.modern

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.mobile.data.SearchUiState
import com.github.tvbox.osc.mobile.data.SearchViewModel
import com.github.tvbox.osc.mobile.data.VodItem
import com.github.tvbox.osc.mobile.data.health.SourceHealthStore

/** 左栏站源 + 右侧结果（竖屏，横屏选了左右布局时同样） */
@Composable
internal fun ModernResultsSplit(state: SearchUiState, vm: SearchViewModel, onOpenItem: (VodItem) -> Unit, landscape: Boolean) {
    if (state.searching && state.aggregated.isEmpty()) return ModernSpinner()
    if (state.tabs.isEmpty()) return NoResults()
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(if (landscape) 156.dp else 120.dp).fillMaxHeight()) {
            LazyColumn(contentPadding = PaddingValues(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 100.dp)) {
                itemsIndexed(state.tabs) { index, (key, name) ->
                    SourceRailRow(state, index, key, name) { vm.selectTab(index) }
                }
            }
        }
        Box(Modifier.width(0.6.dp).fillMaxHeight().background(modernPalette().separator))
        Box(Modifier.weight(1f)) { ResultsPane(state, vm, onOpenItem, columns = if (landscape) 3 else 2, adaptive = landscape) }
    }
}

/** 横屏上下布局：顶部一行站源胶囊 + 下方结果 */
@Composable
internal fun ModernResultsStacked(state: SearchUiState, vm: SearchViewModel, onOpenItem: (VodItem) -> Unit) {
    if (state.searching && state.aggregated.isEmpty()) return ModernSpinner()
    if (state.tabs.isEmpty()) return NoResults()
    Column(Modifier.fillMaxSize()) {
        LazyRow(
            Modifier.fillMaxWidth().height(46.dp),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            itemsIndexed(state.tabs) { index, (key, name) ->
                val (loading, count) = tabStatus(state, key)
                ModernChip(
                    name,
                    selected = state.selectedTab == index,
                    onClick = { vm.selectTab(index) },
                    leading = if (key == SearchViewModel.ALL_SOURCE) ModernIcons.Layers else null,
                    count = if (!loading && count > 0) "$count" else null,
                    trailing = if (loading) ({ SmallSpinner() }) else null,
                )
            }
        }
        Box(Modifier.weight(1f)) { ResultsPane(state, vm, onOpenItem, columns = 4, adaptive = true) }
    }
}

private fun tabStatus(state: SearchUiState, key: String): Pair<Boolean, Int> {
    if (key == SearchViewModel.ALL_SOURCE) return false to state.aggregated.size
    val entry = state.entryOf(key)
    return (entry?.loading == true) to (entry?.items?.size ?: 0)
}

@Composable
private fun SourceRailRow(state: SearchUiState, index: Int, key: String, name: String, onClick: () -> Unit) {
    val palette = modernPalette()
    val selected = state.selectedTab == index
    val isAll = key == SearchViewModel.ALL_SOURCE
    val (loading, count) = tabStatus(state, key)
    val bg by animateColorAsState(if (selected) palette.accentSoft else Color.Transparent, tween(180), label = "railBg")
    // 名字独占整行宽度（两行），结果数/搜索中放在下面一行，窄栏里名字不再被挤成三四个字
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .modernClick(pressed = 0.97f, onClick = onClick)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .padding(start = 10.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (isAll) {
                Icon(ModernIcons.Layers, contentDescription = null, tint = if (selected) palette.accent else palette.secondary, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(5.dp))
            }
            Text(
                name,
                color = if (selected) palette.accent else palette.label,
                fontSize = 14.sp,
                lineHeight = 18.sp,
                fontWeight = if (selected || isAll) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        when {
            loading -> Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                SmallSpinner()
                Text(" 搜索中", color = palette.tertiary, fontSize = 11.sp)
            }
            count > 0 -> Text(
                "$count 个结果" + (if (isAll) "" else SourceHealthStore.badgeOf(key)?.let { " · $it" }.orEmpty()),
                color = if (selected) palette.accent.copy(alpha = 0.8f) else palette.tertiary,
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun ResultsPane(state: SearchUiState, vm: SearchViewModel, onOpenItem: (VodItem) -> Unit, columns: Int, adaptive: Boolean) {
    val tab = state.tabs.getOrNull(state.selectedTab) ?: return NoResults("请选择站源")
    val (key, _) = tab
    val isAll = key == SearchViewModel.ALL_SOURCE
    val items = if (isAll) state.aggregated else state.entryOf(key)?.items.orEmpty()
    val loading = !isAll && state.entryOf(key)?.loading == true
    when {
        loading -> ModernSpinner()
        items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            ModernEmpty(
                icon = ModernIcons.Search,
                title = "未找到相关视频",
                message = "换个关键词，或在右上角调整搜索的站源",
                actions = { ModernButton("重试", onClick = { vm.search() }, prominent = false, height = 38.dp) },
            )
        }
        state.resultViewMode == 1 -> LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 108.dp)) {
            items(items.size) { index ->
                val item = items[index]
                ResultRow(item, showSource = isAll, summary = if (isAll) state.aggregatedGroups.getOrNull(index)?.summary else null) { onOpenItem(item) }
            }
        }
        else -> BoxWithConstraints(Modifier.fillMaxSize()) {
            val gridColumns = if (adaptive) {
                com.github.tvbox.osc.mobile.ui.adaptive.adaptiveColumns(
                    maxWidth - 24.dp, 150.dp, 10.dp, min = columns, max = 10,
                )
            } else columns
            LazyVerticalGrid(
                columns = GridCells.Fixed(gridColumns),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 108.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(items.size) { index ->
                    val item = items[index]
                    val summary = if (isAll) state.aggregatedGroups.getOrNull(index)?.summary else null
                    ModernPosterCard(item, caption = if (isAll) summary?.ifBlank { null } ?: sourceName(item).orEmpty() else null, onClick = { onOpenItem(item) })
                }
            }
        }
    }
}

@Composable
private fun ResultRow(item: VodItem, showSource: Boolean, summary: String? = null, onClick: () -> Unit) {
    val palette = modernPalette()
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .modernClick(pressed = 0.98f, onClick = onClick)
            .clip(RoundedCornerShape(14.dp))
            .background(palette.card)
            .padding(10.dp),
    ) {
        ModernPoster(item.pic, item.name, Modifier.size(width = 66.dp, height = 88.dp).clip(RoundedCornerShape(9.dp)))
        Spacer(Modifier.width(12.dp))
        // 最少与海报等高、内容多时自然撑开；备注胶囊压在底部，不会再被裁掉一半
        Column(Modifier.weight(1f).heightIn(min = 88.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text(stripTags(item.name), color = palette.label, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val meta = listOfNotNull(modernMeta(item).ifBlank { null }, summary?.ifBlank { null }, if (showSource) sourceName(item) else null).joinToString(" · ")
                if (meta.isNotBlank()) Text(meta, color = palette.secondary, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
            }
            if (item.note.isNotBlank()) AccentPill(stripTags(item.note), Modifier.padding(top = 6.dp))
        }
    }
}

private fun sourceName(item: VodItem): String? =
    item.sourceKey.takeIf { it.isNotBlank() }?.let { ApiConfig.get().getSource(it)?.name }?.takeIf { it.isNotBlank() }

@Composable
private fun SmallSpinner() {
    CircularProgressIndicator(color = modernPalette().secondary, strokeWidth = 1.8.dp, modifier = Modifier.size(13.dp))
}

@Composable
private fun NoResults(title: String = "暂无搜索结果") {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        ModernEmpty(icon = ModernIcons.Search, title = title)
    }
}
