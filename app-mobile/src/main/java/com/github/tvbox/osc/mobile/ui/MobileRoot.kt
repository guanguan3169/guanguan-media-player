@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.github.tvbox.osc.mobile.ui

import com.github.tvbox.osc.mobile.ui.player.rememberFullscreenRotation
import com.github.tvbox.osc.mobile.ui.adaptive.*
import com.github.tvbox.osc.mobile.ui.navigation.NavigationItem
import com.github.tvbox.osc.mobile.ui.navigation.SharedNavigationBar
import com.github.tvbox.osc.mobile.ui.navigation.navigationBarHeight
import com.github.tvbox.osc.mobile.ui.theme.NavPosition
import com.github.tvbox.osc.mobile.ui.theme.NavLayout
import com.github.tvbox.osc.mobile.ui.theme.NavQuickAction
import com.github.tvbox.osc.mobile.ui.theme.NavMotion
import com.github.tvbox.osc.mobile.ui.theme.MotionSpeed
import com.github.tvbox.osc.mobile.ui.theme.LocalThemeConfig
import com.github.tvbox.osc.mobile.ui.theme.isDarkTone
import com.github.tvbox.osc.mobile.ui.theme.UiStyle
import com.github.tvbox.osc.mobile.ui.theme.WithUiStyle
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbNavigationOverlay
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import com.github.tvbox.osc.mobile.ui.anim.AppMotion
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LayersClear
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.zIndex
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.tvbox.osc.mobile.MainActivity
import com.github.tvbox.osc.mobile.extension.ExtensionPage
import com.github.tvbox.osc.cache.RoomDataManger
import com.github.tvbox.osc.mobile.data.HistoryItem
import com.github.tvbox.osc.mobile.ui.tmdb.PortraitSheetArtwork
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbStyle2Sheet
import com.github.tvbox.osc.mobile.ui.tmdb.HistoryResume
import com.github.tvbox.osc.mobile.data.ApiConfigViewModel
import com.github.tvbox.osc.mobile.data.EpisodeMeta
import com.github.tvbox.osc.mobile.data.DetailViewModel
import com.github.tvbox.osc.mobile.data.VodItem
import com.github.tvbox.osc.mobile.data.HomeViewModel
import com.github.tvbox.osc.mobile.data.LoadPhase
import com.github.tvbox.osc.mobile.ui.detail.DetailScreen
import com.github.tvbox.osc.mobile.ui.glass.GlassSurface
import com.github.tvbox.osc.mobile.ui.home.HomeScreen
import com.github.tvbox.osc.mobile.ui.home.OpenSourceEnvelopeDialog
import com.github.tvbox.osc.mobile.ui.home.OpenSourceLetterPrefs
import com.github.tvbox.osc.mobile.ui.settings.ApiConfigScreen
import com.github.tvbox.osc.mobile.ui.settings.ApiPickerDialog
import com.github.tvbox.osc.mobile.ui.settings.AboutDialog
import com.github.tvbox.osc.mobile.ui.settings.SettingsScreen
import com.github.tvbox.osc.mobile.ui.live.LiveConfigScreen
import com.github.tvbox.osc.mobile.ui.live.LiveScreen
import com.github.tvbox.osc.mobile.ui.theme.GlassBase
import androidx.compose.ui.platform.LocalConfiguration
import com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperBackground
import com.github.tvbox.osc.mobile.ui.wallpaper.isActive
import com.github.tvbox.osc.mobile.ui.wallpaper.useLightText
import com.github.tvbox.osc.mobile.ui.theme.NavInactive
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.tmdb.TmdbAutoScraper
import com.github.tvbox.osc.mobile.tmdb.TmdbNavAction
import com.github.tvbox.osc.mobile.tmdb.TmdbNavigator
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbConfigScreen
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbDetailScreen
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbDetailViewModel
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbEditMatchSheet
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbMatchFailedSheet
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbPersonScreen
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbPersonSheet
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbPreviewPlayback
import com.github.tvbox.osc.mobile.ui.tmdb.rememberPlayerPanelMetadata
import com.github.tvbox.osc.mobile.ui.tmdb.rememberPreviewIndices
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbPlaybackBinding
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbSeasonScreen
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbSourceMatchScreen
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbVodRef
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Search
import androidx.compose.ui.text.style.TextOverflow
import com.github.tvbox.osc.util.HawkConfig
import com.orhanobut.hawk.Hawk
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.blur.materials.HazeMaterials
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

/**
 * 底部/侧边导航的一项。本体自带的用伴生常量，扩展插件登记的 [NavTab] 包成 [extension]；
 * 按 [key] 比较，状态保存（rememberSaveable）也按 key。
 */
private class Tab private constructor(
    val key: String,
    val label: String,
    val icon: ImageVector,
    val activeIcon: ImageVector,
    val order: Int,
    val extension: com.github.tvbox.osc.mobile.extension.NavTab? = null,
) {
    override fun equals(other: Any?) = other is Tab && other.key == key
    override fun hashCode() = key.hashCode()

    companion object {
        val Home = Tab("home", "首页", Icons.Outlined.Home, Icons.Rounded.Home, 0)
        val Channel = Tab("channel", "频道", Icons.Outlined.LiveTv, Icons.Rounded.LiveTv, 30)
        val ShortDrama = Tab("shortDrama", "短剧", Icons.Outlined.Movie, Icons.Rounded.Movie, 40)
        val Settings = Tab("settings", "设置", Icons.Outlined.Settings, Icons.Rounded.Settings, 100)
        private val builtins = listOf(Home, Channel, ShortDrama, Settings)

        fun of(tab: com.github.tvbox.osc.mobile.extension.NavTab) =
            Tab("ext:" + tab.id, tab.label, tab.icon, tab.activeIcon, tab.order, tab)

        /** 本体自带 + 已装扩展的全部 tab，按 order 排 */
        val all: List<Tab> by lazy {
            (builtins + com.github.tvbox.osc.mobile.extension.MobileExtensions.registry.navTabs.map(::of)).sortedBy { it.order }
        }
    }
}

private enum class Page { Tabs, Detail, ApiList, LiveConfig, TmdbConfig, TmdbSourceMatch, Extension, ShortDramaSources, ThemeSetting, RfwTheme, NavigationSetting, DanmakuStyleSetting, PlaybackSetting, EpisodeRuleSetting, WallpaperSetting, Changelog, CacheManage, LogSettings, BackupSync, WallpaperLibrary, NodeWebview, Search, Favorite, History, SourceFolder }

/** TMDB 页面栈：Detail 可叠加 Person/Season/新 Detail */
internal sealed interface TmdbRoute {
    data class Detail(
        val tmdbId: Int,
        val isMovie: Boolean,
        val vodRef: TmdbVodRef?,
        val historyResume: HistoryResume? = null,
    ) : TmdbRoute

    data class Person(val personId: Int) : TmdbRoute
    data class Season(val tvId: Int, val seasonNumber: Int, val tvName: String?) : TmdbRoute
}

internal suspend fun HistoryItem.inlineResumeRoute(item: VodItem): TmdbRoute.Detail? {
    if (!TmdbStore.inlinePlaybackActive || item.id.isBlank() || item.id.contains("msearch:")) return null
    if (historyApi != RoomDataManger.currentHistoryApi()) return null
    val source = com.github.tvbox.osc.api.ApiConfig.get().getSource(item.sourceKey) ?: return null
    if (source.isPush || source.key == "push_fallback") return null
    val match = TmdbNavigator.resolve(item.name, item.sourceKey, item.id) as? TmdbNavAction.OpenTmdb ?: return null
    return TmdbRoute.Detail(
        match.tmdbId, match.isMovie, TmdbVodRef(item.sourceKey, item.id, item.name, item.pic),
        historyResume = HistoryResume(historyApi,
            com.github.tvbox.osc.mobile.data.PlaybackHistory.read(historyApi, item.sourceKey, item.id) ?: vodInfo
        ),
    )
}

