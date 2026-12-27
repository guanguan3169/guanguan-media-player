@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.github.tvbox.osc.mobile.ui.home

import androidx.compose.ui.graphics.luminance

import androidx.compose.runtime.collectAsState

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import com.github.tvbox.osc.mobile.ui.wallpaper.wallpaperSurface
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.data.CategoryItem
import com.github.tvbox.osc.mobile.data.HomeUiState
import com.github.tvbox.osc.mobile.data.ListDisplayStyle
import com.github.tvbox.osc.mobile.data.LoadPhase
import com.github.tvbox.osc.mobile.data.VodItem
import com.github.tvbox.osc.mobile.ui.adaptive.bottomNavClearance
import com.github.tvbox.osc.mobile.ui.adaptive.tabContentPadding
import com.github.tvbox.osc.mobile.ui.adaptive.windowLayout
import com.github.tvbox.osc.mobile.ui.component.StateHint
import com.github.tvbox.osc.mobile.ui.theme.isModernUi
import kotlin.math.abs
import kotlinx.coroutines.flow.distinctUntilChanged

/** 列表滚到离底还有这么多项时开始加载下一页 */
private const val LOAD_MORE_AHEAD = 1

/** 内容区左右边距 */
private val ContentPadding = 16.dp

/** 网格/列表底部的留白，避开底部导航 */
private val ListBottomPadding = 100.dp

internal fun HomeUiState.shouldShowNativeCategory(): Boolean =
    phase == LoadPhase.Ready && recommend.isEmpty() && classes.size == 1

