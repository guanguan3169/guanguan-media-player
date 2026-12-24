package com.github.tvbox.osc.mobile.ui.player

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LinearScale
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.VideoSettings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.animation.AnimatedContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.github.tvbox.osc.mobile.ui.anim.AppMotion
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext

internal enum class SettingsPage { Root, Sleep, Url, Repeat, Skip, LongPressSpeed, BottomProgress, PlayerInfo, Engine, Style }

/**
 * 「更多设置」面板：子项在同一个面板里下钻，不再叠 alert。
 */
@Composable
internal fun PlayerSettingsPanel(
    session: PlayerSession,
    fullscreen: Boolean,
    onOpen: (PlayerSheet) -> Unit,
    onToggleFullscreen: () -> Unit,
    onToggleLock: () -> Unit,
    onToggleOrientation: () -> Unit,
    onDismiss: () -> Unit,
    maxPanelHeight: Dp? = null,
    anchorTop: Dp? = null,
    visible: Boolean = true,
) {
    var page by remember { mutableStateOf(SettingsPage.Root) }
    val back: (() -> Unit)? = if (page == SettingsPage.Root) null else ({ page = SettingsPage.Root })

    // 子页下钻：与页面推入同一规范的方向性滑动
    AnimatedContent(
        targetState = page,
        transitionSpec = {
            if (targetState.ordinal > initialState.ordinal) AppMotion.pageForward() else AppMotion.pageBackward()
        },
        label = "settingsDrill",
    ) { current ->
        when (current) {
        SettingsPage.Root -> if (com.github.tvbox.osc.mobile.ui.theme.isModernUi()) {
            ModernSettingsRoot(
                session = session,
                onOpen = onOpen,
                onDismiss = onDismiss,
                maxPanelHeight = maxPanelHeight,
                anchorTop = anchorTop,
                visible = visible,
                go = { page = it },
            )
        } else PlayerPanel(
            maxPanelHeight = maxPanelHeight,
            anchorTop = anchorTop,
            title = "更多设置",
            subtitle = "播放、画面与高级选项",
            visible = visible,
            onDismiss = onDismiss,
        ) {
            PanelRow(
                title = "定时关闭",
                detail = if (session.sleepMinutes > 0) "${session.sleepMinutes} 分钟" else "未开启",
                icon = Icons.Rounded.HourglassTop,
            ) { page = SettingsPage.Sleep }
            PanelDivider()
            PanelRow("播放地址", icon = Icons.Rounded.Link) { page = SettingsPage.Url }
            PanelDivider()
            PanelRow(
                title = "播放内核",
                detail = when (session.engine) { 1 -> "IJK"; 3 -> "MPV"; else -> "EXO" },
                icon = Icons.Rounded.SmartDisplay,
            ) { page = SettingsPage.Engine }
            PanelDivider()
            PanelRow(
                title = "控件样式",
                detail = if (PlaybackPrefs.cinema) "影院" else "经典",
                icon = Icons.Rounded.Palette,
            ) { page = SettingsPage.Style }
            PanelDivider()
            PanelRow("重载视频", icon = Icons.Rounded.Refresh) {
                session.reload()
                onDismiss()
            }

            PanelSection("快捷")
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (session.canMirror) PanelChip("左右翻转", session.mirrored) { session.toggleMirror() }
                if (session.canMirror) PanelChip("上下翻转", session.flipY) { session.toggleFlipY() }
                PanelChip("听视频", session.audioOnly) { session.toggleAudioOnly() }
                PanelChip("后台播放", session.backgroundPlayback) { session.toggleBackgroundPlayback() }
            }

            PanelRow("播放顺序", detail = session.repeat.label, icon = Icons.Rounded.Repeat) {
                page = SettingsPage.Repeat
            }
            PanelDivider()
            PanelRow("弹幕加载", icon = Icons.Rounded.CloudDownload) {
                onDismiss()
                onOpen(PlayerSheet.DanmakuSearch)
            }
            PanelDivider()
            PanelRow("弹幕设置", icon = Icons.Rounded.Settings) {
                onDismiss()
                onOpen(PlayerSheet.DanmakuSettings)
            }
            PanelDivider()
            PanelRow(
                title = "跳过片头片尾",
                detail = when {
                    session.skipIntro > 0 && session.skipOutro > 0 -> "${session.skipIntro}s / ${session.skipOutro}s"
                    session.skipIntro > 0 -> "${session.skipIntro}s"
                    session.skipOutro > 0 -> "${session.skipOutro}s"
                    else -> "未设置"
                },
                icon = Icons.Rounded.SkipNext,
            ) { page = SettingsPage.Skip }
            PanelDivider()
            PanelRow("长按倍速", detail = "${session.longPressSpeed}x", icon = Icons.Rounded.Speed) {
                page = SettingsPage.LongPressSpeed
            }

            PanelSection("屏显")
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PanelChip("时间", session.osdTime) { session.setOsd(time = !session.osdTime) }
                PanelChip("网速", session.osdSpeed) { session.setOsd(speed = !session.osdSpeed) }
                PanelChip("进度", session.osdProgress) { session.setOsd(progress = !session.osdProgress) }
                PanelChip("标题", session.osdTitle) { session.setOsd(title = !session.osdTitle) }
                PanelChip("字号 ${session.osdFontSize}", selected = false) {
                    // 范围 8-24，以 2 为步长循环
                    val next = if (session.osdFontSize >= 24) 8 else session.osdFontSize + 2
                    session.updateOsdFontSize(next)
                }
            }

            PanelRow(
                title = "迷你进度条展示",
                detail = when (session.bottomProgress) {
                    1 -> "仅全屏时隐藏"
                    2 -> "总是隐藏"
                    else -> "总是显示"
                },
                icon = Icons.Rounded.LinearScale,
            ) { page = SettingsPage.BottomProgress }

            PanelRow("音轨选择", detail = "${session.tracks(TrackKind.Audio).size} 条", icon = Icons.Rounded.Audiotrack) {
                onDismiss()
                onOpen(PlayerSheet.Audio)
            }
            PanelDivider()
            PanelRow("视轨选择", detail = "${session.tracks(TrackKind.Video).size} 条", icon = Icons.Rounded.VideoSettings) {
                onDismiss()
                onOpen(PlayerSheet.VideoTrack)
            }
            PanelDivider()
            PanelRow(
                title = "字幕选择",
                detail = if (session.subtitleOn) "已开启" else "关闭",
                icon = Icons.Rounded.Subtitles,
            ) {
                onDismiss()
                onOpen(PlayerSheet.Subtitle)
            }
            PanelDivider()
            PanelRow("字幕设置", detail = "字号、时间轴", icon = Icons.Rounded.TextFields) {
                onDismiss()
                onOpen(PlayerSheet.Subtitle)
            }
            PanelDivider()
            PanelRow("播放信息", icon = Icons.Rounded.Info) { page = SettingsPage.PlayerInfo }
            if (session.engine == 2) {
                PanelDivider()
                PanelRow("播放与解码") { onDismiss(); onOpen(PlayerSheet.Engine) }
                if (session.discEditions.isNotEmpty() || session.discChapters.isNotEmpty()) {
                    PanelDivider()
                    PanelRow("光盘标题与章节") { onDismiss(); onOpen(PlayerSheet.Disc) }
                }
            }
        }

        SettingsPage.Sleep -> PlayerPanel("定时关闭", maxPanelHeight = maxPanelHeight, anchorTop = anchorTop, visible = visible, onBack = back, onDismiss = onDismiss) {
            val options = listOf(0 to "取消", 15 to "15 分钟", 30 to "30 分钟", 45 to "45 分钟", 60 to "60 分钟")
            options.forEachIndexed { index, (minutes, label) ->
                PanelRow(title = label, selected = session.sleepMinutes == minutes) {
                    session.setSleepTimer(minutes)
                    page = SettingsPage.Root
                }
                if (index != options.lastIndex) PanelDivider()
            }
        }

        SettingsPage.Url -> PlayerPanel("播放地址", subtitle = "点地址可复制", maxPanelHeight = maxPanelHeight, anchorTop = anchorTop, visible = visible, onBack = back, onDismiss = onDismiss) {
            val context = LocalContext.current
            val address = session.playerInfo().firstOrNull { it.first == "地址" }?.second.orEmpty()
            PanelInfo("影片", session.title)
            PanelDivider()
            CopyablePanelInfo("地址", address) {
                if (address.isNotBlank()) {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("播放地址", address))
                    Toast.makeText(context, "播放地址已复制", Toast.LENGTH_SHORT).show()
                }
            }
            val headers = session.requestHeaders()
            if (headers.isNotEmpty()) {
                PanelDivider()
                PanelInfo("请求头", "${headers.size} 项")
                headers.forEach { (key, value) -> PanelInfo(key, value) }
            }
        }

        SettingsPage.Repeat -> PlayerPanel("播放顺序", maxPanelHeight = maxPanelHeight, anchorTop = anchorTop, visible = visible, onBack = back, onDismiss = onDismiss) {
            RepeatMode.entries.forEachIndexed { index, mode ->
                PanelRow(title = mode.label, selected = session.repeat == mode) {
                    session.updateRepeat(mode)
                    page = SettingsPage.Root
                }
                if (index != RepeatMode.entries.lastIndex) PanelDivider()
            }
        }

        SettingsPage.Skip -> SkipPage(session = session, maxPanelHeight = maxPanelHeight, anchorTop = anchorTop, visible = visible, onBack = back, onDismiss = onDismiss)

        SettingsPage.LongPressSpeed -> PlayerPanel("长按倍速", maxPanelHeight = maxPanelHeight, anchorTop = anchorTop, visible = visible, onBack = back, onDismiss = onDismiss) {
            listOf(2f, 3f, 4f).forEachIndexed { index, value ->
                PanelRow(title = "${value.toInt()}.0x", selected = session.longPressSpeed == value) {
                    session.updateLongPressSpeed(value)
                    page = SettingsPage.Root
                }
                if (index != 2) PanelDivider()
            }
        }

        SettingsPage.BottomProgress -> PlayerPanel("迷你进度条展示", maxPanelHeight = maxPanelHeight, anchorTop = anchorTop, visible = visible, onBack = back, onDismiss = onDismiss) {
            listOf(0 to "总是显示", 1 to "仅全屏时隐藏", 2 to "总是隐藏")
                .forEachIndexed { index, (mode, label) ->
                    PanelRow(title = label, selected = session.bottomProgress == mode) {
                        session.updateBottomProgress(mode)
                        page = SettingsPage.Root
                    }
                    if (index != 2) PanelDivider()
                }
        }

        SettingsPage.PlayerInfo -> PlayerPanel("播放信息", maxPanelHeight = maxPanelHeight, anchorTop = anchorTop, visible = visible, onBack = back, onDismiss = onDismiss) {
            session.playerInfo().forEach { (key, value) -> PanelInfo(key, value) }
            PanelSection("诊断")
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val context = LocalContext.current
                PanelChip("复制诊断报告", selected = false) {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("诊断报告", session.diagnosticReport()))
                    Toast.makeText(context, "诊断报告已复制，发给开发者即可", Toast.LENGTH_SHORT).show()
                }
                PanelChip("分享诊断报告", selected = false) {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, session.diagnosticReport())
                    }
                    context.startActivity(Intent.createChooser(intent, "分享诊断报告"))
                }
            }
            Text(
                text = "报告只含设备与播放信息，复制后发给开发者",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp, top = 4.dp),
            )
        }

        SettingsPage.Engine -> PlayerPanel("播放内核", maxPanelHeight = maxPanelHeight, anchorTop = anchorTop, visible = visible, onBack = back, onDismiss = onDismiss) {
            val engines = listOf(2 to "EXO 播放器", 1 to "IJK 播放器", 3 to "MPV 播放器")
            engines.forEachIndexed { index, (type, label) ->
                PanelRow(title = label, selected = session.engine == type) {
                    // 换内核会从当前进度重新起播
                    session.updateEngine(type)
                    page = SettingsPage.Root
                }
                if (index != engines.lastIndex) PanelDivider()
            }
        }

        SettingsPage.Style -> PlayerPanel("控件样式", subtitle = "切换后即时生效", maxPanelHeight = maxPanelHeight, anchorTop = anchorTop, visible = visible, onBack = back, onDismiss = onDismiss) {
            val styles = listOf(PlaybackPrefs.STYLE_CLASSIC to "经典", PlaybackPrefs.STYLE_CINEMA to "影院")
            styles.forEachIndexed { index, (style, label) ->
                PanelRow(title = label, selected = PlaybackPrefs.controlStyle == style) {
                    PlaybackPrefs.controlStyle = style
                    page = SettingsPage.Root
                }
                if (index != styles.lastIndex) PanelDivider()
            }
        }
    }
    }
}

