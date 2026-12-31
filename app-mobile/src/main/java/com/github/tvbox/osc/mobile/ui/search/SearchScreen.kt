package com.github.tvbox.osc.mobile.ui.search

import com.github.tvbox.osc.mobile.ui.adaptive.horizontalSafePadding
import android.content.res.Configuration
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CallMerge
import androidx.compose.material.icons.outlined.Celebration
import androidx.compose.material.icons.outlined.ChildCare
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.ClearAll
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.DashboardCustomize
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.Source
import androidx.compose.material.icons.outlined.Title
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material.icons.outlined.ViewCompact
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material.icons.outlined.ViewSidebar
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import com.github.tvbox.osc.mobile.data.SearchUiState
import com.github.tvbox.osc.mobile.data.SearchViewModel
import com.github.tvbox.osc.mobile.data.TrendingItem
import com.github.tvbox.osc.mobile.data.VodItem
import com.github.tvbox.osc.mobile.data.health.SourceHealthStore
import com.github.tvbox.osc.mobile.data.visibleSources
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import com.orhanobut.hawk.Hawk

/** 搜索页尺寸：safeSpace 12 / cardSpace 8 / mdRadius 12 / 卡片最大宽 240*0.6 */
private val SafeSpace = 12.dp
private val CardSpace = 8.dp
private val MdRadius = 12.dp
private const val CardMaxExtent = 144f
// 历史词单个 chip 最大宽，超长片名省略
private val HistoryChipMaxWidth = 220.dp

private val TrendingCategories = listOf(1 to "电影", 2 to "剧集", 3 to "综艺", 4 to "少儿")

/**
 * 搜索页：无关键词时展示搜索历史 + 热搜（榜单A/B/C）；
 * 搜索后左右分栏（左站源/右结果）。
 */
@Composable
fun SearchScreen(
    vm: SearchViewModel,
    onBack: () -> Unit,
    onOpenItem: (VodItem) -> Unit,
) {
    if (com.github.tvbox.osc.mobile.ui.theme.isModernUi()) {
        com.github.tvbox.osc.mobile.ui.modern.ModernSearchScreen(vm, onBack, onOpenItem)
        return
    }
    val state by vm.state.collectAsState()
    val scheme = MaterialTheme.colorScheme
    // 按窗口宽高比判横屏：平板横放、折叠屏展开后的横向窗口都算
    val isLandscape = com.github.tvbox.osc.mobile.ui.adaptive.windowLayout().landscape
    var showFilterSheet by remember { mutableStateOf(false) }
    var confirmClearHistory by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    LaunchedEffect(state.hasKeyword) {
        if (!state.hasKeyword) runCatching { focusRequester.requestFocus() }
    }

    // 搜索一发起就收键盘放焦点，结果直接可看可点；清空关键词才重新聚焦
    LaunchedEffect(state.searching) {
        if (state.searching) {
            keyboard?.hide()
            focusManager.clearFocus()
        }
    }

    Box(Modifier.fillMaxSize().background(scheme.background)) {
        Column(Modifier.fillMaxSize().horizontalSafePadding()) {
            SearchTopBar(
                state = state,
                isLandscape = isLandscape,
                focusRequester = focusRequester,
                onBack = onBack,
                onInput = vm::onInput,
                onSubmit = { vm.hideSuggestions(); vm.search() },
                onClear = vm::clearInput,
                onOpenFilter = { showFilterSheet = true },
                onToggleViewMode = vm::toggleResultViewMode,
            )
            Box(Modifier.fillMaxSize()) {
                when {
                    !state.hasKeyword && isLandscape -> LandscapeTrendingView(state, vm, confirmClear = { confirmClearHistory = true })
                    !state.hasKeyword -> PortraitTrendingView(state, vm, confirmClear = { confirmClearHistory = true })
                    isLandscape -> LandscapeResultsView(state, vm, onOpenItem)
                    else -> PortraitResultsView(state, vm, onOpenItem)
                }
                if (state.showSuggestions) {
                    SuggestionsOverlay(state, vm)
                }
            }
        }
    }

    if (showFilterSheet) {
        // 面板要压住壁纸：恢复原主题取实底配色
        BaseThemeOverlay {
            SourceFilterSheet(
                state = state,
                onDismiss = { showFilterSheet = false },
                onSelectAll = { vm.setAllSourcesBlocked(false) },
                onDeselectAll = { vm.setAllSourcesBlocked(true) },
                onToggleSource = vm::toggleSourceBlocked,
                onOnlyDefault = vm::setOnlyDefaultSource,
            )
        }
    }

    if (confirmClearHistory) {
        BaseThemeOverlay {
        val scheme = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = { confirmClearHistory = false },
            containerColor = scheme.surface,
            title = { Text("确定清空搜索历史？") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClearHistory = false
                    vm.clearHistory()
                }) { Text("确定", color = scheme.primary) }
            },
            dismissButton = { TextButton(onClick = { confirmClearHistory = false }) { Text("取消") } },
        )
        }
    }
}

