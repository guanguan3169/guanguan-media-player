package com.github.tvbox.osc.mobile.ui.theme

import android.content.Context
import com.github.tvbox.osc.mobile.ui.navigation.NavigationIconEmbed
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode(val label: String) {
    LIGHT("浅色"),
    DARK("深色"),
    SYSTEM("跟随系统"),
}

/** 深色模式底色：标准深灰 / OLED 纯黑 */
enum class DarkStyle(val label: String) {
    STANDARD("深灰"),
    OLED("纯黑"),
}

enum class FontScale(val label: String, val factor: Float) {
    SMALL("小", 0.9f),
    NORMAL("标准", 1f),
    LARGE("大", 1.1f),
    XLARGE("特大", 1.2f),
}

/** 卡片圆角：按倍率缩放海报/卡片/底栏的圆角 */
enum class CornerStyle(val label: String, val factor: Float) {
    SQUARE("方正", 0.35f),
    STANDARD("标准", 1f),
    ROUND("圆润", 1.6f),
}

/** 界面切换动画速度：按倍率缩放 AppMotion 时长，关闭 = 0 */
enum class MotionSpeed(val label: String, val factor: Float) {
    OFF("关闭", 0f),
    FAST("快速", 0.6f),
    NORMAL("标准", 1f),
    RELAXED("舒缓", 1.4f),
}

/** 界面风格：经典 = 原有界面；现代 = 首页、搜索、收藏历史与播放详情页的新版界面，操作逻辑不变 */
enum class UiStyle(val label: String) {
    CLASSIC("经典"),
    MODERN("现代"),
}


/** 主题预设：整套配色（浅/深底色、卡片、文字、强调色）+ 圆角气质，点选直接配套使用 */
data class ThemePreset(
    val id: String,
    val label: String,
    val accentLight: Int,
    val accentDark: Int,
    val gradStart: Int,
    val gradEnd: Int,
    val lightBg: Int, val lightSurface: Int, val lightText: Int, val lightMuted: Int,
    val darkBg: Int, val darkSurface: Int, val darkText: Int, val darkMuted: Int,
    val corner: CornerStyle,
)

object ThemePresets {
    val all = listOf(
        ThemePreset("neon", "霓虹影院", 0xFFD81B74.toInt(), 0xFFFF4DA0.toInt(), 0xFFFF2E88.toInt(), 0xFF7B2FF7.toInt(),
            0xFFF6F0FF.toInt(), 0xFFFFFFFF.toInt(), 0xFF241036.toInt(), 0xFF8A7AA8.toInt(),
            0xFF140826.toInt(), 0xFF241243.toInt(), 0xFFF6ECFF.toInt(), 0xFFA68FD0.toInt(), CornerStyle.ROUND),
        ThemePreset("molten", "熔金剧场", 0xFFC81E2B.toInt(), 0xFFFFB13D.toInt(), 0xFFD7263D.toInt(), 0xFFF5A623.toInt(),
            0xFFFFF7EC.toInt(), 0xFFFFFFFF.toInt(), 0xFF33190A.toInt(), 0xFFA07A5C.toInt(),
            0xFF180B06.toInt(), 0xFF2C170C.toInt(), 0xFFFFEDD8.toInt(), 0xFFC09A76.toInt(), CornerStyle.SQUARE),
        ThemePreset("lime", "青柠汽水", 0xFF16A34A.toInt(), 0xFF4ADE80.toInt(), 0xFF16A34A.toInt(), 0xFF84CC16.toInt(),
            0xFFEFFDF2.toInt(), 0xFFFFFFFF.toInt(), 0xFF0C2E1A.toInt(), 0xFF6D9A7D.toInt(),
            0xFF062015.toInt(), 0xFF0D3524.toInt(), 0xFFE4FFEE.toInt(), 0xFF7FC79B.toInt(), CornerStyle.ROUND),
        ThemePreset("deepsea", "深海电光", 0xFFEA580C.toInt(), 0xFFFB923C.toInt(), 0xFF2563EB.toInt(), 0xFF0EA5E9.toInt(),
            0xFFEDF6FF.toInt(), 0xFFFFFFFF.toInt(), 0xFF0A2540.toInt(), 0xFF6D8AA8.toInt(),
            0xFF04182E.toInt(), 0xFF0A2A4A.toInt(), 0xFFE3F2FF.toInt(), 0xFF7FA8CC.toInt(), CornerStyle.STANDARD),
        ThemePreset("cherry", "樱桃可乐", 0xFFE11D48.toInt(), 0xFFFB7185.toInt(), 0xFFE11D48.toInt(), 0xFFFB7185.toInt(),
            0xFFFFF1F2.toInt(), 0xFFFFFFFF.toInt(), 0xFF3D0A16.toInt(), 0xFFB07A88.toInt(),
            0xFF1D050D.toInt(), 0xFF360A18.toInt(), 0xFFFFE4E9.toInt(), 0xFFC98A99.toInt(), CornerStyle.ROUND),
        ThemePreset("sunset", "落日橙子", 0xFFEA580C.toInt(), 0xFFFBBF24.toInt(), 0xFFF97316.toInt(), 0xFFFACC15.toInt(),
            0xFFFFF8E6.toInt(), 0xFFFFFFFF.toInt(), 0xFF3A2005.toInt(), 0xFFAB8A5E.toInt(),
            0xFF1F1002.toInt(), 0xFF38200A.toInt(), 0xFFFFF1D6.toInt(), 0xFFCFA873.toInt(), CornerStyle.STANDARD),
    )
    fun byId(id: String?): ThemePreset? = all.firstOrNull { it.id == id }
}

