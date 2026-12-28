package com.github.tvbox.osc.mobile.ui.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/* 关于（SYMPL 1.2 简化）：只留图标、SYMPL、版本号、一句介绍。 */
@Composable
internal fun AboutDialog(
    version: String,
    onOpenLetter: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    SettingsFormDialog(
        icon = Icons.Rounded.Info,
        iconColor = SettingsTint.Blue,
        title = "关于 SYMPL",
        confirmText = "我知道了",
        dismissText = null,
        onConfirm = onDismiss,
        onDismiss = onDismiss,
        header = { AboutHero(version) },
    ) {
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
        Text("SYMPL", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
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
            "简约不简单，简单观影",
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
