package com.github.tvbox.osc.mobile.plugins

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.github.tvbox.osc.mobile.ui.theme.themedShape

/*
 * Shared visual language for the host-owned plugin manager, plugin market and update notices.
 * Mirrors Koreplay's SettingsKit + BackupHeroCard aesthetic:
 * - Borderless pure-white surfaceContainer cards floating on the cool canvas
 * - Vibrant solid squircle icon tiles with crisp white glyphs
 * - Luminous top-right radial ambient glow on hero cards and modals
 * - Soft tinted secondary fills instead of heavy gray outlines
 */

@Composable
@ReadOnlyComposable
internal fun pluginUiDark(): Boolean = MaterialTheme.colorScheme.background.luminance() < 0.4f

/** 弹窗与悬浮提醒卡片兜底实底色：即使调用方处于壁纸透明主题下，仍保持完全不透明可读。 */
@Composable
@ReadOnlyComposable
internal fun opaquePluginSurface(): Color {
    val surface = MaterialTheme.colorScheme.surfaceContainer
    return if (surface.alpha >= 0.99f) surface else surface.copy(alpha = 1f)
}

/** Koreplay SettingsTint-aligned palette so plugin tiles feel native to Settings. */
internal fun pluginAccent(id: String, kind: String = "plugin"): Color = when {
    kind == "host" || id == "host" -> Color(0xFF3B82F6)
    id == "ui" -> Color(0xFF8B5CF6)
    id in setOf("media3", "ijk") -> Color(0xFF14B8A6)
    id in setOf("node", "nodeprojects") -> Color(0xFF22C55E)
    id in setOf("java", "python", "quickjs") -> Color(0xFFF97316)
    id in setOf("webpages", "web", "webview") -> Color(0xFF06B6D4)
    id == "ssh" -> Color(0xFF64748B)
    id == "zhuiju" -> Color(0xFFEC4899)
    id == "demo" -> Color(0xFFF59E0B)
    else -> Color(0xFF6366F1)
}

internal fun pluginIcon(id: String, kind: String = "plugin"): ImageVector = when {
    kind == "host" || id == "host" -> Icons.Rounded.InstallMobile
    id == "ui" -> Icons.Rounded.Dashboard
    id == "java" -> Icons.Rounded.Coffee
    id == "python" -> Icons.Rounded.Terminal
    id == "node" -> Icons.Rounded.Dns
    id == "quickjs" -> Icons.Rounded.Javascript
    id == "media3" -> Icons.Rounded.PlayCircle
    id == "ijk" -> Icons.Rounded.Slideshow
    id in setOf("webpages", "web", "webview") -> Icons.Rounded.Language
    id == "ssh" -> Icons.Rounded.Terminal
    id == "nodeprojects" -> Icons.Rounded.FolderOpen
    id == "demo" -> Icons.Rounded.Calculate
    id == "zhuiju" -> Icons.Rounded.CalendarMonth
    else -> Icons.Rounded.Extension
}

/** Luminous top-right radial + vertical brand glow (mirrors BackupHeroCard). */
internal fun Modifier.pluginAmbientGlow(accent: Color, strength: Float = 0.14f): Modifier = drawBehind {
    drawRect(
        Brush.verticalGradient(
            listOf(accent.copy(alpha = strength * 0.85f), Color.Transparent),
            startY = 0f,
            endY = size.height * 0.65f,
        ),
    )
    drawRect(
        Brush.radialGradient(
            listOf(accent.copy(alpha = strength * 1.15f), Color.Transparent),
            center = Offset(size.width, 0f),
            radius = size.width * 0.95f,
        ),
    )
}

/** Vibrant solid squircle icon tile with crisp white icon (matches SettingsIconTile). */
@Composable
internal fun PluginGlyph(icon: ImageVector, accent: Color, modifier: Modifier = Modifier, size: Dp = 42.dp, radius: Dp = 12.dp) {
    val top = lerp(accent, Color.White, 0.14f)
    val bottom = lerp(accent, Color.Black, 0.08f)
    Box(
        modifier.size(size).clip(themedShape(radius)).background(Brush.linearGradient(listOf(top, bottom))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(size * 0.54f), tint = Color.White)
    }
}