@Composable
fun HomeScreen(
    state: HomeUiState,
    onRetry: () -> Unit,
    onGoSettings: () -> Unit,
    onOpenApi: () -> Unit,
    onRefreshApi: () -> Unit,
    onOpenFolder: (VodItem) -> Unit,
    onFolderBack: () -> Unit,
    onOpenDetail: (VodItem) -> Unit,
    onItemLongPress: (VodItem) -> Unit = {},
    onSelectCategory: (String) -> Unit,
    onSelectFilter: (String, String) -> Unit,
    onToggleFilters: () -> Unit,
    onCycleStyle: () -> Unit,
    onLoadMore: () -> Unit,
    onRefresh: () -> Unit,
    onSwitchSite: (String) -> Unit,
    onReorderSites: (List<String>) -> Unit = {},
    onPinSite: (String) -> Unit = {},
    onRenameSite: (String, String) -> Unit = { _, _ -> },
    onDeleteSite: (String, Boolean, () -> Unit) -> Unit = { _, _, _ -> },
    onSearch: () -> Unit = {},
    onPush: () -> Unit,
    onHistory: () -> Unit = {},
    onFavorite: () -> Unit = {},
    onEnsureSections: () -> Unit = {},
    onSubPageChanged: (Boolean) -> Unit = {},
) {
    // 自定义 .rfwtxt 主题优先：按 DIY 里的规则（接口/站源/分类/横竖屏/设备/深浅色/时段）选出生效主题；
    // 首次加载中也交给主题：喂一份占位数据，画成主题自己版式的骨架（见 RfwSkeleton）；出错、没配接口、主题解析失败仍走原生首页
    val rfwContext = androidx.compose.ui.platform.LocalContext.current
    val rfwRevision by com.github.tvbox.osc.mobile.ui.home.rfw.RfwThemeStore.revision.collectAsState()
    val rfwLayout = windowLayout()
    val rfwDark = androidx.compose.material3.MaterialTheme.colorScheme.surface.luminance() < 0.5f
    var rfwMinute by remember { mutableStateOf(com.github.tvbox.osc.mobile.ui.home.rfw.RfwContext.nowMinute()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(30_000)
            rfwMinute = com.github.tvbox.osc.mobile.ui.home.rfw.RfwContext.nowMinute()
        }
    }
    val rfwEnv = com.github.tvbox.osc.mobile.ui.home.rfw.RfwContext(
        apiUrl = com.github.tvbox.osc.mobile.ui.home.rfw.RfwThemeStore.currentApiUrl(),
        siteKey = state.sourceKey,
        categoryName = state.classes.firstOrNull { it.id == state.selectedTypeId }?.name,
        inFolder = state.canGoBack,
        landscape = rfwLayout.landscape,
        tablet = minOf(rfwLayout.widthDp, rfwLayout.heightDp) >= 600,
        dark = rfwDark,
        minuteOfDay = rfwMinute,
    )
    val rfwResolved = if (state.shouldShowNativeCategory()) null else remember(rfwRevision, rfwEnv) {
        com.github.tvbox.osc.mobile.ui.home.rfw.RfwThemeStore.resolve(rfwContext, rfwEnv)?.let { (rule, theme) ->
            com.github.tvbox.osc.mobile.ui.home.rfw.RfwThemeStore.compile(theme)?.let { rule to it }
        }
    }
    if (state.phase == LoadPhase.Ready) {
        androidx.compose.runtime.SideEffect { com.github.tvbox.osc.mobile.ui.home.rfw.RfwThemeStore.latestHomeState = state }
    }
    val rfwCompiled = rfwResolved?.second
    if (rfwCompiled != null && (state.phase == LoadPhase.Ready || state.phase == LoadPhase.Loading)) {
        val booting = state.phase == LoadPhase.Loading
        val themeState = if (booting) {
            remember(state.sourceKey, state.sourceName, state.apiLogo, state.classes, state.displayStyle, state.sites) {
                com.github.tvbox.osc.mobile.ui.home.rfw.RfwSkeleton.state(state)
            }
        } else state
        var rfwSites by remember { mutableStateOf(false) }
        var rfwCategories by remember { mutableStateOf(false) }
        var rfwFilterKey by remember { mutableStateOf<String?>(null) }
        com.github.tvbox.osc.mobile.ui.home.rfw.RfwHomeContent(
            compiled = rfwCompiled,
            state = themeState,
            callbacks = com.github.tvbox.osc.mobile.ui.home.rfw.RfwHomeCallbacks(
                onOpenApi = onOpenApi,
                onOpenSitePicker = { rfwSites = true },
                // 骨架里的分类、条目、筛选都是占位，点了没有意义；换接口、换站源、搜索、历史这些照常能用
                onOpenCategoryPicker = { if (!booting) rfwCategories = true },
                onOpenFilterPicker = { key -> if (!booting) rfwFilterKey = key },
                onSelectCategory = { if (!booting) onSelectCategory(it) },
                onSelectFilter = { k, v -> if (!booting) onSelectFilter(k, v) },
                onToggleFilters = { if (!booting) onToggleFilters() },
                onCycleStyle = { if (!booting) onCycleStyle() },
                onShowStylePicker = { if (!booting) onCycleStyle() },
                onShowNativeAppBar = onOpenApi,
                onLoadMore = { if (!booting) onLoadMore() },
                onRefresh = { if (!booting) onRefresh() },
                onOpenItem = { item ->
                    if (!booting && !com.github.tvbox.osc.mobile.ui.home.rfw.RfwSkeleton.isPlaceholder(item)) {
                        if (item.isCategoryEntry) onOpenFolder(item) else onOpenDetail(item)
                    }
                },
                onLongPressItem = { item -> if (!booting && !com.github.tvbox.osc.mobile.ui.home.rfw.RfwSkeleton.isPlaceholder(item)) onItemLongPress(item) },
                onFolderBack = onFolderBack,
                onSearch = onSearch,
                onPush = onPush,
                onHistory = onHistory,
                onFavorite = onFavorite,
                onEnsureSections = { if (!booting) onEnsureSections() },
                onSubPage = onSubPageChanged,
                onRefreshApi = onRefreshApi,
            ),
            modifier = Modifier.fillMaxSize(),
            options = com.github.tvbox.osc.mobile.ui.home.rfw.RfwHostOptions(
                lockedStyle = rfwResolved?.first?.lockedStyle,
                barIcons = rfwResolved?.first?.barIcons ?: com.github.tvbox.osc.mobile.ui.home.rfw.RfwBarIcons.Auto,
                booting = booting,
            ),
        )
        if (rfwSites) {
            SitePickerDialog(
                sites = state.sites,
                activeKey = state.sourceKey,
                canManage = state.canManageSites,
                onPick = { key ->
                    rfwSites = false
                    onSwitchSite(key)
                },
                onReorder = onReorderSites,
                onPin = onPinSite,
                onRename = onRenameSite,
                onDelete = { key, deleteFile -> onDeleteSite(key, deleteFile) { rfwSites = false } },
                onDismiss = { rfwSites = false },
            )
        }
        if (rfwCategories) {
            CategorySheet(
                classes = state.classes,
                selectedTypeId = state.selectedTypeId,
                onPick = { typeId ->
                    rfwCategories = false
                    if (typeId != state.selectedTypeId) onSelectCategory(typeId)
                },
                onDismiss = { rfwCategories = false },
            )
        }
        val filterGroup = rfwFilterKey?.let { key -> state.filters.firstOrNull { it.key == key } }
        if (filterGroup != null) {
            FilterGroupSheet(
                group = filterGroup,
                currentValue = state.selectedFilters[filterGroup.key].orEmpty(),
                onPick = { value ->
                    rfwFilterKey = null
                    onSelectFilter(filterGroup.key, value)
                },
                onDismiss = { rfwFilterKey = null },
            )
        }
        return
    }
    if (isModernUi()) {
        com.github.tvbox.osc.mobile.ui.modern.ModernHomeScreen(
            state = state,
            onRetry = onRetry,
            onGoSettings = onGoSettings,
            onOpenApi = onOpenApi,
            onRefreshApi = onRefreshApi,
            onFolderBack = onFolderBack,
            onOpenDetail = onOpenDetail,
            onItemLongPress = onItemLongPress,
            onSelectCategory = onSelectCategory,
            onSelectFilter = onSelectFilter,
            onToggleFilters = onToggleFilters,
            onCycleStyle = onCycleStyle,
            onLoadMore = onLoadMore,
            onRefresh = onRefresh,
            onSwitchSite = onSwitchSite,
            onReorderSites = onReorderSites,
            onPinSite = onPinSite,
            onRenameSite = onRenameSite,
            onDeleteSite = onDeleteSite,
            onSearch = onSearch,
            onPush = onPush,
            onHistory = onHistory,
            onFavorite = onFavorite,
        )
        return
    }
    val scheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    var showSites by remember { mutableStateOf(false) }
    var showCategories by remember { mutableStateOf(false) }
    var showTopBar by remember { mutableStateOf(true) }
    val statusTop = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding()
    // 顶栏整块高度：展开是状态栏 + 56dp，收起只剩状态栏高度，和页签栏之间不留缝
    val topAreaHeight by animateDpAsState(
        targetValue = if (showTopBar) statusTop + TopBarHeight else statusTop,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "topArea",
    )

    Column(
        Modifier
            .fillMaxSize()
            .background(wallpaperSurface(scheme.surface))
            // 横屏让出左侧导航栏与挖孔，背景仍铺满
            .tabContentPadding(ignoreVisibility = true),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(topAreaHeight)
                .clipToBounds(),
        ) {
            Box(Modifier.align(Alignment.BottomCenter)) {
                HomeTopBar(
                    sourceName = state.sourceName,
                    logoUrl = state.apiLogo,
                    onLogoClick = onOpenApi,
                    onLogoLongClick = onRefreshApi,
                    onTitleClick = { showSites = true },
                    onSearch = onSearch,
                    onPush = onPush,
                    onHistory = onHistory,
                    onFavorite = onFavorite,
                )
            }
        }
        val bodyModifier = Modifier
            .fillMaxWidth()
            .weight(1f)
        when (state.phase) {
            LoadPhase.Loading -> Box(bodyModifier, contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = scheme.primary)
            }

            LoadPhase.NeedApi -> Box(bodyModifier, contentAlignment = Alignment.Center) {
                StateHint(
                    title = "还没有配置接口",
                    detail = "去设置里填入一个 TVBox 接口地址就能开始",
                    action = {
                        FilledTonalButton(onClick = onGoSettings) { Text("去设置") }
                    },
                )
            }

            LoadPhase.Error -> ErrorBody(
                message = state.message,
                onRetry = onRetry,
                onSwitchSite = { showSites = true },
                onOpenApi = onOpenApi,
                modifier = bodyModifier,
            )

            LoadPhase.Empty, LoadPhase.Ready -> HomeBody(
                state = state,
                modifier = bodyModifier,
                onSelectCategory = onSelectCategory,
                onSelectFilter = onSelectFilter,
                onToggleFilters = onToggleFilters,
                onCycleStyle = onCycleStyle,
                onLoadMore = onLoadMore,
                onRefresh = onRefresh,
                onOpenCategories = { showCategories = true },
                onOpenFolder = onOpenFolder,
                onFolderBack = onFolderBack,
                onOpenDetail = onOpenDetail,
                onItemLongPress = { item ->
                    // 长按卡片：震动 + 带片名跳搜索
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onItemLongPress(item)
                },
                onScroll = { _, delta ->
                    if (delta > 5) showTopBar = false
                    else if (delta < -5) showTopBar = true
                },
            )
        }
    }

    if (showSites) {
        SitePickerDialog(
            sites = state.sites,
            activeKey = state.sourceKey,
            canManage = state.canManageSites,
            onPick = { key ->
                showSites = false
                onSwitchSite(key)
            },
            onReorder = onReorderSites,
            onPin = onPinSite,
            onRename = onRenameSite,
            onDelete = { key, deleteFile -> onDeleteSite(key, deleteFile) { showSites = false } },
            onDismiss = { showSites = false },
        )
    }

    if (showCategories) {
        CategorySheet(
            classes = state.classes,
            selectedTypeId = state.selectedTypeId,
            onPick = { typeId ->
                showCategories = false
                if (typeId != state.selectedTypeId) onSelectCategory(typeId)
            },
            onDismiss = { showCategories = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeBody(
    state: HomeUiState,
    modifier: Modifier,
    onSelectCategory: (String) -> Unit,
    onSelectFilter: (String, String) -> Unit,
    onToggleFilters: () -> Unit,
    onCycleStyle: () -> Unit,
    onLoadMore: () -> Unit,
    onRefresh: () -> Unit,
    onOpenCategories: () -> Unit,
    onScroll: (Boolean, Int) -> Unit,
    onOpenFolder: (VodItem) -> Unit,
    onFolderBack: () -> Unit,
    onOpenDetail: (VodItem) -> Unit,
    onItemLongPress: (VodItem) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme

    Column(modifier.padding(horizontal = ContentPadding)) {
        CategoryBar(
            classes = state.classes,
            selectedTypeId = state.selectedTypeId,
            displayStyle = state.displayStyle,
            showFilters = state.showFilters,
            hasFilters = state.filters.isNotEmpty(),
            canGoBack = state.canGoBack,
            onSelect = onSelectCategory,
            onBack = onFolderBack,
            onCycleStyle = onCycleStyle,
            onToggleFilters = onToggleFilters,
            onOpenPicker = onOpenCategories,
        )
        if (state.showFilters && state.filters.isNotEmpty()) {
            FilterBar(
                groups = state.filters,
                selected = state.selectedFilters,
                onSelect = onSelectFilter,
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            // 指示器至少转一会儿，结束后列表按行淡入：数据没变也看得出刷新过
            val refreshFeedback = rememberRefreshFeedback(state.refreshing)
            PullToRefreshBox(
                isRefreshing = state.refreshing || refreshFeedback.holding,
                onRefresh = onRefresh,
                modifier = Modifier
                    .fillMaxSize()
                    .swipeToSwitchCategory(state.classes, state.selectedTypeId, onSelectCategory),
            ) {
                androidx.compose.runtime.CompositionLocalProvider(LocalRefreshPulse provides refreshFeedback.pulse) {
                when {
                    state.listPhase == LoadPhase.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = scheme.primary)
                    }

                    state.listPhase == LoadPhase.Error -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = state.listMessage.ifBlank { "加载失败" },
                                color = scheme.onSurface,
                            )
                            TextButton(onClick = onRefresh) { Text("重试", color = scheme.primary) }
                        }
                    }

                    state.items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("暂无数据", color = scheme.onSurface)
                    }

                    else -> HomeItemList(
                        state = state,
                        onLoadMore = onLoadMore,
                        onItemTap = onOpenDetail,
                        onItemLongPress = onItemLongPress,
                        onScroll = onScroll,
                    )
                }
                }
            }
        }
    }
}

