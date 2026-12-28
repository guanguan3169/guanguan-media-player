package com.github.tvbox.osc.mobile.ui.settings

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material.icons.rounded.ViewWeek
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.mobile.ui.adaptive.horizontalSafePadding
import com.github.tvbox.osc.mobile.ui.adaptive.readableWidth
import com.github.tvbox.osc.mobile.ui.navigation.NavigationItem
import com.github.tvbox.osc.mobile.ui.navigation.isVisibleIn
import com.github.tvbox.osc.mobile.ui.navigation.SharedNavigationBar
import com.github.tvbox.osc.mobile.ui.theme.LocalAccentTones
import com.github.tvbox.osc.mobile.ui.theme.LocalThemeConfig
import com.github.tvbox.osc.mobile.ui.theme.NavLabels
import com.github.tvbox.osc.mobile.ui.theme.NavLayout
import com.github.tvbox.osc.mobile.ui.theme.NavigationConfig
import com.github.tvbox.osc.mobile.ui.theme.NavigationCodec
import com.github.tvbox.osc.mobile.ui.theme.NavigationPreset
import com.github.tvbox.osc.mobile.ui.theme.ThemeConfig
import com.github.tvbox.osc.mobile.ui.theme.ThemeMode
import com.github.tvbox.osc.mobile.ui.theme.ThemeState
import com.github.tvbox.osc.mobile.ui.theme.legacyNavigationConfig
import com.github.tvbox.osc.mobile.ui.theme.isDark
import com.github.tvbox.osc.mobile.ui.theme.withPreset
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

/** 底栏参数分区，主页面只列入口，具体参数在分区页里调 */
private enum class NavSection(
    val label: String,
    val desc: String,
    val icon: ImageVector,
    val tint: Color,
    val preview: Boolean,
) {
    ITEMS("导航项目", "添加历史、收藏，排序与隐藏", Icons.Rounded.SwapVert, SettingsTint.Blue, true),
}

/** 分区入口右侧的当前状态，跟着配置实时变 */
private fun navSectionValue(section: NavSection, c: NavigationConfig, items: List<NavigationItem>, presetCount: Int): String =
    "${items.count { it.available && it.isVisibleIn(c) }} 项"

/**
 * 设置 → 底部导航栏：顶栏下面是常驻的实时预览，主页面放开关、预设和分区入口，
 * 参数分到各分区页；改动即时生效，离开时统一落盘。
 */
