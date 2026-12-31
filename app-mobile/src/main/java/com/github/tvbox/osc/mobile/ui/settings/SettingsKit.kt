package com.github.tvbox.osc.mobile.ui.settings

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.layout.layoutId
import com.github.tvbox.osc.mobile.ui.adaptive.windowLayout
import com.github.tvbox.osc.mobile.ui.adaptive.ReadableWidth
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.adaptive.horizontalSafePadding
import com.github.tvbox.osc.mobile.ui.adaptive.readableWidth
import com.github.tvbox.osc.mobile.ui.theme.LocalThemeConfig
import com.github.tvbox.osc.mobile.ui.wallpaper.LocalWallpaperBaseScheme
import com.github.tvbox.osc.mobile.ui.wallpaper.wallpaperCardBorder
import kotlin.math.roundToInt

/*
 * 设置页统一组件：设置主页和所有二级配置页共用一套视觉。
 * 分组 = 小标题 + 圆角容器 + 缩进分隔线；行 = 彩色图标块 + 标题/说明 + 右侧值/开关/箭头。
 *
 * 壁纸模式下 WallpaperBackground 会把 surface 系全部置透明、文字换成壁纸文字色，
 * 这里的组件都按两种底色设计：容器靠描边分层，强调色用 [settingsAccent]，
 * 未选中的块用半透明的 onSurface 叠色，壁纸上和实底上都看得见。
 */

/** 图标块配色，浅色、深色底上都够亮 */
object SettingsTint {
    val Blue = Color(0xFF3B82F6)
    val Red = Color(0xFFEF4444)
    val Orange = Color(0xFFF97316)
    val Teal = Color(0xFF14B8A6)
    val Green = Color(0xFF22C55E)
    val Pink = Color(0xFFEC4899)
    val Purple = Color(0xFF8B5CF6)
    val Indigo = Color(0xFF6366F1)
    val Amber = Color(0xFFF59E0B)
    val Slate = Color(0xFF64748B)
    val Gray = Color(0xFF8E8E93)
    val Brown = Color(0xFFA16207)
    val Cyan = Color(0xFF06B6D4)
}

/**
 * 当前内容是否直接铺在壁纸上：WallpaperBackground 内容层会提供原主题，
 * BaseThemeOverlay（弹窗、面板）里又清掉，所以弹窗里返回 false
 */
@Composable
fun settingsOnWallpaper(): Boolean = LocalWallpaperBaseScheme.current != null

/** 选中态/文字按钮的强调色：壁纸上强调色可能和壁纸撞色，改用壁纸文字色 */
@Composable
fun settingsAccent(): Color =
    if (settingsOnWallpaper()) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary

/** 壁纸上靠描边分层；实底和弹窗里不描边（与设置主页一致） */
@Composable
internal fun settingsBorder(): Color = if (settingsOnWallpaper()) wallpaperCardBorder() else Color.Transparent

/** 未选中块的底色：实底和壁纸上都是一层淡淡的叠色 */
@Composable
internal fun settingsIdleFill(): Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f)

private val GroupShape = RoundedCornerShape(16.dp)

// ---------------------------------------------------------------- 页面骨架

/** 二级页顶栏：返回 + 标题 + 右侧操作 */
@Composable
fun SettingsTopBar(
    title: String,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(56.dp)
            .padding(start = 4.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = scheme.onSurface)
        }
        Text(
            title,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 4.dp),
        )
        actions()
    }
}

/** 顶栏右侧的文字操作（恢复默认、重置、保存） */
@Composable
fun SettingsTopAction(label: String, onClick: () -> Unit, enabled: Boolean = true, danger: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.settingsSearchAnchor(label)) {
        Text(
            label,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = when {
                !enabled -> scheme.onSurface.copy(alpha = 0.38f)
                danger -> scheme.error
                else -> settingsAccent()
            },
        )
    }
}

/** 顶栏右侧的图标操作 */
@Composable
fun SettingsTopIcon(icon: ImageVector, description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(icon, contentDescription = description, tint = MaterialTheme.colorScheme.onSurface)
    }
}