/** 主题与外观的全部设置 */
data class ThemeConfig(
    val uiStyle: UiStyle = UiStyle.CLASSIC,
    val mode: ThemeMode = ThemeMode.LIGHT,
    /** 强调色种子（ARGB），浅/深两套主色由它推导 */
    val accent: Int = AccentPresets.Default.argb,
    /** Android 12+ 跟随系统壁纸取色，开启时忽略 [accent] */
    val dynamicColor: Boolean = false,
    val darkStyle: DarkStyle = DarkStyle.STANDARD,
    /** 背景随强调色染色的强度 0..1 */
    val tint: Float = 0f,
    val fontScale: FontScale = FontScale.NORMAL,
    /** null 保留各布局原有字号；手动设置后所有详情文字片名使用同一字号。 */
    val detailTitleSizeSp: Int? = null,
    val homeCategorySpacingDp: Int = 8,
    val filterItemSpacingDp: Int = 8,
    val corner: CornerStyle = CornerStyle.STANDARD,
    val motion: MotionSpeed = MotionSpeed.NORMAL,
    val haptics: Boolean = true,
    val navLabels: Boolean = true,
    val navigation: NavigationConfig = NavigationConfig(),
    val navigationPresets: List<SavedNavigationPreset> = emptyList(),
    /** 短剧（红橙）与直播全屏面板（蓝）保留各自品牌色；关闭后统一用强调色 */
    val brandColors: Boolean = true,
    /** 最近用过的自定义颜色，新的在前 */
    val customColors: List<Int> = emptyList(),
    /** 当前主题预设 id，手动改强调色/圆角后清空 */
    val preset: String? = null,
) {
    companion object {
        val DETAIL_TITLE_SIZE_RANGE = 12..36
        val ITEM_SPACING_RANGE = 0..32
    }
}

/** 主题设置，JSON 存 Hawk；首次启动从旧的 darkTheme 开关迁移 */
object ThemeState {

    private const val KEY = "themeConfig"
    private const val LEGACY_DARK_KEY = "darkTheme"
    /** 默认强调色从琥珀换成钴蓝后的一次性迁移标记 */
    private const val ACCENT_MIGRATION_KEY = "themeAccentMigratedCobalt"
    /** SYMPL 1.4 起导航默认底部居中；旧的自动适配/侧栏设置只迁移一次 */
    private const val NAVIGATION_BOTTOM_CENTER_MIGRATION_KEY = "navigationBottomCenterMigrated"
    const val MAX_CUSTOM_COLORS = 8

    private val _config = MutableStateFlow(load())
    val config: StateFlow<ThemeConfig> = _config.asStateFlow()
    private var persistedCode: String = ThemeCodec.encode(_config.value)