/** 列表本体：按站源/用户样式排版，滚动位移回报给顶栏收起逻辑（经典与现代首页共用） */
@Composable
internal fun HomeItemList(
    state: HomeUiState,
    onLoadMore: () -> Unit,
    onItemTap: (VodItem) -> Unit,
    onItemLongPress: (VodItem) -> Unit,
    onScroll: (Boolean, Int) -> Unit,
) {
    // 站源在接口里声明了 style（rect/oval/list）时按它排版；用户手动切过就听用户的
    val forced = state.sourceStyle.takeIf { !state.manualStyle }
    val effectiveStyle = when {
        forced == null -> state.displayStyle
        forced.type.equals("list", true) -> ListDisplayStyle.List
        else -> ListDisplayStyle.Grid
    }
    // 比例始终按源声明的走（手动切只换排版），条目自己带 style 时按条目
    val posterRatio = state.sourceStyle?.ratio?.takeIf { it > 0f } ?: POSTER_RATIO
    val oval = state.sourceStyle?.type.equals("oval", true)
    key(state.selectedTypeId, effectiveStyle, posterRatio, oval) {
        // 所有样式都走网格（列表样式在宽屏上并排多列），滚动位置统一读网格
        val gridState = rememberLazyGridState()
        com.github.tvbox.osc.mobile.ui.adaptive.NavigationScrollToTop(gridState)
        LaunchedEffect(gridState) {
            var last = -1
            snapshotFlow {
                gridState.firstVisibleItemIndex * 10000 + gridState.firstVisibleItemScrollOffset
            }.collect { now ->
                val delta = if (last < 0) 0 else now - last
                last = now
                onScroll(now == 0, delta)
            }
        }
        ContentByStyle(
            state = state,
            style = effectiveStyle,
            posterRatio = posterRatio,
            oval = oval,
            onLoadMore = onLoadMore,
            gridState = gridState,
            onItemTap = onItemTap,
            onItemLongPress = onItemLongPress,
        )
    }
}

