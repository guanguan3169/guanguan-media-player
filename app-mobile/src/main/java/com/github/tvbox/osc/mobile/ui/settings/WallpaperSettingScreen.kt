package com.github.tvbox.osc.mobile.ui.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Gradient
import androidx.compose.material.icons.rounded.ImageNotSupported
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperPresets
import com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperStore
import com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperType
import java.io.File
import kotlinx.coroutines.launch

/**
 * 壁纸设置页（personal.49 简化）：只留启用开关、壁纸来源（本地图片/网络图片/渐变色点选）、
 * 效果两滑杆（不透明度、模糊）。壁纸库、预设壁纸、沉浸式详情、深色遮罩、说明段已去掉。
 */
@Composable
fun WallpaperSettingScreen(
    onBack: () -> Unit,
    onOpenLibrary: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by WallpaperStore.state.collectAsStateWithLifecycle()
    var urlInput by remember(state.networkUrl) { mutableStateOf(state.networkUrl) }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = WallpaperStore.setLocalImage(context, uri)
                Toast.makeText(context, if (ok) "已设置壁纸" else "选择图片失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    SettingsPage(title = "壁纸背景", onBack = onBack) {
        SettingsGroup {
            SettingsSwitchRow(
                title = "启用壁纸背景",
                icon = Icons.Rounded.Wallpaper,
                iconColor = SettingsTint.Indigo,
                checked = state.enabled,
                onCheckedChange = { WallpaperStore.setEnabled(it) },
                divider = false,
            )
        }

        if (state.enabled) {
            SettingsGroup("壁纸来源") {
                SettingsBlock(divider = false) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WallpaperType.entries.forEach { type ->
                            TypeChip(
                                type = type,
                                selected = state.type == type,
                                modifier = Modifier.weight(1f),
                                onClick = { WallpaperStore.setType(type) },
                            )
                        }
                    }
                }
            }

            when (state.type) {
                WallpaperType.LOCAL -> SettingsGroup("本地图片") {
                    if (state.localPath.isNotEmpty()) {
                        CurrentImageRow(
                            model = File(state.localPath).takeIf { it.exists() },
                            title = state.localPath.substringAfterLast('/'),
                            subtitle = "本地文件",
                            onClear = { WallpaperStore.resetLocalPath() },
                        )
                    }
                    SettingsBlock(divider = false) {
                        SettingsSecondaryButton(
                            text = if (state.localPath.isEmpty()) "选择图片" else "更换图片",
                            icon = Icons.Rounded.AddPhotoAlternate,
                            onClick = { pickImage.launch("image/*") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                WallpaperType.NETWORK -> SettingsGroup("网络图片") {
                    if (state.cachedNetworkPath.isNotEmpty() && File(state.cachedNetworkPath).exists()) {
                        CurrentImageRow(
                            model = File(state.cachedNetworkPath),
                            title = "已缓存",
                            subtitle = state.networkUrl,
                            onClear = {
                                urlInput = ""
                                WallpaperStore.resetNetworkUrl()
                            },
                        )
                    }
                    SettingsBlock(title = "图片地址", divider = false) {
                        SettingsTextField(
                            value = urlInput,
                            onValueChange = { urlInput = it },
                            placeholder = "输入图片 URL",
                            leadingIcon = { Icon(Icons.Rounded.Link, null, modifier = Modifier.size(18.dp)) },
                            trailingIcon = {
                                if (state.isDownloading) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                } else {
                                    IconButton(onClick = {
                                        val url = urlInput.trim()
                                        if (url.isNotEmpty()) {
                                            scope.launch {
                                                WallpaperStore.setNetworkUrl(context, url)
                                                Toast.makeText(context, "已设置壁纸", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }) {
                                        Icon(Icons.Rounded.Check, "应用", modifier = Modifier.size(20.dp))
                                    }
                                }
                            },
                        )
                    }
                }

                WallpaperType.GRADIENT -> SettingsGroup("渐变色") {
                    SettingsBlock(divider = false) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            WallpaperPresets.gradients.forEach { preset ->
                                val selected = state.gradientColors == preset.colors
                                Box(
                                    Modifier
                                        .width(80.dp)
                                        .height(60.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            Brush.linearGradient(
                                                0f to preset.colors[0],
                                                0.5f to preset.colors[1],
                                                1f to preset.colors[2],
                                            ),
                                        )
                                        .then(
                                            if (selected) {
                                                Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp))
                                            } else {
                                                Modifier
                                            },
                                        )
                                        .clickable {
                                            WallpaperStore.setGradientColors(preset.colors)
                                            Toast.makeText(context, "已选择: ${preset.name}", Toast.LENGTH_SHORT).show()
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        preset.name,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            SettingsGroup("效果") {
                SettingsBlock(divider = false) {
                    SettingsSlider(
                        title = "壁纸不透明度",
                        valueLabel = "${(state.opacity * 100).toInt()}%",
                        value = state.opacity,
                        range = 0.1f..1.0f,
                        steps = 8,
                        onValueChange = { WallpaperStore.setOpacity(it) },
                    )
                    SettingsSlider(
                        title = "模糊程度",
                        valueLabel = state.blur.toInt().toString(),
                        value = state.blur,
                        range = 0f..30f,
                        steps = 29,
                        onValueChange = { WallpaperStore.setBlur(it) },
                    )
                }
            }
        }
    }
}

/** 当前图片：缩略图 + 名称 + 清除 */
@Composable
private fun CurrentImageRow(model: File?, title: String, subtitle: String, onClear: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(scheme.onSurface.copy(alpha = 0.06f)),
                contentAlignment = Alignment.Center,
            ) {
                if (model != null) {
                    AsyncImage(
                        model = model,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(Icons.Rounded.ImageNotSupported, null, tint = scheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 14.sp, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, fontSize = 12.sp, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onClear) {
                Icon(Icons.Rounded.Close, "清除", modifier = Modifier.size(18.dp), tint = scheme.onSurfaceVariant)
            }
        }
        SettingsDivider()
    }
}

@Composable
private fun TypeChip(
    type: WallpaperType,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = settingsAccent()
    val icon = when (type) {
        WallpaperType.LOCAL -> Icons.Rounded.Folder
        WallpaperType.NETWORK -> Icons.Rounded.Cloud
        WallpaperType.GRADIENT -> Icons.Rounded.Gradient
    }
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.14f) else settingsIdleFill())
            .border(if (selected) 1.5.dp else 1.dp, if (selected) accent else settingsBorder(), shape)
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = if (selected) accent else scheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(4.dp))
        Text(
            type.label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) accent else scheme.onSurfaceVariant,
        )
    }
}
