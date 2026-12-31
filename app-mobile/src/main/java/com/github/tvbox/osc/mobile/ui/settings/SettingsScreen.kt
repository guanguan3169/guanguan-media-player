package com.github.tvbox.osc.mobile.ui.settings

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import com.github.tvbox.osc.mobile.ui.adaptive.readableWidth
import com.github.tvbox.osc.mobile.ui.adaptive.tabContentPadding

import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.ViewWeek
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import com.github.tvbox.osc.mobile.ui.theme.ThemeState
import com.github.tvbox.osc.mobile.ui.wallpaper.hasValidWallpaper
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 设置页：大标题 + 分组列表（内容源 / 播放 / 个性化 / 服务与存储 / 其他） */
@Composable
internal fun SettingsScreen(
    onEditApi: () -> Unit,
    onLiveConfig: () -> Unit = {},
    onParseConfig: () -> Unit = {},
    onAbout: () -> Unit,
    onExtensionEntry: (com.github.tvbox.osc.mobile.extension.SettingsEntry) -> Unit = {},
    onWallpaperSetting: () -> Unit = {},
    onShortDramaSources: () -> Unit = {},
    onThemeSetting: () -> Unit = {},
    onNavigationSetting: () -> Unit = {},
    onDanmakuStyleSetting: () -> Unit = {},
    onPlaybackSetting: () -> Unit = {},
    onChangelog: () -> Unit = {},
    onCacheCleared: () -> Unit = {},
    onBackupSync: () -> Unit = {},
    onSearchJump: (SettingsSearchLocation?) -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val themeConfig by ThemeState.config.collectAsStateWithLifecycle()
    // 从弹幕外观页返回时设置页重新组合，读一次当前快照版本刷新副标题
    val danmakuStyleVersion = com.github.tvbox.osc.player.danmu.DanmuStyle.current().version
    val wallpaperState by com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperStore.state
        .collectAsStateWithLifecycle()
    var cacheSize by remember { mutableStateOf<String?>(null) }
    var showDisclaimer by remember { mutableStateOf(false) }
    var showClearCache by remember { mutableStateOf(false) }
    var clearingCache by remember { mutableStateOf(false) }
    var checkingUpdate by remember { mutableStateOf(false) }
    var updateRelease by remember { mutableStateOf<AppRelease?>(null) }
    var downloadingUpdate by remember { mutableStateOf(false) }
    var updateProgress by remember { mutableStateOf(0) }
    var updateDownloadJob by remember { mutableStateOf<Job?>(null) }
    var pendingInstallApk by remember { mutableStateOf<File?>(null) }
    var showInstallPermission by remember { mutableStateOf(false) }
    var updateRoute by remember { mutableStateOf(AppUpdate.route()) }
    // null 只显示搜索图标，空字符串表示已展开、等待输入
    var searchQuery by rememberSaveable { mutableStateOf<String?>(null) }
    // 搜索展开时返回键先关搜索，不回首页
    BackHandler(enabled = searchQuery != null && !showDisclaimer && !showClearCache) { searchQuery = null }

    fun tryInstallUpdate() {
        val apk = pendingInstallApk ?: return
        if (AppUpdate.canInstall(context)) {
            pendingInstallApk = null
            runCatching { AppUpdate.install(context, apk) }
                .onFailure { Toast.makeText(context, "无法打开系统安装器", Toast.LENGTH_SHORT).show() }
        } else {
            showInstallPermission = true
        }
    }

    // 从「安装未知应用」授权页返回后，自动继续刚才下载好的更新包安装。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, pendingInstallApk) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && pendingInstallApk != null && AppUpdate.canInstall(context)) {
                tryInstallUpdate()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun checkUpdate() {
        if (checkingUpdate || downloadingUpdate) return
        checkingUpdate = true
        scope.launch {
            val release = AppUpdate.checkLatest()
            checkingUpdate = false
            when {
                release == null -> Toast.makeText(context, "检查更新失败，请稍后再试", Toast.LENGTH_SHORT).show()
                AppUpdate.compareVersions(release.version, versionName(context)) <= 0 ->
                    Toast.makeText(context, "已是最新版本 v${versionName(context)}", Toast.LENGTH_SHORT).show()
                else -> updateRelease = release
            }
        }
    }

    fun downloadUpdate(release: AppRelease) {
        updateRelease = null
        downloadingUpdate = true
        updateProgress = 0
        updateDownloadJob = scope.launch {
            try {
                val apk = AppUpdate.download(context, release) { updateProgress = it }
                downloadingUpdate = false
                pendingInstallApk = apk
                tryInstallUpdate()
            } catch (_: CancellationException) {
                downloadingUpdate = false
            } catch (e: Exception) {
                downloadingUpdate = false
                Toast.makeText(context, e.message ?: "下载更新失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    LaunchedEffect(Unit) {
        cacheSize = runCatching {
            formatBytes(com.github.tvbox.osc.mobile.cache.CacheCenter.scan(context).clearable)
        }.getOrNull()
    }

    // 扩展插件登记的设置项：order < 0 排在该组本体行前面，其余排在后面；
    // 不认识的分组标题各自成组，放在「其他」前面
    val extensionEntries = remember { com.github.tvbox.osc.mobile.extension.MobileExtensions.registry.settingsEntries }
    val knownGroups = setOf("内容源", "播放", "个性化", "服务与存储", "其他")
    fun extensionRows(group: String, before: Boolean) = extensionEntries.filter { it.group == group && (it.order < 0) == before }
    /** 本体最后一行后面还有扩展行时，它要画分隔线 */
    fun hasTrailing(group: String) = extensionRows(group, before = false).isNotEmpty()
    @Composable
    fun ExtensionRows(group: String, before: Boolean) {
        val entries = extensionRows(group, before)
        entries.forEachIndexed { index, entry ->
            SettingsRow(
                icon = entry.icon,
                iconColor = entry.iconColor,
                title = entry.title,
                value = entry.value(),
                onClick = { onExtensionEntry(entry) },
                divider = before || index < entries.lastIndex,
            )
        }
    }

    val layout = com.github.tvbox.osc.mobile.ui.adaptive.windowLayout()
    // 宽屏（横屏/平板/折叠屏展开）分组排成左右两栏，竖屏保持单列
    val twoColumns = layout.widthDp >= 720
    val settingsScroll = rememberScrollState()
    com.github.tvbox.osc.mobile.ui.adaptive.NavigationScrollToTop(settingsScroll)
    val bottomClearance = com.github.tvbox.osc.mobile.ui.adaptive.bottomNavClearance(
        132.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
    )
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .tabContentPadding()
            .then(if (twoColumns) Modifier else Modifier.readableWidth()),
    ) {
        SettingsSearchHeader(
            query = searchQuery,
            onQueryChange = { searchQuery = it },
            onClose = { searchQuery = null },
        )
        val query = searchQuery.orEmpty()
        if (query.isNotBlank()) {
            // 按需构建搜索索引：没搜时不建（上游 77923d47 的做法）
            val searchEntries = remember(extensionEntries) {
                buildSettingsSearchEntries(
                    extensionEntries = extensionEntries,
                    jump = { anchor, open ->
                        onSearchJump(anchor?.let { SettingsSearchLocation(it) })
                        open()
                    },
                    onEditApi = onEditApi,
                    onLiveConfig = onLiveConfig,
                    onParseConfig = onParseConfig,
                    onShortDramaSources = onShortDramaSources,
                    onPlaybackSetting = onPlaybackSetting,
                    onDanmakuStyleSetting = onDanmakuStyleSetting,
                    onThemeSetting = onThemeSetting,
                    onNavigationSetting = onNavigationSetting,
                    onWallpaperSetting = onWallpaperSetting,
                    onBackupSync = onBackupSync,
                    onExtensionEntry = onExtensionEntry,
                    onCheckUpdate = { checkUpdate() },
                    onUpdateRoute = {
                        updateRoute = if (updateRoute == UpdateRoute.MIRROR) UpdateRoute.DIRECT else UpdateRoute.MIRROR
                        AppUpdate.setRoute(updateRoute)
                        Toast.makeText(context, "更新线路：${updateRoute.label}，失败自动换另一条", Toast.LENGTH_SHORT).show()
                    },
                    onChangelog = onChangelog,
                    onDisclaimer = { showDisclaimer = true },
                    onAbout = onAbout,
                    onClearCache = { if (!clearingCache) showClearCache = true },
                )
            }
            SettingsSearchResults(
                query = query,
                entries = searchEntries,
                modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
                bottomPadding = bottomClearance,
            )
            return@Column
        }
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(settingsScroll)
                .padding(start = 16.dp, end = 16.dp, bottom = bottomClearance),
        ) {

        val contentGroups: @Composable () -> Unit = {
            SettingsGroup("内容源") {
                ExtensionRows("内容源", before = true)
                SettingsRow(icon = Icons.Rounded.Link, iconColor = SettingsTint.Blue, title = "接口配置", onClick = onEditApi)
                SettingsRow(icon = Icons.Rounded.LiveTv, iconColor = SettingsTint.Red, title = "直播配置", onClick = onLiveConfig)
                SettingsRow(icon = Icons.Rounded.TravelExplore, iconColor = SettingsTint.Teal, title = "解析配置", onClick = onParseConfig)
                SettingsRow(icon = Icons.Rounded.VideoLibrary, iconColor = SettingsTint.Orange, title = "短剧源归类", onClick = onShortDramaSources, divider = hasTrailing("内容源"))
                // TMDB 匹配功能保留，仅去掉设置入口（personal.19 设置减法）
                ExtensionRows("内容源", before = false)
            }

            SettingsGroup("播放") {
                ExtensionRows("播放", before = true)
                SettingsRow(icon = Icons.Rounded.SmartDisplay, iconColor = SettingsTint.Green, title = "播放设置", value = playbackSubtitle(), onClick = onPlaybackSetting)
                SettingsRow(icon = Icons.Rounded.Subtitles, iconColor = SettingsTint.Pink, title = "弹幕外观",
                    value = remember(danmakuStyleVersion) { com.github.tvbox.osc.mobile.ui.danmaku.danmakuStyleSubtitle() },
                    onClick = onDanmakuStyleSetting,
                    divider = hasTrailing("播放"),
                )
                ExtensionRows("播放", before = false)
            }
        }
        val otherGroups: @Composable () -> Unit = {
            SettingsGroup("个性化") {
                ExtensionRows("个性化", before = true)
                SettingsRow(icon = Icons.Rounded.Palette, iconColor = SettingsTint.Purple, title = "主题与外观", value = themeSubtitle(themeConfig), onClick = onThemeSetting)
                SettingsRow(icon = Icons.Rounded.ViewWeek, iconColor = SettingsTint.Teal, title = "底部导航栏",
                    value = if (themeConfig.navigation.enabled) {
                        "${themeConfig.navigation.layout.label} · ${themeConfig.navigation.material.label}"
                    } else {
                        "跟随主题"
                    },
                    onClick = onNavigationSetting,
                )
                SettingsRow(icon = Icons.Rounded.Wallpaper, iconColor = SettingsTint.Indigo, title = "壁纸背景", value = wallpaperSubtitle(wallpaperState), onClick = onWallpaperSetting,
                    divider = hasTrailing("个性化"),
                )
                ExtensionRows("个性化", before = false)
            }

            SettingsGroup("服务与存储") {
                ExtensionRows("服务与存储", before = true)
                SettingsRow(icon = Icons.Rounded.Backup, iconColor = SettingsTint.Blue, title = "备份与同步",
                    value = "本地备份 · WebDAV", onClick = onBackupSync)
                SettingsRow(icon = Icons.Rounded.CleaningServices, iconColor = SettingsTint.Teal, title = "存储与缓存",
                    value = cacheSize ?: "计算中…",
                    onClick = { if (!clearingCache) showClearCache = true },
                    divider = hasTrailing("服务与存储"),
                )
                ExtensionRows("服务与存储", before = false)
            }

            extensionEntries.map { it.group }.distinct().filter { it !in knownGroups }.forEach { group ->
                SettingsGroup(group) {
                    val entries = extensionEntries.filter { it.group == group }
                    entries.forEachIndexed { index, entry ->
                        SettingsRow(
                            icon = entry.icon,
                            iconColor = entry.iconColor,
                            title = entry.title,
                            value = entry.value(),
                            onClick = { onExtensionEntry(entry) },
                            divider = index < entries.lastIndex,
                        )
                    }
                }
            }
        }
        val tailGroups: @Composable () -> Unit = {
            SettingsGroup("其他") {
                ExtensionRows("其他", before = true)
                SettingsRow(icon = Icons.Rounded.Download, iconColor = SettingsTint.Green, title = "检查更新",
                    value = when {
                        checkingUpdate -> "检查中…"
                        downloadingUpdate -> "下载中 $updateProgress%"
                        else -> "v${versionName(context)}"
                    },
                    onClick = { checkUpdate() },
                )
                SettingsRow(icon = Icons.Rounded.Download, iconColor = SettingsTint.Cyan, title = "更新线路",
                    value = updateRoute.label,
                    onClick = {
                        updateRoute = if (updateRoute == UpdateRoute.MIRROR) UpdateRoute.DIRECT else UpdateRoute.MIRROR
                        AppUpdate.setRoute(updateRoute)
                        Toast.makeText(context, "更新线路：${updateRoute.label}，失败自动换另一条", Toast.LENGTH_SHORT).show()
                    },
                )
                SettingsRow(icon = Icons.Rounded.History, iconColor = SettingsTint.Cyan, title = "更新日志",
                    value = "v${versionName(context)}",
                    onClick = onChangelog,
                )
                SettingsRow(icon = Icons.Rounded.Gavel, iconColor = SettingsTint.Brown, title = "免责声明", onClick = { showDisclaimer = true })
                SettingsRow(icon = Icons.Rounded.Info, iconColor = SettingsTint.Blue, title = "关于 SYMPL",
                    value = "v${versionName(context)}",
                    onClick = onAbout,
                    divider = hasTrailing("其他"),
                )
                ExtensionRows("其他", before = false)
            }
        }

        if (twoColumns) {
            // 右栏本来就比左栏长，「其他」挪到左边，两栏高度差不多
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Column(Modifier.weight(1f)) {
                    contentGroups()
                    tailGroups()
                }
                Column(Modifier.weight(1f)) { otherGroups() }
            }
        } else {
            contentGroups()
            otherGroups()
            tailGroups()
        }
        }
    }

    if (showDisclaimer) {
        DisclaimerDialog(onDismiss = { showDisclaimer = false })
    }

    updateRelease?.let { release ->
        AlertDialog(
            onDismissRequest = { updateRelease = null },
            title = { Text("发现新版本 v${release.version}") },
            text = {
                Column {
                    Text("当前版本 v${versionName(context)}" +
                        if (release.apkSize > 0) "，安装包 ${formatBytes(release.apkSize)}" else "")
                    if (release.notes.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(release.notes.take(500))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { downloadUpdate(release) }) { Text("下载并安装") }
            },
            dismissButton = {
                TextButton(onClick = { updateRelease = null }) { Text("稍后") }
            },
        )
    }

    if (downloadingUpdate) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("正在下载更新") },
            text = {
                Column {
                    LinearProgressIndicator(
                        progress = { updateProgress / 100f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    Text("已下载 $updateProgress%")
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { updateDownloadJob?.cancel() }) { Text("取消下载") }
            },
        )
    }

    if (showInstallPermission) {
        AlertDialog(
            onDismissRequest = { showInstallPermission = false },
            title = { Text("需要安装权限") },
            text = { Text("更新包已下载。需要允许 SYMPL 安装未知应用，授权后返回会自动继续安装。") },
            confirmButton = {
                TextButton(onClick = {
                    showInstallPermission = false
                    runCatching { AppUpdate.requestInstallPermission(context) }
                        .onFailure { Toast.makeText(context, "无法打开授权页", Toast.LENGTH_SHORT).show() }
                }) { Text("去授权") }
            },
            dismissButton = {
                TextButton(onClick = { showInstallPermission = false }) { Text("稍后") }
            },
        )
    }

    if (showClearCache) {
        AlertDialog(
            onDismissRequest = { showClearCache = false },
            title = { Text("清除缓存") },
            text = { Text("将清除图片、网络请求等缓存（当前 ${cacheSize ?: "计算中…"}），不影响接口配置、历史记录和已保存的网页。") },
            confirmButton = {
                TextButton(onClick = {
                    showClearCache = false
                    clearingCache = true
                    scope.launch {
                        val result = runCatching {
                            com.github.tvbox.osc.mobile.cache.CacheCenter.clear(
                                context,
                                com.github.tvbox.osc.mobile.cache.CacheKind.entries
                                    .filter { !it.protected }.toSet(),
                            )
                        }.getOrNull()
                        clearingCache = false
                        if (result == null) {
                            Toast.makeText(context, "清除失败，请重试", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(
                                context,
                                if (result.freed > 0) "已清除 ${formatBytes(result.freed)}" else "已经很干净了",
                                Toast.LENGTH_SHORT,
                            ).show()
                            cacheSize = runCatching {
                                formatBytes(com.github.tvbox.osc.mobile.cache.CacheCenter.scan(context).clearable)
                            }.getOrNull()
                            if (result.reloadHome) onCacheCleared()
                        }
                    }
                }) { Text("清除") }
            },
            dismissButton = {
                TextButton(onClick = { showClearCache = false }) { Text("取消") }
            },
        )
    }
}

/** 壁纸入口副标题：已启用 · 类型 / 未启用 */
private fun wallpaperSubtitle(
    state: com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperState,
): String =
    if (state.enabled && state.hasValidWallpaper) "已启用 · ${state.type.label}" else "未启用"

private fun versionName(context: Context): String = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
}.getOrDefault("")

/** 缓存大小显示（原在 CacheManageScreen，personal.19 简化后移来） */
internal fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> String.format(java.util.Locale.US, "%.2f MB", bytes / 1048576.0)
    else -> String.format(java.util.Locale.US, "%.2f GB", bytes / 1073741824.0)
}
