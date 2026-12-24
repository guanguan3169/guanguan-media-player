package com.github.tvbox.osc.mobile.ui.settings

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import com.github.tvbox.osc.mobile.ui.adaptive.readableWidth
import com.github.tvbox.osc.mobile.ui.adaptive.tabContentPadding

import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Movie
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
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.ViewWeek
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 设置页：大标题 + 分组列表（内容源 / 播放 / 个性化 / 服务与存储 / 其他） */
@Composable
fun SettingsScreen(
    onEditApi: () -> Unit,
    onLiveConfig: () -> Unit = {},
    onAbout: () -> Unit,
    onTmdbConfig: () -> Unit = {},
    onExtensionEntry: (com.github.tvbox.osc.mobile.extension.SettingsEntry) -> Unit = {},
    onWallpaperSetting: () -> Unit = {},
    onShortDramaSources: () -> Unit = {},
    onThemeSetting: () -> Unit = {},
    onRfwTheme: () -> Unit = {},
    onNavigationSetting: () -> Unit = {},
    onDanmakuStyleSetting: () -> Unit = {},
    onPlaybackSetting: () -> Unit = {},
    onChangelog: () -> Unit = {},
    onCacheCleared: () -> Unit = {},
    onCacheManage: () -> Unit = {},
    onLogSettings: () -> Unit = {},
    onBackupSync: () -> Unit = {},
) {
    // 首页DIY 的主题文件读取与解析提前在后台做掉，第一次点进去不用现场解析十几套主题
    val rfwPrewarmContext = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(600)
        com.github.tvbox.osc.mobile.ui.home.rfw.RfwThemeStore.prewarm(rfwPrewarmContext)
    }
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
    val tmdbConfigured = remember { com.github.tvbox.osc.mobile.tmdb.TmdbApi.isConfigured }

    LaunchedEffect(Unit) {
        // 和「存储与缓存」页同一份统计（同样的目录归类、同样的单位换算），两边数字对得上
        cacheSize = runCatching {
            formatBytes(com.github.tvbox.osc.mobile.cache.CacheCenter.scan(context).total)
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
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .tabContentPadding()
            .verticalScroll(settingsScroll)
            .padding(
                start = 16.dp,
                top = 8.dp,
                end = 16.dp,
                bottom = com.github.tvbox.osc.mobile.ui.adaptive.bottomNavClearance(
                    132.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                ),
            )
            .then(if (twoColumns) Modifier else Modifier.readableWidth()),
    ) {
        Text(
            "设置",
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold,
            color = scheme.onSurface,
            modifier = Modifier.padding(start = 4.dp, top = 12.dp),
        )

        val contentGroups: @Composable () -> Unit = {
            SettingsGroup("内容源") {
                ExtensionRows("内容源", before = true)
                SettingsRow(icon = Icons.Rounded.Link, iconColor = SettingsTint.Blue, title = "接口配置", onClick = onEditApi)
                SettingsRow(icon = Icons.Rounded.LiveTv, iconColor = SettingsTint.Red, title = "直播配置", onClick = onLiveConfig)
                SettingsRow(icon = Icons.Rounded.VideoLibrary, iconColor = SettingsTint.Orange, title = "短剧源归类", onClick = onShortDramaSources)
                SettingsRow(icon = Icons.Rounded.Movie, iconColor = SettingsTint.Teal, title = "TMDB 配置",
                    value = if (tmdbConfigured) "已配置" else "未配置",
                    onClick = onTmdbConfig,
                    divider = hasTrailing("内容源"),
                )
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
                SettingsRow(icon = Icons.Rounded.DashboardCustomize, iconColor = SettingsTint.Pink, title = "首页DIY",
                    onClick = onRfwTheme,
                )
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
                    onClick = onCacheManage,
                )
                SettingsRow(icon = Icons.Rounded.BugReport, iconColor = SettingsTint.Red, title = "日志与诊断",
                    value = "崩溃日志 · 问题排查",
                    onClick = onLogSettings,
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
                SettingsRow(icon = Icons.Rounded.History, iconColor = SettingsTint.Cyan, title = "更新日志",
                    value = "v${versionName(context)}",
                    onClick = onChangelog,
                )
                SettingsRow(icon = Icons.Rounded.Gavel, iconColor = SettingsTint.Brown, title = "免责声明", onClick = { showDisclaimer = true })
                SettingsRow(icon = Icons.Rounded.Info, iconColor = SettingsTint.Blue, title = "关于 Koreplay",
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

    if (showDisclaimer) {
        DisclaimerDialog(onDismiss = { showDisclaimer = false })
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
