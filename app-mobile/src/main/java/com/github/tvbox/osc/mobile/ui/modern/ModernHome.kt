@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.github.tvbox.osc.mobile.ui.modern

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.github.tvbox.osc.mobile.data.HomeUiState
import com.github.tvbox.osc.mobile.ui.adaptive.tabContentPadding
import com.github.tvbox.osc.mobile.data.LoadPhase
import com.github.tvbox.osc.mobile.data.VodItem

/** 现代首页头部（不含状态栏）：单行 logo · 站源名 · 推送/搜索/历史/收藏 */
private val HeaderHeight = 52.dp

/**
 * 现代首页：单行头部 logo · 站源名 · 推送/搜索/历史/收藏（下滑收起、上滑展开），胶囊分类页签，
 * 骨架屏加载，弹窗全部换成底部面板。参数与经典首页一一对应，行为不变。
 */
@Composable
fun ModernHomeScreen(
    state: HomeUiState,
    onRetry: () -> Unit,
    onGoSettings: () -> Unit,
    onOpenApi: () -> Unit,
    onRefreshApi: () -> Unit,
    onFolderBack: () -> Unit,
    onOpenDetail: (VodItem) -> Unit,
    onItemLongPress: (VodItem) -> Unit,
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
    onSearch: () -> Unit,
    onPush: () -> Unit,
    onHistory: () -> Unit,
    onFavorite: () -> Unit,
) {
    val palette = modernPalette()
    val haptic = LocalHapticFeedback.current
    var showSites by remember { mutableStateOf(false) }
    var showCategories by remember { mutableStateOf(false) }
    var showHeader by remember { mutableStateOf(true) }
    var scrolled by remember { mutableStateOf(false) }
    val statusTop = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding()
    val headerArea by animateDpAsState(
        if (showHeader) HeaderHeight else 0.dp,
        tween(240, easing = FastOutSlowInEasing),
        label = "modernHeader",
    )

    Column(
        Modifier
            .fillMaxSize()
            .background(palette.canvas)
            // 横屏让出左侧导航栏与挖孔
            .tabContentPadding(ignoreVisibility = true),
    ) {
        // 状态栏单独占位：头部收起时整块滑进这一条下面并淡出，不会和状态栏图标叠在一起
        Spacer(Modifier.fillMaxWidth().height(statusTop))
        Box(
            Modifier
                .fillMaxWidth()
                .height(headerArea)
                .clipToBounds()
                .graphicsLayer { alpha = (headerArea / HeaderHeight).coerceIn(0f, 1f) },
        ) {
            Box(Modifier.align(Alignment.BottomCenter)) {
                ModernHomeHeader(
                    sourceName = state.sourceName,
                    logoUrl = state.apiLogo,
                    onLogoClick = onOpenApi,
                    onLogoLongClick = onRefreshApi,
                    onTitleClick = { showSites = true },
                    onSearch = onSearch,
                    onPush = onPush,
                    onHistory = onHistory,
                    onFavorite = onFavorite,
                    height = HeaderHeight,
                )
            }
        }
        val body = Modifier.fillMaxWidth().weight(1f)
        when (state.phase) {
            LoadPhase.Loading -> HomeSkeleton(body, withCategories = true)

            LoadPhase.NeedApi -> Box(body, contentAlignment = Alignment.Center) {
                ModernEmpty(
                    icon = ModernIcons.Tv,
                    title = "还没有配置接口",
                    message = "去设置里填入一个 TVBox 接口地址就能开始",
                    actions = { ModernButton("去设置", onClick = onGoSettings) },
                )
            }

            LoadPhase.Error -> Box(body, contentAlignment = Alignment.Center) {
                ModernEmpty(
                    icon = ModernIcons.Refresh,
                    title = "接口加载失败",
                    message = state.message.ifBlank { "请检查网络或接口地址" },
                    actions = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            ModernButton("重试", onClick = onRetry)
                            Row(
                                Modifier.padding(top = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                ModernButton("切换站源", onClick = { showSites = true }, prominent = false, height = 38.dp)
                                ModernButton("切换接口", onClick = onOpenApi, prominent = false, height = 38.dp)
                            }
                        }
                    },
                )
            }

            LoadPhase.Empty, LoadPhase.Ready -> ModernHomeBody(
                state = state,
                modifier = body,
                scrolled = scrolled,
                onSelectCategory = onSelectCategory,
                onSelectFilter = onSelectFilter,
                onToggleFilters = onToggleFilters,
                onCycleStyle = onCycleStyle,
                onLoadMore = onLoadMore,
                onRefresh = onRefresh,
                onOpenCategories = { showCategories = true },
                onFolderBack = onFolderBack,
                onOpenDetail = onOpenDetail,
                onItemLongPress = { item ->
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onItemLongPress(item)
                },
                onScroll = { atTop, delta ->
                    scrolled = !atTop
                    if (delta > 5) showHeader = false else if (delta < -5) showHeader = true
                },
            )
        }
    }

    if (showSites) {
        ModernSiteSheet(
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
        ModernCategorySheet(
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