/** 宽屏设置页的内容最大宽度：两栏各约 560dp */
internal val SettingsWideWidth = 1200.dp

/**
 * 横屏 / 平板上设置页走宽屏版式：窗口够宽（≥840dp）且是横向，或者本身就很宽（≥960dp，大平板竖放）
 */
@Composable
internal fun settingsWide(): Boolean {
    val layout = windowLayout()
    return layout.widthDp >= 840 && (layout.landscape || layout.widthDp >= 960)
}

/**
 * 可滚动的二级配置页：顶栏 + 分组内容。背景由外层宿主提供（主题底色或壁纸），本身透明。
 * [intro] 是顶栏下的一句说明，可空。
 *
 * 宽屏（平板横放、折叠屏展开）有两种真正的横屏版式，竖屏手机上都和原来一样是单列：
 * - 给了 [aside]（预览、概览这类「看效果」的内容）：左栏固定放 aside，右栏是设置项，两边各自滚动，
 *   改参数时预览一直在眼前；
 * - 没给 aside 且 [columns] 为真：分组按原顺序排成左右两栏（先排满左栏再排右栏，两栏高度尽量拉平），
 *   分组标题不会和它的内容拆到两栏，组下的说明也跟着自己的组。
 * 竖屏时 aside 放在内容最上面。
 */
@Composable
fun SettingsPage(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    intro: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    bottomBar: (@Composable () -> Unit)? = null,
    aside: (@Composable ColumnScope.() -> Unit)? = null,
    columns: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val wide = settingsWide()
    val maxWidth = if (wide) SettingsWideWidth else ReadableWidth
    // 有底部按钮时键盘高度由底部栏让出来，内容区再垫一次会把滚动区挤成 0
    val insets = if (bottomBar == null) Modifier.navigationBarsPadding().imePadding() else Modifier
    Column(modifier.fillMaxSize().horizontalSafePadding()) {
        SettingsTopBar(title = title, onBack = onBack, actions = actions)
        when {
            wide && aside != null -> Row(
                Modifier
                    .weight(1f)
                    .readableWidth(maxWidth)
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                Column(
                    Modifier
                        .weight(0.44f)
                        .fillMaxHeight()
                        .then(insets)
                        .verticalScroll(rememberScrollState())
                        .padding(top = 4.dp, bottom = 28.dp),
                    content = aside,
                )
                Column(
                    Modifier
                        .weight(0.56f)
                        .fillMaxHeight()
                        .then(insets)
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 28.dp),
                ) {
                    if (intro != null) SettingsIntro(intro)
                    content()
                }
            }
            wide && columns -> Column(
                Modifier
                    .weight(1f)
                    .then(insets)
                    .verticalScroll(rememberScrollState())
                    .readableWidth(maxWidth)
                    .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
            ) {
                if (intro != null) SettingsIntro(intro)
                val scope = this
                SettingsColumns(gap = 24.dp) { with(scope) { content() } }
            }
            else -> Column(
                Modifier
                    .weight(1f)
                    .then(insets)
                    .verticalScroll(rememberScrollState())
                    .readableWidth(maxWidth)
                    .padding(start = 16.dp, end = 16.dp, bottom = 28.dp),
            ) {
                if (intro != null) SettingsIntro(intro)
                if (aside != null) aside()
                content()
            }
        }
        if (bottomBar != null) {
            Box(
                Modifier
                    .navigationBarsPadding()
                    .imePadding()
                    .readableWidth(if (wide) 720.dp else ReadableWidth)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) { bottomBar() }
        }
    }
}

/** 两栏排布里「要和下一块待在同一栏」（分组标题、页说明）/「要和上一块待在同一栏」（组下说明） */
private object KeepWithNext
private object KeepWithPrevious

/**
 * 按原顺序把子块分成左右两栏：先排左栏再排右栏，挑一个分界让两栏高度最接近；
 * 分界不会落在「标题 | 它的内容」或「内容 | 它的说明」之间。不量固有尺寸，子块里放什么布局都行。
 */
