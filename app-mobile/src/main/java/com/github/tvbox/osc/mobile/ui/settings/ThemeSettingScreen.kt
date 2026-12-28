package com.github.tvbox.osc.mobile.ui.settings

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.mobile.ui.component.ColorPickerDialog
import com.github.tvbox.osc.mobile.ui.component.HueStops
import com.github.tvbox.osc.mobile.ui.theme.AccentPresets
import com.github.tvbox.osc.mobile.ui.theme.CornerStyle
import com.github.tvbox.osc.mobile.ui.theme.DarkStyle
import com.github.tvbox.osc.mobile.ui.theme.FontScale
import com.github.tvbox.osc.mobile.ui.theme.LocalThemeConfig
import com.github.tvbox.osc.mobile.ui.theme.ThemeConfig
import com.github.tvbox.osc.mobile.ui.theme.ThemeMode
import com.github.tvbox.osc.mobile.ui.theme.ThemePreset
import com.github.tvbox.osc.mobile.ui.theme.ThemePresets
import com.github.tvbox.osc.mobile.ui.theme.ThemeState
import com.github.tvbox.osc.mobile.ui.theme.UiStyle
import com.github.tvbox.osc.mobile.ui.theme.accentTones
import com.github.tvbox.osc.mobile.ui.theme.themedShape
import com.github.tvbox.osc.mobile.ui.theme.toHexColor

/** 设置页入口副标题：强调色名 · 外观模式 */
fun themeSubtitle(config: ThemeConfig): String {
    val accent = ThemePresets.byId(config.preset)?.label
        ?: AccentPresets.nameOf(config.accent) ?: config.accent.toHexColor()
    val style = if (config.uiStyle == UiStyle.MODERN) " · 现代" else ""
    return "$accent · ${config.mode.label}$style"
}

