package com.github.tvbox.osc.mobile.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.github.tvbox.osc.mobile.data.ApiLine
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay

/*
 * 新增 / 编辑接口弹窗（personal.24 简化）：只留标题 + 本地导入、名称、地址、
 * 使用此接口、取消/添加。本地读取默认关联原文件，不再让用户选；
 * 粘贴靠输入框长按。配色走羊壳主题（MaterialTheme.colorScheme），深浅跟随。
 */
@Composable
fun ApiEditDialog(
    original: ApiLine?,
    isActive: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (name: String, url: String, useThis: Boolean) -> Unit,
) {
    var name by remember(original) { mutableStateOf(original?.name.orEmpty()) }
    var url by remember(original) { mutableStateOf(original?.displayUrl.orEmpty()) }
    var useThis by remember(original) { mutableStateOf(original == null || isActive) }
    var nameError by remember { mutableStateOf<String?>(null) }
    var urlError by remember { mutableStateOf<String?>(null) }
    // 本地导入：默认关联原文件（Mode.LINK），不再暴露读取方式选择
    val localConfig = com.github.tvbox.osc.mobile.ui.local.rememberLocalConfigActions("选择点播配置文件") { api, fileName ->
        url = api
        urlError = null
        if (name.isBlank()) name = fileName
    }

    fun submit() {
        nameError = if (name.isBlank()) "请输入名称" else null
        urlError = if (url.isBlank()) "请输入地址，或点右上角本地导入" else null
        if (nameError == null && urlError == null) {
            onConfirm(name.trim(), url.trim(), useThis)
            localConfig.onSaved(url.trim())
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BaseThemeOverlay {
            val scheme = MaterialTheme.colorScheme
            val cardShape = RoundedCornerShape(24.dp)
            Box(
                Modifier.fillMaxSize().imePadding().padding(horizontal = 20.dp, vertical = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    Modifier
                        .widthIn(max = 520.dp)
                        .fillMaxWidth()
                        .shadow(24.dp, cardShape, ambientColor = Color.Black.copy(alpha = 0.18f), spotColor = Color.Black.copy(alpha = 0.28f))
                        .clip(cardShape)
                        .background(scheme.surface)
                        .border(1.dp, scheme.outlineVariant.copy(alpha = 0.35f), cardShape)
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                ) {
                    // 标题 + 本地导入
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                if (original == null) "添加接口" else "编辑接口",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.onSurface,
                                maxLines = 1,
                            )
                            if (original == null) {
                                Text(
                                    "（支持添加压缩包）",
                                    fontSize = 12.sp,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                        Text(
                            "本地导入",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (localConfig.busy) scheme.onSurfaceVariant.copy(alpha = 0.4f) else scheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = !localConfig.busy, onClick = localConfig.choose)
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    ApiEditField(
                        label = "名称",
                        value = name,
                        onValueChange = { name = it; nameError = null },
                        placeholder = "接口名称",
                        error = nameError,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    )
                    Spacer(Modifier.height(14.dp))
                    ApiEditField(
                        label = "地址",
                        value = url,
                        onValueChange = { url = it; urlError = null },
                        placeholder = "https://…",
                        error = urlError,
                        singleLine = false,
                        maxLines = 3,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    )
                    // 使用此接口（右下勾选）
                    Row(
                        Modifier.fillMaxWidth().padding(top = 6.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { useThis = !useThis }
                                .padding(start = 4.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = useThis,
                                onCheckedChange = { useThis = it },
                                colors = CheckboxDefaults.colors(checkedColor = scheme.primary),
                                modifier = Modifier.size(24.dp),
                            )
                            Spacer(Modifier.size(6.dp))
                            Text("使用此接口", fontSize = 14.sp, color = scheme.onSurface)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    // 取消 / 添加
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(
                            onClick = onDismiss,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(48.dp),
                        ) { Text("取消", fontSize = 15.sp, fontWeight = FontWeight.Medium) }
                        Button(
                            onClick = ::submit,
                            enabled = !localConfig.busy,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(48.dp),
                        ) {
                            Text(
                                if (original == null) "添加" else "保存",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 简化弹窗的输入框：标签在上，浅填充底，聚焦时主题色描边，错误写在框下。 */
@Composable
private fun ApiEditField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    error: String?,
    singleLine: Boolean = true,
    maxLines: Int = 1,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val fieldShape = RoundedCornerShape(12.dp)
    val borderColor = when {
        error != null -> scheme.error
        focused -> scheme.primary
        else -> scheme.outlineVariant.copy(alpha = 0.5f)
    }
    Column(Modifier.fillMaxWidth()) {
        Text(
            label,
            fontSize = 13.sp,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 2.dp, bottom = 6.dp),
        )
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            maxLines = maxLines,
            textStyle = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, color = scheme.onSurface),
            cursorBrush = SolidColor(scheme.primary),
            keyboardOptions = keyboardOptions,
            interactionSource = interaction,
            decorationBox = { inner ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .clip(fieldShape)
                        .background(scheme.onSurface.copy(alpha = 0.05f))
                        .border(if (focused || error != null) 1.5.dp else 1.dp, borderColor, fieldShape)
                        .padding(horizontal = 14.dp, vertical = 13.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty()) {
                        Text(
                            placeholder,
                            fontSize = 15.sp,
                            color = scheme.onSurfaceVariant.copy(alpha = 0.6f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                }
            },
        )
        if (error != null) {
            Text(
                error,
                fontSize = 12.sp,
                color = scheme.error,
                modifier = Modifier.padding(start = 2.dp, top = 6.dp),
            )
        }
    }
}
