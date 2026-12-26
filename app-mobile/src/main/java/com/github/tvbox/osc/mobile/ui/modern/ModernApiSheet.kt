package com.github.tvbox.osc.mobile.ui.modern

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.data.ApiLine
import com.github.tvbox.osc.mobile.data.LocalScriptSourceStore

/** 切换接口：三分类 tab（常规接口源/扫描文件夹/单文件导入），当前接口打勾且其分类默认选中并标记 */
@Composable
fun ModernApiSheet(
    lines: List<ApiLine>,
    activeUrl: String,
    onDismiss: () -> Unit,
    onManage: () -> Unit,
    onSwitch: (ApiLine) -> Unit,
) {
    val visible = remember(lines) { lines.filter { !LocalScriptSourceStore.isAggregate(it.url) } }
    val activeCategory = visible.firstOrNull { it.url == activeUrl }?.category ?: 0
    var tab by remember(activeUrl) { mutableIntStateOf(activeCategory) }
    ModernSheet(
        onDismiss = onDismiss,
        title = "切换接口",
        subtitle = null,
        actions = { ModernIconButton(ModernIcons.Gear, "接口管理", onClick = onManage, size = 30.dp, iconSize = 16.dp) },
    ) {
        val palette = modernPalette()
        if (visible.isEmpty()) {
            Box(Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 36.dp)) {
                ModernEmpty(
                    icon = ModernIcons.Tv,
                    title = "暂无接口配置",
                    message = "添加一个 TVBox 接口地址后即可在这里切换",
                    actions = { ModernButton("添加接口", onClick = onManage, icon = ModernIcons.Plus) },
                )
            }
            return@ModernSheet
        }
        // 三分类 tab：占原来「共 N 个」副标题的位置
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(palette.fillStrong)
                .padding(4.dp),
        ) {
            listOf("常规接口源", "扫描文件夹", "单文件导入").forEachIndexed { index, label ->
                val selected = tab == index
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(9.dp))
                        .background(if (selected) palette.accentSoft else Color.Transparent)
                        .clickable { tab = index }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            label, fontSize = 14.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) palette.accent else palette.secondary,
                        )
                        if (index == activeCategory && visible.any { it.url == activeUrl }) {
                            Spacer(Modifier.width(5.dp))
                            Box(
                                Modifier.size(6.dp).clip(CircleShape)
                                    .background(palette.accent),
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        val tabLines = visible.filter { it.category == tab }
        if (tabLines.isEmpty()) {
            Box(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 36.dp)) {
                ModernEmpty(
                    icon = ModernIcons.Tv,
                    title = when (tab) {
                        1 -> "暂无扫描接口"
                        2 -> "暂无单文件接口"
                        else -> "暂无常规接口"
                    },
                    message = "到接口配置里添加后即可在这里切换",
                    actions = { ModernButton("接口管理", onClick = onManage, icon = ModernIcons.Plus) },
                )
            }
            return@ModernSheet
        }
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp)
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
        ) {
            ModernGroup(background = palette.fill) {
                tabLines.forEachIndexed { index, line ->
                    val selected = line.url == activeUrl
                    ModernCell(
                        title = line.name,
                        subtitle = if (line.category > 0) line.displayUrl else hostOf(line.url),
                        icon = ModernIcons.Tv,
                        iconTile = if (selected) palette.accent else ModernTileColors.Gray,
                        checked = selected,
                        titleColor = if (selected) palette.accent else null,
                        divider = index != tabLines.lastIndex,
                        onClick = { onSwitch(line) },
                    )
                }
            }
        }
    }
}

private fun hostOf(url: String): String =
    runCatching { android.net.Uri.parse(url).host }.getOrNull()?.takeIf { it.isNotBlank() } ?: url.take(48)