/**
 * 主题与外观：界面风格 / 外观模式 / 主题预设 / 强调色（色板 + 自定义）/ 字号 / 圆角。
 * 所有改动即时生效，顶部预览卡同步展示。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ThemeSettingScreen(onBack: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val config by ThemeState.config.collectAsStateWithLifecycle()

    var pickerInitial by remember { mutableStateOf<Int?>(null) }
    var showReset by remember { mutableStateOf(false) }

    SettingsPage(
        title = "主题与外观",
        onBack = onBack,
        actions = { SettingsTopAction("恢复默认", onClick = { showReset = true }) },
        // 宽屏：预览固定在左栏，右边改什么左边立刻看到；竖屏仍在最上面
        aside = {
            Spacer(Modifier.height(8.dp))
            ThemePreviewCard()
        },
    ) {

        SettingsGroup(
            "界面风格",
            footer = if (config.uiStyle == UiStyle.MODERN) {
                "现代：首页、搜索、收藏与历史、播放详情页换成新版界面，操作方式不变；播放器、短剧、直播、推荐、TMDB 页面不受影响。"
            } else {
                "经典：原有界面。切换即时生效。"
            },
        ) {
            SettingsBlock(divider = false) {
                SettingsChoices(UiStyle.entries.map { it to it.label }, config.uiStyle, { style ->
                    ThemeState.update { it.copy(uiStyle = style) }
                })
            }
        }

        SettingsGroup("外观模式") {
            SettingsBlock(divider = config.mode != ThemeMode.LIGHT) {
                SettingsChoices(ThemeMode.entries.map { it to it.label }, config.mode, { mode ->
                    ThemeState.update { it.copy(mode = mode) }
                })
            }
            if (config.mode != ThemeMode.LIGHT) {
                SettingsBlock(title = "深色底色", hint = "纯黑更省电，适合 OLED 屏幕", divider = false) {
                    SettingsChoices(DarkStyle.entries.map { it to it.label }, config.darkStyle, { style ->
                        ThemeState.update { it.copy(darkStyle = style) }
                    })
                }
            }
        }

        SettingsGroup("主题预设", footer = "点选直接使用，配色和圆角整套配套") {
            SettingsBlock(divider = false) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ThemePresets.all.chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { preset ->
                                PresetCard(
                                    preset = preset,
                                    selected = config.preset == preset.id,
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        ThemeState.applyPreset(preset)
                                    },
                                )
                            }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }

        SettingsGroup("强调色") {
            SettingsBlock(divider = config.customColors.isNotEmpty()) {
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AccentPresets.all.forEach { preset ->
                        Swatch(
                            color = Color(preset.argb),
                            label = preset.name,
                            selected = config.preset == null && config.accent == preset.argb,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                ThemeState.setAccent(preset.argb)
                            },
                        )
                    }
                    PickerSwatch(onClick = { pickerInitial = config.accent })
                }
            }
            if (config.customColors.isNotEmpty()) {
                SettingsBlock(title = "最近自定义", hint = "长按可移除", divider = false) {
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        config.customColors.forEach { argb ->
                            Swatch(
                                color = Color(argb),
                                label = argb.toHexColor().removePrefix("#"),
                                selected = config.preset == null && config.accent == argb,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    ThemeState.setAccent(argb)
                                },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    ThemeState.update { it.copy(customColors = it.customColors - argb) }
                                },
                            )
                        }
                    }
                }
            }
        }


        SettingsGroup("界面") {
            SettingsBlock(title = "字体大小", hint = "叠加在系统字体大小之上；弹窗内的字号重启后同步") {
                SettingsChoices(FontScale.entries.map { it to it.label }, config.fontScale, { scale ->
                    ThemeState.update { it.copy(fontScale = scale) }
                })
            }
            SettingsBlock(
                title = "卡片圆角",
                hint = if (config.navigation.enabled) "海报与列表卡片；导航圆角已独立设置" else "海报、列表卡片和底部导航栏",
                divider = false,
            ) {
                SettingsChoices(CornerStyle.entries.map { it to it.label }, config.corner, { corner ->
                    ThemeState.update { it.copy(corner = corner, preset = null) }
                })
            }
        }





    }

    pickerInitial?.let { initial ->
        ColorPickerDialog(
            initial = initial,
            title = "自定义强调色",
            onDismiss = { pickerInitial = null },
            onConfirm = { argb ->
                pickerInitial = null
                ThemeState.setAccent(argb, remember = AccentPresets.nameOf(argb) == null)
            },
            preview = { color -> AccentTonePreview(color) },
        )
    }

    if (showReset) {
        com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay {
        val scheme = MaterialTheme.colorScheme
            AlertDialog(
                onDismissRequest = { showReset = false },
                containerColor = scheme.surface,
                title = { Text("恢复默认外观", color = scheme.onSurface) },
                text = { Text("强调色、深浅模式和界面选项都会恢复默认，最近自定义的颜色会保留。", color = scheme.onSurfaceVariant) },
                confirmButton = {
                    TextButton(onClick = {
                        showReset = false
                        ThemeState.reset()
                    }) { Text("恢复", color = scheme.primary) }
                },
                dismissButton = { TextButton(onClick = { showReset = false }) { Text("取消") } },
            )
        }
    }
}

/** 预览卡：海报、标签、按钮、开关、进度条和底栏，所有选项改动在这里即时可见 */
@Composable
private fun ThemePreviewCard() {
    val scheme = MaterialTheme.colorScheme
    val config = LocalThemeConfig.current
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.surfaceContainer)
            .border(1.dp, settingsBorder(), RoundedCornerShape(16.dp))
            .padding(12.dp),
    ) {
        Text("预览", fontSize = 12.sp, color = scheme.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("正在热播", "新番", "纪录片").forEachIndexed { index, name ->
                Column(Modifier.weight(1f)) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(1.15f)
                            .clip(themedShape(8.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(scheme.primaryContainer, scheme.primary.copy(alpha = 0.55f + index * 0.15f)),
                                ),
                            ),
                        contentAlignment = Alignment.BottomEnd,
                    ) {
                        if (index == 0) {
                            Text(
                                "更新至 12 集",
                                fontSize = 10.sp,
                                color = Color.White,
                                modifier = Modifier
                                    .padding(4.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color.Black.copy(alpha = 0.4f))
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(name, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = scheme.onSurface, maxLines = 1)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PreviewChip("全部", selected = true)
            PreviewChip("电影", selected = false)
            PreviewChip("剧集", selected = false)
            Spacer(Modifier.weight(1f))
            Switch(checked = true, onCheckedChange = null)
        }
        Spacer(Modifier.height(8.dp))
        LinearProgressIndicator(progress = { 0.62f }, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = {}) {
                Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("立即播放")
            }
            Spacer(Modifier.width(12.dp))
            // 迷你底栏
            Row(
                Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(themedShape(22.dp))
                    .background(scheme.surfaceVariant)
                    .border(1.dp, scheme.outlineVariant, themedShape(22.dp)),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                listOf(Icons.Rounded.Home to "首页", Icons.Rounded.Favorite to "收藏", Icons.Rounded.Settings to "设置")
                    .forEachIndexed { index, (icon, label) ->
                        val tint = if (index == 0) scheme.primary else scheme.onSurfaceVariant.copy(alpha = 0.6f)
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
                            if (config.navLabels) {
                                Text(label, fontSize = 9.sp, lineHeight = 10.sp, color = tint)
                            }
                        }
                    }
            }
        }
    }
}


