package com.github.tvbox.osc.mobile.ui.settings

import android.widget.Toast
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MarkEmailUnread
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val ProjectUrl = "https://github.com/ingriddaleusag-dotcom/Koreplay"
private const val SiteUrl = "https://ingriddaleusag-dotcom.github.io/Koreplay-site"

/*
 * 关于：应用图标 + 名字 + 版本做头图，下面是一组链接卡片（官网、源码）、开源协议卡片和两条提醒，
 * 和新增接口 / 免责声明同一套弹窗外观。
 */
@Composable
internal fun AboutDialog(
    version: String,
    onOpenLetter: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val openLink: (String) -> Unit = { url ->
        runCatching { uriHandler.openUri(url) }.onFailure {
            Toast.makeText(context, "无法打开链接，请使用浏览器访问项目地址", Toast.LENGTH_SHORT).show()
        }
    }

    SettingsFormDialog(
        icon = Icons.Rounded.Info,
        iconColor = SettingsTint.Blue,
        title = "关于 Koreplay",
        confirmText = "我知道了",
        dismissText = null,
        onConfirm = onDismiss,
        onDismiss = onDismiss,
        header = { AboutHero(version) },
    ) {
        // 链接
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(18.dp)),
        ) {
            AboutLinkRow(Icons.Rounded.Public, SettingsTint.Teal, "官网主页", SiteUrl.removePrefix("https://")) { openLink(SiteUrl) }
            SettingsDivider(start = 60.dp)
            AboutLinkRow(Icons.Rounded.Code, SettingsTint.Indigo, "项目主页", "源码、下载与更新日志") { openLink(ProjectUrl) }
            if (onOpenLetter != null) {
                SettingsDivider(start = 60.dp)
                AboutLinkRow(Icons.Rounded.MarkEmailUnread, SettingsTint.Amber, "千星开源公开信", "重新拆封阅读致同行者的一封信", onOpenLetter)
            }
        }

        // 开源协议
        AboutLicenseCard(
            onLicense = { openLink("$ProjectUrl/blob/main/LICENSE") },
            onNotice = { openLink("$ProjectUrl/blob/main/NOTICE") },
        )

        SettingsFormHint(
            "保留版权与署名，按协议提供完整对应源码、标注修改并履行同许可义务。修改版提供远程网络交互时，须按协议向用户提供源码。请勿抹去作者署名、违规闭源分发或冒充官方。",
            icon = Icons.Rounded.Description,
            tags = listOf("分发须知"),
        )
        SettingsFormHint(
            "本应用不提供影视内容或影视源。请合法使用内容，谨慎添加第三方接口与扩展，保护账号和隐私。软件按现状提供，详细说明见「免责声明」及协议全文。",
            icon = Icons.Rounded.VerifiedUser,
            tags = listOf("使用提醒"),
        )
        SettingsFormHint(
            "追更同步使用 Trakt 的账号与观看记录接口。Koreplay uses Trakt but is not endorsed or certified by Trakt.",
            icon = Icons.Rounded.CloudSync,
            tags = listOf("第三方服务"),
        )
        val crashLog = remember(context) {
            runCatching {
                val f = java.io.File(context.filesDir, "mpv-crash.log")
                if (f.isFile && f.length() > 0) f.readText().takeLast(4096) else null
            }.getOrNull()
        }
        if (crashLog != null) {
            SettingsFormHint(
                "检测到 MPV 崩溃日志，点此复制发给开发者：\n" + crashLog,
                icon = Icons.Rounded.Description,
                tags = listOf("MPV 崩溃日志"),
            )
            Text(
                "复制 MPV 崩溃日志",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().clickable {
                    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("MPV崩溃日志", crashLog))
                    Toast.makeText(context, "崩溃日志已复制", Toast.LENGTH_SHORT).show()
                }.padding(vertical = 6.dp),
            )
        }
        Text(
            "© 2026 劈卡",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        )
    }
}

/** 头图：应用图标、名字、版本胶囊和一句介绍，居中 */
@Composable
private fun AboutHero(version: String) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val icon = remember(context) {
        runCatching {
            val drawable = context.packageManager.getApplicationIcon(context.packageName)
            val bitmap = android.graphics.Bitmap.createBitmap(192, 192, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap)
            drawable.setBounds(0, 0, 192, 192)
            drawable.draw(canvas)
            bitmap.asImageBitmap()
        }.getOrNull()
    }
    Column(Modifier.fillMaxWidth().padding(start = 36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(72.dp)
                .shadow(14.dp, RoundedCornerShape(22.dp), ambientColor = scheme.primary.copy(alpha = 0.25f), spotColor = scheme.primary.copy(alpha = 0.35f))
                .clip(RoundedCornerShape(22.dp))
                .background(scheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            if (icon != null) {
                Image(icon, contentDescription = null, modifier = Modifier.size(72.dp))
            } else {
                Icon(Icons.Rounded.Info, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(34.dp))
            }
        }
        Spacer(Modifier.height(14.dp))
        Text("Koreplay", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
        Spacer(Modifier.height(6.dp))
        Text(
            if (version.isBlank()) "开发版" else "版本 $version",
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.primary,
            modifier = Modifier
                .clip(CircleShape)
                .background(scheme.primary.copy(alpha = 0.10f))
                .padding(horizontal = 10.dp, vertical = 3.dp),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "面向 Android 手机与平板的原生媒体播放器",
            fontSize = 12.5.sp,
            color = scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun AboutLinkRow(icon: ImageVector, color: Color, title: String, detail: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 14.dp, end = 14.dp, top = 13.dp, bottom = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingsIconTile(icon, color, 32.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = scheme.onSurface)
            Spacer(Modifier.height(2.dp))
            Text(detail, fontSize = 12.sp, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "打开$title", tint = scheme.onSurfaceVariant.copy(alpha = 0.55f), modifier = Modifier.size(17.dp))
    }
}

@Composable
private fun AboutLicenseCard(onLicense: () -> Unit, onNotice: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(scheme.onSurface.copy(alpha = 0.035f))
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("开源协议", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface, modifier = Modifier.weight(1f))
            SettingsBadge("AGPL-3.0", color = SettingsTint.Green)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "本项目采用 AGPL-3.0 开源协议。上游代码与第三方组件遵循各自许可，详见「版权与来源声明」。",
            fontSize = 12.5.sp,
            lineHeight = 18.sp,
            color = scheme.onSurfaceVariant,
        )
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsFormChip(Icons.Rounded.Description, "协议全文", onClick = onLicense)
            SettingsFormChip(Icons.Rounded.VerifiedUser, "版权与来源声明", onClick = onNotice)
        }
    }
}