@Composable
fun MobileRoot() {
    val hazeState = rememberHazeState()
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val scope = rememberCoroutineScope()
    val backupActions = com.github.tvbox.osc.mobile.ui.settings.rememberBackupActions()
    val navigationConfig = LocalThemeConfig.current.navigation

    var page by remember { mutableStateOf(Page.Tabs) }
    // 每页的 rememberSaveable 状态（列表滚动位置等）：切换 page 后是否保留记忆。
    // 页面用 when(page) 手写栈，返回上一级时 composable 会离开组合再重建，
    // 没有这个 holder 的话上一页的 rememberLazyListState / rememberScrollState 全部丢失、回到顶部。
    val pageStateHolder = rememberSaveableStateHolder()
    // Tab 切换（首页/推荐/设置…）同理：切走再切回要保留该 tab 的滚动位置
    val tabStateHolder = rememberSaveableStateHolder()
    // 扩展 tab 可以要求启动时直接进入
    val startupNavigationKey = remember {
        val requested = if (navigationConfig.enabled) navigationConfig.startupKey else ""
        if (requested == "last") Hawk.get<String>("navigationLastTab", "home") else requested
    }
    var startupNavigationResolved by remember { mutableStateOf(startupNavigationKey.isEmpty()) }
    var tab by remember {
        val preferred = Tab.all.firstOrNull { it.key == startupNavigationKey && it.key !in navigationConfig.hidden &&
            runCatching { it.extension?.visible() ?: true }.getOrDefault(false) }
        mutableStateOf(
            preferred ?: Tab.all.firstOrNull { t ->
                (!navigationConfig.enabled || t.key !in navigationConfig.hidden) &&
                    runCatching { t.extension?.let { it.visible() && it.openAtStartup() } == true }.getOrDefault(false)
            } ?: Tab.Home,
        )
    }
    LaunchedEffect(tab.key) { Hawk.put("navigationLastTab", tab.key) }
    // 扩展登记的整页（设置项打开的配置页等）
    var extensionPage by remember { mutableStateOf<String?>(null) }
    var liveFullscreen by remember { mutableStateOf(false) }
    /** 首页主题打开了二级分类页：这时不显示底部导航 */
    var homeSubPage by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showOpenSourceLetter by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(tab) {
        if (tab == Tab.Home && OpenSourceLetterPrefs.shouldAutoShow()) {
            kotlinx.coroutines.delay(450)
            if (tab == Tab.Home && OpenSourceLetterPrefs.shouldAutoShow()) {
                OpenSourceLetterPrefs.markAutoShownThisSession()
                showOpenSourceLetter = true
            }
        }
    }
    var showApiPicker by remember { mutableStateOf(false) }
    var showPush by rememberSaveable { mutableStateOf(false) }
    var pendingLocalVideo by rememberSaveable { mutableStateOf<String?>(null) }
    // NodeJS：配置页 + 内置 WebView（配置中心）
    var nodeWebviewUrl by remember { mutableStateOf<String?>(null) }
    var nodeWebviewTitle by remember { mutableStateOf<String?>(null) }
    var detailItem by remember { mutableStateOf<VodItem?>(null) }
    // 详情页的来路：从搜索结果/收藏/历史点进去的，返回时回那一页
    var detailOrigin by remember { mutableStateOf(Page.Tabs) }
    // 配置中心 WebView 的来路
    var webviewOrigin by remember { mutableStateOf(Page.Tabs) }
    // 页面切换方向：TMDB↔详情等跳转的进/退场与 Page 序号无关，显式记录
    var navForward by remember { mutableStateOf(true) }

    // TMDB 导航栈与弹窗：栈非空时作为全屏覆盖层盖在当前页上面，
    // 不切换 page —— 播放详情页的 PlayerSession 不会被销毁，返回继续播
    var tmdbStack by remember { mutableStateOf<List<TmdbRoute>>(emptyList()) }
    // 播放器「剧情」侧边面板（tmdbId, isMovie, title）+ 两段式关闭动画
    var tmdbPlotPanel by remember { mutableStateOf<Triple<Int, Boolean, String>?>(null) }
    var tmdbPlotVisible by remember { mutableStateOf(false) }
    var tmdbMatchLoading by remember { mutableStateOf<String?>(null) }
    var tmdbMatchFailed by remember { mutableStateOf<TmdbNavAction.MatchFailed?>(null) }
    var tmdbPendingItem by remember { mutableStateOf<VodItem?>(null) }
    var tmdbNetworkError by remember { mutableStateOf<TmdbNavAction.NetworkError?>(null) }
    var tmdbEditMatchFor by remember { mutableStateOf<TmdbRoute.Detail?>(null) }
    var personSheet by remember { mutableStateOf<Pair<Int, String?>?>(null) }
    // 简介超链接的分类页：站源 + 链接
    var vodLinkCategory by remember { mutableStateOf<Pair<String, com.github.tvbox.osc.mobile.ui.detail.VodLinkSpan>?>(null) }
    // 从链接列表点进详情：详情盖在列表上，返回先回列表，不退到首页
    var vodLinkUnderDetail by remember { mutableStateOf(false) }
    // 文件夹浏览页（搜索结果里的文件夹等）：返回时回到来的那页
    var browseOrigin by remember { mutableStateOf(Page.Search) }

    val enterDetail: () -> Unit = {
        if (page != Page.Detail) detailOrigin = page
        navForward = true
        page = Page.Detail
    }

    val enterWebview: (String, String?) -> Unit = { url, title ->
        if (page != Page.NodeWebview) webviewOrigin = page
        nodeWebviewUrl = url
        nodeWebviewTitle = title
        navForward = true
        page = Page.NodeWebview
    }

    val homeVm: HomeViewModel = viewModel()
    val homeState by homeVm.state.collectAsStateWithLifecycle()
    // 首页的提示（刷新失败、站源扩展动作的 msg 等）：之前没人接，提示一直发不出来
    val homeActionMessage by homeVm.actionMessage.collectAsStateWithLifecycle()
    LaunchedEffect(homeActionMessage) {
        homeActionMessage?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            homeVm.clearActionMessage()
        }
    }
    val configurationReady by homeVm.configurationReady.collectAsStateWithLifecycle()
    // 缓存：内存吃紧时放掉内存层、轮播素材预读；首页起来后再做每天一次的维护
    LaunchedEffect(Unit) {
        com.github.tvbox.osc.mobile.cache.CacheCenter.install(context)
        kotlinx.coroutines.delay(20_000)
        runCatching { com.github.tvbox.osc.mobile.cache.CacheCenter.maintainIfDue(context) }
    }
    val detailVm: DetailViewModel = viewModel()
    val detailState by detailVm.state.collectAsStateWithLifecycle()
    val openingItem by detailVm.openingItem.collectAsStateWithLifecycle()
    val apiVm: ApiConfigViewModel = viewModel()
    val apiLines by apiVm.lines.collectAsStateWithLifecycle()
    val activeApiUrl by apiVm.activeUrl.collectAsStateWithLifecycle()
    val nodeState by com.github.tvbox.osc.mobile.node.NodeJsSpiderService.state.collectAsStateWithLifecycle()
    val dramaSourceRevision by com.github.tvbox.osc.mobile.data.shortdrama.ShortDramaRepository.sourceRevision.collectAsStateWithLifecycle()
    var sourceCatalogRevision by remember { mutableIntStateOf(0) }
    // 分类标记来自接口，也可由用户手动归类；无合格站源时不占主导航位置。
    val shortDramaAvailable = remember(homeState.sites, homeState.phase, activeApiUrl, nodeState, dramaSourceRevision, sourceCatalogRevision) {
        com.github.tvbox.osc.mobile.data.shortdrama.ShortDramaRepository.sources().isNotEmpty()
    }
    val searchVm: com.github.tvbox.osc.mobile.data.SearchViewModel = viewModel()
    val libraryVm: com.github.tvbox.osc.mobile.data.LibraryViewModel = viewModel()
    LaunchedEffect(activeApiUrl) { libraryVm.loadHistory(activeApiUrl.trim()) }
    val vodLinkVm: com.github.tvbox.osc.mobile.data.VodLinkCategoryViewModel = viewModel()
    val vodLinkState by vodLinkVm.state.collectAsStateWithLifecycle()
    val browseVm: com.github.tvbox.osc.mobile.data.FolderBrowseViewModel = viewModel()
    val browseState by browseVm.state.collectAsStateWithLifecycle()

    val navigationItems = Tab.all.map { entry ->
        val available = (entry != Tab.ShortDrama || shortDramaAvailable) &&
            runCatching { entry.extension?.visible() ?: true }.getOrDefault(false)
        NavigationItem(entry.key, entry.label, entry.icon, entry.activeIcon, available,
            if (available) null else if (entry == Tab.ShortDrama) "添加短剧站源后可用" else "请先启用对应插件功能")
    } + com.github.tvbox.osc.mobile.ui.navigation.libraryNavigationItems()
    LaunchedEffect(configurationReady, navigationItems.map { it.key to it.available }) {
        if (configurationReady && !startupNavigationResolved) {
            startupNavigationResolved = true
            navigationItems.firstOrNull { it.action == null && it.key == startupNavigationKey && it.available && it.key !in navigationConfig.hidden }
                ?.let { item -> Tab.all.firstOrNull { it.key == item.key }?.let { tab = it } }
        }
    }
    LaunchedEffect(navigationItems.map { it.key to it.available }, navigationConfig.hidden, navigationConfig.enabled, tab.key) {
        if (navigationItems.none { it.key == tab.key && it.available } ||
            navigationConfig.enabled && tab.key in navigationConfig.hidden) tab = Tab.Home
    }

    LaunchedEffect(Unit) {
        if (activity != null) homeVm.load(activity)
    }

    // 扩展插件的开机回调（比如 Node.js 项目的「开软件自启」）
    LaunchedEffect(Unit) {
        runCatching { com.github.tvbox.osc.mobile.extension.MobileExtensions.registry.runAppStart(context) }
    }

    // 其它应用通过“打开方式”把 .py/.js 交给 Koreplay 时，直接进入
    // 自定义站源聚合导入流程，不要求用户先手动打开接口配置页。
    LaunchedEffect(activity) {
        val host = activity ?: return@LaunchedEffect
        MainActivity.externalScriptUris.collect { uris ->
            page = Page.ApiList
            apiVm.importLocalScripts(host, uris) { count ->
                if (count > 0) homeVm.load(host)
                Toast.makeText(
                    context,
                    if (count > 0) "已快速添加 $count 个自定义站源" else "未找到可导入的 .py/.js 文件",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    // node 源推来的 openInternalWebview：配置中心里的「通用配置/弹幕服务」会再推一次，
    // 已经在 WebView 页时原地跳转，不能吞掉。
    LaunchedEffect(Unit) {
        com.github.tvbox.osc.mobile.node.NodeUiEvents.webviewRequests.collect { url ->
            if (page == Page.NodeWebview) {
                if (nodeWebviewUrl != url) {
                    nodeWebviewUrl = url
                    nodeWebviewTitle = null
                }
            } else {
                enterWebview(url, null)
            }
        }
    }

    // node 站点合并完成：刷新首页源列表并切到第一个 node 源
    LaunchedEffect(Unit) {
        com.github.tvbox.osc.mobile.node.NodeUiEvents.sitesMerged.collect {
            homeVm.onNodeSitesMerged()
            sourceCatalogRevision++
        }
    }

    DisposableEffect(activity, detailVm) {
        val host = activity as? MainActivity
        val handler: () -> Boolean = {
            when {
                detailVm.cancelOpening() -> true
                page == Page.Detail -> {
                    detailVm.close()
                    vodLinkUnderDetail = false
                    page = detailOrigin
                    detailOrigin = Page.Tabs
                    true
                }
                else -> false
            }
        }
        host?.onSpiderFinish = handler
        onDispose {
            host?.let { if (it.onSpiderFinish === handler) it.onSpiderFinish = null }
            detailVm.cancelOpening()
        }
    }

    // 用户离开详情页/换 tab/换源时，取消进行中的详情请求（防止迟到回包自动起播）。
    // 秒进流程下「进详情页」也改 page，不能跟着取消，只在不在详情页时取消。
    LaunchedEffect(page, tab, homeState.sourceKey, homeState.selectedTypeId) {
        if (page != Page.Detail) detailVm.cancelOpening()
    }

    // 搜索只在搜索页跑：进详情/离开就暂停，回来续跑
    LaunchedEffect(page) {
        if (page == Page.Search) searchVm.resumeSearch() else searchVm.pauseSearch()
    }

    // 自动刮削：列表数据到齐后后台匹配（并发 2、间隔 300ms，见 TmdbAutoScraper）
    LaunchedEffect(
        homeState.sourceKey, homeState.selectedTypeId, homeState.selectedFilters,
        homeState.page, homeState.items,
    ) {
        if (homeState.items.isEmpty()) return@LaunchedEffect
        val searchOnlySource = com.github.tvbox.osc.api.ApiConfig.get()
            .getSource(homeState.sourceKey)?.indexs == 1
        TmdbAutoScraper.scrapeList(
            sourceKey = homeState.sourceKey.ifEmpty { null },
            sessionKey = "${homeState.sourceKey}|${homeState.selectedTypeId}|${homeState.selectedFilters}|${homeState.page}",
            items = homeState.items.map {
                Triple(
                    it.id,
                    it.name,
                    it.action == null && !it.isFolder && !it.id.contains("msearch:") && !searchOnlySource,
                )
            },
        )
    }

    val openVodDetail: (VodItem) -> Unit = { item ->
        // 进详情先让搜索让路，详情才有车道
        searchVm.pauseSearch()
        // 秒进：立刻进详情页（页面自身显示加载态），数据到了再填
        detailItem = item
        enterDetail()
        detailVm.open(
            item,
            detailVm.sourceNameOf(item.sourceKey),
            onReady = {},
            onError = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() },
        )
    }

    fun openPlaybackItem(item: VodItem) {
        tmdbStack = emptyList()
        tmdbPlotPanel = null
        vodLinkCategory = null
        showApiPicker = false
        searchVm.pauseSearch()
        detailItem = item
        enterDetail()
        detailVm.open(
            item, detailVm.sourceNameOf(item.sourceKey), onReady = {},
            onError = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() },
            requestedAutoplay = true,
        )
    }

    // 输入链接后自动交给当前接口的推送解析器，没有解析器时使用内置播放。
    fun playPush(content: String) {
        val value = content.trim()
        if (value.isEmpty()) {
            Toast.makeText(context, "请输入播放链接或分享内容", Toast.LENGTH_SHORT).show()
            return
        }
        if (!configurationReady) {
            MainActivity.enqueuePush(value)
            Toast.makeText(context, "正在加载线路，完成后继续推送", Toast.LENGTH_SHORT).show()
            return
        }
        openPlaybackItem(VodItem(
            id = value, name = "推送播放", pic = "", note = "", year = 0,
            type = "", area = "", sourceKey = com.github.tvbox.osc.api.ApiConfig.get().pushSourceBean.key, tag = "",
        ))
    }

    // 注册在弹窗之外，系统文件选择器返回/Activity 重建后仍能收到结果。
    val localVideoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pendingLocalVideo = uri.toString()
    }
    // 关闭弹窗即取消读取；保存 URI 让系统重建 Activity 后能继续打开文件。
    LaunchedEffect(pendingLocalVideo) {
        val uri = pendingLocalVideo ?: return@LaunchedEffect
        val item = try {
            withContext(Dispatchers.IO) {
                com.github.tvbox.osc.mobile.data.push.localVideoItem(context, android.net.Uri.parse(uri))
            }
        } catch (error: java.io.IOException) {
            if (pendingLocalVideo != uri) return@LaunchedEffect
            pendingLocalVideo = null
            Toast.makeText(context, error.message ?: "无法打开视频，请重新选择文件", Toast.LENGTH_SHORT).show()
            return@LaunchedEffect
        }
        if (pendingLocalVideo != uri) return@LaunchedEffect
        pendingLocalVideo = null
        showPush = false
        // 本地文件始终直接播放，不依赖接口加载或远端推送解析器。
        openPlaybackItem(item)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    val latestPlayPush by rememberUpdatedState<(String) -> Unit>({ playPush(it) })
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            MainActivity.pendingPush.filterNotNull().collectLatest { request ->
                // 冷启动先加载线路，避免先用内置源吃掉应由网盘推送源解析的分享。
                snapshotFlow { configurationReady }.first { it }
                latestPlayPush(request.content)
                MainActivity.consumePush(request)
            }
        }
    }

    fun openLibraryDetail(item: VodItem, resume: HistoryResume?) {
        detailItem = item
        enterDetail()
        detailVm.open(
            item, detailVm.sourceNameOf(item.sourceKey), onReady = {},
            onError = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() },
            resumeFlag = resume?.flag,
            resumeIndex = resume?.index ?: -1,
            requestedAutoplay = if (resume != null) true else null,
        )
    }

    // Opening is owned by the library page; a second tap replaces an outstanding lookup.
    var libraryRequest by remember { mutableStateOf<Pair<VodItem, HistoryItem?>?>(null) }
    fun openLibraryItem(item: VodItem, history: HistoryItem? = null) {
        if (history != null && history.historyApi != RoomDataManger.currentHistoryApi()) return
        val source = com.github.tvbox.osc.api.ApiConfig.get().getSource(item.sourceKey)
        if (item.sourceKey.isNotEmpty() && source == null) {
            libraryRequest = null
            navForward = true
            searchVm.onInput(item.name)
            searchVm.search(item.name)
            page = Page.Search
            return
        }
        libraryRequest = item to history
    }

    LaunchedEffect(libraryRequest, page, activeApiUrl) {
        val (item, history) = libraryRequest ?: return@LaunchedEffect
        val origin = if (history == null) Page.Favorite else Page.History
        fun stillOnEntry() = page == origin && (history == null || history.historyApi == RoomDataManger.currentHistoryApi())
        if (stillOnEntry()) {
            val fixed = if (item.id.isBlank() && item.name.isNotBlank()) {
                val id = kotlinx.coroutines.withTimeoutOrNull(15_000) {
                    searchVm.quickSearch(item.name, item.sourceKey).firstOrNull()?.id
                }
                if (id.isNullOrBlank()) item else item.copy(id = id)
            } else item
            val route = if (history != null && stillOnEntry()) history.inlineResumeRoute(fixed) else null
            ensureActive()
            if (stillOnEntry()) {
                if (route == null) {
                    openLibraryDetail(fixed, history?.let { HistoryResume(it.historyApi, it.vodInfo) })
                } else {
                    navForward = true
                    tmdbStack = tmdbStack + route
                }
            }
        }
        libraryRequest = null
    }

    val openTmdbDetail: (Int, Boolean, TmdbVodRef?) -> Unit = { tmdbId, isMovie, vodRef ->
        navForward = true
        tmdbStack = tmdbStack + TmdbRoute.Detail(tmdbId, isMovie, vodRef)
    }

    // 绑定站源快搜多结果选择弹窗
    var boundSearchResults by remember { mutableStateOf<List<VodItem>?>(null) }
    var boundSearchTitle by remember { mutableStateOf("") }
    var boundSearchSourceName by remember { mutableStateOf("") }
    var boundSearchMeta by remember { mutableStateOf<TmdbPlayMeta?>(null) }

    /** 播放选中的绑定源结果：跳该源 VOD 详情页 */
    val playBoundResult: (VodItem, TmdbPlayMeta) -> Unit = { item, meta ->
        detailItem = item
        tmdbStack = emptyList()
        enterDetail()
        detailVm.openWithTmdb(
            item,
            detailVm.sourceNameOf(item.sourceKey),
            meta,
            onReady = {},
            onError = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() },
        )
    }

    /** 退一级 TMDB 栈；栈退空后覆盖层整体滑出，露出原页面（播放状态保持） */
    val popTmdb: () -> Unit = {
        navForward = false
        tmdbStack = tmdbStack.dropLast(1)
    }

    /** 长按卡片快搜：带片名直接进搜索页开搜 */
    val openQuickSearch: (VodItem) -> Unit = { item ->
        if (item.name.isNotBlank()) {
            searchVm.onInput(item.name)
            searchVm.search(item.name)
            navForward = true
            page = Page.Search
        }
    }

    // 扩展插件拿到的跳转能力：只暴露这几个动作，界面插件内部结构不对扩展公开
    val extensionNavigator = remember {
        object : com.github.tvbox.osc.mobile.extension.ExtensionNavigator {
            override fun openPage(id: String) {
                if (com.github.tvbox.osc.mobile.extension.MobileExtensions.registry.page(id) == null) return
                extensionPage = id
                navForward = true
                page = Page.Extension
            }

            override fun back() {
                if (page == Page.Extension) {
                    navForward = false
                    page = Page.Tabs
                }
            }

            override fun openSearch(keyword: String) {
                searchVm.onInput(keyword)
                searchVm.search(keyword)
                navForward = true
                tmdbStack = emptyList()
                page = Page.Search
            }

            override fun openTmdbDetail(tmdbId: Int, isMovie: Boolean) {
                navForward = true
                tmdbStack = tmdbStack + TmdbRoute.Detail(tmdbId, isMovie, null)
            }

            override fun openVod(sourceKey: String, vodId: String, name: String, pic: String) {
                val item = VodItem(
                    id = vodId,
                    name = name,
                    pic = pic,
                    note = "",
                    year = 0,
                    type = "",
                    area = "",
                    sourceKey = sourceKey,
                    tag = "",
                    action = null,
                )
                searchVm.pauseSearch()
                detailItem = item
                tmdbStack = emptyList()
                if (page != Page.Detail) detailOrigin = page
                navForward = true
                page = Page.Detail
                detailVm.open(
                    item,
                    detailVm.sourceNameOf(item.sourceKey),
                    onReady = {},
                    onError = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() },
                )
            }
        }
    }

    /** 文件夹浏览页：按条目自己的站源拉分类，返回回到来的那页 */
    val openFolderPage: (VodItem) -> Unit = { item ->
        if (item.id.isNotBlank()) {
            browseOrigin = page
            browseVm.open(
                com.github.tvbox.osc.mobile.data.FolderLevel(
                    sourceKey = item.sourceKey.ifEmpty { homeState.sourceKey },
                    categoryId = item.id,
                    title = item.name,
                ),
            )
            navForward = true
            page = Page.SourceFolder
        }
    }

    /** onFolder 决定文件夹条目在哪下钻：首页分类列表里原地进，其它列表新开一层 */
    fun openVodItem(
        item: VodItem,
        onFolder: (VodItem) -> Unit = openFolderPage,
    ) {
        android.util.Log.i(
            "MobileVodClick",
            "tap source=${item.sourceKey} id=${item.id} name=${item.name} tag=${item.tag} action=${item.action}",
        )
        val configPage = com.github.tvbox.osc.mobile.node.NodeConfigNavigation.itemUrl(
            item.sourceKey.ifEmpty { homeState.sourceKey }, item.pic, item.id,
        )
        when {
            // Resolve baseset QR/proxy pictures before action, folder, or search handling.
            configPage != null -> {
                detailVm.cancelOpening()
                enterWebview(configPage, item.name)
            }
            com.github.tvbox.osc.mobile.data.action.MobileActionHandler.isActionItem(
                item,
                com.github.tvbox.osc.api.ApiConfig.get().getSource(item.sourceKey.ifEmpty { homeState.sourceKey }),
            ) -> {
                detailVm.cancelOpening()
                val actionSource = com.github.tvbox.osc.api.ApiConfig.get()
                    .getSource(item.sourceKey.ifEmpty { homeState.sourceKey })
                if (actionSource != null) {
                    com.github.tvbox.osc.mobile.data.action.MobileActionHandler.handle(
                        item = item,
                        source = actionSource,
                        onRefresh = { homeVm.refresh() },
                        onOpenWebview = { url, title ->
                            enterWebview(url, title)
                        },
                        onNavigateDetail = { ids, skey ->
                            val key = skey?.takeIf { it.isNotBlank() } ?: item.sourceKey
                            openVodDetail(item.copy(id = ids, name = ids, sourceKey = key, action = null, tag = ""))
                        },
                        onNavigateSearch = { keyword, _ ->
                            searchVm.onInput(keyword)
                            searchVm.search(keyword)
                            navForward = true
                            page = Page.Search
                        },
                    )
                }
            }
            item.isCategoryEntry -> {
                detailVm.cancelOpening()
                onFolder(item)
            }
            // indexs=1 的源专门用来搜索，msearch: 项同理，点一下直接跳搜索
            item.id.contains("msearch:") ||
                com.github.tvbox.osc.api.ApiConfig.get()
                    .getSource(item.sourceKey)?.indexs == 1 -> openQuickSearch(item)
            else -> {
                android.util.Log.i("MobileVodClick", "dispatch=detail-request id=${item.id} name=${item.name}")
                // TMDB 匹配链：未配置/关闭时直接 VOD 详情
                val tmdbActive = TmdbApi.isConfigured &&
                    TmdbStore.integrationEnabled &&
                    TmdbStore.isSourceMatchEnabled(item.sourceKey) &&
                    !item.id.contains("msearch:")
                if (!tmdbActive) {
                    openVodDetail(item)
                } else {
                    tmdbPendingItem = item
                    scope.launch {
                        tmdbMatchLoading = item.name
                        val vodRef = TmdbVodRef(item.sourceKey, item.id, item.name, item.pic)
                        when (val action = TmdbNavigator.resolve(item.name, item.sourceKey, item.id)) {
                            is TmdbNavAction.OpenVod -> openVodDetail(item)
                            is TmdbNavAction.OpenTmdb -> openTmdbDetail(action.tmdbId, action.isMovie, vodRef)
                            is TmdbNavAction.MatchFailed -> tmdbMatchFailed = action
                            is TmdbNavAction.NetworkError -> tmdbNetworkError = action
                        }
                        tmdbMatchLoading = null
                    }
                }
            }
        }
    }

    val openItem: (VodItem) -> Unit = { openVodItem(it) }

    /** 关配置中心时重新拉 /config：页面里改了站点开关/排序要立刻反映到源列表 */
    val closeNodeWebview: () -> Unit = {
        navForward = false
        page = webviewOrigin
        webviewOrigin = Page.Tabs
        scope.launch {
            runCatching {
                com.github.tvbox.osc.mobile.node.NodeJsSpiderService.refreshConfig(context)
            }
        }
    }

    // 简介超链接：有分类 id 走该站源的分类列表（带 extend 筛选），只有名字才退回关键词搜索
    fun openVodLink(span: com.github.tvbox.osc.mobile.ui.detail.VodLinkSpan) {
        // 简介面板是独立弹窗窗口，点链接先收起来，不然列表页被压在它下面
        if (detailVm.state.value.summaryExpanded) detailVm.toggleSummary()
        if (span.categoryId.isBlank()) {
            searchVm.onInput(span.categoryName)
            searchVm.search(span.categoryName)
            navForward = true
            tmdbStack = emptyList()
            page = Page.Search
            return
        }
        val sourceKey = detailVm.state.value.info?.sourceKey.orEmpty()
        if (sourceKey.isBlank()) {
            Toast.makeText(context, "当前影片没有关联站源", Toast.LENGTH_SHORT).show()
            return
        }
        vodLinkVm.open(sourceKey, span)
        vodLinkCategory = sourceKey to span
        vodLinkUnderDetail = false
    }

    // 系统返回：先关剧情面板 → 退 TMDB 栈 → 取消加载 → 退详情页、文件夹，最后回首页 tab
    LaunchedEffect(page) { if (page != Page.Detail) vodLinkUnderDetail = false }
    val homeLoadInProgress = page == Page.Tabs && tab == Tab.Home &&
        (homeState.phase == LoadPhase.Loading ||
            homeState.phase == LoadPhase.Ready && homeState.listPhase == LoadPhase.Loading)
    BackHandler(
        enabled = vodLinkCategory != null || tmdbPlotPanel != null || tmdbStack.isNotEmpty() || openingItem != null ||
            page != Page.Tabs || homeState.canGoBack || tab != Tab.Home || homeLoadInProgress,
    ) {
        when {
            vodLinkCategory != null && !vodLinkUnderDetail -> vodLinkCategory = null
            tmdbPlotVisible -> tmdbPlotVisible = false
            tmdbStack.isNotEmpty() -> popTmdb()
            detailVm.cancelOpening() -> Unit
            homeLoadInProgress -> homeVm.cancelHomeLoading()
            page == Page.WallpaperLibrary -> {
                navForward = false
                page = Page.WallpaperSetting
            }
            page == Page.EpisodeRuleSetting -> {
                navForward = false
                page = Page.PlaybackSetting
            }
            page == Page.NavigationSetting -> {
                navForward = false
                page = Page.Tabs
            }
            page == Page.NodeWebview -> closeNodeWebview()
            page == Page.TmdbConfig || page == Page.TmdbSourceMatch || page == Page.ApiList ||
                page == Page.LiveConfig ||
                page == Page.Extension ||
                page == Page.WallpaperSetting || page == Page.ShortDramaSources || page == Page.ThemeSetting || page == Page.RfwTheme || page == Page.DanmakuStyleSetting || page == Page.PlaybackSetting ||
                page == Page.Changelog || page == Page.CacheManage || page == Page.LogSettings || page == Page.BackupSync ||
                page == Page.Search || page == Page.Favorite || page == Page.History -> {
                navForward = false
                page = Page.Tabs
            }
            page == Page.Detail -> {
                navForward = false
                detailVm.close()
                vodLinkUnderDetail = false
                page = detailOrigin
                detailOrigin = Page.Tabs
            }
            page == Page.SourceFolder -> {
                // 先在文件夹里退一层，退完了才关页面
                if (!browseVm.back()) {
                    navForward = false
                    page = browseOrigin
                }
            }
            homeState.canGoBack -> homeVm.closeFolder()
            else -> tab = Tab.Home
        }
    }

    androidx.compose.runtime.CompositionLocalProvider(
        com.github.tvbox.osc.mobile.extension.LocalExtensionNavigator provides extensionNavigator,
    ) {
    Box(Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = page,
            transitionSpec = {
                // WebView 在滑动/淡入动画里会白屏、错位或纹理不刷新，浏览器页直接切
                if (targetState == Page.NodeWebview || initialState == Page.NodeWebview) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else if (navForward) {
                    AppMotion.pageForward()
                } else {
                    AppMotion.pageBackward()
                }
            },
            label = "page",
        ) { current ->
            // 用 SaveableStateProvider 按 page 归档每页状态，返回上一级时滚动位置等自动恢复
            pageStateHolder.SaveableStateProvider(current) {
            when (current) {
                // 主壳子包壁纸层
            Page.Tabs -> WallpaperBackground(
                Modifier.fillMaxSize(),
                hazeState = hazeState,
            ) {
                // 横屏：底栏换成左侧竖向导航，Tab 页内容整体右移让出导航栏（背景仍铺满）
                val shellWindow = windowLayout()
                val customNav = navigationConfig.enabled
                val shellLandscape = if (!customNav) shellWindow.landscape else when (navigationConfig.position) {
                    NavPosition.AUTO -> shellWindow.landscape || shellWindow.wide
                    NavPosition.BOTTOM -> false
                    NavPosition.SIDE -> shellWindow.wide || shellWindow.landscape
                }
                var hideAppNavigation by remember(tab.key) { mutableStateOf(false) }
                val setAppNavigationHidden: (Boolean) -> Unit = remember(tab.key) {
                    { hidden -> hideAppNavigation = hidden }
                }
                val density = LocalDensity.current
                val imeVisible = WindowInsets.ime.getBottom(density) > 0
                val showNav = !liveFullscreen && tab != Tab.ShortDrama && !imeVisible &&
                    !(homeSubPage && tab == Tab.Home) && !hideAppNavigation
                val endRail = customNav && navigationConfig.railOnRight
                val railSize = if (customNav) navigationConfig.railWidthDp.dp else NavRailWidth
                val railInset = if (shellLandscape && showNav && !endRail) railSize + safeStartInset(ignoreVisibility = true) else 0.dp
                val railEndInset = if (shellLandscape && showNav && endRail) railSize + safeEndInset(ignoreVisibility = true) else 0.dp
                // 首页一直保留在详情下方，安全区不随覆盖层隐藏/显示系统栏而跳变。
                val systemBottom = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()
                val actualBarHeight = navigationBarHeight(navigationConfig)
                val navigationBottomGap = if (navigationConfig.layout == NavLayout.DOCKED) 0.dp else navigationConfig.bottomGapDp.dp
                val bottomInset = if (!customNav) null else if (!showNav || shellLandscape) {
                    systemBottom + 16.dp
                } else actualBarHeight + navigationBottomGap + systemBottom + 16.dp
                var navScrolledAway by remember(tab.key, showNav, shellLandscape, navigationConfig.hideOnScroll) { mutableStateOf(false) }
                val touchExploration = (context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? android.view.accessibility.AccessibilityManager)
                    ?.isTouchExplorationEnabled == true
                val hideOnScroll = customNav && navigationConfig.hideOnScroll && !shellLandscape && !touchExploration
                val scrollThreshold = with(density) { 32.dp.toPx() }
                val navScrollConnection = remember(hideOnScroll, scrollThreshold, tab.key, showNav, shellLandscape) {
                    object : NestedScrollConnection {
                        var distance = 0f
                        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                            if (!hideOnScroll || source != NestedScrollSource.UserInput) return Offset.Zero
                            if (available.y != 0f && consumed.y == 0f) {
                                navScrolledAway = false
                                distance = 0f
                            } else if (consumed.y != 0f) {
                                if (distance * consumed.y < 0f) distance = 0f
                                distance += consumed.y
                                if (kotlin.math.abs(distance) > scrollThreshold) {
                                    navScrolledAway = distance < 0f
                                    distance = 0f
                                }
                            }
                            return Offset.Zero
                        }
                        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                            if (available.y != 0f) navScrolledAway = false
                            return Velocity.Zero
                        }
                    }
                }
                val selectNavigation: (String) -> Unit = { key ->
                    startupNavigationResolved = true
                    Tab.all.firstOrNull { it.key == key }?.let { target ->
                        if (target == tab && customNav && navigationConfig.reselectScrollTop) {
                            NavigationScrollRequests.request(key)
                        } else tab = target
                        navScrolledAway = false
                    }
                }
                androidx.compose.runtime.CompositionLocalProvider(
                    com.github.tvbox.osc.mobile.ui.adaptive.LocalNavRailInset provides railInset,
                    com.github.tvbox.osc.mobile.ui.home.rfw.LocalRfwHomeVisible provides (page == Page.Tabs && tab == Tab.Home && tmdbStack.isEmpty()),
                    LocalNavRailEndInset provides railEndInset,
                    LocalBottomNavigationInset provides bottomInset,
                    LocalSetAppNavigationHidden provides setAppNavigationHidden,
                ) {
                Box(Modifier.fillMaxSize()) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .nestedScroll(navScrollConnection)
                        .hazeSource(hazeState),
                ) {
                    Box(Modifier.weight(1f)) {
                        AnimatedContent(
                            targetState = tab,
                            transitionSpec = { AppMotion.tabSwitch() },
                            label = "tab",
                        ) { current ->
                        tabStateHolder.SaveableStateProvider(current.key) {
                        androidx.compose.runtime.CompositionLocalProvider(LocalNavigationKey provides current.key) {
                        when (current) {
                            Tab.Home -> HomeScreen(
                                state = homeState,
                                onRetry = { activity?.let { homeVm.load(it, force = true) } },
                                onGoSettings = { tab = Tab.Settings },
                                onOpenApi = { showApiPicker = true },
                                onRefreshApi = {
                                    Toast.makeText(context, "正在刷新接口...", Toast.LENGTH_SHORT).show()
                                    activity?.let { homeVm.load(it, force = true) }
                                },
                                onOpenFolder = { homeVm.openFolder(it) },
                                onOpenDetail = { tapped ->
                                    if (configurationReady) {
                                        openVodItem(tapped) { item -> homeVm.openFolder(item) }
                                    } else {
                                        // 冷启动显示的是上次的首页快照：接口就绪后立刻打开
                                        Toast.makeText(context, "正在连接接口，马上打开", Toast.LENGTH_SHORT).show()
                                        scope.launch {
                                            snapshotFlow { configurationReady }.first { it }
                                            openVodItem(tapped) { item -> homeVm.openFolder(item) }
                                        }
                                    }
                                },
                                onItemLongPress = openQuickSearch,
                                onFolderBack = homeVm::closeFolder,
                                onSelectCategory = homeVm::selectCategory,
                                onSelectFilter = homeVm::selectFilter,
                                onToggleFilters = homeVm::toggleFilters,
                                onCycleStyle = {
                                    homeVm.cycleDisplayStyle()
                                    Toast.makeText(
                                        context,
                                        "切换显示样式: ${homeVm.state.value.displayStyle.toastLabel}",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                },
                                onLoadMore = homeVm::loadMore,
                                onRefresh = homeVm::refresh,
                                onSwitchSite = { key ->
                                    if (com.github.tvbox.osc.api.ApiConfig.get().getSource(key)?.isPush == true) showPush = true
                                    else homeVm.switchSiteByKey(key)
                                },
                                onReorderSites = homeVm::reorderCustomSites,
                                onPinSite = homeVm::pinCustomSite,
                                onDeleteSite = { key, onEmptied ->
                                    activity?.let { act ->
                                        homeVm.deleteCustomSite(act, key) {
                                            apiVm.refresh()
                                            onEmptied()
                                        }
                                    }
                                },
                                onPush = { showPush = true },
                                onSearch = {
                                    // 每次进入搜索页时，清掉上一次的关键词，回到热搜视图
                                    searchVm.clearInput()
                                    navForward = true
                                    page = Page.Search
                                },
                                onHistory = {
                                    navForward = true
                                    page = Page.History
                                },
                                onFavorite = {
                                    navForward = true
                                    page = Page.Favorite
                                },
                                onEnsureSections = homeVm::ensureSections,
                                onSubPageChanged = { homeSubPage = it },
                            )

                            Tab.Channel -> LiveScreen(
                                onFullscreenChanged = { liveFullscreen = it },
                                onOpenConfig = {
                                    navForward = true
                                    page = Page.LiveConfig
                                },
                            )

                            Tab.ShortDrama -> com.github.tvbox.osc.mobile.ui.shortdrama.ShortDramaScreen(
                                active = tab == Tab.ShortDrama && page == Page.Tabs && !showApiPicker && tmdbStack.isEmpty(),
                                onExit = { tab = Tab.Home },
                                onOpenApi = { showApiPicker = true },
                            )

                            Tab.Settings -> SettingsScreen(
                                onBackupSync = { navForward = true; page = Page.BackupSync },
                                onCacheCleared = {
                                    // 爬虫包清掉后按新接口重新拉一遍，不然首页还是旧数据
                                    activity?.let { homeVm.load(it, force = true) }
                                },
                                onLiveConfig = {
                                    navForward = true
                                    page = Page.LiveConfig
                                },
                                onEditApi = {
                                    apiVm.refresh()
                                    navForward = true
                                    page = Page.ApiList
                                },
                                onAbout = { showAbout = true },
                                onTmdbConfig = {
                                    navForward = true
                                    page = Page.TmdbConfig
                                },
                                onExtensionEntry = { entry -> entry.onClick(extensionNavigator) },
                                onWallpaperSetting = {
                                    navForward = true
                                    page = Page.WallpaperSetting
                                },
                                onShortDramaSources = {
                                    navForward = true
                                    page = Page.ShortDramaSources
                                },
                                onThemeSetting = {
                                    navForward = true
                                    page = Page.ThemeSetting
                                },
                                onRfwTheme = {
                                    navForward = true
                                    page = Page.RfwTheme
                                },
                                onNavigationSetting = {
                                    navForward = true
                                    page = Page.NavigationSetting
                                },
                                onDanmakuStyleSetting = {
                                    navForward = true
                                    page = Page.DanmakuStyleSetting
                                },
                                onPlaybackSetting = {
                                    navForward = true
                                    page = Page.PlaybackSetting
                                },
                                onChangelog = {
                                    navForward = true
                                    page = Page.Changelog
                                },
                                onCacheManage = {
                                    navForward = true
                                    page = Page.CacheManage
                                },
                                onLogSettings = {
                                    navForward = true
                                    page = Page.LogSettings
                                },
                            )

                            // 扩展插件登记的 tab
                            else -> {
                                // 追更扩展原生适配壁纸；外部 SDK 扩展（如网页 tab、计算器）无权访问宿主 BaseThemeOverlay，
                                // 由宿主恢复实底主题与匹配的系统栏图标色，避免在壁纸模式下整页/菜单/弹窗变透明看不清。
                                val extId = current.extension?.id.orEmpty()
                                val wallpaperAwareExtension = extId.startsWith("zhuiju.")
                                val tabBody: @Composable () -> Unit = {
                                    val extScheme = MaterialTheme.colorScheme
                                    if (!wallpaperAwareExtension) {
                                        com.github.tvbox.osc.mobile.ui.theme.SystemBarIconClaim(
                                            lightIcons = extScheme.background.isDarkTone(),
                                        )
                                    }
                                    Box(
                                        Modifier
                                            .fillMaxSize()
                                            .then(if (!wallpaperAwareExtension) Modifier.background(extScheme.background) else Modifier)
                                            .tabContentPadding(),
                                    ) {
                                        androidx.compose.runtime.CompositionLocalProvider(LocalTabPaddingApplied provides true) {
                                            current.extension?.content?.invoke(
                                                com.github.tvbox.osc.mobile.ui.adaptive.bottomNavClearance(48.dp),
                                            )
                                        }
                                    }
                                }
                                if (wallpaperAwareExtension) {
                                    tabBody()
                                } else {
                                    com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay {
                                        tabBody()
                                    }
                                }
                            }
                        }
                        }
                        }
                        }
                    }
                    // 设置页与首页一致：内容延伸到屏底，靠列表自身底部留白让出导航栏，
                    // 玻璃胶囊后面才不会出现硬切线；频道页同样自己留白
                }

                if (customNav && showNav) {
                    val visibilityDuration = if (LocalThemeConfig.current.motion == MotionSpeed.OFF) 0 else when (navigationConfig.motion) {
                        NavMotion.OFF -> 0
                        NavMotion.SOFT -> 360
                        NavMotion.STANDARD -> 260
                        NavMotion.LIVELY -> 180
                        NavMotion.FOLLOW -> AppMotion.Duration
                    }
                    AnimatedVisibility(
                        visible = !navScrolledAway,
                        modifier = Modifier.align(if (shellLandscape) {
                            if (endRail) Alignment.CenterEnd else Alignment.CenterStart
                        } else Alignment.BottomCenter),
                        enter = androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(visibilityDuration)) { it } +
                            androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(visibilityDuration)),
                        exit = androidx.compose.animation.slideOutVertically(androidx.compose.animation.core.tween(visibilityDuration)) { it } +
                            androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(visibilityDuration)),
                    ) {
                    SharedNavigationBar(
                        items = navigationItems,
                        selectedKey = tab.key,
                        config = navigationConfig,
                        hazeState = hazeState,
                        onSelect = selectNavigation,
                        vertical = shellLandscape,
                        onEdit = { navForward = true; page = Page.NavigationSetting },
                        onQuickAction = { action ->
                            navForward = true
                            when (action) {
                                NavQuickAction.SEARCH -> { searchVm.clearInput(); page = Page.Search }
                                NavQuickAction.HISTORY -> { libraryVm.loadHistory(); page = Page.History }
                                NavQuickAction.FAVORITES -> { libraryVm.loadFavorites(); page = Page.Favorite }
                                NavQuickAction.PUSH -> showPush = true
                            }
                        },
                        // 贴底：不让出系统导航条，底色铺到屏幕最底下，按钮在栏内自己让开（以前整条栏被抬起来，下面露一道缝）
                        dockedInset = if (!shellLandscape && navigationConfig.layout == NavLayout.DOCKED) systemBottom else 0.dp,
                        // 贴底外形的宽屏侧栏：从屏幕顶到底贴边一整条，底色铺进状态栏、导航条和挖孔那一侧
                        dockedRail = if (shellLandscape && navigationConfig.layout == NavLayout.DOCKED) androidx.compose.foundation.layout.PaddingValues(
                            start = if (!endRail) safeStartInset(ignoreVisibility = true) else 0.dp,
                            end = if (endRail) safeEndInset(ignoreVisibility = true) else 0.dp,
                            top = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding(),
                            bottom = systemBottom,
                        ) else androidx.compose.foundation.layout.PaddingValues(0.dp),
                        modifier = if (shellLandscape && navigationConfig.layout == NavLayout.DOCKED) Modifier.fillMaxHeight()
                        else if (shellLandscape) Modifier
                            .windowInsetsPadding(WindowInsets.systemBarsIgnoringVisibility)
                            .padding(start = if (!endRail) safeStartInset(ignoreVisibility = true) else 0.dp, end = if (endRail) safeEndInset(ignoreVisibility = true) else 0.dp)
                            .padding(vertical = 8.dp)
                        else if (navigationConfig.layout == NavLayout.DOCKED) Modifier
                        else Modifier.windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility).padding(bottom = navigationBottomGap),
                    )
                    }
                } else if (!customNav && showNav && shellLandscape) SideNavRail(
                    hazeState = hazeState,
                    current = tab,
                    shortDramaAvailable = shortDramaAvailable,
                    onSelect = { startupNavigationResolved = true; tab = it },
                    modifier = Modifier.align(Alignment.CenterStart),
                ) else if (!customNav && showNav) BottomNavBar(
                    hazeState = hazeState,
                    current = tab,
                    shortDramaAvailable = shortDramaAvailable,
                    onSelect = { startupNavigationResolved = true; tab = it },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
                if (tab == Tab.Home && tmdbStack.isEmpty() && !homeSubPage && !imeVisible &&
                    !showPush && !showApiPicker && openingItem == null && tmdbMatchLoading == null) {
                    val starState = com.github.tvbox.osc.mobile.plugins.rememberOpenSourceStarState()
                    com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay {
                        com.github.tvbox.osc.mobile.plugins.OpenSourceStarStartupDialog(
                            state = starState,
                            onStar = {
                                com.github.tvbox.osc.mobile.plugins.OpenSourceStarRepository.dismissStartupForSession()
                                com.github.tvbox.osc.mobile.plugins.openOpenSourceStarRepo(context)
                            },
                            onDismissOnce = {
                                com.github.tvbox.osc.mobile.plugins.OpenSourceStarRepository.dismissStartupForSession()
                            },
                            onNeverRemind = {
                                com.github.tvbox.osc.mobile.plugins.OpenSourceStarRepository.dismissStartupForever(context)
                            },
                        )
                    }
                    com.github.tvbox.osc.mobile.ui.home.HomePushOverlay(
                        onPush = { showPush = true },
                        modifier = Modifier.padding(
                            start = maxOf(railInset, safeStartInset(ignoreVisibility = true)) + 6.dp,
                            end = maxOf(railEndInset, safeEndInset(ignoreVisibility = true)) + 6.dp,
                            top = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding() + 64.dp,
                            bottom = if (shellLandscape) systemBottom + 16.dp else bottomInset ?: (systemBottom + 116.dp),
                        ),
                    )
                }
                if (openingItem != null || tmdbMatchLoading != null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().statusBarsPadding().align(Alignment.TopCenter))
                }
                tmdbMatchLoading?.let { name ->
                    if (com.github.tvbox.osc.mobile.ui.theme.isModernUi()) {
                        com.github.tvbox.osc.mobile.ui.modern.ModernMatchingHud(name)
                        return@let
                    }
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            "正在匹配影视信息…\n$name",
                            color = Color.White,
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.Black.copy(alpha = 0.7f))
                                .padding(horizontal = 22.dp, vertical = 16.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            fontSize = 14.sp,
                        )
                    }
                }
                }
                } // LocalNavRailInset
            }

            Page.Detail -> WallpaperBackground(
                Modifier.fillMaxSize(),
                hazeState = hazeState,
            ) {
                DetailScreen(
                    state = detailState,
                    playbackState = detailVm.state,
                    showKey = detailItem?.let { "${it.sourceKey}#${it.id}" }.orEmpty(),
                    onBack = {
                        navForward = false
                        detailVm.close()
                        vodLinkUnderDetail = false
                        page = detailOrigin
                        detailOrigin = Page.Tabs
                    },
                    onRetry = detailVm::retry,
                    onSelectSource = detailVm::selectSource,
                    onSelectQuality = detailVm::selectQuality,
                    onSelectEpisode = detailVm::selectEpisode,
                    onPlay = detailVm::play,
                    onRefreshLive = detailVm::refreshLivePlayback,
                    onPreloadProgress = detailVm::onPreloadProgress,
                    onAttachSeamlessDriver = detailVm::attachSeamlessDriver,
                    onAdoptSeamless = detailVm::adoptSeamlessTransition,
                    onRecoverPreload = detailVm::recoverFailedPreload,
                    onAbortQueuedPreload = detailVm::abortQueuedPreload,
                    onEpisodePlaybackReady = detailVm::onEpisodePlaybackReady,
                    preloadStatusProvider = detailVm::preloadStatusText,
                    onPrimeEpisode = { index -> detailVm.play(index, autoplay = false) },
                    onToggleReversed = detailVm::toggleReversed,
                    onToggleEpisodeLayout = detailVm::toggleEpisodeLayout,
                    onToggleSummary = detailVm::toggleSummary,
                    onLoadRecommend = detailVm::loadRecommend,
                    onQuickSearch = detailVm::quickSearchMulti,
                    onQuickSelectSource = detailVm::selectQuickSource,
                    onOpenItem = openItem,
                    onOpenTmdbDetail = openTmdbDetail,
                    onOpenPersonSheet = { personId, name -> personSheet = personId to name },
                    onOpenTmdbPlot = { tmdbId, isMovie, title ->
                        tmdbPlotPanel = Triple(tmdbId, isMovie, title)
                        tmdbPlotVisible = true
                    },
                    isFavorite = detailState.isFavorite,
                    onToggleFavorite = detailVm::toggleFavorite,
                    onOpenVodLink = ::openVodLink,
                )
                if (openingItem != null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().statusBarsPadding().align(Alignment.TopCenter))
                }
            }

            Page.ApiList -> WallpaperBackground(Modifier.fillMaxSize()) {
                ApiConfigScreen(
                    onBack = {
                        navForward = false
                        page = Page.Tabs
                    },
                    onApplied = {
                        activity?.let { homeVm.load(it) }
                    },
                )
            }

            Page.LiveConfig -> WallpaperBackground(Modifier.fillMaxSize()) {
                LiveConfigScreen(
                    onBack = {
                        navForward = false
                        page = Page.Tabs
                    },
                    onSaved = {
                        tab = Tab.Channel
                        navForward = false
                        page = Page.Tabs
                    },
                )
            }

            Page.TmdbConfig -> WallpaperBackground(Modifier.fillMaxSize()) {
                TmdbConfigScreen(
                    onBack = {
                        navForward = false
                        page = Page.Tabs
                    },
                    onOpenSourceMatch = {
                        navForward = true
                        page = Page.TmdbSourceMatch
                    },
                )
            }

            Page.TmdbSourceMatch -> WallpaperBackground(Modifier.fillMaxSize()) {
                TmdbSourceMatchScreen(onBack = {
                    navForward = false
                    page = Page.TmdbConfig
                })
            }

            Page.Extension -> {
                val extension = extensionPage?.let { com.github.tvbox.osc.mobile.extension.MobileExtensions.registry.page(it) }
                val close: () -> Unit = {
                    navForward = false
                    page = Page.Tabs
                }
                if (extension == null) LaunchedEffect(Unit) { close() }
                else ExtensionPageHost(extension, close)
            }

            Page.ShortDramaSources -> WallpaperBackground(Modifier.fillMaxSize()) {
                com.github.tvbox.osc.mobile.ui.shortdrama.ShortDramaSourceAssignments(onBack = {
                    navForward = false
                    page = Page.Tabs
                })
            }

            // 主题页不铺壁纸，底色直接展示当前主题
            Page.ThemeSetting -> Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            ) {
                com.github.tvbox.osc.mobile.ui.settings.ThemeSettingScreen(onBack = {
                    navForward = false
                    page = Page.Tabs
                })
            }

            Page.RfwTheme -> Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            ) {
                com.github.tvbox.osc.mobile.ui.home.RfwThemeScreen(onBack = {
                    navForward = false
                    page = Page.Tabs
                })
            }

            Page.NavigationSetting -> Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                com.github.tvbox.osc.mobile.ui.settings.NavigationSettingScreen(
                    items = navigationItems,
                    onBack = { navForward = false; page = Page.Tabs },
                )
            }

            Page.BackupSync -> WallpaperBackground(Modifier.fillMaxSize()) {
                com.github.tvbox.osc.mobile.ui.settings.BackupSyncScreen(
                    onBack = { navForward = false; page = Page.Tabs },
                    onLocalBackup = backupActions.backup,
                    onLocalRestore = backupActions.restore,
                )
            }

            Page.PlaybackSetting -> WallpaperBackground(Modifier.fillMaxSize()) {
                com.github.tvbox.osc.mobile.ui.settings.PlaybackSettingScreen(
                    onBack = {
                        navForward = false
                        page = Page.Tabs
                    },
                    onOpenEpisodeRules = {
                        navForward = true
                        page = Page.EpisodeRuleSetting
                    },
                )
            }

            Page.EpisodeRuleSetting -> WallpaperBackground(Modifier.fillMaxSize()) {
                com.github.tvbox.osc.mobile.ui.settings.EpisodeRuleSettingScreen(onBack = {
                    navForward = false
                    page = Page.PlaybackSetting
                })
            }

            Page.CacheManage -> WallpaperBackground(Modifier.fillMaxSize()) {
                com.github.tvbox.osc.mobile.ui.settings.CacheManageScreen(
                    onBack = {
                        navForward = false
                        page = Page.Tabs
                    },
                    // 爬虫包清掉后按接口重新拉一遍，不然首页还是旧的 spider
                    onSpiderCleared = { activity?.let { homeVm.load(it, force = true) } },
                )
            }

            Page.LogSettings -> WallpaperBackground(Modifier.fillMaxSize()) {
                com.github.tvbox.osc.mobile.ui.settings.LogSettingScreen(onBack = {
                    navForward = false
                    page = Page.Tabs
                })
            }

            Page.Changelog -> WallpaperBackground(Modifier.fillMaxSize()) {
                com.github.tvbox.osc.mobile.ui.settings.ChangelogScreen(onBack = {
                    navForward = false
                    page = Page.Tabs
                })
            }

            Page.DanmakuStyleSetting -> WallpaperBackground(Modifier.fillMaxSize()) {
                com.github.tvbox.osc.mobile.ui.settings.DanmakuStyleSettingScreen(onBack = {
                    navForward = false
                    page = Page.Tabs
                })
            }

            // 壁纸设置/壁纸库页本体不铺壁纸，仅保持主题底色
            Page.WallpaperSetting -> Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            ) {
                com.github.tvbox.osc.mobile.ui.settings.WallpaperSettingScreen(
                    onBack = {
                        navForward = false
                        page = Page.Tabs
                    },
                    onOpenLibrary = {
                        navForward = true
                        page = Page.WallpaperLibrary
                    },
                )
            }

            Page.WallpaperLibrary -> Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            ) {
                com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperLibraryScreen(onBack = {
                    navForward = false
                    page = Page.WallpaperSetting
                })
            }

            Page.NodeWebview -> Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            )

            Page.Search -> WallpaperBackground(Modifier.fillMaxSize()) {
                com.github.tvbox.osc.mobile.ui.search.SearchScreen(
                    vm = searchVm,
                    onBack = {
                        navForward = false
                        page = Page.Tabs
                    },
                    onOpenItem = openItem,
                )
            }

            Page.SourceFolder -> WallpaperBackground(Modifier.fillMaxSize()) {
                com.github.tvbox.osc.mobile.ui.search.FolderBrowseScreen(
                    state = browseState,
                    onBack = {
                        if (!browseVm.back()) {
                            navForward = false
                            page = browseOrigin
                        }
                    },
                    onRetry = browseVm::retry,
                    onLoadMore = browseVm::loadMore,
                    onOpenItem = { item ->
                        // 文件夹里的文件夹继续往下钻，别重开一层
                        openVodItem(item) { folderItem -> browseVm.openFolder(folderItem) }
                    },
                )
            }

            Page.Favorite -> WallpaperBackground(Modifier.fillMaxSize()) {
                com.github.tvbox.osc.mobile.ui.library.FavoriteScreen(
                    vm = libraryVm,
                    onBack = {
                        navForward = false
                        page = Page.Tabs
                    },
                    onOpenItem = { openLibraryItem(it) },
                )
            }

            Page.History -> androidx.compose.runtime.key(activeApiUrl) {
                WallpaperBackground(Modifier.fillMaxSize()) {
                    com.github.tvbox.osc.mobile.ui.library.HistoryScreen(
                        vm = libraryVm,
                        historyApi = activeApiUrl.trim(),
                        onBack = {
                            navForward = false
                            page = Page.Tabs
                        },
                        onOpenHistory = { openLibraryItem(it.vodItem, it) },
                    )
                    if (libraryRequest != null) {
                        LinearProgressIndicator(Modifier.fillMaxWidth().statusBarsPadding().align(Alignment.TopCenter))
                    }
                }
            }
        }
            }
        }

        // TMDB 全屏覆盖层：栈非空时盖在当前页上面（内层页面不 dispose，
        // 播放详情页进 TMDB 后返回，播放器原地继续播）
        TmdbNavigationOverlay(top = tmdbStack.lastOrNull(), forward = navForward, onBack = popTmdb) { top ->
            TmdbStackHost(
                top = top,
                hazeState = hazeState,
                onBack = popTmdb,
                onOpenPerson = { personId -> tmdbStack = tmdbStack + TmdbRoute.Person(personId) },
                onOpenSeason = { tvId, seasonNumber ->
                    tmdbStack = tmdbStack + TmdbRoute.Season(tvId, seasonNumber, null)
                },
                onOpenItem = { id, isMovie ->
                    // 猜你喜欢/人物作品：不带站源关联
                    navForward = true
                    tmdbStack = tmdbStack + TmdbRoute.Detail(id, isMovie, null)
                },
                onOpenEditMatch = { route -> tmdbEditMatchFor = route },
                onSkipTmdb = { ref ->
                    // 元数据加载失败也能直接拉取站源详情，不再经过 TMDB 导航或播放流程。
                    val item = VodItem(
                        id = ref.vodId,
                        name = ref.vodName.orEmpty(),
                        pic = ref.pic.orEmpty(),
                        note = "",
                        year = 0,
                        type = "",
                        area = "",
                        sourceKey = ref.sourceKey.orEmpty(),
                        tag = "",
                    )
                    if (tmdbStack.lastOrNull() == top) {
                        tmdbStack = emptyList()
                        val resume = (top as? TmdbRoute.Detail)?.historyResume
                        if (resume == null) openVodDetail(item) else openLibraryDetail(item, resume)
                    }
                },
                onPlayVod = { vodRef, meta ->
                    // 非内联模式：进 VOD 详情页
                    scope.launch {
                        val item = VodItem(
                            id = vodRef.vodId,
                            name = vodRef.vodName ?: meta.title,
                            pic = vodRef.pic ?: "",
                            note = "",
                            year = 0,
                            type = "",
                            area = "",
                            sourceKey = vodRef.sourceKey ?: "",
                            tag = "",
                            action = null,
                        )
                        detailVm.openWithTmdb(
                            item,
                            detailVm.sourceNameOf(item.sourceKey),
                            meta,
                            onReady = {},
                            onError = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() },
                        )
                        detailItem = item
                        tmdbStack = emptyList()
                        enterDetail()
                    }
                },
                onOpenPersonSheet = { personId, name -> personSheet = personId to name },
                onPlayWithoutSource = { meta ->
                    // 无关联站源：
                    // 有绑定站源→只在该源快搜，1 个结果直接进 VOD 详情播放、多个弹窗选、
                    // 0 个/失败跳多站源搜索自动搜；无绑定站源→直接跳搜索页自动搜
                    val preferred = com.github.tvbox.osc.mobile.extension.MobileExtensions.registry.preferredPlaySource()
                    val boundKey = preferred?.sourceKey.orEmpty()
                    val boundName = preferred?.sourceName.orEmpty()
                    fun goSearch() {
                        searchVm.onInput(meta.title)
                        searchVm.search(meta.title)
                        navForward = true
                        tmdbStack = emptyList()
                        page = Page.Search
                    }
                    if (boundKey.isNotEmpty() && com.github.tvbox.osc.api.ApiConfig.get().getSource(boundKey) != null) {
                        Toast.makeText(context, "在 $boundName 搜索中…", Toast.LENGTH_SHORT).show()
                        scope.launch {
                            val results = searchVm.quickSearch(meta.title, boundKey)
                            when {
                                results.isEmpty() -> {
                                    Toast.makeText(context, "$boundName 未找到“${meta.title}”，跳转搜索", Toast.LENGTH_SHORT).show()
                                    goSearch()
                                }
                                results.size == 1 -> playBoundResult(results.first(), meta)
                                else -> {
                                    boundSearchTitle = meta.title
                                    boundSearchSourceName = boundName
                                    boundSearchMeta = meta
                                    boundSearchResults = results
                                }
                            }
                        }
                    } else {
                        goSearch()
                    }
                },
            )
        }

        // 悬浮实时日志球：挂在这个根 Box 的最后一个子项，保证盖在任意页面和 TMDB 全屏层之上；
        // 开关关着时函数内部直接 return，不占用任何测量/绘制开销。
        com.github.tvbox.osc.mobile.ui.settings.FloatingLogOverlayHost(
            onOpenFullLog = {
                navForward = true
                page = Page.LogSettings
            },
        )
    }

    // WebView 独立覆盖在页面层，不参与转场
    if (page == Page.NodeWebview) {
        nodeWebviewUrl?.let { url ->
            com.github.tvbox.osc.mobile.ui.node.NodeWebviewScreen(
                url = url,
                title = nodeWebviewTitle,
                onBack = closeNodeWebview,
            )
        }
    }

    // Show the loading overlay globally, including a fresh application launch.
    // ApiList presents the same dialog for its activation transaction.
    // 冷启动铺着上次的首页时不弹：页面照常可看可滑，点条目会等服务就绪后再打开。
    if (page != Page.ApiList && !homeState.fromSnapshot &&
        (nodeState.phase == com.github.tvbox.osc.mobile.node.NodePhase.Preparing ||
            nodeState.phase == com.github.tvbox.osc.mobile.node.NodePhase.Starting)) {
        com.github.tvbox.osc.mobile.ui.node.NodeLoadingDialog(
            nodeState.step.ifBlank { "正在启动 Node.js 服务..." },
        )
    }

    if (showApiPicker) {
        ApiPickerDialog(
            lines = apiLines,
            activeUrl = activeApiUrl,
            onDismiss = { showApiPicker = false },
            onManage = {
                showApiPicker = false
                apiVm.refresh()
                navForward = true
                page = Page.ApiList
            },
            onSwitch = { line ->
                showApiPicker = false
                activity?.let { act ->
                    apiVm.apply(line, act) {
                        homeVm.load(act)
                        Toast.makeText(context, "已切换到\"${line.name}\"", Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
    }

    if (showAbout) {
        AboutDialog(
            version = versionName(context),
            onOpenLetter = {
                showAbout = false
                showOpenSourceLetter = true
            },
            onDismiss = { showAbout = false },
        )
    }

    if (showOpenSourceLetter) {
        OpenSourceEnvelopeDialog(
            onKeepForLater = {
                OpenSourceLetterPrefs.markAutoShownThisSession()
                showOpenSourceLetter = false
            },
            onDestroyForever = {
                OpenSourceLetterPrefs.markDestroyed()
                showOpenSourceLetter = false
            },
        )
    }

    if (showPush) {
        com.github.tvbox.osc.mobile.ui.push.PushDialog(
            onDismiss = { pendingLocalVideo = null; showPush = false },
            openingLocalVideo = pendingLocalVideo != null,
            onLocalVideo = {
                try {
                    localVideoPicker.launch(arrayOf("video/*"))
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, "未找到系统文件选择器", Toast.LENGTH_SHORT).show()
                }
            },
            onConfirm = { content ->
                pendingLocalVideo = null
                showPush = false
                playPush(content)
            },
        )
    }

    // 匹配失败弹窗（手动搜索/跳过）
    tmdbMatchFailed?.let { failed ->
        TmdbMatchFailedSheet(
            title = failed.title,
            sourceKey = failed.sourceKey,
            vodId = tmdbPendingItem?.id.orEmpty(),
            onDismiss = { tmdbMatchFailed = null },
            onSkip = {
                // 跳过：直接进 VOD 详情页
                tmdbPendingItem?.let { openVodDetail(it) }
            },
            onMatched = { tmdbId, isMovie ->
                val item = tmdbPendingItem
                val vodRef = item?.let { TmdbVodRef(it.sourceKey, it.id, it.name, it.pic) }
                openTmdbDetail(tmdbId, isMovie, vodRef)
            },
        )
    }

    // 网络错误弹窗（重试/进入详情页）
    tmdbNetworkError?.let { error ->
        AlertDialog(
            onDismissRequest = { tmdbNetworkError = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("网络连接失败") },
            text = { Text("TMDB 服务暂时无法访问") },
            confirmButton = {
                TextButton(onClick = {
                    tmdbNetworkError = null
                    // 重试：重新走一次匹配链
                    val item = tmdbPendingItem
                    if (item != null) openItem(item)
                }) { Text("重试") }
            },
            dismissButton = {
                TextButton(onClick = {
                    tmdbNetworkError = null
                    tmdbPendingItem?.let { openVodDetail(it) }
                }) { Text("进入详情页") }
            },
        )
    }

    // 编辑匹配弹窗（TMDB 详情页）
    tmdbEditMatchFor?.let { route ->
        TmdbEditMatchSheet(
            defaultQuery = route.vodRef?.vodName ?: "",
            sourceKey = route.vodRef?.sourceKey,
            vodId = route.vodRef?.vodId ?: "",
            onDismiss = { tmdbEditMatchFor = null },
            onMatched = { tmdbId, isMovie ->
                tmdbEditMatchFor = null
                // 编辑匹配后替换当前详情页
                tmdbStack = tmdbStack.dropLast(1) + TmdbRoute.Detail(tmdbId, isMovie, route.vodRef)
            },
        )
    }

    // 播放器「剧情」侧边面板：先收动画再卸载内容
    tmdbPlotPanel?.let { (plotId, plotIsMovie, plotTitle) ->
        BackHandler(enabled = tmdbPlotVisible) { tmdbPlotVisible = false }
        com.github.tvbox.osc.mobile.ui.tmdb.TmdbPlotSidePanel(
            tmdbId = plotId,
            isMovie = plotIsMovie,
            title = plotTitle,
            visible = tmdbPlotVisible,
            onDismiss = { tmdbPlotVisible = false },
            onOpenPersonSheet = { personId, name -> personSheet = personId to name },
        )
    }
    LaunchedEffect(tmdbPlotVisible) {
        if (!tmdbPlotVisible) {
            kotlinx.coroutines.delay(AppMotion.Duration.toLong())
            tmdbPlotPanel = null
        }
    }

    // 人物弹窗（VOD 详情剧情 tab / TMDB 内联选集页点演员）
    personSheet?.let { (personId, name) ->
        TmdbPersonSheet(
            personId = personId,
            initialName = name,
            onDismiss = { personSheet = null },
            onOpenItem = { id, isMovie ->
                personSheet = null
                openTmdbDetail(id, isMovie, null)
            },
            // 只有竖屏详情页播放器整宽贴顶，人物面板才从播放器下缘开始；横屏分栏按普通底部弹层
            anchorTop = if (
                page == Page.Detail &&
                com.github.tvbox.osc.mobile.ui.adaptive.windowLayout().portrait
            ) {
                WindowInsets.statusBars.asPaddingValues().calculateTopPadding() +
                    LocalConfiguration.current.screenWidthDp.dp * 9f / 16f
            } else {
                null
            },
        )
    }

    // 简介超链接的分类列表
    vodLinkCategory?.takeIf { !(vodLinkUnderDetail && page == Page.Detail) }?.let { (sourceKey, span) ->
        com.github.tvbox.osc.mobile.ui.detail.VodLinkCategoryScreen(
            state = vodLinkState,
            onBack = { vodLinkCategory = null; vodLinkUnderDetail = false },
            onRetry = vodLinkVm::retry,
            onLoadMore = vodLinkVm::loadMore,
            onOpenItem = { item ->
                // 列表留着，详情退出时回到这里
                vodLinkUnderDetail = true
                openVodItem(item.copy(sourceKey = item.sourceKey.ifEmpty { sourceKey }))
            },
        )
    }

    // 绑定站源快搜多结果选择弹窗
    boundSearchResults?.let { results ->
        BoundSourceResultSheet(
            results = results,
            sourceName = boundSearchSourceName,
            onDismiss = { boundSearchResults = null },
            onPlay = { item ->
                boundSearchResults = null
                boundSearchMeta?.let { playBoundResult(item, it) }
            },
            onMultiSearch = {
                boundSearchResults = null
                searchVm.onInput(boundSearchTitle)
                searchVm.search(boundSearchTitle)
                navForward = true
                tmdbStack = emptyList()
                page = Page.Search
            },
        )
    }

    com.github.tvbox.osc.mobile.ui.action.ActionDialogHost()
    } // LocalExtensionNavigator
}

@Composable
internal fun ExtensionPageHost(page: ExtensionPage, onBack: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalContentColor provides scheme.onBackground) {
        if (page.wallpaper) {
            WallpaperBackground(Modifier.fillMaxSize()) { page.content(onBack) }
        } else {
            Box(Modifier.fillMaxSize().background(scheme.background)) { page.content(onBack) }
        }
    }
}

/** TMDB 栈渲染：栈顶页面 + 内联播放覆盖层 */
@Composable
private fun TmdbStackHost(
    top: TmdbRoute,
    hazeState: HazeState,
    onBack: () -> Unit,
    onOpenPerson: (Int) -> Unit,
    onOpenSeason: (Int, Int) -> Unit,
    onOpenItem: (Int, Boolean) -> Unit,
    onOpenEditMatch: (TmdbRoute.Detail) -> Unit,
    onPlayVod: (TmdbVodRef, TmdbPlayMeta) -> Unit,
    onOpenPersonSheet: (Int, String?) -> Unit,
    onPlayWithoutSource: (TmdbPlayMeta) -> Unit,
    onSkipTmdb: (TmdbVodRef) -> Unit,
) {
    when (top) {
        is TmdbRoute.Person -> WithUiStyle(UiStyle.CLASSIC) {
            TmdbPersonScreen(
                personId = top.personId,
                onBack = onBack,
                onOpenItem = onOpenItem,
            )
        }
        is TmdbRoute.Season -> WithUiStyle(UiStyle.CLASSIC) {
            TmdbSeasonScreen(
                tvId = top.tvId,
                seasonNumber = top.seasonNumber,
                tvName = top.tvName,
                onBack = onBack,
                onOpenPerson = onOpenPerson,
            )
        }
        is TmdbRoute.Detail -> TmdbDetailWithPlay(
            route = top,
            hazeState = hazeState,
            onBack = onBack,
            onOpenPerson = onOpenPerson,
            onOpenSeason = onOpenSeason,
            onOpenItem = onOpenItem,
            onOpenEditMatch = onOpenEditMatch,
            onPlayVod = onPlayVod,
            onOpenPersonSheet = onOpenPersonSheet,
            onPlayWithoutSource = onPlayWithoutSource,
            onSkipTmdb = onSkipTmdb,
        )
    }
}

private class TmdbInlinePlaybackRequest(val binding: TmdbPlaybackBinding) {
    var job: kotlinx.coroutines.Job? = null
    var requestId = 0
    var target: Triple<Int, Int, String>? = null
    var active = true

    fun invalidate() {
        ++requestId
        job?.cancel()
        job = null
        target = null
    }
}

/** TMDB 详情页 + 内联播放（内联开关开启且有站源影片时） */
@Composable
internal fun TmdbDetailWithPlay(
    route: TmdbRoute.Detail,
    hazeState: HazeState,
    onBack: () -> Unit,
    onOpenPerson: (Int) -> Unit,
    onOpenSeason: (Int, Int) -> Unit,
    onOpenItem: (Int, Boolean) -> Unit,
    onOpenEditMatch: (TmdbRoute.Detail) -> Unit,
    onPlayVod: (TmdbVodRef, TmdbPlayMeta) -> Unit,
    onOpenPersonSheet: (Int, String?) -> Unit,
    onPlayWithoutSource: (TmdbPlayMeta) -> Unit,
    onSkipTmdb: (TmdbVodRef) -> Unit,
) {
    val binding = TmdbPlaybackBinding.from(route.tmdbId, route.isMovie, route.vodRef)
    val vm: TmdbDetailViewModel = viewModel(key = binding.viewModelKey)
    // Read both states during composition even before the inline binding is ready.
    // Conditional delegated reads otherwise miss the asynchronous source-list update.
    val state = vm.state.collectAsStateWithLifecycle().value
    val inline = vm.inline.collectAsStateWithLifecycle().value
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val inlineMode = TmdbStore.inlinePlaybackActive && route.vodRef != null
    var previewSourceIndex by remember(binding, inlineMode) { mutableIntStateOf(inline.sourceIndex) }
    var episodeSheetOpen by remember(binding, inlineMode) { mutableStateOf(false) }
    // 选集面板两段式关闭：先收动画（统一 320ms）再卸载
    var episodeSheetMounted by remember(binding, inlineMode) { mutableStateOf(false) }
    var episodeSheetVisible by remember(binding, inlineMode) { mutableStateOf(false) }
    LaunchedEffect(episodeSheetOpen) {
        if (episodeSheetOpen) {
            episodeSheetMounted = true
            episodeSheetVisible = true
        } else {
            episodeSheetVisible = false
            kotlinx.coroutines.delay(AppMotion.Duration.toLong())
            episodeSheetMounted = false
        }
    }
    // 内联播放器：默认半屏停靠页面顶部，
    // 全屏由播放器控制条切换；返回键先退全屏、再退详情
    var inlineFullscreen by remember(binding, inlineMode) { mutableStateOf(false) }
    var inlinePlayerSheet by remember(binding, inlineMode) {
        mutableStateOf(com.github.tvbox.osc.mobile.ui.player.PlayerSheet.None)
    }
    BackHandler(enabled = inlineFullscreen) { inlineFullscreen = false }

    // 内联模式：进入即预加载 VOD 详情
    LaunchedEffect(vm, binding, inlineMode) {
        if (inlineMode) {
            // Bind before loading, including when inline mode is enabled on an existing page.
            vm.start(route.tmdbId, route.isMovie, route.vodRef)
            vm.loadInlineVod()
        }
    }

    val session = remember(context, binding, inlineMode) {
        if (inlineMode) com.github.tvbox.osc.mobile.ui.player.PlayerSession(context) else null
    }
    var playingEpisode by remember(session) { mutableStateOf<Pair<Int, Int>?>(null) }
    val inlinePlayback = remember(session, binding, inlineMode) { TmdbInlinePlaybackRequest(binding) }
    DisposableEffect(session, inlinePlayback) {
        vm.attachSeamlessDriver(session)
        onDispose {
            vm.attachSeamlessDriver(null)
            vm.clearPreloadState()
            inlinePlayback.active = false
            inlinePlayback.invalidate()
            session?.release()
        }
    }

    fun hasCurrentInlineBinding(): Boolean = inlineMode && inlinePlayback.active &&
        inlinePlayback.binding == binding &&
        vm.isInlineBoundTo(route.tmdbId, route.isMovie, route.vodRef)

    val resume = route.historyResume
    fun playInlineEpisode(
        index: Int,
        lineIndex: Int = vm.inline.value.sourceIndex,
        startPositionMs: Long = 0L,
        bypassPreload: Boolean = false,
    ) {
        val player = session ?: return
        if (!hasCurrentInlineBinding()) return
        // 通知与自动续播在后台仍运行，集数必须从 ViewModel 读取，不能使用页面快照。
        val current = vm.inline.value
        val source = current.sources.getOrNull(lineIndex) ?: return
        val episode = source.episodes.getOrNull(index) ?: return
        resume?.consumed = true
        // 手动点选紧邻下一集或点「下一集」时，若 L3 无缝队列已就绪直接同实例瞬切（零封面零转圈）
        if (startPositionMs <= 0L && !bypassPreload &&
            lineIndex == current.playingSourceIndex &&
            player.trySeamlessNext(index)
        ) {
            return
        }
        val target = Triple(lineIndex, index, episode.url)
        if (!bypassPreload && inlinePlayback.target == target && inlinePlayback.job?.isActive == true) return
        val requestId = ++inlinePlayback.requestId
        inlinePlayback.job?.cancel()
        inlinePlayback.target = target
        previewSourceIndex = lineIndex
        inlinePlayback.job = scope.launch {
            val payload = vm.consumeOrResolveInlinePlay(context, lineIndex, index, bypassPreload = bypassPreload)
            if (requestId != inlinePlayback.requestId || !hasCurrentInlineBinding()) return@launch
            val latest = vm.inline.value
            if (latest.sourceIndex != current.sourceIndex || latest.sources.getOrNull(lineIndex) !== source) return@launch
            if (payload == null) {
                Toast.makeText(context, "解析播放地址失败", Toast.LENGTH_SHORT).show()
                return@launch
            }
            // Keep the playing line/episode intact until the requested stream is ready.
            if (lineIndex != latest.sourceIndex) vm.selectInlineSource(lineIndex)
            vm.selectInlineEpisode(index)
            vm.setInlineQualities(payload.qualities)
            if (payload.qualityIndex > 0 && payload.qualityIndex < payload.qualities.size) {
                vm.selectInlineQuality(payload.qualityIndex)
            }
            val meta = vm.state.value
            val title = meta.tv?.name ?: meta.movie?.title ?: route.vodRef?.vodName.orEmpty().ifBlank { current.info?.name.orEmpty() }
            val full = payload.request.copy(
                title = "$title · ${episode.name}",
                requestId = requestId,
                startPositionMs = startPositionMs,
            )
            vm.lastInlineRequest = full
            vm.markInlinePlaying(lineIndex, index)
            player.play(full)
            playingEpisode = lineIndex to index
        }
    }

    LaunchedEffect(resume, inlineMode, inline.sources, inline.loadFailed) {
        if (resume == null || resume.consumed || !hasCurrentInlineBinding()) return@LaunchedEffect
        if (resume.historyApi != RoomDataManger.currentHistoryApi()) return@LaunchedEffect
        if (inline.sources.isEmpty()) {
            if (inline.loadFailed) {
                resume.consumed = true
                route.vodRef?.let(onSkipTmdb)
            }
            return@LaunchedEffect
        }
        resume.consumed = true
        val target = resume.target(inline.sources)
        if (target == null) {
            Toast.makeText(context, "上次播放的线路或剧集已变更，请重新选集", Toast.LENGTH_SHORT).show()
        } else {
            playInlineEpisode(target.second, target.first, resume.positionMs)
        }
    }

    fun playAdjacentInlineEpisode(offset: Int) {
        val current = vm.inline.value
        val lineIdx = current.playingSourceIndex.takeIf { it >= 0 } ?: current.sourceIndex
        val episodes = current.sources.getOrNull(lineIdx)?.episodes.orEmpty()
        if (episodes.isEmpty()) return
        val baseIdx = current.playingEpisodeIndex.takeIf { it >= 0 } ?: current.episodeIndex
        val nextIdx = baseIdx + offset
        when {
            nextIdx in episodes.indices -> playInlineEpisode(nextIdx, lineIdx)
            offset > 0 && session?.repeat == com.github.tvbox.osc.mobile.ui.player.RepeatMode.Loop && episodes.size > 1 ->
                playInlineEpisode(0, lineIdx)
        }
    }

    fun selectInlineSource(index: Int) {
        if (!hasCurrentInlineBinding() || index !in vm.inline.value.sources.indices) return
        inlinePlayback.invalidate()
        previewSourceIndex = index
        vm.selectInlineSource(index)
    }

    fun selectInlineQuality(index: Int) {
        if (!hasCurrentInlineBinding()) return
        val quality = vm.inline.value.qualities.getOrNull(index) ?: return
        val base = vm.lastInlineRequest ?: return
        vm.selectInlineQuality(index)
        val request = base.copy(url = quality.url, startPositionMs = 0L)
        vm.lastInlineRequest = request
        // 同集换地址，PlayerSession 保进度。
        session?.play(request)
    }

    DisposableEffect(session, vm, binding, inlinePlayback) {
        session?.onPreloadTick = { snap -> vm.onPreloadProgress(context, snap) }
        session?.onSeamlessAdopted = { token ->
            vm.adoptSeamlessTransition(context, token)?.let { (srcIdx, epIdx) ->
                playingEpisode = srcIdx to epIdx
                previewSourceIndex = srcIdx
            }
        }
        session?.onRecoverPreload = { failed ->
            val current = vm.inline.value
            val lineIdx = current.playingSourceIndex.takeIf { it >= 0 } ?: current.sourceIndex
            val epIdx = failed.preloadEpisodeIndex.takeIf { it >= 0 }
                ?: current.playingEpisodeIndex.takeIf { it >= 0 }
                ?: current.episodeIndex
            val episodes = current.sources.getOrNull(lineIdx)?.episodes.orEmpty()
            if (epIdx in episodes.indices) {
                vm.recordInlinePreloadFailure(context, failed)
                playInlineEpisode(epIdx, lineIdx, startPositionMs = 0L, bypassPreload = true)
                true
            } else {
                false
            }
        }
        session?.onAbortQueuedPreload = { failed -> vm.recordInlinePreloadFailure(context, failed) }
        session?.onEpisodePlaybackReady = { vm.onEpisodePlaybackReady() }
        session?.preloadStatusProvider = { vm.preloadStatusText() }
        session?.onCompleted = {
            // 手动切集尚在解析时，旧流结束不能再跳过一集。
            if (inlinePlayback.job?.isActive != true) playAdjacentInlineEpisode(1)
        }
        onDispose {
            session?.onPreloadTick = null
            session?.onSeamlessAdopted = null
            session?.onRecoverPreload = null
            session?.onAbortQueuedPreload = null
            session?.onEpisodePlaybackReady = null
            session?.preloadStatusProvider = null
            session?.onCompleted = null
        }
    }

    val rotateFullscreen = rememberFullscreenRotation(inlineFullscreen, session?.videoAspect ?: 0f)

    val sourceIndex = previewSourceIndex
    val source = inline.sources.getOrNull(sourceIndex)
    val season = state.featuredSeason
    val preview = if (!route.isMovie && hasCurrentInlineBinding() && source != null) {
        val targets = season?.let {
            rememberPreviewIndices(state.tv?.seasons.orEmpty(), source, inline.info?.name.orEmpty(), it)
        }
        TmdbPreviewPlayback(inline.sources, sourceIndex, season?.seasonNumber, targets,
            playingIndex = playingEpisode?.takeIf { it.first == sourceIndex }?.second,
            selectSource = { index ->
                if (hasCurrentInlineBinding() && index in vm.inline.value.sources.indices && index != previewSourceIndex) {
                    inlinePlayback.invalidate()
                    previewSourceIndex = index
                }
            },
            play = play@{ number ->
                val index = targets?.get(number) ?: return@play
                if (!hasCurrentInlineBinding() || previewSourceIndex != sourceIndex || vm.state.value.featuredSeason !== season ||
                    vm.inline.value.sources.getOrNull(sourceIndex) !== source) return@play
                playInlineEpisode(index, sourceIndex)
            },
        )
    } else null

    fun doPlay() {
        val ref = route.vodRef
        val meta = TmdbPlayMeta(
            tmdbId = route.tmdbId,
            isMovie = route.isMovie,
            title = state.title,
            posterPath = state.posterPath,
            logoPath = state.logoPath,
            overview = state.overview,
            rating = state.vote,
            year = state.date?.take(4),
            genres = (state.movie?.genres ?: state.tv?.genres).orEmpty().take(3).joinToString(" / ") { it.name },
        )
        if (ref == null) {
            // 无关联站源时在根作用域搜索（实现在根作用域）
            onPlayWithoutSource(meta)
            return
        }
        // 保存匹配（含 logo），下次点开直接进 TMDB 详情
        TmdbStore.saveMatch(
            ref.sourceKey, ref.vodId,
            TmdbStore.SavedMatch(
                tmdbId = route.tmdbId,
                isMovie = route.isMovie,
                title = state.title,
                posterPath = state.posterPath,
                logoPath = state.logoPath,
            ),
        )
        if (!inlineMode || session == null) {
            onPlayVod(ref, meta)
            return
        }
        // 内联播放：解析当前集并直接在页面内起播
        if (!hasCurrentInlineBinding()) {
            Toast.makeText(context, "站源影片还没有加载好", Toast.LENGTH_SHORT).show()
            return
        }
        val current = vm.inline.value
        val lineIndex = preview?.sourceIndex ?: current.sourceIndex
        val episodeIndex = if (lineIndex == current.sourceIndex) current.episodeIndex else 0
        if (current.sources.getOrNull(lineIndex)?.episodes?.getOrNull(episodeIndex) == null) {
            Toast.makeText(context, "站源影片还没有加载好", Toast.LENGTH_SHORT).show()
            return
        }
        playInlineEpisode(episodeIndex, lineIndex)
    }

    val portraitArtwork = remember(binding) { mutableStateOf(PortraitSheetArtwork()) }
    val style2 = TmdbStore.style2Enabled
    // 样式二在页面内采样弹出菜单背景；选集面板使用当前主图与底色。
    val detailSurface = if (style2) Modifier else Modifier.hazeSource(hazeState)
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().then(detailSurface)) {
            WithUiStyle(UiStyle.CLASSIC) {
                TmdbDetailScreen(
                    tmdbId = route.tmdbId,
                    isMovie = route.isMovie,
                    vodRef = route.vodRef,
                    onBack = onBack,
                    onPlay = ::doPlay,
                    onOpenPerson = onOpenPerson,
                    onOpenSeason = onOpenSeason,
                    onOpenItem = onOpenItem,
                    onOpenEditMatch = { onOpenEditMatch(route) },
                    onSkipTmdb = route.vodRef?.let { ref -> { onSkipTmdb(ref) } },
                    portraitArtwork = portraitArtwork,
                    inlineCanShowEpisodes = hasCurrentInlineBinding() && inline.sources.isNotEmpty(),
                    previewPlayback = preview,
                    onInlineEpisodeClick = { episodeSheetOpen = true },
                    hazeState = hazeState,
                )
            }
        }

        val playerSource = inline.sources.getOrNull(inline.sourceIndex)
        val playerStarted = session != null && session.playState != xyz.doikki.videoplayer.player.VideoView.STATE_IDLE
        val panelMetadata = if (playerStarted && !route.isMovie && playerSource != null && hasCurrentInlineBinding()) {
            rememberPlayerPanelMetadata(
                route.tmdbId, state.tv?.seasons.orEmpty(), playerSource, inline.info?.name.orEmpty(), state.featuredSeason,
                panelOpen = episodeSheetOpen || inlinePlayerSheet == com.github.tvbox.osc.mobile.ui.player.PlayerSheet.Episodes,
            )
        } else null
        // 内联播放器：非全屏时 16:9 停靠页面顶部，TMDB 详情内容在其下继续可见
        if (inlineMode && session != null) {
            if (playerStarted) {
                com.github.tvbox.osc.mobile.ui.player.PlayerHost(
                    session = session,
                    fullscreen = inlineFullscreen,
                    poster = TmdbApi.getImageUrl(state.posterPath, "w500"),
                    resolving = false,
                    canPlay = inline.sources.isNotEmpty(),
                    sources = inline.sources,
                    sourceIndex = inline.sourceIndex,
                    episodes = inline.sources.getOrNull(inline.sourceIndex)?.episodes
                        ?.mapIndexed { index, ep -> index to ep }.orEmpty(),
                    episodeIndex = inline.episodeIndex,
                    episodeMeta = panelMetadata.orEmpty(),
                    episodeName = inline.sources.getOrNull(inline.sourceIndex)
                        ?.episodes?.getOrNull(inline.episodeIndex)?.name.orEmpty(),
                    title = state.title,
                    meta = "",
                    hasPrev = inline.episodeIndex > 0,
                    hasNext = inline.episodeIndex < (inline.sources.getOrNull(inline.sourceIndex)?.episodes?.size ?: 0) - 1,
                    onPlay = { doPlay() },
                    onBack = { if (inlineFullscreen) inlineFullscreen = false else session.stopForSwitch() },
                    onPrev = { playAdjacentInlineEpisode(-1) },
                    onNext = { playAdjacentInlineEpisode(1) },
                    onToggleFullscreen = {
                        android.util.Log.i("TmdbInline", "onToggleFullscreen -> ${!inlineFullscreen}")
                        inlineFullscreen = !inlineFullscreen
                    },
                    onToggleOrientation = rotateFullscreen,
                    onSelectSource = ::selectInlineSource,
                    onSelectEpisode = ::playInlineEpisode,
                    qualities = inline.qualities,
                    qualityIndex = inline.qualityIndex,
                    onSelectQuality = ::selectInlineQuality,
                    tmdbLogoUrl = TmdbApi.getImageUrl(state.displayLogoPath, "original"),
                    // 全屏播放左下角头像条：数据来自 TMDB 详情的 credits
                    tmdbCast = state.credits?.cast.orEmpty().take(12).map {
                        com.github.tvbox.osc.mobile.data.DetailTmdbCast(it.id, it.name, it.profilePath)
                    },
                    onOpenTmdbPerson = onOpenPersonSheet,
                    sheet = inlinePlayerSheet,
                    onOpenSheet = { inlinePlayerSheet = it },
                    modifier = if (inlineFullscreen) {
                        Modifier.fillMaxSize().zIndex(2f)
                    } else {
                        // 半屏停靠在状态栏下方（不遮系统栏）；横屏时改为右上角小窗（占屏宽 46%），
                        // 不再整宽 16:9 把整屏盖住，TMDB 详情在左侧继续可见
                        val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                        val landscape = com.github.tvbox.osc.mobile.ui.adaptive.windowLayout().landscape
                        if (landscape) {
                            Modifier
                                .align(Alignment.TopEnd)
                                .windowInsetsPadding(
                                    WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(WindowInsetsSides.End),
                                )
                                .padding(top = statusTop + 8.dp, end = 12.dp)
                                .fillMaxWidth(0.46f)
                                .aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(14.dp))
                        } else {
                            Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = statusTop)
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f)
                        }
                    },
                )
            }
        }

        // 内联选集面板
        if ((if (style2) episodeSheetOpen else episodeSheetMounted) && hasCurrentInlineBinding()) {
            WithUiStyle(UiStyle.CLASSIC) {
                InlineEpisodeSheet(
                    inline = inline,
                    playerEpisodeMeta = panelMetadata,
                    hazeState = hazeState,
                    portraitArtwork = if (style2) portraitArtwork.value else null,
                    visible = episodeSheetVisible,
                    onSelectSource = ::selectInlineSource,
                    onSelectEpisode = { index ->
                        episodeSheetOpen = false
                        playInlineEpisode(index)
                    },
                    onSelectQuality = ::selectInlineQuality,
                    onDismiss = { episodeSheetOpen = false },
                )
            }
        }
    }
}