@Composable
fun NavigationSettingScreen(items: List<NavigationItem>, onBack: () -> Unit) {
    val theme by ThemeState.config.collectAsStateWithLifecycle()
    val c = theme.navigation
    val initial = remember { c }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scheme = MaterialTheme.colorScheme
    var section by rememberSaveable { mutableStateOf<NavSection?>(null) }
    var previewExpanded by rememberSaveable { mutableStateOf(false) }
    var previewDark by rememberSaveable { mutableStateOf(scheme.background.luminance() < .5f) }
    val sectionStates = rememberSaveableStateHolder()
    DisposableEffect(Unit) { onDispose { ThemeState.persistNavigation() } }
    BackHandler(enabled = section != null) { section = null }

    val current = section
    val export = {
        clipboard.setText(AnnotatedString(ThemeState.exportNavigationCode(context)))
        Toast.makeText(context, "导航方案已复制", Toast.LENGTH_SHORT).show()
    }

    Column(Modifier.fillMaxSize().horizontalSafePadding()) {
        SettingsTopBar(
            title = current?.label ?: "底部导航栏",
            onBack = {
                if (current == null) {
                    ThemeState.persistNavigation()
                    onBack()
                } else {
                    section = null
                }
            },
        ) {}
        val panel: @Composable () -> Unit = {
            when (current) {
                null -> NavigationRoot(c, theme, items, onOpen = { section = it })
                NavSection.ITEMS -> NavigationItemsPanel(c, items)
            }
        }
        if (settingsWide()) {
            // 宽屏：预览常驻左栏（不再是压在底部、要点开的抽屉），右栏是参数，两边各自滚动
            Row(
                Modifier.weight(1f).readableWidth(SettingsWideWidth).padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                Column(
                    Modifier.weight(0.42f).fillMaxHeight().navigationBarsPadding().verticalScroll(rememberScrollState()),
                ) {
                    Spacer(Modifier.height(16.dp))
                    NavigationPreviewDrawer(
                        items = items,
                        current = c,
                        original = initial,
                        theme = theme,
                        expanded = true,
                        onExpandedChange = {},
                        dark = previewDark,
                        onDarkChange = { previewDark = it },
                        pinned = true,
                    )
                    current?.let { SettingsFootnote(it.label + "：改动即时反映在上面的预览里，也会立刻作用到真实导航栏。") }
                }
                sectionStates.SaveableStateProvider(current?.name ?: "ROOT") {
                    Column(
                        Modifier
                            .weight(0.58f)
                            .fillMaxHeight()
                            .navigationBarsPadding()
                            .imePadding()
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = 16.dp),
                    ) { panel() }
                }
            }
        } else Box(Modifier.weight(1f).fillMaxWidth()) {
            // 滚动位置跟着分区一起存，进二级再返回不会跳回顶部
            sectionStates.SaveableStateProvider(current?.name ?: "ROOT") {
                Column(Modifier.fillMaxSize().readableWidth()) {
                    Column(
                        Modifier
                            .weight(1f)
                            .navigationBarsPadding()
                            .imePadding()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 12.dp),
                    ) { panel() }
                    // 收起态的抽屉占位，内容滚不到它下面；展开时才盖住参数
                    if (current == null || current.preview) {
                        Spacer(Modifier.height(76.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()))
                    }
                }
            }
            // 预览抽屉压在内容上，不参与排版
            if (current == null || current.preview) {
                NavigationPreviewDrawer(
                    items = items,
                    current = c,
                    original = initial,
                    theme = theme,
                    expanded = previewExpanded,
                    onExpandedChange = { previewExpanded = it },
                    dark = previewDark,
                    onDarkChange = { previewDark = it },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }

}

@Composable
private fun NavigationRoot(
    c: NavigationConfig,
    theme: ThemeConfig,
    items: List<NavigationItem>,
    onOpen: (NavSection) -> Unit,
) {
    NavigationPresetSection(c)

    HomePushSettings()

    SettingsGroup("外观") {
        SettingsRow(
            title = "导航项目",
            subtitle = "添加历史、收藏，排序与隐藏",
            value = "${items.count { it.available && it.isVisibleIn(c) }} 项",
            icon = Icons.Rounded.SwapVert,
            iconColor = SettingsTint.Blue,
            onClick = { onOpen(NavSection.ITEMS) },
            modifier = Modifier.testTag("navSettingsSection-ITEMS"),
        )
        SettingsSwitchRow(
            title = "显示文字",
            subtitle = "关闭后只显示图标",
            checked = c.labels != NavLabels.NEVER,
            icon = Icons.Rounded.TextFields,
            iconColor = SettingsTint.Orange,
            onCheckedChange = { on -> changeNav { it.copy(labels = if (on) NavLabels.ALWAYS else NavLabels.NEVER) } },
        )
        NavIntRange("图标大小", c.iconSizeDp, NavigationConfig().iconSizeDp, 16..36, divider = false) { v ->
            previewNav { it.copy(iconSizeDp = v) }
        }
    }
}

/** 底部预览抽屉：收起是一条状态栏，点按或上拖升起整块预览，压在参数上但不挤排版 */
@Composable
private fun NavigationPreviewDrawer(
    items: List<NavigationItem>,
    current: NavigationConfig,
    original: NavigationConfig,
    theme: ThemeConfig,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    dark: Boolean,
    onDarkChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    /** 宽屏左栏：常驻展开、更高，不能收起 */
    pinned: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    var textured by rememberSaveable { mutableStateOf(true) }
    var vertical by rememberSaveable { mutableStateOf(false) }
    var before by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf(items.firstOrNull { it.available }?.key ?: "home") }
    val raw = if (before) original else current
    val config = if (raw.enabled) raw else legacyNavigationConfig(theme.uiStyle, theme.navLabels)
    LaunchedEffect(items, config.hidden, config.optionalItems) {
        val eligible = items.filter { it.available && it.isVisibleIn(config) }
        if (eligible.none { it.key == selected }) {
            selected = eligible.firstOrNull { it.key == "home" }?.key ?: eligible.firstOrNull()?.key.orEmpty()
        }
    }
    val screenHeight = LocalConfiguration.current.screenHeightDp
    val headerHeight = 56.dp
    val expandedHeight = if (pinned) (screenHeight * 0.66f).dp.coerceIn(300.dp, 560.dp)
        else (screenHeight * 0.42f).dp.coerceIn(240.dp, 340.dp)
    // 高度和内容淡入淡出走同一条 transition，收起时不会先塌内容再缩高度
    val transition = updateTransition(expanded, label = "navPreviewDrawer")
    // 固定曲线、不带回弹；高度和内容淡入淡出同步收尾，收起时不会突然顿一下
    val height by transition.animateDp(
        transitionSpec = {
            tween(
                durationMillis = if (targetState) 260 else 220,
                easing = FastOutSlowInEasing,
            )
        },
        label = "navPreviewHeight",
    ) { open -> if (open) expandedHeight else headerHeight }
    val contentAlpha by transition.animateFloat(
        transitionSpec = {
            tween(
                durationMillis = if (targetState) 200 else 200,
                easing = LinearOutSlowInEasing,
            )
        },
        label = "navPreviewContentAlpha",
    ) { open -> if (open) 1f else 0f }
    // 内容按展开后的固定高度布局，动画过程中只让卡片窗口张开，内容不被挤压
    val contentHeight = expandedHeight - headerHeight
    val keepContent = transition.currentState || transition.targetState
    val shape = RoundedCornerShape(20.dp)
    var drag by remember { mutableFloatStateOf(0f) }
    val summary = buildString {
        append(current.material.label)
        append(" · ").append(if (dark) "深色" else "浅色")
        append(" · ").append(items.count { it.available }).append(" 项")
    }
    Column(
        modifier
            .fillMaxWidth()
            .then(if (pinned) Modifier else Modifier.readableWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp))
            .height(height)
            .testTag("navSettingsPreview")
            .clip(shape)
            .background(scheme.surfaceContainer)
            .border(1.dp, settingsBorder(), shape),
    ) {
        Row(
            Modifier.fillMaxWidth().height(headerHeight).clickable(enabled = !pinned) { onExpandedChange(!expanded) }
                .pointerInput(expanded, pinned) {
                    if (pinned) return@pointerInput
                    detectVerticalDragGestures(
                        onDragStart = { drag = 0f },
                        onDragEnd = { drag = 0f },
                        onDragCancel = { drag = 0f },
                    ) { _, amount ->
                        drag += amount
                        if (drag < -60f && !expanded) {
                            onExpandedChange(true)
                            drag = 0f
                        } else if (drag > 60f && expanded) {
                            onExpandedChange(false)
                            drag = 0f
                        }
                    }
                }
                .padding(start = 16.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Rounded.Visibility,
                contentDescription = null,
                tint = settingsAccent(),
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                summary,
                fontSize = 13.sp,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (!pinned) Text(if (expanded) "收起" else "展开", fontSize = 12.sp, color = settingsAccent())
            if (!pinned) Icon(
                if (expanded) Icons.Rounded.KeyboardArrowDown else Icons.Rounded.KeyboardArrowUp,
                contentDescription = null,
                tint = settingsAccent(),
                modifier = Modifier.size(18.dp),
            )
        }
        if (keepContent) {
            Column(
                Modifier.fillMaxWidth().height(contentHeight).graphicsLayer { alpha = contentAlpha },
            ) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PreviewSwitch(if (dark) "深色预览" else "浅色预览", dark) { onDarkChange(!dark) }
                PreviewSwitch(if (textured) "海报背景" else "纯色背景", textured) { textured = !textured }
                PreviewSwitch(if (vertical) "侧栏" else "底栏", vertical) { vertical = !vertical }
                PreviewSwitch(if (before) "修改前" else "修改后", before) { before = !before }
            }
            NavigationPreviewCanvas(
                items = items,
                config = config,
                theme = theme,
                dark = dark,
                vertical = vertical,
                textured = textured,
                selectedKey = selected,
                onSelect = { selected = it },
                corner = RoundedCornerShape(bottomStart = 19.dp, bottomEnd = 19.dp),
                modifier = Modifier.weight(1f),
            )
            }
        }
    }
}

