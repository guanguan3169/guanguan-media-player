package com.github.tvbox.osc.mobile.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Api
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Api
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.github.tvbox.osc.mobile.data.ApiLine
import com.github.tvbox.osc.mobile.data.LocalScriptSourceStore

/** 切换接口弹窗，对应 _ApiConfigSelectorDialog */
@Composable
fun ApiPickerDialog(
    lines: List<ApiLine>,
    activeUrl: String,
    onDismiss: () -> Unit,
    onManage: () -> Unit,
    onSwitch: (ApiLine) -> Unit,
) {
    if (com.github.tvbox.osc.mobile.ui.theme.isModernUi()) {
        com.github.tvbox.osc.mobile.ui.modern.ModernApiSheet(lines, activeUrl, onDismiss, onManage, onSwitch)
        return
    }
    val scheme = MaterialTheme.colorScheme
    val visible = remember(lines) { lines.filter { !LocalScriptSourceStore.isAggregate(it.url) } }
    val activeCategory = visible.firstOrNull { it.url == activeUrl }?.category ?: 0
    var tab by remember(activeUrl) { mutableIntStateOf(activeCategory) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = scheme.surface,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .width(320.dp)
                .heightIn(max = minOf(400.dp, com.github.tvbox.osc.mobile.ui.adaptive.adaptiveSheetHeight(0.7f, 0.8f))),
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.Api,
                        contentDescription = null,
                        tint = scheme.primary,
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "切换接口",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = scheme.onSurface,
                    )
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = onManage) {
                        Icon(
                            Icons.Rounded.Settings,
                            contentDescription = "接口管理",
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                if (visible.isEmpty()) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            Icons.Outlined.Api,
                            contentDescription = null,
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(48.dp),
                        )
                        Spacer(Modifier.height(16.dp))
                        Text(
                            text = "暂无接口配置",
                            fontSize = 16.sp,
                            color = scheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = onManage) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("添加接口")
                        }
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(scheme.surfaceContainer)
                            .padding(4.dp),
                    ) {
                        listOf("常规接口源", "扫描文件夹", "单文件导入").forEachIndexed { index, label ->
                            val selected = tab == index
                            Box(
                                Modifier.weight(1f).clip(RoundedCornerShape(9.dp))
                                    .background(if (selected) scheme.primaryContainer else Color.Transparent)
                                    .clickable { tab = index }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        label, fontSize = 13.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                                    )
                                    if (index == activeCategory && visible.any { it.url == activeUrl }) {
                                        Spacer(Modifier.width(4.dp))
                                        Box(Modifier.size(6.dp).clip(CircleShape).background(scheme.primary))
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    val tabLines = visible.filter { it.category == tab }
                    if (tabLines.isEmpty()) {
                        Text(
                            when (tab) {
                                1 -> "暂无扫描接口"
                                2 -> "暂无单文件接口"
                                else -> "暂无常规接口"
                            },
                            fontSize = 14.sp, color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 24.dp).align(Alignment.CenterHorizontally),
                        )
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        tabLines.forEach { line ->
                            ApiPickerRow(
                                name = line.name,
                                selected = line.url == activeUrl,
                                onClick = { onSwitch(line) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ApiPickerRow(name: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) scheme.primaryContainer.copy(alpha = 0.3f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(if (selected) scheme.primary else scheme.surfaceVariant)
                .border(
                    width = 2.dp,
                    color = if (selected) scheme.primary else scheme.outline,
                    shape = CircleShape,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (selected) {
                Icon(
                    Icons.Rounded.Check,
                    contentDescription = null,
                    tint = scheme.onPrimary,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
        Spacer(Modifier.width(16.dp))
        Text(
            text = name,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) scheme.primary else scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}