    /**
     * Activity 创建时写进资源配置的字体倍率（MainActivity.attachBaseContext）。
     * 弹窗/底部面板是独立窗口，密度取自资源配置，所以它们的字号在下次启动后才跟上。
     */
    @Volatile
    var appliedFontFactor: Float = 1f

    fun update(transform: (ThemeConfig) -> ThemeConfig) {
        _config.value = normalizeTheme(transform(_config.value))
        persistCurrent()
    }

    fun updateNavigation(transform: (NavigationConfig) -> NavigationConfig) =
        update { it.copy(navigation = transform(it.navigation)) }

    /** Slider frames are visible immediately; commit once when the interaction finishes. */
    fun previewNavigation(config: NavigationConfig) {
        _config.value = _config.value.copy(navigation = normalizeNavigation(config))
    }

    fun persistNavigation() = persistCurrent()

    fun resetNavigation() = update { it.copy(navigation = legacyNavigationConfig(it.uiStyle, it.navLabels)) }

    fun saveNavigationPreset(name: String): Boolean {
        val current = _config.value
        val presets = savedNavigationPresets(current.navigationPresets, name, current.navigation,
            java.util.UUID.randomUUID().toString()) ?: return false
        update { it.copy(navigationPresets = presets) }
        return true
    }

    fun deleteNavigationPreset(id: String) = update { theme ->
        theme.copy(navigationPresets = theme.navigationPresets.filterNot { it.id == id })
    }

    fun exportNavigationCode(context: Context): String =
        NavigationCodec.encode(NavigationIconEmbed.inline(context, _config.value.navigation))

    fun importNavigationCode(context: Context, code: String): Boolean {
        val navigation = NavigationCodec.decode(code) ?: return false
        update { it.copy(navigation = NavigationIconEmbed.materialize(context, navigation)) }
        return true
    }

    private fun persistCurrent() {
        val encoded = ThemeCodec.encode(_config.value)
        if (encoded != persistedCode && Hawk.put(KEY, encoded)) persistedCode = encoded
    }

    /** 选定强调色；[remember] 为 true 时记入最近自定义颜色 */
    fun setAccent(argb: Int, remember: Boolean = false) = update {
        it.copy(
            accent = argb,
            preset = null,
            dynamicColor = false,
            customColors = if (remember) {
                (listOf(argb) + it.customColors).distinct().take(MAX_CUSTOM_COLORS)
            } else it.customColors,
        )
    }

    /** 点选主题预设：整套配色与圆角一起配套生效 */
    fun applyPreset(preset: ThemePreset) = update {
        it.copy(preset = preset.id, accent = preset.accentLight, dynamicColor = false, corner = preset.corner)
    }

    fun reset() = update { ThemeConfig(customColors = it.customColors, navigationPresets = it.navigationPresets) }

    fun exportCode(context: Context): String = ThemeCodec.encode(NavigationIconEmbed.inlineTheme(context, _config.value))

    /** 导入主题代码，格式不对返回 false；保留并合并本机的最近颜色和导航预设。 */
    fun importCode(context: Context, code: String): Boolean {
        val parsed = ThemeCodec.decode(code) ?: return false
        update { mergeImportedTheme(it, NavigationIconEmbed.materializeTheme(context, parsed)) }
        return true
    }

    private fun load(): ThemeConfig {
        Hawk.get<String>(KEY, null)?.let { saved -> ThemeCodec.decode(saved)?.let { return migrateSavedOnce(it) } }
        // 新装用户直接用新默认，标记为已迁移，以后手动改回旧选择不会被改掉
        Hawk.put(ACCENT_MIGRATION_KEY, true)
        Hawk.put(NAVIGATION_BOTTOM_CENTER_MIGRATION_KEY, true)
        val legacyDark = Hawk.get<Boolean>(LEGACY_DARK_KEY, false) ?: false
        return ThemeConfig(mode = if (legacyDark) ThemeMode.DARK else ThemeMode.LIGHT)
    }