@Composable
private fun ContentByStyle(
    state: HomeUiState,
    style: ListDisplayStyle,
    posterRatio: Float,
    oval: Boolean,
    onLoadMore: () -> Unit,
    gridState: LazyGridState,
    onItemTap: (VodItem) -> Unit,
    onItemLongPress: (VodItem) -> Unit,
) {
    when (style) {
        ListDisplayStyle.Grid -> PosterGrid(
            state = state,
            isLarge = false,
            ratio = posterRatio,
            oval = oval,
            onLoadMore = onLoadMore,
            gridState = gridState,
            onItemTap = onItemTap,
            onItemLongPress = onItemLongPress,
        )

        ListDisplayStyle.LargeGrid -> PosterGrid(
            state = state,
            isLarge = true,
            ratio = posterRatio,
            oval = oval,
            onLoadMore = onLoadMore,
            gridState = gridState,
            onItemTap = onItemTap,
            onItemLongPress = onItemLongPress,
        )

        ListDisplayStyle.Banner -> BannerGrid(state, onLoadMore = onLoadMore, gridState = gridState, onItemTap = onItemTap, onItemLongPress = onItemLongPress)
        ListDisplayStyle.List -> CardList(state, onLoadMore = onLoadMore, gridState = gridState) { item ->
            ListCard(item, onClick = { onItemTap(item) }, onLongClick = { onItemLongPress(item) })
        }

        ListDisplayStyle.List2 -> CardList(state, onLoadMore = onLoadMore, gridState = gridState) { item ->
            CompactCard(item, onClick = { onItemTap(item) }, onLongClick = { onItemLongPress(item) })
        }

        ListDisplayStyle.TextList -> CardList(state, onLoadMore = onLoadMore, gridState = gridState, minCardWidth = 300.dp) { item ->
            TextListCard(item, onClick = { onItemTap(item) }, onLongClick = { onItemLongPress(item) })
        }

        ListDisplayStyle.Card -> CardList(state, onLoadMore = onLoadMore, gridState = gridState) { item ->
            LargeCard(
                item,
                modifier = Modifier.padding(bottom = 16.dp),
                onClick = { onItemTap(item) },
                onLongClick = { onItemLongPress(item) },
            )
        }
    }
}

