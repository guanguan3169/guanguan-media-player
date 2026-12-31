package com.github.tvbox.osc.mobile.ui.settings

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Commit
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.adaptive.horizontalSafePadding
import com.github.tvbox.osc.mobile.ui.adaptive.readableWidth

/** 更新日志：全部 git 提交按日期分组，时间线样式 */
@Composable
fun ChangelogScreen(onBack: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val grouped = ChangelogData.entries.groupBy { it.date }
    SettingsListPage(title = "更新日志", onBack = onBack) {
        LazyColumn(
            Modifier
                .fillMaxSize()
                .horizontalSafePadding()
                .readableWidth()
                .padding(horizontal = 16.dp),
        ) {
            item {
                Column(Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp, bottom = 12.dp)) {
                    Text(
                        "最近更新 ${ChangelogData.entries.firstOrNull()?.date ?: ""} · 共 ${ChangelogData.entries.size} 条",
                        fontSize = 13.sp,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
            grouped.forEach { (date, entries) ->
                item(key = date) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 4.dp, top = 14.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(scheme.primary.copy(alpha = 0.14f))
                                .padding(horizontal = 10.dp, vertical = 3.dp),
                        ) {
                            Text(date, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = scheme.primary)
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "${entries.size} 条",
                            fontSize = 12.sp,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
                items(entries.size, key = { entries[it].hash }) { index ->
                    val entry = entries[index]
                    val last = index == entries.lastIndex
                    Row(Modifier.fillMaxWidth()) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                Modifier
                                    .padding(top = 18.dp)
                                    .size(10.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (last) scheme.primary.copy(alpha = 0.35f) else scheme.primary),
                            )
                            if (!last) {
                                Box(
                                    Modifier
                                        .width(2.dp)
                                        .height(34.dp)
                                        .background(scheme.primary.copy(alpha = 0.18f)),
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(
                            Modifier
                                .weight(1f)
                                .padding(bottom = if (last) 24.dp else 12.dp),
                        ) {
                            Text(
                                entry.message,
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                color = scheme.onSurface,
                            )
                            Spacer(Modifier.height(4.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Rounded.Commit,
                                    contentDescription = null,
                                    tint = scheme.onSurfaceVariant.copy(alpha = 0.6f),
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    entry.hash,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = scheme.onSurfaceVariant.copy(alpha = 0.8f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