    /** 老用户升级的一次性迁移：旧默认琥珀换钴蓝；导航改成始终底部、居中。 */
    private fun migrateSavedOnce(config: ThemeConfig): ThemeConfig {
        var migrated = config
        if (Hawk.get<Boolean>(ACCENT_MIGRATION_KEY, false) != true) {
            migrated = migrateLegacyDefaultAccent(migrated)
        }
        if (Hawk.get<Boolean>(NAVIGATION_BOTTOM_CENTER_MIGRATION_KEY, false) != true) {
            migrated = migrateNavigationBottomCenter(migrated)
        }
        if (migrated != config) Hawk.put(KEY, ThemeCodec.encode(migrated))
        Hawk.put(ACCENT_MIGRATION_KEY, true)
        Hawk.put(NAVIGATION_BOTTOM_CENTER_MIGRATION_KEY, true)
        return migrated
    }
}

/** 历届默认强调色：琥珀（正式版）与星曜蓝（仅测试包），升级时换成当前默认的钴蓝 */
internal val LEGACY_DEFAULT_ACCENTS = setOf(AccentPresets.Amber.argb, 0xFF4B4ACF.toInt())

internal fun migrateLegacyDefaultAccent(config: ThemeConfig): ThemeConfig =
    if (config.accent in LEGACY_DEFAULT_ACCENTS) config.copy(accent = AccentPresets.Default.argb) else config

/**
 * 平板竖屏宽度也达到宽屏阈值，旧默认「自动适配」会把导航放左侧。
 * SYMPL 默认改为始终底部、居中；已保存的导航方案一并迁移，免得套用旧方案后又回侧栏。
 */
internal fun migrateNavigationBottomCenter(config: ThemeConfig): ThemeConfig {
    fun NavigationConfig.bottomCenter() = copy(
        position = NavPosition.BOTTOM,
        alignment = NavAlignment.CENTER,
    )
    val migrated = config.copy(
        navigation = config.navigation.bottomCenter(),
        navigationPresets = config.navigationPresets.map { it.copy(config = it.config.bottomCenter()) },
    )
    return if (migrated == config) config else migrated
}

/** Existing presets win ID/name conflicts; incoming presets fill remaining slots in their saved order. */
internal fun mergeImportedTheme(current: ThemeConfig, imported: ThemeConfig): ThemeConfig = imported.copy(
    customColors = (imported.customColors + current.customColors).distinct().take(ThemeState.MAX_CUSTOM_COLORS),
    navigationPresets = normalizeNavigationPresets(current.navigationPresets + imported.navigationPresets),
)

internal fun normalizeTheme(config: ThemeConfig): ThemeConfig = config.copy(
    // personal.51 起主题页删掉的 DIY 项一律回落默认，不留旧值生效
    dynamicColor = false,
    tint = 0f,
    detailTitleSizeSp = null,
    homeCategorySpacingDp = 8,
    filterItemSpacingDp = 8,
    motion = MotionSpeed.NORMAL,
    haptics = true,
    brandColors = true,
    preset = ThemePresets.byId(config.preset)?.id,
    navigation = normalizeNavigation(config.navigation),
    navigationPresets = normalizeNavigationPresets(config.navigationPresets),
    customColors = config.customColors.distinct().take(ThemeState.MAX_CUSTOM_COLORS),
)

/**
 * 主题代码编解码。手写 JSON 而不用 Gson 反射：反射建对象不走 Kotlin 默认值，
 * 旧代码/手改代码里缺的字段会变成 null；这里缺什么就回落默认值。
 */
internal object ThemeCodec {

    fun encode(config: ThemeConfig): String = JsonObject().apply {
        val c = normalizeTheme(config)
        addProperty("v", 2)
        addProperty("uiStyle", c.uiStyle.name)
        addProperty("mode", c.mode.name)
        addProperty("accent", c.accent.toHexColor())
        addProperty("dynamicColor", c.dynamicColor)
        addProperty("darkStyle", c.darkStyle.name)
        addProperty("tint", c.tint)
        addProperty("fontScale", c.fontScale.name)
        c.detailTitleSizeSp?.let { addProperty("detailTitleSizeSp", it) }
        addProperty("homeCategorySpacingDp", c.homeCategorySpacingDp)
        addProperty("filterItemSpacingDp", c.filterItemSpacingDp)
        addProperty("corner", c.corner.name)
        addProperty("motion", c.motion.name)
        addProperty("haptics", c.haptics)
        addProperty("navLabels", c.navLabels)
        add("navigation", NavigationCodec.encodeObject(c.navigation))
        add("navigationPresets", NavigationCodec.encodePresets(c.navigationPresets))
        addProperty("brandColors", c.brandColors)
        add("customColors", JsonArray().apply { c.customColors.forEach { add(it.toHexColor()) } })
        c.preset?.let { addProperty("preset", it) }
    }.toString()