// ---- 顶栏：返回 | 输入框（清空按钮）| 指定搜索源 | 搜索 | 视图切换 ----

@Composable
private fun SearchTopBar(
    state: SearchUiState,
    isLandscape: Boolean,
    focusRequester: FocusRequester,
    onBack: () -> Unit,
    onInput: (String) -> Unit,
    onSubmit: () -> Unit,
    onClear: () -> Unit,
    onOpenFilter: () -> Unit,
    onToggleViewMode: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var sideBySide by remember { mutableStateOf(Hawk.get("mobile_search_side_by_side", false)) }
    Row(
        Modifier
            .fillMaxWidth()
            .background(scheme.background)
            .statusBarsPadding()
            .height(56.dp)
            .padding(start = 4.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToolbarIconButton(onClick = onBack) {
            Icon(Icons.Outlined.ArrowBack, contentDescription = "返回", tint = scheme.onSurface, modifier = Modifier.size(22.dp))
        }
        Box(
            Modifier
                .weight(1f)
                .height(40.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value = state.input,
                onValueChange = onInput,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 16.sp,
                    color = scheme.onSurface,
                ),
                cursorBrush = SolidColor(scheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                decorationBox = { inner ->
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                        Box(
                            Modifier.fillMaxWidth().padding(end = 40.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (state.input.isEmpty()) {
                                Text(
                                    "搜索视频...",
                                    fontSize = 15.sp,
                                    color = scheme.onSurfaceVariant.copy(alpha = 0.6f),
                                )
                            }
                            inner()
                        }
                        if (state.input.isNotEmpty()) {
                            Box(Modifier.align(Alignment.CenterEnd)) {
                                ToolbarIconButton(onClick = onClear) {
                                    Icon(
                                        Icons.Outlined.Clear,
                                        contentDescription = "清空",
                                        tint = scheme.onSurface,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester),
            )
        }
        ToolbarIconButton(onClick = onOpenFilter) {
            Icon(Icons.Outlined.FilterList, contentDescription = "指定搜索源", tint = scheme.onSurface, modifier = Modifier.size(21.dp))
        }
        ToolbarIconButton(onClick = onSubmit) {
            Icon(Icons.Outlined.Search, contentDescription = "搜索", tint = scheme.onSurface, modifier = Modifier.size(21.dp))
        }
        if (state.hasKeyword && state.tabs.isNotEmpty()) {
            if (isLandscape) {
                ToolbarIconButton(
                    onClick = {
                        sideBySide = !sideBySide
                        Hawk.put("mobile_search_side_by_side", sideBySide)
                    },
                ) {
                    Icon(
                        if (sideBySide) Icons.Outlined.ViewAgenda else Icons.Outlined.ViewSidebar,
                        contentDescription = if (sideBySide) "切换到上下布局" else "切换到左右布局",
                        tint = scheme.onSurface,
                        modifier = Modifier.size(21.dp),
                    )
                }
            }
            ToolbarIconButton(onClick = onToggleViewMode) {
                Icon(
                    if (state.resultViewMode == 0) Icons.Outlined.ViewList else Icons.Outlined.GridView,
                    contentDescription = if (state.resultViewMode == 0) "切换到列表视图" else "切换到网格视图",
                    tint = scheme.onSurface,
                    modifier = Modifier.size(21.dp),
                )
            }
        }
    }
}

/** 40dp 的方形工具栏图标按钮 */
@Composable
private fun ToolbarIconButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

// ---- 搜索建议浮层（贴顶栏下沿，底部圆角 16，限高 400） ----

@Composable
private fun SuggestionsOverlay(state: SearchUiState, vm: SearchViewModel) {
    if (!state.suggestionsLoading && state.suggestions.isEmpty()) return
    // 浮层要压住下面的历史卡/热搜，壁纸模式下也得实底：恢复原主题取色
    BaseThemeOverlay {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxSize()
            .clickable(
                indication = null,
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
            ) { vm.hideSuggestions() },
    ) {
        Surface(
            color = scheme.surfaceContainerHigh,
            shadowElevation = 8.dp,
            shape = RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter),
        ) {
            Column(Modifier.fillMaxWidth()) {
                if (state.suggestionsLoading && state.suggestions.isEmpty()) {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                } else {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp)
                            .heightIn(max = 400.dp),
                    ) {
                        state.suggestions.forEach { suggestion ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { vm.onSuggestionSelected(suggestion) }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Outlined.Search,
                                    contentDescription = null,
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    suggestion,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    Icons.Outlined.CallMerge,
                                    contentDescription = null,
                                    tint = scheme.onSurfaceVariant.copy(alpha = 0.5f),
                                    modifier = Modifier.size(16.dp).rotate(-45f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

// ---- 热搜（竖屏）：历史卡 + 分类分段 + 小类 chips + 内容 ----

@Composable
private fun PortraitTrendingView(state: SearchUiState, vm: SearchViewModel, confirmClear: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    if (state.trending.loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = scheme.onSurfaceVariant)
        }
        return
    }
    if (state.trending.error || state.trending.groups.isEmpty()) {
        TrendingFailureView(onReload = { vm.loadTrending(forceRefresh = true) })
        return
    }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(SafeSpace),
    ) {
        if (state.history.isNotEmpty()) {
            Surface(
                color = scheme.surfaceContainerHigh,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.14f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(14.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("搜索历史", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .clickable(onClick = confirmClear),
                        ) {
                            Icon(
                                Icons.Outlined.ClearAll,
                                contentDescription = "清空",
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                            Text("清空", fontSize = 14.sp, color = scheme.onSurfaceVariant)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    HistoryChipWrap(history = state.history, onOpen = { vm.search(it) }, onDelete = { vm.deleteHistoryItem(it) })
                }
            }
            Spacer(Modifier.height(24.dp))
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("热搜", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            IconButton(onClick = vm::cycleTrendingViewMode) {
                Icon(
                    trendingViewIcon(state.trendingViewMode),
                    contentDescription = trendingViewTooltip(state.trendingViewMode),
                    tint = scheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        TrendingToolbar(state, vm)
        Spacer(Modifier.height(14.dp))
        TrendingContentSection(state, vm, isLandscape = false)
        Spacer(Modifier.height(96.dp))
    }
}

/** 历史词 chips：竖屏 SearchText 样式（onInverseSurface 底、6dp 圆角），长按删除 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HistoryChipWrap(history: List<String>, onOpen: (String) -> Unit, onDelete: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(CardSpace),
        verticalArrangement = Arrangement.spacedBy(CardSpace),
    ) {
        history.forEach { word ->
            Box(
                Modifier
                    .widthIn(max = HistoryChipMaxWidth)
                    .clip(RoundedCornerShape(6.dp))
                    .background(scheme.surfaceVariant)
                    .combinedClickable(onClick = { onOpen(word) }, onLongClick = { onDelete(word) })
                    .padding(horizontal = 11.dp, vertical = 5.dp),
            ) {
                Text(word, fontSize = 14.sp, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** 分类分段条 + 小类 chips + 计数 */
@Composable
private fun TrendingToolbar(state: SearchUiState, vm: SearchViewModel) {
    val scheme = MaterialTheme.colorScheme
    val borderColor = scheme.outlineVariant.copy(alpha = 0.14f)
    Column {
        Surface(
            color = scheme.surfaceVariant.copy(alpha = 0.28f),
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, borderColor.copy(alpha = 0.55f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(Modifier.padding(4.dp)) {
                TrendingCategories.forEach { (cat, label) ->
                    val selected = state.trendingCat == cat
                    val bg by animateColorAsState(
                        if (selected) scheme.primaryContainer else Color.Transparent,
                        animationSpec = tween(180),
                        label = "catBg",
                    )
                    Box(
                        Modifier
                            .weight(1f)
                            .padding(horizontal = 2.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(bg)
                            .clickable { vm.selectTrendingCat(cat) }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) scheme.onSurface else scheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            LazyRow(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(CardSpace),
            ) {
                items(state.trending.groups) { group ->
                    val selected = state.trendingGroupKey == group.key
                    val bg by animateColorAsState(
                        if (selected) scheme.secondaryContainer else scheme.surface.copy(alpha = 0.75f),
                        animationSpec = tween(180),
                        label = "groupBg",
                    )
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(bg)
                            .border(
                                1.dp,
                                if (selected) scheme.secondary.copy(alpha = 0.22f) else borderColor.copy(alpha = 0.35f),
                                RoundedCornerShape(999.dp),
                            )
                            .clickable { vm.selectTrendingGroup(group.key) }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Text(
                            group.label,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) scheme.onSurface else scheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(scheme.surfaceVariant.copy(alpha = 0.2f))
                    .border(1.dp, borderColor.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
            ) {
                Text(
                    "${currentTrendingItems(state).size} 项",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun currentTrendingItems(state: SearchUiState): List<TrendingItem> {
    val groups = state.trending.groups
    if (groups.isEmpty()) return emptyList()
    val key = state.trendingGroupKey
    if (key.isEmpty()) return groups.first().items
    return groups.firstOrNull { it.key == key }?.items ?: emptyList()
}

/** 切换分类时内容变暗 0.42 + 「正在切换分类」胶囊 */
@Composable
private fun TrendingContentSection(state: SearchUiState, vm: SearchViewModel, isLandscape: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Box {
        val alpha by animateFloatAsState(if (state.trendingSwitching) 0.42f else 1f, label = "trendingAlpha")
        Column(Modifier.fillMaxWidth().alpha(alpha)) {
            TrendingContent(currentTrendingItems(state), vm, state.trendingViewMode, isLandscape)
        }
        if (state.trendingSwitching) {
            Box(Modifier.fillMaxWidth().padding(vertical = 60.dp), contentAlignment = Alignment.Center) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(scheme.surface.copy(alpha = 0.92f))
                        .border(1.dp, scheme.outlineVariant.copy(alpha = 0.2f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("正在切换分类", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun TrendingContent(items: List<TrendingItem>, vm: SearchViewModel, viewMode: Int, isLandscape: Boolean) {
    when (viewMode) {
        0 -> TrendingGrid(items, vm, isLandscape)
        1 -> Column { items.forEach { TrendingListCard(it, vm) } }
        2 -> Column { items.forEach { TrendingCompactCard(it, vm) } }
        else -> Column { items.forEach { TrendingTitleRow(it, vm) } }
    }
}

private fun trendingViewIcon(mode: Int): ImageVector = when (mode) {
    0 -> Icons.Outlined.GridView
    1 -> Icons.Outlined.ViewList
    2 -> Icons.Outlined.ViewCompact
    else -> Icons.Outlined.Title
}

private fun trendingViewTooltip(mode: Int) = when (mode) {
    0 -> "网格视图"; 1 -> "列表视图"; 2 -> "紧凑列表"; else -> "仅标题"
}

// ---- 热搜条目四种视图 ----

/** 热搜网格：floor(可用宽/144).coerceIn(2,4) 列，图 0.75 + 50dp 文字区 */
@Composable
private fun TrendingGrid(items: List<TrendingItem>, vm: SearchViewModel, isLandscape: Boolean) {
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val columns = with(density) {
        val screenWidth = configuration.screenWidthDp.dp.toPx()
        val available = if (isLandscape) {
            screenWidth - 280.dp.toPx() - SafeSpace.toPx() * 2 - CardSpace.toPx()
        } else {
            screenWidth - SafeSpace.toPx() * 2
        }
        (available / CardMaxExtent.dp.toPx()).toInt().coerceIn(2, 4)
    }
    Column(verticalArrangement = Arrangement.spacedBy(CardSpace)) {
        items.chunked(columns).forEach { rowItems ->
            Row(horizontalArrangement = Arrangement.spacedBy(CardSpace)) {
                rowItems.forEach { item ->
                    Box(Modifier.weight(1f)) { TrendingGridCard(item, vm) }
                }
                repeat(columns - rowItems.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun TrendingGridCard(item: TrendingItem, vm: SearchViewModel) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(MdRadius))
            .clickable { vm.search(item.title) },
    ) {
        Column {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.75f)
                    .clip(RoundedCornerShape(topStart = MdRadius, topEnd = MdRadius)),
            ) {
                if (item.cover.isNotEmpty()) {
                    AsyncImage(
                        model = rememberPicModel(item.cover),
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(
                        Modifier.fillMaxSize().background(scheme.surfaceVariant),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Outlined.Movie,
                            contentDescription = null,
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .padding(start = 4.dp, top = 5.dp, bottom = 3.dp),
            ) {
                Column {
                    Text(
                        item.title,
                        letterSpacing = 0.3.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = 14.sp,
                    )
                    if (item.pv.isNotEmpty()) {
                        Spacer(Modifier.height(2.dp))
                        Text(item.pv, maxLines = 1, fontSize = 11.sp, color = scheme.outline)
                    }
                }
            }
        }
    }
}

/** 列表卡：80x100 封面 + 标题/短评/来源/热度 */
@Composable
private fun TrendingListCard(item: TrendingItem, vm: SearchViewModel) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
            .clip(RoundedCornerShape(MdRadius))
            .background(scheme.surfaceContainer)
            .clickable { vm.search(item.title) },
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            CoverBox(cover = item.cover, width = 80.dp, height = 100.dp, corner = 8.dp)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (item.comment.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        item.comment,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (item.upinfo.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(item.upinfo, style = MaterialTheme.typography.bodySmall, color = scheme.primary)
                }
                if (item.pv.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(item.pv, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** 紧凑卡：48x64 封面 + 标题 + 热度 */
@Composable
private fun TrendingCompactCard(item: TrendingItem, vm: SearchViewModel) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .clip(RoundedCornerShape(MdRadius))
            .background(scheme.surfaceContainer)
            .clickable { vm.search(item.title) },
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            CoverBox(cover = item.cover, width = 48.dp, height = 64.dp, corner = 6.dp, iconSize = 20.dp)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(item.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (item.pv.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(item.pv, fontSize = 11.sp, color = scheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** 仅标题行 */
@Composable
private fun TrendingTitleRow(item: TrendingItem, vm: SearchViewModel) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .clip(RoundedCornerShape(MdRadius))
            .background(scheme.surfaceContainer)
            .clickable { vm.search(item.title) },
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                item.title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (item.pv.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Text(item.pv, fontSize = 11.sp, color = scheme.onSurfaceVariant)
            }
        }
    }
}

/** 通用封面位：无图/加载失败用 surfaceVariant + 图标占位 */
@Composable
private fun CoverBox(
    cover: String,
    width: androidx.compose.ui.unit.Dp,
    height: androidx.compose.ui.unit.Dp,
    corner: androidx.compose.ui.unit.Dp,
    iconSize: androidx.compose.ui.unit.Dp = 24.dp,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(width = width, height = height)
            .clip(RoundedCornerShape(corner))
            .background(scheme.surfaceVariant),
    ) {
        if (cover.isNotEmpty()) {
            AsyncImage(
                model = rememberPicModel(cover),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                Icons.Outlined.LiveTv,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(iconSize).align(Alignment.Center),
            )
        }
    }
}

@Composable
private fun TrendingFailureView(onReload: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Outlined.CloudOff,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(64.dp),
            )
            Spacer(Modifier.height(16.dp))
            Text("热搜加载失败", style = MaterialTheme.typography.titleMedium, color = scheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            FilledTonalButton(onClick = onReload) { Text("重新加载") }
        }
    }
}

// ---- 热搜（横屏）：左 280dp 侧栏 + 右内容 ----

@Composable
private fun LandscapeTrendingView(state: SearchUiState, vm: SearchViewModel, confirmClear: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val borderColor = scheme.outlineVariant.copy(alpha = 0.1f)
    if (state.trending.loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = scheme.onSurfaceVariant)
        }
        return
    }
    if (state.trending.error || state.trending.groups.isEmpty()) {
        TrendingFailureView(onReload = { vm.loadTrending(forceRefresh = true) })
        return
    }
    Row(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .width(280.dp)
                .fillMaxHeight()
                .background(scheme.surfaceVariant.copy(alpha = 0.2f))
                .border(BorderStroke(1.dp, borderColor))
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            if (state.history.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("搜索历史", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    IconButton(onClick = confirmClear, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Outlined.ClearAll,
                            contentDescription = "清空",
                            tint = scheme.secondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                LandscapeHistoryChips(state.history, vm)
                Spacer(Modifier.height(24.dp))
            }
            SidebarCard(title = "大类") {
                TrendingCategories.forEach { (cat, label) ->
                    SidebarSelectorRow(
                        label = label,
                        icon = when (cat) {
                            1 -> Icons.Outlined.Movie
                            2 -> Icons.Outlined.Tv
                            3 -> Icons.Outlined.Celebration
                            else -> Icons.Outlined.ChildCare
                        },
                        selected = state.trendingCat == cat,
                        onClick = { vm.selectTrendingCat(cat) },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            SidebarCard(title = "小类") {
                state.trending.groups.forEach { group ->
                    SidebarSelectorRow(
                        label = group.label,
                        icon = Icons.Outlined.DashboardCustomize,
                        selected = state.trendingGroupKey == group.key,
                        onClick = { vm.selectTrendingGroup(group.key) },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            SidebarCard(title = "视图模式") {
                val chips = listOf(
                    Triple(Icons.Outlined.GridView, "网格", 0),
                    Triple(Icons.Outlined.ViewList, "列表", 1),
                    Triple(Icons.Outlined.ViewCompact, "紧凑", 2),
                    Triple(Icons.Outlined.Title, "标题", 3),
                )
                chips.chunked(2).forEach { rowChips ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(CardSpace),
                        modifier = Modifier.padding(bottom = CardSpace),
                    ) {
                        rowChips.forEach { (icon, label, mode) ->
                            ViewModeChip(icon, label, state.trendingViewMode == mode) { vm.setTrendingViewMode(mode) }
                        }
                    }
                }
            }
        }
        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("热搜", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "${currentTrendingItems(state).size} 个",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(20.dp))
            TrendingContentSection(state, vm, isLandscape = true)
        }
    }
}

/** 横屏历史 chips：圆角 20 胶囊 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LandscapeHistoryChips(history: List<String>, vm: SearchViewModel) {
    val scheme = MaterialTheme.colorScheme
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(CardSpace),
        verticalArrangement = Arrangement.spacedBy(CardSpace),
    ) {
        history.forEach { word ->
            Box(
                Modifier
                    .widthIn(max = HistoryChipMaxWidth)
                    .clip(RoundedCornerShape(20.dp))
                    .background(scheme.surfaceVariant.copy(alpha = 0.3f))
                    .border(1.dp, scheme.outline.copy(alpha = 0.3f), RoundedCornerShape(20.dp))
                    .combinedClickable(
                        onClick = { vm.search(word) },
                        onLongClick = { vm.deleteHistoryItem(word) },
                    )
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text(word, fontSize = 13.sp, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SidebarCard(title: String, content: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        color = scheme.surfaceContainerHigh,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.14f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun SidebarSelectorRow(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) scheme.primaryContainer else Color.Transparent)
            .border(
                1.dp,
                if (selected) scheme.primary.copy(alpha = 0.35f) else scheme.outlineVariant.copy(alpha = 0.08f),
                RoundedCornerShape(12.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = scheme.onSurface, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(label, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (selected) {
            Icon(Icons.Rounded.Check, contentDescription = null, tint = scheme.onSurface, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun ViewModeChip(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) scheme.primaryContainer else scheme.surfaceVariant.copy(alpha = 0.3f))
            .border(
                if (selected) BorderStroke(1.5.dp, scheme.primary) else BorderStroke(1.dp, Color.Transparent),
                RoundedCornerShape(8.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
        )
    }
}

// ---- 搜索结果（竖屏）：左 120dp 站源栏 + 右结果 ----

@Composable
private fun PortraitResultsView(state: SearchUiState, vm: SearchViewModel, onOpenItem: (VodItem) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    if (state.searching && state.aggregated.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = scheme.onSurfaceVariant)
        }
        return
    }
    if (state.tabs.isEmpty()) {
        EmptyResultsView("暂无搜索结果")
        return
    }
    Row(Modifier.fillMaxSize()) {
        SourceRail(state, vm, modifier = Modifier.width(120.dp))
        Box(Modifier.weight(1f)) {
            ResultsContent(state, vm, onOpenItem, isLandscape = false)
        }
    }
}

@Composable
private fun EmptyResultsView(message: String) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Outlined.SearchOff,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(64.dp),
            )
            Spacer(Modifier.height(16.dp))
            Text(message, style = MaterialTheme.typography.titleMedium, color = scheme.onSurfaceVariant)
        }
    }
}

/** 左侧站源列表：选中时显示左侧 3dp 主色条 */
@Composable
private fun SourceRail(state: SearchUiState, vm: SearchViewModel, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier
            .fillMaxHeight()
            .background(scheme.surfaceVariant.copy(alpha = 0.3f)),
    ) {
        LazyColumn {
            itemsIndexed(state.tabs) { index, (key, name) ->
                val selected = state.selectedTab == index
                val isAll = key == SearchViewModel.ALL_SOURCE
                val entry = if (isAll) null else state.entryOf(key)
                val loading = !isAll && entry?.loading == true
                val count = if (isAll) state.aggregated.size else entry?.items?.size ?: 0
                Column(
                    Modifier
                        .fillMaxWidth()
                        .drawBehind {
                            if (selected) {
                                drawRect(
                                    color = scheme.primary,
                                    size = Size(3.dp.toPx(), size.height),
                                )
                            }
                        }
                        .background(if (selected) scheme.primaryContainer else Color.Transparent)
                        .clickable { vm.selectTab(index) },
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isAll) {
                            Icon(
                                Icons.Outlined.Layers,
                                contentDescription = null,
                                tint = if (selected) scheme.onPrimaryContainer else scheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                        }
                        Text(
                            name,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (selected || isAll) FontWeight.Bold else FontWeight.Normal,
                            color = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (loading) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = scheme.primary)
                        }
                    }
                    if (count > 0) {
                        Text(
                            "$count 个结果" + (if (isAll) "" else SourceHealthStore.badgeOf(key)?.let { " · $it" }.orEmpty()),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) scheme.onPrimaryContainer.copy(alpha = 0.7f) else scheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = if (isAll) 32.dp else 28.dp, bottom = 10.dp),
                        )
                    }
                }
            }
        }
    }
}

/** 右侧结果区：当前站源的网格/列表 */
@Composable
private fun ResultsContent(
    state: SearchUiState,
    vm: SearchViewModel,
    onOpenItem: (VodItem) -> Unit,
    isLandscape: Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    val tab = state.tabs.getOrNull(state.selectedTab)
    if (tab == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("请选择站源", style = MaterialTheme.typography.titleMedium, color = scheme.onSurfaceVariant)
        }
        return
    }
    val (key, name) = tab
    val isAll = key == SearchViewModel.ALL_SOURCE
    val items = if (isAll) state.aggregated else state.entryOf(key)?.items.orEmpty()
    val loading = !isAll && state.entryOf(key)?.loading == true

    when {
        loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = scheme.onSurfaceVariant)
        }
        items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    Icons.Outlined.SearchOff,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(64.dp),
                )
                Spacer(Modifier.height(16.dp))
                Text("未找到相关视频", style = MaterialTheme.typography.titleMedium, color = scheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                FilledTonalButton(onClick = { vm.search() }) { Text("重试") }
            }
        }
        state.resultViewMode == 1 -> LazyColumn(
            contentPadding = PaddingValues(start = SafeSpace, end = SafeSpace, top = 12.dp, bottom = 108.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(items.size) { index ->
                val item = items[index]
                ResultListCard(item, summary = if (isAll) state.aggregatedGroups.getOrNull(index)?.summary else null, onOpen = { onOpenItem(item) })
            }
        }
        else -> androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
            val window = com.github.tvbox.osc.mobile.ui.adaptive.windowLayout()
            val contentWidth = (maxWidth - SafeSpace * 2).value.toInt()
            val columns = when {
                minOf(window.widthDp, window.heightDp) >= 600 ->
                    com.github.tvbox.osc.mobile.ui.adaptive.standardPosterColumns(contentWidth)
                window.widthDp >= 1000 -> 4
                isLandscape -> 3
                else -> 2
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                contentPadding = PaddingValues(start = SafeSpace, end = SafeSpace, top = 12.dp, bottom = 108.dp),
                horizontalArrangement = Arrangement.spacedBy(CardSpace),
                verticalArrangement = Arrangement.spacedBy(CardSpace),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(items.size) { index ->
                    val item = items[index]
                    ResultGridCard(item, summary = if (isAll) state.aggregatedGroups.getOrNull(index)?.summary else null, onOpen = { onOpenItem(item) })
                }
            }
        }
    }
}

/** 网格结果卡：图 0.75 + 50dp 文字，右上年份、底部备注渐变 */
@Composable
private fun ResultGridCard(
    item: VodItem,
    summary: String? = null,
    onOpen: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onOpen),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(0.75f)
                .clip(RoundedCornerShape(8.dp))
                .background(scheme.surfaceVariant),
        ) {
            if (item.pic.isNotEmpty()) {
                AsyncImage(
                    model = rememberPicModel(item.pic),
                    contentDescription = item.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    Icons.Outlined.Movie,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp).align(Alignment.Center),
                )
            }
            if (item.year > 0) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.54f))
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                ) {
                    Text("${item.year}", fontSize = 10.sp, color = Color.White)
                }
            }
            if (item.note.isNotEmpty()) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.87f))),
                        )
                        .padding(start = 6.dp, top = 12.dp, end = 6.dp, bottom = 4.dp),
                ) {
                    Text(
                        stripHtml(item.note),
                        fontSize = 11.sp,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.End,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (item.isFolder) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(scheme.primary.copy(alpha = 0.9f))
                        .padding(4.dp),
                ) {
                    Icon(
                        Icons.Outlined.FolderOpen,
                        contentDescription = null,
                        tint = scheme.onPrimary,
                        modifier = Modifier.size(12.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Box(Modifier.height(44.dp)) {
            Column {
                Text(
                    stripHtml(item.name),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!summary.isNullOrBlank()) {
                    Text(
                        summary,
                        fontSize = 11.sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** 列表结果卡：80x110 封面 + 标题/年份/备注 chip，两列排布 */
@Composable
private fun ResultListCard(
    item: VodItem,
    summary: String? = null,
    onOpen: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        color = scheme.surfaceContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onOpen),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Box(
                Modifier
                    .size(width = 80.dp, height = 110.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(scheme.surfaceVariant),
            ) {
                if (item.pic.isNotEmpty()) {
                    AsyncImage(
                        model = rememberPicModel(item.pic),
                        contentDescription = item.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        Icons.Outlined.Movie,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
                if (item.isFolder) {
                    Box(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(4.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(scheme.primary.copy(alpha = 0.9f))
                            .padding(4.dp),
                    ) {
                        Icon(
                            Icons.Outlined.FolderOpen,
                            contentDescription = null,
                            tint = scheme.onPrimary,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    stripHtml(item.name),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = listOfNotNull(
                    item.year.takeIf { it > 0 }?.toString(),
                    summary?.ifBlank { null },
                ).joinToString(" · ")
                if (meta.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(meta, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (item.note.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(scheme.primaryContainer.copy(alpha = 0.5f))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            stripHtml(item.note),
                            fontSize = 12.sp,
                            color = scheme.primary,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}

// ---- 搜索结果（横屏，上下布局）：顶部 80dp 站源 chips + 下方结果 ----

@Composable
private fun LandscapeResultsView(state: SearchUiState, vm: SearchViewModel, onOpenItem: (VodItem) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    if (state.searching && state.aggregated.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = scheme.onSurfaceVariant)
        }
        return
    }
    if (state.tabs.isEmpty()) {
        EmptyResultsView("暂无搜索结果")
        return
    }
    val sideBySide = Hawk.get("mobile_search_side_by_side", false)
    if (sideBySide) {
        Row(Modifier.fillMaxSize()) {
            SourceRail(state, vm, modifier = Modifier.width(120.dp))
            Box(Modifier.weight(1f)) { ResultsContent(state, vm, onOpenItem, isLandscape = true) }
        }
        return
    }
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxWidth()
                .height(80.dp)
                .background(scheme.surfaceVariant.copy(alpha = 0.2f)),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Source, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("站源", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(8.dp))
                Text("${state.tabs.size}", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            LazyRow(
                Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(CardSpace),
            ) {
                itemsIndexed(state.tabs) { index, (key, name) ->
                    val selected = state.selectedTab == index
                    val isAll = key == SearchViewModel.ALL_SOURCE
                    val entry = if (isAll) null else state.entryOf(key)
                    val loading = !isAll && entry?.loading == true
                    val count = if (isAll) state.aggregated.size else entry?.items?.size ?: 0
                    Row(
                        Modifier
                            .height(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (selected) scheme.primaryContainer else scheme.surfaceVariant.copy(alpha = 0.3f),
                            )
                            .border(
                                if (selected) BorderStroke(2.dp, scheme.primary) else BorderStroke(0.dp, Color.Transparent),
                                RoundedCornerShape(8.dp),
                            )
                            .clickable { vm.selectTab(index) }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        if (isAll) {
                            Icon(
                                Icons.Outlined.Layers,
                                contentDescription = null,
                                tint = if (selected) scheme.onPrimaryContainer else scheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                        }
                        Text(
                            name,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (selected || isAll) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (loading) {
                            Spacer(Modifier.width(8.dp))
                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = scheme.primary)
                        } else if (count > 0) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "$count",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) scheme.onPrimaryContainer else scheme.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
        Box(Modifier.weight(1f)) {
            ResultsContent(state, vm, onOpenItem, isLandscape = true)
        }
    }
}

// ---- 指定搜索源弹窗：自绘底部面板，0.78 屏高贴底 ----

@Composable
private fun SourceFilterSheet(
    state: SearchUiState,
    onDismiss: () -> Unit,
    onSelectAll: () -> Unit,
    onDeselectAll: () -> Unit,
    onToggleSource: (String) -> Unit,
    onOnlyDefault: (Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val configuration = LocalConfiguration.current
    val sheetHeight = configuration.screenHeightDp.dp * 0.78f
    var query by remember { mutableStateOf("") }
    val sources = remember(state.blockedSources) {
        ApiConfig.get().sourceBeanList.visibleSources().map { Triple(it.key, it.name, it.isSearchable()) }
    }
    val filtered = if (query.isBlank()) sources else sources.filter { it.second.contains(query, ignoreCase = true) }

    androidx.activity.compose.BackHandler(enabled = true) { onDismiss() }

    // 半透明遮罩 + 贴底面板
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.35f))
            .clickable(
                indication = null,
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
            ) { onDismiss() },
    ) {
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(sheetHeight)
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .background(scheme.background)
                .clickable(
                    indication = null,
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                ) { /* 拦截点击，不透传到遮罩 */ },
        ) {
            // 拖动指示条
            Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(width = 40.dp, height = 4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(scheme.onSurfaceVariant.copy(alpha = 0.3f)),
                )
            }
            // 标题栏
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "指定搜索源",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭")
                }
            }
            Spacer(Modifier.height(8.dp))
            // 全选 / 全不选
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                OutlinedButton(onClick = onSelectAll, modifier = Modifier.weight(1f)) { Text("全选") }
                Spacer(Modifier.width(12.dp))
                OutlinedButton(onClick = onDeselectAll, modifier = Modifier.weight(1f)) { Text("全不选") }
            }
            Spacer(Modifier.height(12.dp))
            // 源过滤输入框
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(scheme.surfaceContainerHighest.copy(alpha = 0.5f)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Outlined.Search,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 12.dp).size(20.dp),
                )
                Box(
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp, vertical = 12.dp),
                ) {
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
                        decorationBox = { inner ->
                            Box(Modifier.fillMaxWidth()) {
                                Box(Modifier.fillMaxWidth().padding(end = if (query.isNotEmpty()) 32.dp else 0.dp)) { inner() }
                                if (query.isEmpty()) {
                                    Text(
                                        "请输入内容搜索",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = scheme.onSurfaceVariant.copy(alpha = 0.5f),
                                    )
                                }
                                if (query.isNotEmpty()) {
                                    Icon(
                                        Icons.Outlined.Clear,
                                        contentDescription = "清空",
                                        tint = scheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .align(Alignment.CenterEnd)
                                            .size(18.dp)
                                            .clickable { query = "" },
                                    )
                                }
                            }
                        },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            if (filtered.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                    Text(
                        if (query.isEmpty()) "暂无站源" else "未找到匹配的站源",
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(CardSpace),
                    verticalArrangement = Arrangement.spacedBy(CardSpace),
                    modifier = Modifier.weight(1f),
                ) {
                    items(filtered.size) { index ->
                        val (key, name, searchable) = filtered[index]
                        val enabled = searchable && key !in state.blockedSources
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(scheme.surfaceContainerHighest.copy(alpha = 0.3f))
                                .border(1.dp, scheme.outlineVariant.copy(alpha = 0.1f), RoundedCornerShape(12.dp))
                                .clickable(enabled = searchable) { onToggleSource(key) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CompactSwitch(
                                checked = enabled,
                                enabled = searchable,
                                onCheckedChange = { onToggleSource(key) },
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                name,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (enabled) scheme.onSurface else scheme.onSurfaceVariant.copy(alpha = 0.6f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            // 底部：只搜默认源
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(scheme.surfaceContainerHighest.copy(alpha = 0.3f))
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .navigationBarsPadding(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("只搜默认源", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if (state.onlyDefaultSource) {
                            "当前只搜索: " + (ApiConfig.get().homeSourceBean?.name ?: "默认源")
                        } else {
                            "打开后将只搜索首页选择的源，不建议开启"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                CompactSwitch(
                    checked = state.onlyDefaultSource,
                    onCheckedChange = onOnlyDefault,
                )
            }
        }
    }
}

/** 紧凑开关：36x20，M3 原生 Switch 无法缩小到该尺寸 */
@Composable
private fun CompactSwitch(
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val track by animateColorAsState(
        if (checked) scheme.primary else scheme.surfaceVariant,
        animationSpec = tween(160),
        label = "switchTrack",
    )
    Box(
        Modifier
            .size(width = 36.dp, height = 20.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (enabled) track else scheme.surfaceVariant.copy(alpha = 0.5f))
            .clickable(enabled = enabled) { onCheckedChange(!checked) },
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .padding(2.dp)
                .size(16.dp)
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(scheme.surface),
        )
    }
}
/** 去除 HTML 标签 */
private fun stripHtml(text: String): String = text.replace(Regex("<[^>]*>"), "")
