package com.github.tvbox.osc.mobile.ui.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LinearScale
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoSettings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.modern.Hairline
import com.github.tvbox.osc.mobile.ui.modern.ModernCell
import com.github.tvbox.osc.mobile.ui.modern.ModernGroup
import com.github.tvbox.osc.mobile.ui.modern.ModernTileColors as T
import com.github.tvbox.osc.mobile.ui.modern.modernClick
import com.github.tvbox.osc.mobile.ui.modern.modernPalette

/**
 * 「更多设置」现代版：顶部四枚快捷开关方块（控制中心式），下面按 播放 / 弹幕 / 屏显 / 音视频 / 信息 分组。
 * 每一项的动作与经典版一一对应（同样的下钻页、同样的 dismiss + 打开其它面板）。
 */
@Composable
internal fun ModernSettingsRoot(
    session: PlayerSession,
    onOpen: (PlayerSheet) -> Unit,
    onDismiss: () -> Unit,
    maxPanelHeight: Dp?,
    anchorTop: Dp?,
    visible: Boolean,
    go: (SettingsPage) -> Unit,
) {
    val palette = modernPalette()
    val card = palette.fill
    fun openAfterDismiss(sheet: PlayerSheet) {
        onDismiss()
        onOpen(sheet)
    }
    PlayerPanel(
        title = "更多设置",
        subtitle = "播放、画面与高级选项",
        maxPanelHeight = maxPanelHeight,
        anchorTop = anchorTop,
        visible = visible,
        onDismiss = onDismiss,
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (session.canMirror) QuickTile("左右翻转", Icons.Rounded.Flip, session.mirrored, Modifier.weight(1f)) { session.toggleMirror() }
            if (session.canMirror) QuickTile("上下翻转", Icons.Rounded.SwapVert, session.flipY, Modifier.weight(1f)) { session.toggleFlipY() }
            QuickTile("听视频", Icons.Rounded.Headphones, session.audioOnly, Modifier.weight(1f)) { session.toggleAudioOnly() }
            QuickTile("后台播放", Icons.Rounded.PlayCircle, session.backgroundPlayback, Modifier.weight(1f)) { session.toggleBackgroundPlayback() }
        }

        ModernGroup(title = "播放", background = card, titleInset = 0.dp, modifier = Modifier.padding(top = 14.dp)) {
            ModernCell("定时关闭", { go(SettingsPage.Sleep) }, icon = Icons.Rounded.HourglassTop, iconTile = T.Orange, value = if (session.sleepMinutes > 0) "${session.sleepMinutes} 分钟" else "未开启", chevron = true)
            ModernCell("播放顺序", { go(SettingsPage.Repeat) }, icon = Icons.Rounded.Repeat, iconTile = T.Blue, value = session.repeat.label, chevron = true)
            ModernCell("跳过片头片尾", { go(SettingsPage.Skip) }, icon = Icons.Rounded.SkipNext, iconTile = T.Green, value = skipLabel(session), chevron = true)
            ModernCell("长按倍速", { go(SettingsPage.LongPressSpeed) }, icon = Icons.Rounded.Speed, iconTile = T.Pink, value = "${session.longPressSpeed}x", chevron = true)
            ModernCell("播放内核", { go(SettingsPage.Engine) }, icon = Icons.Rounded.SmartDisplay, iconTile = T.Indigo, value = when (session.engine) { 1 -> "IJK"; 3 -> "MPV"; else -> "EXO" }, chevron = true)
            ModernCell("控件样式", { go(SettingsPage.Style) }, icon = Icons.Rounded.Palette, iconTile = T.Purple, value = if (PlaybackPrefs.cinema) "影院" else "经典", chevron = true, divider = false)
        }

        ModernGroup(title = "弹幕", background = card, titleInset = 0.dp, modifier = Modifier.padding(top = 14.dp)) {
            ModernCell("弹幕加载", { openAfterDismiss(PlayerSheet.DanmakuSearch) }, icon = Icons.Rounded.CloudDownload, iconTile = T.Teal, chevron = true)
            ModernCell("弹幕设置", { openAfterDismiss(PlayerSheet.DanmakuSettings) }, icon = Icons.Rounded.Tune, iconTile = T.Blue, chevron = true, divider = false)
        }

        ModernGroup(title = "屏显", background = card, titleInset = 0.dp, modifier = Modifier.padding(top = 14.dp)) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PanelChip("时间", session.osdTime) { session.setOsd(time = !session.osdTime) }
                PanelChip("网速", session.osdSpeed) { session.setOsd(speed = !session.osdSpeed) }
                PanelChip("进度", session.osdProgress) { session.setOsd(progress = !session.osdProgress) }
                PanelChip("标题", session.osdTitle) { session.setOsd(title = !session.osdTitle) }
                // 范围 8-24，以 2 为步长循环
                PanelChip("字号 ${session.osdFontSize}", selected = false) {
                    session.updateOsdFontSize(if (session.osdFontSize >= 24) 8 else session.osdFontSize + 2)
                }
            }
            Hairline(start = 16.dp)
            ModernCell("迷你进度条", { go(SettingsPage.BottomProgress) }, icon = Icons.Rounded.LinearScale, iconTile = T.Gray, value = bottomProgressLabel(session.bottomProgress), chevron = true, divider = false)
        }

        ModernGroup(title = "音视频", background = card, titleInset = 0.dp, modifier = Modifier.padding(top = 14.dp)) {
            if (session.engine == 2) {
                ModernCell("播放与解码", { openAfterDismiss(PlayerSheet.Engine) }, icon = Icons.Rounded.VideoSettings, iconTile = T.Orange, chevron = true)
                if (session.discEditions.isNotEmpty() || session.discChapters.isNotEmpty()) {
                    ModernCell("光盘标题与章节", { openAfterDismiss(PlayerSheet.Disc) }, icon = Icons.Rounded.VideoSettings, iconTile = T.Orange, chevron = true)
                }
            }
            ModernCell("音轨", { openAfterDismiss(PlayerSheet.Audio) }, icon = Icons.Rounded.Audiotrack, iconTile = T.Red, value = "${session.tracks(TrackKind.Audio).size} 条", chevron = true)
            ModernCell("视轨", { openAfterDismiss(PlayerSheet.VideoTrack) }, icon = Icons.Rounded.VideoSettings, iconTile = T.Orange, value = "${session.tracks(TrackKind.Video).size} 条", chevron = true)
            ModernCell("字幕", { openAfterDismiss(PlayerSheet.Subtitle) }, icon = Icons.Rounded.Subtitles, iconTile = T.Green, value = if (session.subtitleOn) "已开启" else "关闭", chevron = true)
            ModernCell("字幕设置", { openAfterDismiss(PlayerSheet.Subtitle) }, icon = Icons.Rounded.TextFields, iconTile = T.Teal, value = "字号、时间轴", chevron = true, divider = false)
        }

        ModernGroup(title = "信息", background = card, titleInset = 0.dp, modifier = Modifier.padding(top = 14.dp)) {
            ModernCell("播放地址", { go(SettingsPage.Url) }, icon = Icons.Rounded.Link, iconTile = T.Blue, chevron = true)
            ModernCell("播放信息", { go(SettingsPage.PlayerInfo) }, icon = Icons.Rounded.Info, iconTile = T.Gray, chevron = true)
            ModernCell(
                "重载视频",
                {
                    session.reload()
                    onDismiss()
                },
                icon = Icons.Rounded.Refresh,
                iconTile = T.Indigo,
                titleColor = palette.accent,
                divider = false,
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}

/** 快捷开关方块：开启时强调色实底白字 */
@Composable
private fun QuickTile(label: String, icon: ImageVector, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val palette = modernPalette()
    val bg by animateColorAsState(if (on) palette.accent else palette.fill, tween(180), label = "quickTile")
    val fg = if (on) palette.onAccent else palette.label
    Column(
        modifier
            .height(76.dp)
            .modernClick(pressed = 0.95f, onClick = onClick)
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .padding(horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(22.dp))
        Text(label, color = fg, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.padding(top = 6.dp))
    }
}

private fun skipLabel(session: PlayerSession): String = when {
    session.skipIntro > 0 && session.skipOutro > 0 -> "${session.skipIntro}s / ${session.skipOutro}s"
    session.skipIntro > 0 -> "${session.skipIntro}s"
    session.skipOutro > 0 -> "${session.skipOutro}s"
    else -> "未设置"
}

private fun bottomProgressLabel(mode: Int): String = when (mode) {
    1 -> "仅全屏时隐藏"
    2 -> "总是隐藏"
    else -> "总是显示"
}