@Composable
private fun PosterGrid(
    state: HomeUiState,
    isLarge: Boolean,
    ratio: Float,
    oval: Boolean,
    onLoadMore: () -> Unit,
    gridState: LazyGridState,
    onItemTap: (VodItem) -> Unit,
    onItemLongPress: (VodItem) -> Unit,
) {
    val modern = isModernUi()
    LoadMoreEffect(
        state = state,
        lastVisibleIndex = { gridState.lastVisibleIndex() },
        onLoadMore = onLoadMore,
    )
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
    // 按实际可用宽度算列数：横屏/平板自动加列，侧边导航让出的宽度不算
    val columns = gridColumns(
        screenWidthDp = listWidthDp(maxWidth, modern),
        style = if (isLarge) ListDisplayStyle.LargeGrid else ListDisplayStyle.Grid,
        isWide = ratio > 1.2f,
    )
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(columns),
        modifier = Modifier.fillMaxSize(),
        // 现代首页外层不加左右边距，边距放进列表里，滚动时内容贴边更通透
        contentPadding = PaddingValues(start = modernInset(modern), end = modernInset(modern), top = 8.dp, bottom = bottomNavClearance(ListBottomPadding, ignoreVisibility = true)),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(if (modern) 16.dp else 12.dp),
    ) {
        gridItemsIndexed(state.items, key = { _, it -> uniqueKeyOf(state.items, it) }) { index, item ->
            val itemOval = item.style?.type.equals("oval", true) ||
                (item.style == null && oval)
            RefreshEntrance(index, columns, gridState) {
                PosterCard(
                    item,
                    // oval holder 始终按 1:1 裁切，不能沿用海报比例导致椭圆。
                    ratio = if (itemOval) 1f else item.style?.ratio?.takeIf { it > 0f } ?: ratio,
                    oval = itemOval,
                    onClick = { onItemTap(item) },
                    onLongClick = { onItemLongPress(item) },
                )
            }
        }
        if (state.loadingMore) {
            item(span = { GridItemSpan(maxLineSpan) }) { LoadingMoreRow() }
        }
    }
    }
}