/** Borderless pure-white grouped surface (matches SettingsSurface on solid canvas). */
@Composable
internal fun PluginCard(
    modifier: Modifier = Modifier,
    radius: Dp = 18.dp,
    color: Color = MaterialTheme.colorScheme.surfaceContainer,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val border = if (selected) BorderStroke(1.5.dp, colors.primary) else null
    if (onClick != null) Surface(onClick = onClick, modifier = modifier, shape = themedShape(radius), color = color, border = border) { Column(content = content) }
    else Surface(modifier = modifier, shape = themedShape(radius), color = color, border = border) { Column(content = content) }
}

internal enum class PluginButtonStyle { Primary, Tonal, Soft, Danger, Ghost }

/** Unified sleek pill buttons — soft fill instead of heavy wireframe borders. */
@Composable
internal fun PluginButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: PluginButtonStyle = PluginButtonStyle.Primary,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    height: Dp = 44.dp,
    loading: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val dark = pluginUiDark()
    val (container, content) = when (style) {
        PluginButtonStyle.Primary -> colors.primary to colors.onPrimary
        PluginButtonStyle.Tonal -> colors.primary.copy(alpha = if (dark) 0.22f else 0.11f) to colors.primary
        PluginButtonStyle.Soft -> colors.onSurface.copy(alpha = if (dark) 0.10f else 0.06f) to colors.onSurface
        PluginButtonStyle.Danger -> colors.error to colors.onError
        PluginButtonStyle.Ghost -> Color.Transparent to colors.primary
    }
    val shape = themedShape(height / 2)
    val disabledContainer = if (container == Color.Transparent) Color.Transparent else colors.onSurface.copy(alpha = 0.06f)
    Surface(
        onClick = onClick,
        enabled = enabled && !loading,
        shape = shape,
        color = if (enabled) container else disabledContainer,
        contentColor = if (enabled) content else colors.onSurface.copy(alpha = 0.36f),
        modifier = modifier.heightIn(min = height),
    ) {
        Row(
            Modifier.padding(horizontal = if (height < 40.dp) 14.dp else 18.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (loading) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = LocalContentColor.current)
            else if (icon != null) Icon(icon, null, Modifier.size(if (height < 40.dp) 16.dp else 18.dp))
            if (loading || icon != null) Spacer(Modifier.width(7.dp))
            Text(
                text,
                fontSize = if (height < 40.dp) 13.sp else 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Frameless toolbar icon action matching SettingsTopBar. */
@Composable
internal fun PluginIconAction(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    badge: Int = 0,
    filled: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Box(modifier.size(42.dp), contentAlignment = Alignment.Center) {
        Surface(
            onClick = onClick,
            enabled = enabled && !loading,
            shape = CircleShape,
            color = if (filled) colors.onSurface.copy(alpha = if (pluginUiDark()) 0.1f else 0.055f) else Color.Transparent,
            modifier = Modifier.size(38.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = colors.primary)
                else Icon(icon, description, Modifier.size(21.dp), tint = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.36f))
            }
        }
        if (badge > 0) PluginBadge(badge, Modifier.align(Alignment.TopEnd))
    }
}

@Composable
internal fun PluginBadge(count: Int, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier.heightIn(min = 18.dp).widthIn(min = 18.dp).clip(CircleShape).background(colors.error)
            .border(2.dp, colors.surfaceContainer, CircleShape).padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(if (count > 99) "99+" else count.toString(), fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold, color = colors.onError)
    }
}

internal enum class PluginTone { Neutral, Accent, Success, Warning, Danger }

@Composable
internal fun toneColor(tone: PluginTone): Color = when (tone) {
    PluginTone.Neutral -> MaterialTheme.colorScheme.onSurfaceVariant
    PluginTone.Accent -> MaterialTheme.colorScheme.primary
    PluginTone.Success -> if (pluginUiDark()) Color(0xFF4ADE80) else Color(0xFF16A34A)
    PluginTone.Warning -> if (pluginUiDark()) Color(0xFFFBBF24) else Color(0xFFD97706)
    PluginTone.Danger -> MaterialTheme.colorScheme.error
}