/** 主题预设卡：渐变色块 + 名字，选中描边打勾 */
@Composable
private fun PresetCard(preset: ThemePreset, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Brush.linearGradient(listOf(Color(preset.gradStart), Color(preset.gradEnd))))
                .then(if (selected) Modifier.border(2.dp, scheme.onSurface, RoundedCornerShape(10.dp)) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            preset.label,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            color = if (selected) scheme.onSurface else scheme.onSurfaceVariant,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

@Composable
private fun PreviewChip(text: String, selected: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Text(
        text,
        fontSize = 12.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) scheme.primary else scheme.surfaceVariant)
            .padding(horizontal = 12.dp, vertical = 5.dp),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Swatch(
    color: Color,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .width(54.dp)
            .clip(RoundedCornerShape(8.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .then(if (selected) Modifier.border(2.dp, scheme.onSurface, CircleShape) else Modifier)
                .padding(if (selected) 4.dp else 0.dp)
                .clip(CircleShape)
                .background(color),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    Icons.Rounded.Check,
                    null,
                    tint = if (color.luminance() > 0.5f) Color.Black else Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            label,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            color = if (selected) scheme.onSurface else scheme.onSurfaceVariant,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

/** 色盘入口：彩虹环 + 加号 */
@Composable
private fun PickerSwatch(onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .width(54.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Brush.sweepGradient(HueStops)),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(24.dp).clip(CircleShape).background(scheme.surface),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Add, "自定义颜色", tint = scheme.onSurface, modifier = Modifier.size(16.dp))
            }
        }
        Spacer(Modifier.height(4.dp))
        Text("自定义", fontSize = 10.sp, lineHeight = 12.sp, color = scheme.onSurfaceVariant, maxLines = 1)
    }
}

/** 取色时展示这个颜色在浅/深两种底色上实际上屏的样子 */
@Composable
private fun AccentTonePreview(color: Color) {
    val tones = remember(color) { accentTones(color.toArgb()) }
    Spacer(Modifier.height(14.dp))
    Text("实际效果（已按底色自动调整亮度）", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ToneSample("浅色模式", Color.White, tones.light, tones.onLight, Modifier.weight(1f))
        ToneSample("深色模式", Color(0xFF0D0D12), tones.dark, tones.onDark, Modifier.weight(1f))
    }
}

@Composable
private fun ToneSample(label: String, canvas: Color, accent: Color, onAccent: Color, modifier: Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(canvas)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Aa",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = onAccent,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(accent)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = 11.sp, color = accent, maxLines = 1)
    }
}

