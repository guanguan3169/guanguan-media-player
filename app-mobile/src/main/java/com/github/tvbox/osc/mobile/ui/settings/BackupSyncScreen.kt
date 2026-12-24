package com.github.tvbox.osc.mobile.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.mobile.ui.adaptive.horizontalSafePadding
import com.github.tvbox.osc.mobile.ui.adaptive.readableWidth
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * 设置 → 备份与同步（个人版简化）：点进来直接三项——备份到本机文件、从本机文件恢复、
 * WebDAV 备份与同步。原版顶部「数据安全」概览卡与下方操作重复，管管要求去掉。
 */

private val FullTimeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

@Composable
fun BackupSyncScreen(
    onBack: () -> Unit,
    onLocalBackup: () -> Unit,
    onLocalRestore: () -> Unit,
) {
    var showWebDav by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = !showWebDav, onBack = onBack)

    val localBackupAt by BackupSyncStatus.localBackupAt.collectAsStateWithLifecycle()
    val localRestoreAt by BackupSyncStatus.localRestoreAt.collectAsStateWithLifecycle()
    val webDavAddress by BackupSyncStatus.webDavAddress.collectAsStateWithLifecycle()
    val webDavSyncAt by BackupSyncStatus.webDavSyncAt.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().horizontalSafePadding()) {
        SettingsTopBar(title = "备份与同步", onBack = onBack)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .readableWidth()
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
        ) {
            BackupOperationsGroup(localBackupAt, localRestoreAt, webDavAddress, webDavSyncAt, onLocalBackup, onLocalRestore) {
                showWebDav = true
            }
        }
    }

    if (showWebDav) {
        WebDavBackupDialog(onDismiss = { showWebDav = false })
    }
}

@Composable
private fun BackupOperationsGroup(
    localBackupAt: Long?,
    localRestoreAt: Long?,
    webDavAddress: String,
    webDavSyncAt: Long?,
    onBackup: () -> Unit,
    onRestore: () -> Unit,
    onOpenWebDav: () -> Unit,
) {
    val configured = webDavAddress.isNotBlank()
    SettingsSurface {
        SettingsRow(
            icon = Icons.Rounded.Backup,
            iconColor = SettingsTint.Blue,
            title = "备份到本机文件",
            subtitle = localBackupAt?.let { "上次备份于 ${FullTimeFormat.format(Date(it))}" } ?: "选择保存位置，导出当前数据",
            onClick = onBackup,
        )
        SettingsRow(
            icon = Icons.Rounded.Restore,
            iconColor = SettingsTint.Green,
            title = "从本机文件恢复",
            subtitle = localRestoreAt?.let { "上次恢复于 ${FullTimeFormat.format(Date(it))}" } ?: "选择已有备份文件，检查后恢复",
            onClick = onRestore,
        )
        SettingsRow(
            icon = Icons.Rounded.CloudSync,
            iconColor = SettingsTint.Indigo,
            title = "WebDAV 备份与同步",
            subtitle = if (configured) {
                webDavAddress + (webDavSyncAt?.let { " · 上次同步 ${relativeTime(it)}" } ?: "")
            } else {
                "设置连接、手动或自动同步、下载恢复"
            },
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SettingsBadge(if (configured) "已连接" else "未配置", color = if (configured) SettingsTint.Green else SettingsTint.Gray)
                    Spacer(Modifier.width(2.dp))
                    Icon(
                        Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            },
            onClick = onOpenWebDav,
            divider = false,
        )
    }
    SettingsFootnote(
        "备份只保存在本机或你填写的 WebDAV 目录里。本地备份为 .korebackup 文件，恢复前会先显示内容；" +
            "WebDAV 可手动或自动同步，恢复后需重新开启自动备份。",
    )
}

private fun relativeTime(at: Long): String {
    val diff = System.currentTimeMillis() - at
    val minute = 60_000L
    return when {
        diff < minute -> "刚刚"
        diff < 60 * minute -> "${diff / minute} 分钟前"
        diff < 24 * 60 * minute -> "${diff / (60 * minute)} 小时前"
        else -> "${diff / (24 * 60 * minute)} 天前"
    }
}