/**
 * TMDB 页内选集面板：
 * 样式二共用取色磨砂面板；样式一保留可采样的玻璃效果与透明模式。
 */
@Composable
private fun InlineEpisodeSheet(
    playerEpisodeMeta: List<EpisodeMeta?>?,
    inline: com.github.tvbox.osc.mobile.ui.tmdb.InlineVodState,
    hazeState: HazeState,
    portraitArtwork: PortraitSheetArtwork?,
    visible: Boolean,
    onSelectSource: (Int) -> Unit,
    onSelectEpisode: (Int) -> Unit,
    onSelectQuality: (Int) -> Unit = {},
    onDismiss: () -> Unit,
) {
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val landscape = config.screenWidthDp > config.screenHeightDp
    val playerHeight = config.screenWidthDp.dp * 9f / 16f
    val panelHeight = (config.screenHeightDp.dp - playerHeight).coerceAtLeast(config.screenHeightDp.dp * 0.7f)
    // 横屏屏高矮，面板给到 86% 屏高、宽度限制在 640dp 居中，不会只剩一两行
    val sheetHeight = if (landscape) config.screenHeightDp.dp * 0.86f else minOf(panelHeight, config.screenHeightDp.dp * 0.5f)
    var frosted by remember { mutableStateOf(com.github.tvbox.osc.mobile.tmdb.TmdbStore.inlineEpisodePanelFrosted) }
    val episodeContent: @Composable () -> Unit = {
        com.github.tvbox.osc.mobile.ui.player.EpisodePanel(
            hasSheetHeader = portraitArtwork != null,
            sources = inline.sources,
            sourceIndex = inline.sourceIndex,
            episodeIndex = inline.episodeIndex,
            onSelectSource = onSelectSource,
            onPickEpisode = onSelectEpisode,
            onDismiss = onDismiss,
            episodeMeta = playerEpisodeMeta.orEmpty(),
            allowDisplayModeSwitch = playerEpisodeMeta != null,
            qualities = inline.qualities,
            qualityIndex = inline.qualityIndex,
            onSelectQuality = onSelectQuality,
            toolbarActions = {
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black.copy(alpha = 0.24f))
                        .clickable {
                            frosted = !frosted
                            com.github.tvbox.osc.mobile.tmdb.TmdbStore.inlineEpisodePanelFrosted = frosted
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (frosted) Icons.Rounded.LayersClear else Icons.Rounded.BlurOn,
                        contentDescription = if (frosted) "切换为透明" else "切换为磨砂",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
            },
        )
    }
    if (portraitArtwork != null) {
        TmdbStyle2Sheet("选集", portraitArtwork, onDismiss, frosted, content = episodeContent)
        return
    }
    val panelShape = RoundedCornerShape(28.dp)

    Box(Modifier.fillMaxSize()) {
        // 遮罩：淡入淡出，点击关闭
        AnimatedVisibility(
            visible = visible,
            enter = AppMotion.scrimEnter(),
            exit = AppMotion.scrimExit(),
        ) {
            Box(Modifier.fillMaxSize().clickable(onClick = onDismiss))
        }
        // 面板：底部升起（统一规范）
        AnimatedVisibility(
            visible = visible,
            enter = AppMotion.sheetEnter(),
            exit = AppMotion.sheetExit(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
        Column(
            Modifier
                .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                .navigationBarsPadding()
                .then(if (landscape) Modifier.widthIn(max = 640.dp).fillMaxWidth() else Modifier.fillMaxWidth())
                .height(sheetHeight)
                .shadow(
                    elevation = 20.dp,
                    shape = panelShape,
                    ambientColor = Color.Black.copy(alpha = if (frosted) 0.16f else 0.08f),
                    spotColor = Color.Black.copy(alpha = if (frosted) 0.16f else 0.08f),
                )
                .clip(panelShape)
                .then(
                    if (frosted) {
                        // 真毛玻璃：Haze 取 TMDB 页实时内容的背景模糊
                        Modifier
                            .hazeBlur(
                                HazeInput.Sources(hazeState),
                                HazeMaterials.regular(Color.White),
                            )
                            .background(
                                androidx.compose.ui.graphics.Brush.linearGradient(
                                    listOf(
                                        Color.White.copy(alpha = 0.12f),
                                        Color.White.copy(alpha = 0.06f),
                                        Color.White.copy(alpha = 0.02f),
                                    ),
                                ),
                            )
                    } else {
                        Modifier.background(Color.Black.copy(alpha = 0.2f))
                    },
                )
                .border(
                    1.dp,
                    Color.White.copy(alpha = if (frosted) 0.28f else 0.16f),
                    panelShape,
                )
                // 面板空白处的点击不落到遮罩上（否则点面板空白会关闭）
                .clickable(remember { MutableInteractionSource() }, indication = null) {},
        ) {
            // 壳内直接嵌选集面板，磨砂切换挂面板工具栏（toolbarActions）；
            // 配色随壳切换：磨砂=白玻璃配深字，透明=黑玻璃配白字
            androidx.compose.material3.MaterialTheme(
                colorScheme = if (frosted) {
                    androidx.compose.material3.lightColorScheme(
                        background = Color.Transparent,
                        surface = Color.Transparent,
                        surfaceContainer = Color.Black.copy(alpha = 0.05f),
                        surfaceContainerHighest = Color.Black.copy(alpha = 0.10f),
                        onSurface = Color(0xFF17181C),
                        onSurfaceVariant = Color(0xFF17181C).copy(alpha = 0.72f),
                        outline = Color(0xFF17181C).copy(alpha = 0.45f),
                        outlineVariant = Color(0xFF17181C).copy(alpha = 0.16f),
                        primary = Color(0xFF17181C).copy(alpha = 0.85f),
                        primaryContainer = Color(0xFF17181C).copy(alpha = 0.12f),
                        onPrimaryContainer = Color(0xFF17181C),
                        secondaryContainer = Color(0xFF17181C).copy(alpha = 0.12f),
                        onSecondaryContainer = Color(0xFF17181C),
                    )
                } else {
                    androidx.compose.material3.darkColorScheme(
                        background = Color.Transparent,
                        surface = Color.Transparent,
                        surfaceContainer = Color.Black.copy(alpha = 0.30f),
                        surfaceContainerHighest = Color.Black.copy(alpha = 0.36f),
                        onSurface = Color.White,
                        onSurfaceVariant = Color.White.copy(alpha = 0.72f),
                        outline = Color.White.copy(alpha = 0.45f),
                        outlineVariant = Color.White.copy(alpha = 0.16f),
                        primary = Color.White.copy(alpha = 0.92f),
                        primaryContainer = Color.White.copy(alpha = 0.12f),
                        onPrimaryContainer = Color.White,
                        secondaryContainer = Color.White.copy(alpha = 0.12f),
                        onSecondaryContainer = Color.White,
                    )
                },
            ) {
                episodeContent()
            }
        }
        }
    }
}

/** 传给 VOD 详情页的 TMDB 元数据 */
data class TmdbPlayMeta(
    val tmdbId: Int,
    val isMovie: Boolean,
    val title: String,
    val posterPath: String?,
    val logoPath: String?,
    val overview: String?,
    val rating: Double?,
    val year: String?,
    val genres: String,
)

@Composable
private fun Placeholder(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 底部导航：悬浮胶囊，图标 + 文字，选中主色 */
@Composable
private fun BottomNavBar(
    hazeState: HazeState,
    current: Tab,
    shortDramaAvailable: Boolean,
    onSelect: (Tab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val themeConfig = com.github.tvbox.osc.mobile.ui.theme.LocalThemeConfig.current
    if (themeConfig.uiStyle == com.github.tvbox.osc.mobile.ui.theme.UiStyle.MODERN) {
        ModernLiquidNavBar(hazeState, current, shortDramaAvailable, themeConfig.navLabels, onSelect, modifier)
        return
    }
    val shape = com.github.tvbox.osc.mobile.ui.theme.themedShape(30.dp)
    // 壁纸模式下玻璃胶囊配色随文字模式反切
    val wallpaperState by com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperStore.state
        .collectAsStateWithLifecycle()
    val wallpaperActive = wallpaperState.isActive
    val barTint = if (wallpaperActive) {
        if (wallpaperState.useLightText) Color.White.copy(alpha = 0.15f)
        else Color.Black.copy(alpha = 0.21f)
    } else {
        scheme.surface.copy(alpha = 0.70f)
    }
    val inactiveTint = if (wallpaperActive) {
        if (wallpaperState.useLightText) Color.Black.copy(alpha = 0.87f)
        else Color.White.copy(alpha = 0.7f)
    } else {
        scheme.onSurfaceVariant.copy(alpha = 0.6f)
    }

    GlassSurface(
        hazeState = hazeState,
        shape = shape,
        radius = 25.dp,
        tint = barTint,
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
            .padding(start = 32.dp, end = 32.dp, bottom = 10.dp)
            .height(52.dp)
            .shadow(
                elevation = 16.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.12f),
                spotColor = Color.Black.copy(alpha = 0.2f),
            ),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .border(1.dp, scheme.outlineVariant, shape),
        ) {
            Row(
                Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 扩展 tab 按扩展自己的条件显示
                val navEntries = visibleTabs(shortDramaAvailable)
                navEntries.forEach { entry ->
                    val selected = entry == current
                    val tint = if (selected) scheme.primary else inactiveTint
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable(
                                interactionSource = interaction,
                                indication = null,
                            ) { onSelect(entry) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = if (selected) entry.activeIcon else entry.icon,
                            contentDescription = entry.label,
                            tint = tint,
                            modifier = Modifier.size(22.dp),
                        )
                        if (themeConfig.navLabels) {
                            Spacer(Modifier.height(5.dp))
                            Text(
                                text = entry.label,
                                fontSize = 10.sp,
                                lineHeight = 12.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = tint,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 现代底栏：液态玻璃胶囊（折射 + 高光，Android 12 以下自动退成磨砂），
 * 选中项下面是一枚跟手滑动的强调色「镜片」（iOS 26 标签栏）。可见 tab 的筛选规则与经典底栏相同。
 */
@Composable
private fun ModernLiquidNavBar(
    hazeState: HazeState,
    current: Tab,
    shortDramaAvailable: Boolean,
    showLabels: Boolean,
    onSelect: (Tab) -> Unit,
    modifier: Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val tones = com.github.tvbox.osc.mobile.ui.theme.LocalAccentTones.current
    val wallpaper by com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperStore.state.collectAsStateWithLifecycle()
    // 玻璃深浅：壁纸下随文字模式反切（浅字 → 白玻璃深图标），否则跟页面底色
    val glassLight = if (wallpaper.isActive) wallpaper.useLightText else scheme.background.isLightTone()
    val accent = if (glassLight) tones.light else tones.dark
    val idle = if (glassLight) Color.Black.copy(alpha = 0.62f) else Color.White.copy(alpha = 0.7f)
    val shape = RoundedCornerShape(50)
    val entries = visibleTabs(shortDramaAvailable)
    val selectedIndex = entries.indexOf(current).coerceAtLeast(0)

    com.github.tvbox.osc.mobile.ui.glass.LiquidGlass(
        hazeState = hazeState,
        shape = shape,
        tint = if (glassLight) Color.White.copy(alpha = 0.5f) else Color(0xFF1C1C1E).copy(alpha = 0.42f),
        specularIntensity = if (glassLight) 0.34f else 0.16f,
        chromaticAberration = 0.12f,
        ambientResponse = if (glassLight) 0.22f else 0.12f,
        light = glassLight,
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
            .padding(start = 20.dp, end = 20.dp, bottom = 8.dp)
            .height(if (showLabels) 60.dp else 52.dp)
            .shadow(18.dp, shape, ambientColor = Color.Black.copy(alpha = 0.10f), spotColor = Color.Black.copy(alpha = 0.22f)),
    ) {
        // 高光描边由 LiquidGlass 画；内部留 4 给镜片
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().padding(4.dp)) {
            val itemWidth = maxWidth / entries.size.coerceAtLeast(1)
            val lensX by androidx.compose.animation.core.animateDpAsState(
                itemWidth * selectedIndex,
                androidx.compose.animation.core.spring(dampingRatio = 0.72f, stiffness = 380f),
                label = "navLens",
            )
            Box(
                Modifier
                    .offset(x = lensX)
                    .width(itemWidth)
                    .fillMaxHeight()
                    .clip(shape)
                    .background(accent.copy(alpha = if (glassLight) 0.14f else 0.24f))
                    .border(0.6.dp, Color.White.copy(alpha = if (glassLight) 0.6f else 0.16f), shape),
            )
            Row(Modifier.fillMaxSize()) {
                entries.forEach { entry ->
                    val selected = entry == current
                    LiquidNavItem(
                        entry = entry,
                        selected = selected,
                        tint = if (selected) accent else idle,
                        showLabel = showLabels,
                        onClick = { onSelect(entry) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

private fun Color.isLightTone(): Boolean = (red + green + blue) / 3f >= 0.5f

/** 横屏侧边导航宽度（不含左侧安全区） */
private val NavRailWidth = 76.dp

/** 底栏/侧栏共用的可见 Tab：短剧按可用性、扩展 tab 按扩展自己的条件显示 */
private fun visibleTabs(shortDramaAvailable: Boolean): List<Tab> = Tab.all.filter {
    (it != Tab.ShortDrama || shortDramaAvailable) &&
        (it.extension?.let { ext -> runCatching { ext.visible() }.getOrDefault(false) } ?: true)
}

/**
 * 横屏导航：左侧竖向玻璃胶囊，项目和底栏一致。手机横放高度很矮，
 * 胶囊高度随内容、放不下时可滚动；配色规则沿用两套底栏（现代=液态玻璃，经典=磨砂玻璃）。
 */
@Composable
private fun SideNavRail(
    hazeState: HazeState,
    current: Tab,
    shortDramaAvailable: Boolean,
    onSelect: (Tab) -> Unit,
    modifier: Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val themeConfig = com.github.tvbox.osc.mobile.ui.theme.LocalThemeConfig.current
    val modern = themeConfig.uiStyle == com.github.tvbox.osc.mobile.ui.theme.UiStyle.MODERN
    val tones = com.github.tvbox.osc.mobile.ui.theme.LocalAccentTones.current
    val wallpaper by com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperStore.state.collectAsStateWithLifecycle()
    val entries = visibleTabs(shortDramaAvailable)
    val shape = if (modern) RoundedCornerShape(50) else com.github.tvbox.osc.mobile.ui.theme.themedShape(30.dp)
    val showLabels = themeConfig.navLabels

    // 选中色/未选中色：现代按玻璃深浅取强调色，经典沿用底栏的壁纸反切规则
    val glassLight = if (wallpaper.isActive) wallpaper.useLightText else scheme.background.isLightTone()
    val accent = if (modern) (if (glassLight) tones.light else tones.dark) else scheme.primary
    val idle = when {
        modern -> if (glassLight) Color.Black.copy(alpha = 0.62f) else Color.White.copy(alpha = 0.7f)
        wallpaper.isActive -> if (wallpaper.useLightText) Color.Black.copy(alpha = 0.87f) else Color.White.copy(alpha = 0.7f)
        else -> scheme.onSurfaceVariant.copy(alpha = 0.6f)
    }
    val railModifier = modifier
        .windowInsetsPadding(
            WindowInsets.displayCutout.union(WindowInsets.navigationBarsIgnoringVisibility).only(WindowInsetsSides.Start),
        )
        .windowInsetsPadding(WindowInsets.systemBarsIgnoringVisibility)
        .padding(start = 10.dp, top = 8.dp, bottom = 8.dp)
        .width(NavRailWidth - 18.dp)
        .shadow(16.dp, shape, ambientColor = Color.Black.copy(alpha = 0.12f), spotColor = Color.Black.copy(alpha = 0.2f))

    val items: @Composable () -> Unit = {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(vertical = 6.dp, horizontal = 5.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            entries.forEach { entry ->
                val selected = entry == current
                val tint = if (selected) accent else idle
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(if (modern) 22.dp else 16.dp))
                        .background(if (selected) accent.copy(alpha = if (glassLight) 0.14f else 0.22f) else Color.Transparent)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onSelect(entry) }
                        .padding(vertical = if (showLabels) 8.dp else 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = if (selected) entry.activeIcon else entry.icon,
                        contentDescription = entry.label,
                        tint = tint,
                        modifier = Modifier.size(22.dp),
                    )
                    if (showLabels) {
                        Text(
                            text = entry.label,
                            fontSize = 10.sp,
                            lineHeight = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = tint,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                }
            }
        }
    }

    if (modern) {
        com.github.tvbox.osc.mobile.ui.glass.LiquidGlass(
            hazeState = hazeState,
            shape = shape,
            tint = if (glassLight) Color.White.copy(alpha = 0.5f) else Color(0xFF1C1C1E).copy(alpha = 0.42f),
            specularIntensity = if (glassLight) 0.34f else 0.16f,
            chromaticAberration = 0.12f,
            ambientResponse = if (glassLight) 0.22f else 0.12f,
            light = glassLight,
            modifier = railModifier,
        ) { items() }
    } else {
        val barTint = if (wallpaper.isActive) {
            if (wallpaper.useLightText) Color.White.copy(alpha = 0.15f) else Color.Black.copy(alpha = 0.21f)
        } else {
            scheme.surface.copy(alpha = 0.70f)
        }
        GlassSurface(
            hazeState = hazeState,
            shape = shape,
            radius = 25.dp,
            tint = barTint,
            modifier = railModifier,
        ) {
            Box(Modifier.border(1.dp, scheme.outlineVariant, shape)) { items() }
        }
    }
}

/** 底栏单项：图标 + 文字，点中时弹一下 */
@Composable
private fun LiquidNavItem(entry: Tab, selected: Boolean, tint: Color, showLabel: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val scale by androidx.compose.animation.core.animateFloatAsState(
        if (selected) 1f else 0.92f,
        androidx.compose.animation.core.spring(dampingRatio = 0.5f, stiffness = 420f),
        label = "navScale",
    )
    Box(
        modifier
            .fillMaxHeight()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = if (selected) entry.activeIcon else entry.icon,
                contentDescription = entry.label,
                tint = tint,
                modifier = Modifier.size(21.dp),
            )
            if (showLabel) {
                Text(
                    text = entry.label,
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = tint,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

/**
 * 绑定站源快搜多结果选择弹窗：
 * 海报 + 标题(去HTML) + 年份 + 备注 chip + 播放图标；头部带「多站源搜索」兜底。
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun BoundSourceResultSheet(
    results: List<VodItem>,
    sourceName: String,
    onDismiss: () -> Unit,
    onPlay: (VodItem) -> Unit,
    onMultiSearch: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = scheme.surface,
        // skipPartiallyExpanded：去掉 M3 两段式展开，列表到顶下滑直接收面板
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        // 关掉 M3 默认把手，用 40×4 指示条，避免顶部出现两根条
        dragHandle = null,
    ) {
        Column(Modifier.fillMaxWidth()) {
            // 拖拽指示条
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = 12.dp)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(scheme.outlineVariant),
            )
            // 标题行
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("选择播放源", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                    Spacer(Modifier.height(4.dp))
                    Text("在 $sourceName 找到 ${results.size} 个结果", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                }
                androidx.compose.material3.TextButton(onClick = onMultiSearch) {
                    androidx.compose.material3.Icon(Icons.Rounded.Search, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("多站源搜索", fontSize = 13.sp)
                }
            }
            androidx.compose.material3.HorizontalDivider(thickness = 0.6.dp, color = scheme.outlineVariant.copy(alpha = 0.5f))
            // 结果列表
            LazyColumn(
                Modifier
                    .fillMaxWidth()
                    .height(com.github.tvbox.osc.mobile.ui.adaptive.adaptiveSheetHeight(0.6f, 0.62f)),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp),
            ) {
                items(results, key = { "${it.sourceKey}:${it.id}" }) { item ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onPlay(item) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .width(80.dp)
                                .height(110.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(scheme.surfaceContainerHighest),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (item.pic.isNotEmpty()) {
                                coil3.compose.AsyncImage(
                                    model = com.github.tvbox.osc.mobile.ui.image.rememberPicModel(item.pic),
                                    contentDescription = null,
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Icon(Icons.Rounded.Movie, null, tint = scheme.onSurfaceVariant)
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                item.name.replace(Regex("<[^>]*>"), ""),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = scheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (item.year > 0) {
                                Spacer(Modifier.height(6.dp))
                                Text("${item.year}", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                            }
                            if (item.note.isNotEmpty()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    item.note.replace(Regex("<[^>]*>"), ""),
                                    fontSize = 11.sp,
                                    color = scheme.onPrimaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(scheme.primaryContainer)
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            Icons.Outlined.PlayCircleOutline,
                            null,
                            tint = scheme.primary,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

private fun versionName(context: Context): String = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
}.getOrDefault("")