@Composable
private fun SettingsColumns(gap: androidx.compose.ui.unit.Dp, content: @Composable () -> Unit) {
    androidx.compose.ui.layout.Layout(content) { measurables, constraints ->
        val gapPx = gap.roundToPx()
        val width = constraints.maxWidth
        val columnWidth = ((width - gapPx) / 2).coerceAtLeast(0)
        val child = androidx.compose.ui.unit.Constraints(minWidth = columnWidth, maxWidth = columnWidth)
        val placeables = measurables.map { it.measure(child) }
        val kinds = measurables.map { it.layoutId }
        val heights = placeables.map { it.height }
        val total = heights.sum()
        var split = placeables.size
        var best = Int.MAX_VALUE
        var prefix = 0
        for (k in 0..placeables.size) {
            if (k > 0) prefix += heights[k - 1]
            val allowed = k == 0 || k == placeables.size ||
                (kinds[k - 1] !== KeepWithNext && kinds[k] !== KeepWithPrevious)
            if (!allowed) continue
            val score = maxOf(prefix, total - prefix)
            if (score < best) {
                best = score
                split = k
            }
        }
        val left = heights.take(split).sum()
        layout(width, maxOf(left, total - left)) {
            var y = 0
            for (i in 0 until split) { placeables[i].place(0, y); y += heights[i] }
            y = 0
            for (i in split until placeables.size) { placeables[i].place(columnWidth + gapPx, y); y += heights[i] }
        }
    }
}

/** 顶栏下的页面说明 */
@Composable
fun SettingsIntro(text: String) {
    Text(
        text,
        fontSize = 13.sp,
        lineHeight = 19.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.layoutId(KeepWithNext).padding(start = 6.dp, end = 6.dp, top = 2.dp, bottom = 4.dp),
    )
}

// ---------------------------------------------------------------- 分组

/** 分组小标题，右侧可带一个操作（如「清空」） */
@Composable
fun SettingsGroupTitle(
    title: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: () -> Unit = {},
) {
    Row(
        modifier
            .settingsSearchAnchor(title)
            .layoutId(KeepWithNext)
            .fillMaxWidth()
            .padding(start = 6.dp, end = 2.dp, top = 20.dp, bottom = 6.dp)
            .heightIn(min = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (action != null) {
            Text(
                action,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = settingsAccent(),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onAction)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
    }
}

/** 分组容器：圆角块 + 壁纸描边；[footer] 是组下方的灰色说明 */
@Composable
fun SettingsGroup(
    title: String? = null,
    modifier: Modifier = Modifier,
    footer: String? = null,
    action: String? = null,
    onAction: () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth()) {
        if (title != null) {
            SettingsGroupTitle(title, action = action, onAction = onAction)
        } else {
            Spacer(Modifier.height(16.dp))
        }
        SettingsSurface(content = content)
        if (footer != null) SettingsFootnote(footer)
    }
}

/** 一块圆角容器（分组和独立卡片共用的底） */
@Composable
fun SettingsSurface(
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = settingsAccent()
    Column(
        modifier
            .fillMaxWidth()
            .clip(GroupShape)
            .background(scheme.surfaceContainer)
            .border(
                if (selected) 1.5.dp else 1.dp,
                if (selected) accent else settingsBorder(),
                GroupShape,
            )
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        content = content,
    )
}

/** 组下方的灰色说明 */
@Composable
fun SettingsFootnote(text: String) {
    Text(
        text,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.layoutId(KeepWithPrevious).padding(start = 6.dp, end = 6.dp, top = 8.dp),
    )
}

/**
 * LazyColumn 里的分组：每行各自是组的一段，首行圆上角、末行圆下角，拼起来就是一整块。
 * 壁纸描边只画外轮廓：中间行把上下边画到裁剪区外，不会在行间多出一道线。
 */
fun Modifier.settingsGroupItem(first: Boolean, last: Boolean): Modifier = composed {
    val scheme = MaterialTheme.colorScheme
    val border = settingsBorder()
    val radius = 16.dp
    val shape = RoundedCornerShape(
        topStart = if (first) radius else 0.dp,
        topEnd = if (first) radius else 0.dp,
        bottomStart = if (last) radius else 0.dp,
        bottomEnd = if (last) radius else 0.dp,
    )
    this
        .clip(shape)
        .background(scheme.surfaceContainer)
        .drawWithContent {
            drawContent()
            if (border.alpha > 0f) {
                val stroke = 1.dp.toPx()
                val extendTop = if (first) 0f else stroke * 2
                val extendBottom = if (last) 0f else stroke * 2
                val outline = shape.createOutline(
                    Size(size.width, size.height + extendTop + extendBottom),
                    layoutDirection,
                    this,
                )
                // 描边一半落在形状外被 clip 掉，所以画两倍宽，留下的正好 1dp
                translate(top = -extendTop) {
                    drawOutline(outline, border, style = Stroke(stroke * 2))
                }
            }
        }
}

/** 组内分隔线：[inset] 从文字起点画起 */
@Composable
fun SettingsDivider(inset: Boolean = true, start: androidx.compose.ui.unit.Dp = 16.dp) {
    HorizontalDivider(
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
        modifier = Modifier.padding(start = if (inset) start else 0.dp),
    )
}

// ---------------------------------------------------------------- 行

/** 实心彩色图标块；关掉「保留模块品牌色」时统一用强调色 */
@Composable
fun SettingsIconTile(icon: ImageVector, color: Color, size: androidx.compose.ui.unit.Dp = 30.dp) {
    val tint = if (LocalThemeConfig.current.brandColors) color else MaterialTheme.colorScheme.primary
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.27f))
            .background(tint),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(size * 0.6f))
    }
}