/** Soft tinted status pill. */
@Composable
internal fun PluginChip(text: String, tone: PluginTone = PluginTone.Neutral, icon: ImageVector? = null, modifier: Modifier = Modifier) {
    val color = toneColor(tone)
    val dark = pluginUiDark()
    val background = if (tone == PluginTone.Neutral) MaterialTheme.colorScheme.onSurface.copy(alpha = if (dark) 0.10f else 0.06f)
        else color.copy(alpha = if (dark) 0.20f else 0.11f)
    Row(
        modifier.clip(CircleShape).background(background).padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(12.dp), tint = color); Spacer(Modifier.width(3.dp)) }
        Text(text, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Borderless selectable pill using brand primary for active state. */
@Composable
internal fun PluginFilterPill(label: String, selected: Boolean, onClick: () -> Unit, count: Int? = null, highlight: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val container by animateColorAsState(if (selected) colors.primary else colors.surfaceContainer, label = "pill")
    val content = if (selected) colors.onPrimary else colors.onSurface
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = container,
        modifier = Modifier.height(34.dp),
    ) {
        Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, color = content)
            if (count != null && (count > 0 || !highlight)) {
                Spacer(Modifier.width(6.dp))
                val badge = when {
                    highlight && count > 0 && !selected -> colors.error
                    selected -> colors.onPrimary.copy(alpha = 0.22f)
                    else -> colors.onSurface.copy(alpha = 0.07f)
                }
                val badgeText = when {
                    highlight && count > 0 && !selected -> colors.onError
                    selected -> colors.onPrimary
                    else -> colors.onSurfaceVariant
                }
                Text(
                    count.toString(),
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = badgeText,
                    modifier = Modifier.clip(CircleShape).background(badge).padding(horizontal = 6.dp, vertical = 1.dp),
                )
            }
        }
    }
}

/** Section header mirroring BackupSyncScreen.SectionHeader. */
@Composable
internal fun PluginSectionTitle(title: String, modifier: Modifier = Modifier, trailing: String? = null) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 22.dp, bottom = 10.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface, maxLines = 1)
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            Text(trailing, fontSize = 12.sp, color = colors.onSurfaceVariant, modifier = Modifier.padding(bottom = 1.dp))
        }
    }
}

/** Live status row with colored indicator dot (mirrors BackupStatusLine). */
@Composable
internal fun PluginStatusLine(
    icon: ImageVector,
    label: String,
    value: String,
    dotColor: Color,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(10.dp))
        Text(label, fontSize = 13.sp, color = colors.onSurface, modifier = Modifier.weight(1f))
        Box(Modifier.size(8.dp).clip(CircleShape).background(dotColor))
        Spacer(Modifier.width(6.dp))
        Text(value, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Borderless soft-filled input with subtle focus ring. */
@Composable
internal fun PluginTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    label: String? = null,
    leading: ImageVector? = null,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    minHeight: Dp = 46.dp,
    surfaceFill: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val dark = pluginUiDark()
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val borderColor by animateColorAsState(if (focused) colors.primary.copy(alpha = 0.75f) else Color.Transparent, label = "fieldBorder")
    val bg = when {
        focused -> colors.surfaceContainer
        surfaceFill -> colors.surfaceContainer
        else -> colors.onSurface.copy(alpha = if (dark) 0.09f else 0.055f)
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        if (label != null) Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface, modifier = Modifier.padding(start = 2.dp))
        Row(
            Modifier.fillMaxWidth().heightIn(min = minHeight).clip(themedShape(14.dp))
                .background(bg)
                .border(1.5.dp, borderColor, themedShape(14.dp))
                .padding(start = if (leading != null) 14.dp else 16.dp, end = if (trailing != null) 4.dp else 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) {
                Icon(leading, null, Modifier.size(19.dp), tint = if (focused) colors.primary else colors.onSurfaceVariant)
                Spacer(Modifier.width(10.dp))
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = enabled,
                singleLine = singleLine,
                maxLines = if (singleLine) 1 else 4,
                interactionSource = interaction,
                cursorBrush = SolidColor(colors.primary),
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp, color = colors.onSurface),
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
                modifier = Modifier.weight(1f).padding(vertical = 12.dp),
                decorationBox = { field ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) Text(placeholder, fontSize = 14.sp, color = colors.outline, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        field()
                    }
                },
            )
            if (trailing != null) trailing()
        }
    }
}