@Composable
private fun BannerGrid(
    state: HomeUiState,
    onLoadMore: () -> Unit,
    gridState: LazyGridState,
    onItemTap: (VodItem) -> Unit,
    onItemLongPress: (VodItem) -> Unit,
) {
    val modern = isModernUi()
    LoadMoreEffect(
        state = state,
        lastVisibleIndex = { gridState.lastVisibleIndex() },
        onLoadMore = onLoadMore,
    )
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
    val columns = gridColumns(listWidthDp(maxWidth, modern), ListDisplayStyle.Banner)
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(columns),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = modernInset(modern), end = modernInset(modern), top = 8.dp, bottom = bottomNavClearance(ListBottomPadding, ignoreVisibility = true)),
        horizontalArrangement = Arrangement.spacedBy(if (modern) 12.dp else 8.dp),
        verticalArrangement = Arrangement.spacedBy(if (modern) 14.dp else 2.dp),
    ) {
        gridItemsIndexed(state.items, key = { _, it -> uniqueKeyOf(state.items, it) }) { index, item ->
            RefreshEntrance(index, columns, gridState) {
                BannerCard(item, onClick = { onItemTap(item) }, onLongClick = { onItemLongPress(item) })
            }
        }
        if (state.loadingMore) {
            item(span = { GridItemSpan(maxLineSpan) }) { LoadingMoreRow() }
        }
    }
    }
}

@Composable
private fun CardList(
    state: HomeUiState,
    onLoadMore: () -> Unit,
    gridState: LazyGridState,
    /** 单列卡片在宽屏上的最小卡宽：放得下两张就并排，竖屏手机保持单列 */
    minCardWidth: androidx.compose.ui.unit.Dp = 340.dp,
    itemContent: @Composable (VodItem) -> Unit,
) {
    LoadMoreEffect(
        state = state,
        lastVisibleIndex = { gridState.lastVisibleIndex() },
        onLoadMore = onLoadMore,
    )
    val modern = isModernUi()
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val inner = maxWidth - modernInset(modern) * 2
        val columns = if (maxWidth < 600.dp) 1 else com.github.tvbox.osc.mobile.ui.adaptive.adaptiveColumns(inner, minCardWidth, 12.dp, max = 4)
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(columns),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = modernInset(modern), end = modernInset(modern), top = 8.dp, bottom = bottomNavClearance(ListBottomPadding, ignoreVisibility = true)),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            gridItemsIndexed(state.items, key = { _, it -> uniqueKeyOf(state.items, it) }) { index, item ->
                RefreshEntrance(index, columns, gridState) { itemContent(item) }
            }
            if (state.loadingMore) {
                item(span = { GridItemSpan(maxLineSpan) }) { LoadingMoreRow() }
            }
        }
    }
}

/** 网格列数用的「屏宽」：经典首页外层已有左右 16 边距，现代首页边距在列表里 */
private fun listWidthDp(maxWidth: androidx.compose.ui.unit.Dp, modern: Boolean): Int =
    (maxWidth.value + if (modern) 0f else 32f).toInt()

private fun modernInset(modern: Boolean) = if (modern) ContentPadding else 0.dp

@Composable
private fun LoadingMoreRow() {
    if (isModernUi()) {
        com.github.tvbox.osc.mobile.ui.modern.ModernLoadingMore()
        return
    }
    Box(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(
            color = MaterialTheme.colorScheme.primary,
            strokeWidth = 2.dp,
            modifier = Modifier.size(22.dp),
        )
    }
}