/**
 * 通用设置行。[onClick] 不为空且没有 [trailing] 时右侧显示箭头。
 * [divider] 画行下的缩进分隔线，组内最后一行传 false。
 */
@Composable
fun SettingsRow(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    iconColor: Color = SettingsTint.Blue,
    subtitle: String? = null,
    value: String? = null,
    enabled: Boolean = true,
    divider: Boolean = true,
    titleColor: Color = Color.Unspecified,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    // 值不能让标题没地方：窄屏按比例收，宽屏维持 180dp
    // 横屏时行宽受限于 720dp 阅读宽度，按行宽而不是屏宽算右侧值的宽度
    val valueMaxWidth = (minOf(LocalConfiguration.current.screenWidthDp, 720) * 0.32f).dp.coerceIn(96.dp, 180.dp)
    Row(
        modifier
            .settingsSearchAnchor(title)
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier)
            .padding(start = if (icon != null) 14.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(Modifier.alpha(if (enabled) 1f else 0.45f)) { SettingsIconTile(icon, iconColor) }
            Spacer(Modifier.width(14.dp))
        }
        Box(
            Modifier
                .weight(1f)
                .heightIn(min = if (subtitle.isNullOrBlank()) 54.dp else 62.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .alpha(if (enabled) 1f else 0.45f)
                    .padding(end = 12.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        title,
                        fontSize = 15.sp,
                        color = if (titleColor == Color.Unspecified) scheme.onSurface else titleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            subtitle,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            color = scheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (!value.isNullOrBlank()) {
                    Text(
                        value,
                        fontSize = 13.sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.End,
                        modifier = Modifier.widthIn(max = valueMaxWidth),
                    )
                    Spacer(Modifier.width(4.dp))
                }
                when {
                    trailing != null -> trailing()
                    onClick != null -> Icon(
                        Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            if (divider) {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = scheme.outlineVariant.copy(alpha = 0.6f),
                    modifier = Modifier.align(Alignment.BottomStart),
                )
            }
        }
    }
}

/** 开关行：整行可点 */
@Composable
fun SettingsSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    iconColor: Color = SettingsTint.Blue,
    subtitle: String? = null,
    enabled: Boolean = true,
    divider: Boolean = true,
) {
    SettingsRow(
        title = title,
        modifier = modifier,
        icon = icon,
        iconColor = iconColor,
        subtitle = subtitle,
        enabled = enabled,
        divider = divider,
        onClick = { onCheckedChange(!checked) },
        trailing = {
            Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled, colors = settingsSwitchColors())
        },
    )
}