/**
 * Centered ambient-glow card dialog with vibrant squircle emblem, clean body and borderless pill actions.
 */
@Composable
internal fun PluginDialog(
    onDismiss: () -> Unit,
    title: String,
    icon: ImageVector? = null,
    tone: PluginTone = PluginTone.Accent,
    message: String? = null,
    confirmText: String? = null,
    onConfirm: () -> Unit = {},
    confirmEnabled: Boolean = true,
    confirmStyle: PluginButtonStyle = PluginButtonStyle.Primary,
    dismissText: String? = "取消",
    onDismissButton: () -> Unit = onDismiss,
    dismissOnTouchOutside: Boolean = true,
    maxWidth: Dp = 420.dp,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val accent = toneColor(tone)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = dismissOnTouchOutside,
            dismissOnBackPress = dismissOnTouchOutside,
        ),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(20.dp), contentAlignment = Alignment.Center) {
            val compactHeight = maxHeight < 420.dp
            Surface(
                Modifier.widthIn(max = maxWidth).fillMaxWidth(),
                shape = themedShape(26.dp),
                color = opaquePluginSurface(),
                tonalElevation = 0.dp,
                shadowElevation = 16.dp,
            ) {
                Column(
                    Modifier
                        .pluginAmbientGlow(accent, strength = if (pluginUiDark()) 0.12f else 0.10f)
                        .padding(top = if (compactHeight) 18.dp else 24.dp, bottom = 20.dp),
                ) {
                    Column(
                        Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (icon != null && !compactHeight) {
                            PluginGlyph(icon, accent, size = 52.dp, radius = 16.dp)
                            Spacer(Modifier.height(14.dp))
                        }
                        Text(title, fontSize = 18.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, color = colors.onSurface)
                        if (message != null) {
                            Spacer(Modifier.height(8.dp))
                            Text(message, fontSize = 13.sp, lineHeight = 20.sp, textAlign = TextAlign.Center, color = colors.onSurfaceVariant)
                        }
                        if (content != null) {
                            Spacer(Modifier.height(18.dp))
                            Column(Modifier.fillMaxWidth(), content = content)
                        }
                    }
                    if (confirmText != null || dismissText != null) {
                        Spacer(Modifier.height(20.dp))
                        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (dismissText != null) PluginButton(dismissText, onDismissButton, Modifier.weight(1f), style = PluginButtonStyle.Soft, height = 44.dp)
                            if (confirmText != null) PluginButton(confirmText, onConfirm, Modifier.weight(1f), style = confirmStyle, enabled = confirmEnabled, height = 44.dp)
                        }
                    }
                }
            }
        }
    }
}