/** 滚动到接近末尾时请求下一页 */
@Composable
private fun LoadMoreEffect(
    state: HomeUiState,
    lastVisibleIndex: () -> Int,
    onLoadMore: () -> Unit,
) {
    // 分类切换时即使条数和 hasMore 恰好相同，也要重新检查当前滚动位置。
    LaunchedEffect(state.selectedTypeId, state.items.size, state.hasMore) {
        snapshotFlow { lastVisibleIndex() }
            .distinctUntilChanged()
            .collect { last ->
                if (last >= 0 && last >= state.items.size - 1 - LOAD_MORE_AHEAD) onLoadMore()
            }
    }
}

private fun LazyGridState.lastVisibleIndex(): Int =
    layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1

private fun VodItem.keyOf(): String = id.ifEmpty { name + pic }

/** 站源列表可能出现完全相同的条目（node 源聚合常见），key 重复会崩 LazyList —— 附首个索引去重 */
private fun uniqueKeyOf(items: List<VodItem>, item: VodItem): String {
    val base = item.keyOf()
    var seen = 0
    for (candidate in items) {
        if (candidate === item) return if (seen == 0) base else "$base#$seen"
        if (candidate.keyOf() == base) seen++
    }
    return base
}

private fun gridColumns(
    screenWidthDp: Int,
    style: ListDisplayStyle,
    isWide: Boolean = false,
): Int {
    val available = screenWidthDp - 32
    // 源给了横图比例时按宽卡片排，手机上两列才不会挤成小横条
    if (isWide && (style == ListDisplayStyle.Grid || style == ListDisplayStyle.LargeGrid)) {
        return when {
            available >= 1200 -> 4
            available >= 760 -> 3
            else -> 2
        }
    }
    return when (style) {
        ListDisplayStyle.Grid -> com.github.tvbox.osc.mobile.ui.adaptive.standardPosterColumns(available)

        ListDisplayStyle.LargeGrid -> when {
            available >= 1000 -> 6
            available >= 800 -> 5
            available >= 600 -> 4
            available >= 400 -> 3
            else -> 2
        }

        ListDisplayStyle.Banner -> when {
            screenWidthDp >= 1200 -> 5
            screenWidthDp >= 900 -> 4
            screenWidthDp >= 700 -> 3
            else -> 2
        }

        else -> 1
    }
}

/** 左右快速滑动切换上下一个分类 */
internal fun Modifier.swipeToSwitchCategory(
    classes: List<CategoryItem>,
    selectedTypeId: String,
    onSelect: (String) -> Unit,
): Modifier = pointerInput(classes, selectedTypeId) {
    val tracker = VelocityTracker()
    detectHorizontalDragGestures(
        onDragStart = { tracker.resetTracking() },
        onHorizontalDrag = { change, _ ->
            tracker.addPosition(change.uptimeMillis, change.position)
        },
        onDragEnd = {
            val velocityX = tracker.calculateVelocity().x
            val index = classes.indexOfFirst { it.id == selectedTypeId }
            if (abs(velocityX) >= 200f && index >= 0) {
                if (velocityX < 0f && index < classes.lastIndex) {
                    onSelect(classes[index + 1].id)
                } else if (velocityX > 0f && index > 0) {
                    onSelect(classes[index - 1].id)
                }
            }
        },
    )
}

@Composable
private fun ErrorBody(
    message: String,
    onRetry: () -> Unit,
    onSwitchSite: () -> Unit,
    onOpenApi: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier.padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "重试: ${message.ifBlank { "接口加载失败" }}",
            color = scheme.onSurface,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FilledTonalButton(onClick = onRetry) { Text("重试") }
            OutlinedButton(onClick = onSwitchSite) { Text("切换站源") }
            OutlinedButton(onClick = onOpenApi) { Text("切换接口") }
        }
    }
}


/** 刷新结束时按行淡入上浮；没有刷新反馈（LocalRefreshPulse 为空）时原样放内容 */
@Composable
private fun RefreshEntrance(index: Int, columns: Int, grid: LazyGridState, content: @Composable () -> Unit) {
    val pulse = LocalRefreshPulse.current
    if (pulse == null) {
        content()
        return
    }
    Box(Modifier.refreshEntrance(pulse, index, columns, grid), propagateMinConstraints = true) { content() }
}