/** 壁纸上 surface 全透明，关闭态轨道补一层淡色，不然只剩一圈描边 */
@Composable
fun settingsSwitchColors(): androidx.compose.material3.SwitchColors {
    val scheme = MaterialTheme.colorScheme
    return if (settingsOnWallpaper()) {
        androidx.compose.material3.SwitchDefaults.colors(
            uncheckedTrackColor = scheme.onSurface.copy(alpha = 0.12f),
            uncheckedThumbColor = scheme.onSurface.copy(alpha = 0.7f),
            uncheckedBorderColor = scheme.onSurface.copy(alpha = 0.35f),
        )
    } else {
        androidx.compose.material3.SwitchDefaults.colors()
    }
}

/** 单选列表行：右侧勾选 */
@Composable
fun SettingsRadioRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    divider: Boolean = true,
) {
    SettingsRow(
        title = title,
        modifier = modifier,
        subtitle = subtitle,
        divider = divider,
        titleColor = if (selected) settingsAccent() else Color.Unspecified,
        onClick = onClick,
        trailing = {
            if (selected) {
                Icon(
                    Icons.Rounded.Check,
                    contentDescription = "已选择",
                    tint = settingsAccent(),
                    modifier = Modifier.size(20.dp),
                )
            }
        },
    )
}

/**
 * 组内的自由内容块（选项组、滑条、输入框、预览），带统一内边距。
 * [title]/[hint] 是块上方的小字标签。
 */
@Composable
fun SettingsBlock(
    modifier: Modifier = Modifier,
    title: String? = null,
    hint: String? = null,
    divider: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier.settingsSearchAnchor(title).fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
            if (title != null) {
                Text(title, fontSize = 15.sp, color = scheme.onSurface)
            }
            if (hint != null) {
                Spacer(Modifier.height(2.dp))
                Text(hint, fontSize = 12.sp, lineHeight = 16.sp, color = scheme.onSurfaceVariant)
            }
            if (title != null || hint != null) Spacer(Modifier.height(12.dp))
            content()
        }
        if (divider) SettingsDivider()
    }
}

// ---------------------------------------------------------------- 控件

/** 整数微调：滑条快速定位，加减按钮每次只改变一个单位。 */
@Composable
fun SettingsStepper(
    title: String,
    value: Int,
    unit: String,
    range: IntRange,
    onValueChange: (Int) -> Unit,
    onReset: () -> Unit,
    canReset: Boolean,
) {
    val haptic = LocalHapticFeedback.current
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "$value $unit",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = settingsAccent(),
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onReset, enabled = canReset) { Text("恢复默认") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                enabled = value > range.first,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onValueChange((value - 1).coerceIn(range))
                },
            ) {
                Icon(Icons.Rounded.Remove, contentDescription = "$title 减少 1 $unit")
            }
            Slider(
                value = value.toFloat(),
                onValueChange = { next ->
                    val rounded = next.roundToInt().coerceIn(range)
                    if (rounded != value) onValueChange(rounded)
                },
                valueRange = range.first.toFloat()..range.last.toFloat(),
                steps = (range.last - range.first - 1).coerceAtLeast(0),
                modifier = Modifier.weight(1f).semantics { contentDescription = title },
            )
            IconButton(
                enabled = value < range.last,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onValueChange((value + 1).coerceIn(range))
                },
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "$title 增加 1 $unit")
            }
        }
    }
}