/** Inline soft-tinted message banner. */
@Composable
internal fun PluginBanner(
    message: String,
    modifier: Modifier = Modifier,
    tone: PluginTone = PluginTone.Accent,
    icon: ImageVector = Icons.Rounded.Info,
    title: String? = null,
    actionText: String? = null,
    onAction: () -> Unit = {},
    onDismiss: (() -> Unit)? = null,
) {
    val accent = toneColor(tone)
    val dark = pluginUiDark()
    Row(
        modifier.fillMaxWidth().clip(themedShape(16.dp)).background(accent.copy(alpha = if (dark) 0.16f else 0.09f))
            .padding(start = 14.dp, end = if (onDismiss != null) 4.dp else 14.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PluginGlyph(icon, accent, size = 30.dp, radius = 9.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp).heightIn(max = 110.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (title != null) Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            Text(message, fontSize = 13.sp, lineHeight = 19.sp, color = if (title != null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
        }
        if (actionText != null) PluginButton(actionText, onAction, height = 32.dp, style = if (tone == PluginTone.Danger) PluginButtonStyle.Danger else PluginButtonStyle.Primary)
        if (onDismiss != null) IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Rounded.Close, "关闭提示", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Borderless download / install progress card. */
@Composable
internal fun PluginTransferCard(
    title: String,
    subtitle: String?,
    fraction: Float?,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Rounded.Downloading,
    onCancel: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    PluginCard(modifier.fillMaxWidth(), radius = 18.dp) {
        Column(Modifier.padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PluginGlyph(icon, colors.primary, size = 36.dp, radius = 11.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (subtitle != null) Text(subtitle, fontSize = 12.sp, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (fraction != null) Text("${(fraction * 100).toInt()}%", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = colors.primary, modifier = Modifier.padding(end = 6.dp))
                if (onCancel != null) PluginButton("取消", onCancel, height = 34.dp, style = PluginButtonStyle.Soft)
            }
            val track = colors.primary.copy(alpha = 0.12f)
            if (fraction == null) LinearProgressIndicator(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape), trackColor = track, gapSize = 0.dp)
            else LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape), trackColor = track, gapSize = 0.dp, drawStopIndicator = {})
        }
    }
}

/** Soft-filled selectable option row (border only when selected). */
@Composable
internal fun PluginOptionRow(title: String, subtitle: String?, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val dark = pluginUiDark()
    Surface(
        onClick = onClick,
        shape = themedShape(14.dp),
        color = if (selected) colors.primary.copy(alpha = if (dark) 0.18f else 0.08f) else colors.onSurface.copy(alpha = if (dark) 0.08f else 0.045f),
        border = if (selected) BorderStroke(1.5.dp, colors.primary) else null,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(20.dp), tint = if (selected) colors.primary else colors.onSurfaceVariant)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) Text(subtitle, fontSize = 11.sp, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(
                Modifier.size(20.dp).clip(CircleShape).border(if (selected) 6.dp else 1.5.dp, if (selected) colors.primary else colors.outline, CircleShape),
            )
        }
    }
}

/** Borderless quick-action tile with vibrant solid squircle icon. */
@Composable
internal fun PluginActionTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    badge: Int = 0,
    vertical: Boolean = true,
    showChevron: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    PluginCard(modifier, radius = 16.dp, onClick = if (enabled) onClick else null) {
        if (vertical) Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box {
                PluginGlyph(icon, accent, size = 38.dp, radius = 11.dp)
                if (badge > 0) PluginBadge(badge, Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-6).dp))
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (enabled) colors.onSurface else colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, fontSize = 11.sp, lineHeight = 15.sp, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else Row(Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                PluginGlyph(icon, accent, size = 38.dp, radius = 11.dp)
                if (badge > 0) PluginBadge(badge, Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-6).dp))
            }
            Column(Modifier.weight(1f).padding(start = 11.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, fontSize = 11.sp, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (showChevron) Icon(Icons.Rounded.ChevronRight, null, Modifier.size(19.dp), tint = colors.outline)
        }
    }
}

/** Frameless 56dp top bar matching Koreplay's SettingsTopBar. */
@Composable
internal fun PluginPageHeader(
    title: String,
    subtitle: String?,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    onSubtitleClick: (() -> Unit)? = null,
    middle: (@Composable RowScope.() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().height(if (compact) 56.dp else 60.dp).padding(start = if (onBack != null) 4.dp else 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = colors.onSurface)
            }
        }
        Column(
            (if (middle != null) Modifier.widthIn(max = 210.dp) else Modifier.weight(1f)).padding(start = 4.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(title, fontSize = 18.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface, maxLines = 1)
            if (subtitle != null) {
                val clickable = if (onSubtitleClick != null) Modifier.clip(themedShape(6.dp)).clickable(onClick = onSubtitleClick) else Modifier
                Row(clickable, verticalAlignment = Alignment.CenterVertically) {
                    Text(subtitle, fontSize = 11.sp, lineHeight = 14.sp, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (onSubtitleClick != null) Icon(Icons.Rounded.ExpandMore, null, Modifier.padding(start = 2.dp).size(13.dp), tint = colors.onSurfaceVariant)
                }
            }
        }
        if (middle != null) middle()
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

@Composable
internal fun PluginEmptyState(icon: ImageVector, title: String, message: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        PluginGlyph(icon, colors.primary, size = 56.dp, radius = 18.dp)
        Spacer(Modifier.height(16.dp))
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(message, fontSize = 13.sp, lineHeight = 19.sp, color = colors.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 340.dp))
        if (action != null) { Spacer(Modifier.height(18.dp)); action() }
    }
}
