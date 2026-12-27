package com.github.tvbox.osc.mobile.ui.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Api
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.github.tvbox.osc.api.DanmakuApi
import com.github.tvbox.osc.player.danmu.DanmuStyle
import com.github.tvbox.osc.util.DanmuHelper
import com.orhanobut.hawk.Hawk

/** 设置 → 弹幕外观：goodboy 式简化（personal.35），下方弹幕来源三项 */
@Composable
fun DanmakuStyleSettingScreen(onBack: () -> Unit) {
    var open by remember { mutableStateOf(DanmuHelper.isOpen()) }
    var random by remember { mutableStateOf(DanmuHelper.useRandomColor()) }
    var gradient by remember { mutableStateOf(DanmuHelper.useGradientColor()) }
    var speed by remember { mutableStateOf(DanmuHelper.getSpeed()) }
    var sizeGear by remember { mutableStateOf((DanmuHelper.getSizeScale() * 10).toInt().coerceIn(6, 20)) }
    var lines by remember { mutableStateOf(DanmuHelper.getMaxLine()) }
    var alphaPct by remember { mutableStateOf((DanmuHelper.getAlpha() * 100).toInt().coerceIn(10, 100)) }
    var stroke by remember { mutableStateOf(DanmuHelper.getStroke()) }
    var pickingSpeed by remember { mutableStateOf(false) }
    val speeds = listOf(0.5f to "很慢", 1.0f to "慢", 1.5f to "适中", 2.0f to "快", 2.5f to "很快")
    SettingsPage(title = "弹幕外观", onBack = onBack) {
        SettingsGroup("弹幕样式") {
            SettingsSwitchRow(title = "弹幕开关", subtitle = "关闭后不加载也不显示任何弹幕",
                icon = Icons.Rounded.Subtitles, iconColor = SettingsTint.Pink, checked = open,
                onCheckedChange = { open = it; DanmuHelper.setOpen(it) })
            SettingsSwitchRow(title = "随机", subtitle = "每条弹幕随机颜色",
                icon = Icons.Rounded.Subtitles, iconColor = SettingsTint.Purple, checked = random,
                onCheckedChange = { random = it; if (it) gradient = false; DanmuHelper.setRandomColor(it) })
            SettingsSwitchRow(title = "渐变彩色", subtitle = "开为渐变彩色，关为白色",
                icon = Icons.Rounded.Subtitles, iconColor = SettingsTint.Orange, checked = gradient,
                onCheckedChange = { gradient = it; if (it) random = false; DanmuHelper.setGradientColor(it) })
            SettingsRow(title = "弹幕速度", icon = Icons.Rounded.Subtitles, iconColor = SettingsTint.Blue,
                value = speeds.minByOrNull { kotlin.math.abs(it.first - speed) }?.second ?: "适中",
                onClick = { pickingSpeed = true })
            SettingsBlock {
                SettingsSlider(title = "弹幕大小", valueLabel = "$sizeGear 档", value = sizeGear.toFloat(),
                    range = 6f..20f, steps = 13,
                    onValueChange = { sizeGear = it.toInt(); DanmuHelper.setSizeScale(sizeGear / 10f) })
                SettingsSlider(title = "弹幕行数", valueLabel = "$lines 行", value = lines.toFloat(),
                    range = 1f..15f, steps = 13,
                    onValueChange = { lines = it.toInt(); DanmuHelper.setMaxLine(lines) })
                SettingsSlider(title = "弹幕透明度", valueLabel = "$alphaPct%", value = alphaPct.toFloat(),
                    range = 10f..100f, steps = 17,
                    onValueChange = { alphaPct = it.toInt(); DanmuHelper.setAlpha(alphaPct / 100f) })
                SettingsSlider(title = "弹幕描边", valueLabel = "$stroke", value = stroke.toFloat(),
                    range = 0f..8f, steps = 7,
                    onValueChange = { stroke = it.toInt(); DanmuHelper.setStroke(stroke) })
            }
        }
        DanmakuSourceGroup()
    }
    if (pickingSpeed) {
        AlertDialog(onDismissRequest = { pickingSpeed = false }, title = { Text("弹幕速度") },
            text = { Column { speeds.forEach { (v, label) ->
                SettingsRadioRow(title = label, selected = kotlin.math.abs(v - speed) < 0.01f,
                    onClick = { speed = v; DanmuHelper.setSpeed(v); pickingSpeed = false })
            } } },
            confirmButton = { TextButton(onClick = { pickingSpeed = false }) { Text("取消") } })
    }
}