@Composable
private fun SkipPage(
    session: PlayerSession,
    maxPanelHeight: Dp?,
    anchorTop: Dp?,
    onBack: (() -> Unit)?,
    onDismiss: () -> Unit,
    visible: Boolean = true,
) {
    var intro by remember { mutableStateOf(session.skipIntro) }
    var outro by remember { mutableStateOf(session.skipOutro) }
    val currentSeconds = (session.position / 1000).toInt()

    PlayerPanel(
        maxPanelHeight = maxPanelHeight,
        anchorTop = anchorTop,
        title = "跳过片头片尾",
        subtitle = "记住后本次播放自动跳过",
        visible = visible,
        onBack = onBack,
        onDismiss = onDismiss,
    ) {
        PanelSection("片头")
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(0, 15, 30, 60, 90).forEach { value ->
                PanelChip(if (value == 0) "无" else "${value}s", intro == value) { intro = value }
            }
            PanelChip("当前 ${currentSeconds}s", selected = false) { intro = currentSeconds }
        }
        PanelSection("片尾")
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(0, 15, 30, 60, 90).forEach { value ->
                PanelChip(if (value == 0) "无" else "${value}s", outro == value) { outro = value }
            }
        }
        PanelSpacer(8)
        PanelRow(title = "保存", detail = "片头 ${intro}s · 片尾 ${outro}s") {
            session.setSkip(intro, outro)
        }
        Text(
            text = "片头到点自动跳转，片尾进区间自动停住",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp, top = 4.dp),
        )
    }
}
