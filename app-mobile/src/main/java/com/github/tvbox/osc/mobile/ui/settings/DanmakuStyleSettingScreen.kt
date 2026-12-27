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
import com.github.tvbox.osc.mobile.ui.danmaku.DanmakuStyleEditor
import com.github.tvbox.osc.mobile.ui.danmaku.rememberDanmakuStyleState
import com.orhanobut.hawk.Hawk

/** 设置 → 弹幕外观：配色、色池、渐变、字体；下方弹幕来源三项（personal.34 简化） */
@Composable
fun DanmakuStyleSettingScreen(onBack: () -> Unit) {
    val state = rememberDanmakuStyleState()
    SettingsPage(
        title = "弹幕外观",
        onBack = onBack,
        intro = "配色、色池、渐变、字体和描边；正在播放的弹幕下次重绘时生效，播放器弹幕面板里也能改。",
        actions = { SettingsTopAction("恢复默认", onClick = { state.reset() }) },
    ) {
        SettingsGroup {
            SettingsBlock(divider = false) {
                DanmakuStyleEditor(state, showReset = false)
            }
        }
        DanmakuSourceGroup()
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
            value = customApi.ifBlank { "内置接口" },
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
                        placeholder = "https://…（留空用内置接口）",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "填弹幕服务的根地址即可。保存后自动匹配优先用它，留空恢复内置接口。",
                        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val clean = text.trim().trimEnd('/')
                    if (clean.isNotEmpty() && !clean.startsWith("http://") && !clean.startsWith("https://")) {
                        Toast.makeText(context, "弹幕 API 地址要以 http:// 或 https:// 开头", Toast.LENGTH_SHORT).show()
                        return@TextButton
                    }
                    customApi = clean
                    DanmakuApi.setCustomApi(clean)
                    // 手动搜弹幕的源列表同步成这一条，留空则回内置
                    if (clean.isEmpty()) {
                        LogvarSources.save(emptyList())
                    } else {
                        LogvarSources.normalizeUrl(clean)?.let { normalized ->
                            LogvarSources.save(listOf(LogvarSource("custom", "自定义接口", normalized)))
                        }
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