@Composable
private fun PreviewSwitch(label: String, on: Boolean, onClick: () -> Unit) {
    val accent = settingsAccent()
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(8.dp)
    Text(
        label,
        fontSize = 11.sp,
        fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
        color = if (on) accent else scheme.onSurfaceVariant,
        maxLines = 1,
        modifier = Modifier
            .clip(shape)
            .background(if (on) accent.copy(alpha = 0.12f) else settingsIdleFill())
            .border(1.dp, if (on) accent.copy(alpha = 0.4f) else Color.Transparent, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    )
}

@Composable
private fun NavigationPreviewCanvas(
    items: List<NavigationItem>,
    config: NavigationConfig,
    theme: ThemeConfig,
    dark: Boolean,
    vertical: Boolean,
    textured: Boolean,
    height: Dp? = null,
    selectedKey: String,
    onSelect: (String) -> Unit,
    corner: RoundedCornerShape = RoundedCornerShape(12.dp),
    modifier: Modifier = Modifier,
) {
    val haze = rememberHazeState()
    val tones = LocalAccentTones.current
    val primary = if (dark) tones.dark else tones.light
    val previewScheme = if (dark) {
        darkColorScheme(primary = primary, background = Color(0xFF141820), surface = Color(0xFF202632))
    } else {
        lightColorScheme(primary = primary, background = Color(0xFFF0F3FA), surface = Color.White)
    }
    val bottomGap = if (config.layout == NavLayout.DOCKED) 0.dp else config.bottomGapDp.dp
    CompositionLocalProvider(
        LocalThemeConfig provides theme.copy(mode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT, navigation = config),
    ) {
        MaterialTheme(colorScheme = previewScheme) {
            Box(modifier.fillMaxWidth().then(if (height != null) Modifier.height(height) else Modifier).clip(corner).background(previewScheme.background)) {
                Box(Modifier.fillMaxSize().hazeSource(haze)) {
                    if (textured) {
                        PreviewBackdrop(dark)
                    } else {
                        Column(Modifier.padding(18.dp)) {
                            Text("你的内容，你的风格", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = previewScheme.onBackground)
                            Text("点击导航体验选中效果", fontSize = 11.sp, color = previewScheme.onSurfaceVariant)
                        }
                    }
                }
                SharedNavigationBar(
                    items = items, selectedKey = selectedKey, config = config, hazeState = haze,
                    onSelect = onSelect, vertical = vertical, preview = true,
                    modifier = if (vertical) {
                        Modifier
                            .align(if (config.railOnRight) Alignment.CenterEnd else Alignment.CenterStart)
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    } else {
                        Modifier.align(Alignment.BottomCenter).padding(bottom = bottomGap)
                    },
                )
            }
        }
    }
}

@Composable
private fun PreviewBackdrop(dark: Boolean) {
    val samples = listOf(
        Triple("海岸", Color(0xFF317C95), Color(0xFFB1D3B2)),
        Triple("流光", Color(0xFF8464AD), Color(0xFFE6A888)),
        Triple("山野", Color(0xFF28655C), Color(0xFFA5BE7A)),
        Triple("夜航", Color(0xFF344C86), Color(0xFF9B92BE)),
    )
    Row(Modifier.fillMaxSize().horizontalScroll(rememberScrollState()).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        samples.forEach { (name, start, end) ->
            Box(Modifier.width(110.dp).fillMaxHeight().clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(listOf(if (dark) start.copy(alpha = .75f) else start, end)))) {
                Box(Modifier.size(86.dp).align(Alignment.TopEnd).offset(x = 24.dp, y = (-20).dp)
                    .background(Color.White.copy(alpha = .18f), CircleShape))
                Column(Modifier.align(Alignment.TopStart).padding(12.dp)) {
                    Text(name, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text("精选 · 电影", color = Color.White.copy(alpha = .8f), fontSize = 9.sp)
                }
            }
        }
    }
}

@Composable
private fun NavigationPresetSection(c: NavigationConfig) {
    SettingsGroupTitle("快速套用")
    listOf(NavigationPreset.CLASSIC, NavigationPreset.LIQUID, NavigationPreset.FLAT, NavigationPreset.COMPACT).chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { preset ->
                val selected = c.enabled && c == c.withPreset(preset)
                val shape = RoundedCornerShape(16.dp)
                val accent = settingsAccent()
                Column(
                    Modifier
                        .weight(1f)
                        .clip(shape)
                        .background(settingsIdleFill())
                        .border(if (selected) 1.5.dp else 1.dp, if (selected) accent else settingsBorder(), shape)
                        .testTag("navPreset-" + preset.name)
                        .clickable { changeNav { it.withPreset(preset) } }
                        .padding(10.dp),
                ) {
                    PresetSketch(preset)
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            preset.label,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (selected) Icon(Icons.Rounded.CheckCircle, "正在使用", tint = accent, modifier = Modifier.size(14.dp))
                    }
                    Text(
                        preset.description,
                        fontSize = 10.sp,
                        lineHeight = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    
}

@Composable
private fun PresetSketch(preset: NavigationPreset) {
    val accent = MaterialTheme.colorScheme.primary
    val icons = listOf(Icons.Rounded.Home, Icons.Rounded.LiveTv, Icons.Rounded.CalendarMonth, Icons.Rounded.Settings)
    Box(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp))
        .background(Brush.linearGradient(listOf(accent.copy(alpha = .12f), accent.copy(alpha = .025f)))),
        contentAlignment = Alignment.Center) {
        val separated = preset == NavigationPreset.ISLANDS
        val compact = preset == NavigationPreset.COMPACT
        Row(Modifier.fillMaxWidth(if (compact) .83f else .96f).height(29.dp)
            .then(if (separated) Modifier else Modifier.clip(RoundedCornerShape(if (preset == NavigationPreset.FLAT) 4.dp else 24.dp))
                .background(MaterialTheme.colorScheme.surface.copy(alpha = .82f))),
            horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            icons.take(if (preset == NavigationPreset.SPLIT) 3 else 4).forEachIndexed { i, icon ->
                Row(Modifier.clip(CircleShape).background(if (i == 0 || separated) accent.copy(alpha = .12f) else Color.Transparent)
                    .padding(horizontal = 6.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, null, tint = if (i == 0) accent else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(12.dp))
                    if (preset == NavigationPreset.EXPAND && i == 0) Text("首页", fontSize = 7.sp, modifier = Modifier.padding(start = 3.dp))
                }
            }
            if (preset == NavigationPreset.SPLIT) Icon(Icons.Rounded.Search, null, tint = accent, modifier = Modifier.size(23.dp).background(accent.copy(alpha = .12f), CircleShape).padding(5.dp))
        }
    }
}

@Composable
private fun NavigationSavedPanel(
    theme: ThemeConfig,
    onSave: () -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onUndo: () -> Unit,
    onReset: () -> Unit,
) {
    val context = LocalContext.current
    SettingsGroup(
        title = "我的预设",
        action = "保存当前",
        onAction = onSave,
        footer = "最多保存 12 套，同名保存会更新原预设。",
    ) {
        if (theme.navigationPresets.isEmpty()) {
            NavEmpty("还没有保存的预设。调好外观后点右上角「保存当前」，随时可以切回来。")
        } else {
            theme.navigationPresets.forEachIndexed { index, preset ->
                var delete by remember(preset.id) { mutableStateOf(false) }
                SettingsRow(
                    title = preset.name,
                    subtitle = preset.config.layout.label + " · " + preset.config.material.label,
                    icon = Icons.Rounded.Bookmark,
                    iconColor = SettingsTint.Amber,
                    onClick = {
                        ThemeState.updateNavigation { preset.config }
                        Toast.makeText(context, "已应用 " + preset.name, Toast.LENGTH_SHORT).show()
                    },
                    divider = index < theme.navigationPresets.lastIndex,
                    trailing = {
                        IconButton(onClick = { delete = true }) {
                            Icon(Icons.Rounded.DeleteOutline, "删除" + preset.name, modifier = Modifier.size(20.dp))
                        }
                    },
                )
                if (delete) {
                    NavigationConfirmDialog(
                        "删除预设",
                        "删除“" + preset.name + "”？当前导航外观不会改变。",
                        confirm = "删除",
                        onDismiss = { delete = false },
                        onConfirm = { ThemeState.deleteNavigationPreset(preset.id); delete = false },
                    )
                }
            }
        }
    }
    SettingsGroup("分享与恢复", footer = "复制的导航方案只包含导航设置，不会改动其他主题选项。") {
        SettingsRow(
            title = "复制导航方案",
            subtitle = "生成一段代码，发给别人导入",
            icon = Icons.Rounded.ContentCopy,
            iconColor = SettingsTint.Blue,
            onClick = onExport,
        )
        SettingsRow(
            title = "导入导航方案",
            subtitle = "粘贴别人分享的代码",
            icon = Icons.Rounded.Download,
            iconColor = SettingsTint.Green,
            onClick = onImport,
        )
        SettingsRow(
            title = "撤销本次修改",
            subtitle = "回到进入本页时的导航配置",
            icon = Icons.Rounded.Undo,
            iconColor = SettingsTint.Slate,
            onClick = onUndo,
        )
        SettingsRow(
            title = "恢复导航默认值",
            subtitle = "保留其他主题设置与我的预设",
            icon = Icons.Rounded.RestartAlt,
            iconColor = SettingsTint.Red,
            onClick = onReset,
            divider = false,
        )
    }
}

@Composable
private fun NavigationSaveDialog(onDismiss: () -> Unit, onSave: (String) -> Boolean) {
    var name by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    BaseThemeOverlay {
        AlertDialog(onDismissRequest = onDismiss, title = { Text("保存导航预设") }, text = {
            OutlinedTextField(value = name, onValueChange = { name = it.take(24); error = false }, label = { Text("预设名称") },
                singleLine = true, isError = error,
                supportingText = { Text(if (error) "名称不能为空；最多保存 12 套，同名可覆盖" else "最多 24 个字符 · 同名保存更新原预设") })
        }, confirmButton = { TextButton(onClick = { if (!onSave(name.trim())) error = true }) { Text("保存") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
    }
}

@Composable
private fun NavigationImportDialog(initial: String, items: List<NavigationItem>, theme: ThemeConfig, onDismiss: () -> Unit, onImport: (String) -> Boolean) {
    var text by remember { mutableStateOf(initial.takeIf { it.trim().startsWith("{") }.orEmpty().take(100_000)) }
    var error by remember { mutableStateOf(false) }
    var dark by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf(items.firstOrNull { it.available }?.key ?: "home") }
    val parsed = remember(text) { NavigationCodec.decode(text) }
    BaseThemeOverlay {
        AlertDialog(onDismissRequest = onDismiss, title = { Text("导入导航方案") }, text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                Text("只替换导航配置。确认前先检查下面的预览；其他主题与我的预设保持不变。", fontSize = 12.sp, lineHeight = 18.sp)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(value = text, onValueChange = { text = it.take(100_000); error = false },
                    label = { Text("粘贴导航方案代码") }, minLines = 3, maxLines = 5, isError = error,
                    supportingText = { if (error) Text("方案格式无效，请检查复制的内容") }, modifier = Modifier.fillMaxWidth())
                if (parsed != null) {
                    Spacer(Modifier.height(12.dp))
                    Text("导入预览", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    NavigationPreviewCanvas(
                        items = items,
                        config = if (parsed.enabled) parsed else legacyNavigationConfig(theme.uiStyle, theme.navLabels),
                        theme = theme,
                        dark = dark,
                        vertical = false,
                        textured = true,
                        height = 150.dp,
                        selectedKey = selected,
                        onSelect = { selected = it },
                    )
                }
            }
        }, confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { if (!onImport(text)) error = true }) { Text("导入") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
    }
}

@Composable
internal fun NavigationConfirmDialog(title: String, body: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    BaseThemeOverlay {
        AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(body) },
            confirmButton = { TextButton(onClick = onConfirm) { Text(confirm) } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
    }
}