/** 等宽分段选项（每行 [columns] 个，多了自动换行） */
@Composable
fun <T> SettingsChoices(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    columns: Int = options.size,
    enabled: Boolean = true,
) {
    val haptic = LocalHapticFeedback.current
    Column(modifier.alpha(if (enabled) 1f else 0.45f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.chunked(columns.coerceAtLeast(1)).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (value, label) ->
                    SettingsChip(
                        label = label,
                        selected = value == selected,
                        enabled = enabled,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (value != selected) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(value)
                        },
                    )
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** 单个选项块：选中描边 + 淡色底，未选中淡叠色 + 壁纸描边 */
@Composable
fun SettingsChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = settingsAccent()
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.14f) else settingsIdleFill())
            .border(
                if (selected) 1.5.dp else 1.dp,
                if (selected) accent else settingsBorder(),
                shape,
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(6.dp))
        }
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) accent else scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 滑条：标题 + 右侧数值 */
@Composable
fun SettingsSlider(
    title: String,
    valueLabel: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    range: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontSize = 14.sp, color = scheme.onSurface, modifier = Modifier.weight(1f))
            Text(
                valueLabel,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = settingsAccent(),
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps,
            onValueChangeFinished = onValueChangeFinished,
        )
    }
}

/** 输入框：淡叠色底、无下划线，实底和壁纸上都可读 */
@Composable
fun SettingsTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    singleLine: Boolean = true,
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = settingsAccent()
    val fill = scheme.onSurface.copy(alpha = 0.06f)
    TextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = singleLine,
        enabled = enabled,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
        placeholder = { Text(placeholder, fontSize = 14.sp, color = scheme.onSurfaceVariant.copy(alpha = 0.7f)) },
        keyboardOptions = keyboardOptions,
        visualTransformation = visualTransformation,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = fill,
            unfocusedContainerColor = fill,
            disabledContainerColor = fill,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
            cursorColor = accent,
            focusedTextColor = scheme.onSurface,
            unfocusedTextColor = scheme.onSurface,
            focusedLeadingIconColor = scheme.onSurfaceVariant,
            unfocusedLeadingIconColor = scheme.onSurfaceVariant,
            focusedTrailingIconColor = scheme.onSurfaceVariant,
            unfocusedTrailingIconColor = scheme.onSurfaceVariant,
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.fillMaxWidth(),
    )
}

/** 主按钮（保存、完成） */
@Composable
fun SettingsPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    Button(
        onClick = onClick,
        enabled = enabled && !loading,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.fillMaxWidth().height(48.dp),
    ) {
        if (loading) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
        } else {
            if (icon != null) {
                Icon(icon, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 次按钮（清除、选择图片） */
@Composable
fun SettingsSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    danger: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val color = if (danger) scheme.error else settingsAccent()
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, if (danger) scheme.error.copy(alpha = 0.6f) else scheme.outlineVariant),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = color),
        contentPadding = PaddingValues(horizontal = 12.dp),
        modifier = modifier.height(48.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 小号胶囊标签（使用中、已禁用、PY） */
@Composable
fun SettingsBadge(text: String, modifier: Modifier = Modifier, color: Color = settingsAccent()) {
    Text(
        text,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        color = color,
        maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

/** 警示条（权限被关、不支持） */
@Composable
fun SettingsNotice(text: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(scheme.error.copy(alpha = 0.12f))
            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.WarningAmber, null, tint = scheme.error, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            text,
            fontSize = 12.sp,
            color = scheme.onSurface,
            modifier = Modifier.weight(1f).padding(vertical = 8.dp),
        )
        if (action != null) {
            TextButton(onClick = onAction) { Text(action, color = scheme.error, fontSize = 12.sp) }
        }
    }
}

/** 空状态：大图标 + 标题 + 说明 + 主按钮 */
@Composable
fun SettingsEmpty(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    action: String? = null,
    onAction: () -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(scheme.onSurface.copy(alpha = 0.06f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(34.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
        if (detail != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                detail,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = scheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        if (action != null) {
            Spacer(Modifier.height(20.dp))
            Button(onClick = onAction, shape = RoundedCornerShape(999.dp)) {
                Text(action, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** 列表页（API、直播源）的外层：顶栏 + 自定义内容，内容自己负责滚动 */
@Composable
fun SettingsListPage(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    // 列表页内容自己滚动、自己决定宽度；这里只让开横屏两侧的挖孔和导航栏
    Column(modifier.fillMaxSize().horizontalSafePadding()) {
        SettingsTopBar(title = title, onBack = onBack, actions = actions)
        content()
    }
}