/**
 * 弹幕来源三项：内置弹幕（开箱自动匹配）/ 自定义弹幕（自定义 API 与接口自带地址）/
 * 自定义弹幕 API（填地址，留空用内置接口）。旧特效弹幕、壳子弹幕、LogVar 地址列表已去掉。
 */
@Composable
private fun DanmakuSourceGroup() {
    var builtin by remember { mutableStateOf(DanmakuApi.isBuiltinEnabled()) }
    var custom by remember { mutableStateOf(DanmakuApi.isCustomEnabled()) }
    var customApi by remember { mutableStateOf(Hawk.get<String?>("danmu_api", null).orEmpty().trim()) }
    var editingApi by remember { mutableStateOf(false) }
    val context = LocalContext.current

    SettingsGroup("弹幕来源") {
        SettingsSwitchRow(
            title = "内置弹幕",
            subtitle = "内置弹幕接口，播放时自动匹配，不用自己配置",
            icon = Icons.Rounded.Subtitles,
            iconColor = SettingsTint.Purple,
            checked = builtin,
            onCheckedChange = {
                builtin = it
                DanmakuApi.setBuiltinEnabled(it)
            },
        )
        SettingsSwitchRow(
            title = "自定义弹幕",
            subtitle = "使用下方自定义弹幕 API，或接口配置自带的弹幕地址；关掉后只走内置弹幕",
            icon = Icons.Rounded.Subtitles,
            iconColor = SettingsTint.Blue,
            checked = custom,
            onCheckedChange = {
                custom = it
                DanmakuApi.setCustomEnabled(it)
            },
        )
        SettingsRow(
            title = "自定义弹幕 API",
            subtitle = "自定义弹幕搜索接口，留空使用内置接口",
            icon = Icons.Rounded.Api,
            iconColor = SettingsTint.Indigo,
            value = customApi.lines().firstOrNull { it.isNotBlank() }?.let { first -> val n = customApi.lines().count { it.isNotBlank() }; if (n > 1) "$first 等${n}个" else first } ?: "内置接口",
            divider = false,
            onClick = { editingApi = true },
        )
    }

    if (editingApi) {
        var text by remember { mutableStateOf(customApi) }
        AlertDialog(
            onDismissRequest = { editingApi = false },
            title = { Text("自定义弹幕 API") },
            text = {
                Column {
                    SettingsTextField(
                        value = text,
                        onValueChange = { text = it },
                        placeholder = "https://…（可多条，每行一个；留空用内置接口）",
                        singleLine = false,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "填弹幕服务的根地址即可，可多条每行一个。保存后自动开启自定义弹幕并优先用它，留空恢复内置接口。",
                        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val parts = text.split(Regex("[\\s;,]+")).map { it.trim().trimEnd('/') }.filter { it.isNotEmpty() }
                    if (parts.any { !it.startsWith("http://") && !it.startsWith("https://") }) {
                        Toast.makeText(context, "弹幕 API 地址要以 http:// 或 https:// 开头", Toast.LENGTH_SHORT).show()
                        return@TextButton
                    }
                    val normalized = parts.mapNotNull { LogvarSources.normalizeUrl(it) }.distinct()
                    if (parts.isNotEmpty() && normalized.isEmpty()) {
                        Toast.makeText(context, "弹幕 API 地址格式不对", Toast.LENGTH_SHORT).show()
                        return@TextButton
                    }
                    customApi = normalized.joinToString("\n")
                    // 手动搜与自动匹配同步全部自定义地址；填了地址即自动开启自定义开关
                    LogvarSources.save(normalized.mapIndexed { i, url ->
                        LogvarSource(if (i == 0) "custom" else "custom-${i + 1}", "自定义接口${if (i == 0) "" else (i + 1).toString()}", url)
                    })
                    if (normalized.isNotEmpty()) {
                        custom = true
                        DanmakuApi.setCustomEnabled(true)
                    }
                    editingApi = false
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { editingApi = false }) { Text("取消") }
            },
        )
    }
}