    /** 必须是带 accent 的 JSON 对象，否则视为无效（防止误粘贴任意文本） */
    fun decode(text: String): ThemeConfig? = runCatching {
        if (text.length > 524_288) return null
        val o = JsonParser.parseString(text.trim()).asJsonObject
        val accent = o.string("accent")?.let(::parseHexColor) ?: return null
        val d = ThemeConfig()
        val style = o.enumOf("uiStyle", d.uiStyle)
        val navLabels = o.bool("navLabels", d.navLabels)
        val legacyNavigation = legacyNavigationConfig(style, navLabels)
        normalizeTheme(ThemeConfig(
            uiStyle = style,
            mode = o.enumOf("mode", d.mode),
            accent = accent,
            dynamicColor = o.bool("dynamicColor", d.dynamicColor),
            darkStyle = o.enumOf("darkStyle", d.darkStyle),
            tint = (o.string("tint")?.toFloatOrNull() ?: d.tint).coerceIn(0f, 1f),
            fontScale = o.enumOf("fontScale", d.fontScale),
            detailTitleSizeSp = o.string("detailTitleSizeSp")?.toIntOrNull()
                ?.coerceIn(ThemeConfig.DETAIL_TITLE_SIZE_RANGE),
            homeCategorySpacingDp = (o.string("homeCategorySpacingDp")?.toIntOrNull() ?: d.homeCategorySpacingDp)
                .coerceIn(ThemeConfig.ITEM_SPACING_RANGE),
            filterItemSpacingDp = (o.string("filterItemSpacingDp")?.toIntOrNull() ?: d.filterItemSpacingDp)
                .coerceIn(ThemeConfig.ITEM_SPACING_RANGE),
            corner = o.enumOf("corner", d.corner),
            motion = o.enumOf("motion", d.motion),
            haptics = o.bool("haptics", d.haptics),
            navLabels = navLabels,
            navigation = o.get("navigation")?.takeIf { it.isJsonObject }?.asJsonObject
                ?.let { NavigationCodec.decodeObject(it, legacyNavigation) } ?: legacyNavigation,
            navigationPresets = NavigationCodec.decodePresets(o.get("navigationPresets")),
            brandColors = o.bool("brandColors", d.brandColors),
            customColors = o.get("customColors")?.takeIf { it.isJsonArray }?.asJsonArray
                ?.mapNotNull { e -> e.takeIf { it.isJsonPrimitive }?.asString?.let(::parseHexColor) }
                ?.distinct()?.take(ThemeState.MAX_CUSTOM_COLORS)
                .orEmpty(),
            preset = o.string("preset"),
        ))
    }.getOrNull()

    private fun JsonObject.string(key: String): String? =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString

    private fun JsonObject.bool(key: String, fallback: Boolean): Boolean =
        when (string(key)?.lowercase()) {
            "true" -> true
            "false" -> false
            else -> fallback
        }

    private inline fun <reified E : Enum<E>> JsonObject.enumOf(key: String, fallback: E): E {
        val name = string(key) ?: return fallback
        return enumValues<E>().firstOrNull { it.name.equals(name, ignoreCase = true) } ?: fallback
    }
}

/** "#RRGGBB" / "RRGGBB" / "#AARRGGBB" → 不透明 ARGB；格式不对返回 null */
fun parseHexColor(text: String): Int? {
    val hex = text.trim().removePrefix("#")
    if (hex.length != 6 && hex.length != 8) return null
    val value = hex.toLongOrNull(16) ?: return null
    return value.toInt() or 0xFF000000.toInt()
}

fun Int.toHexColor(): String = "#%06X".format(this and 0xFFFFFF)
