package com.github.tvbox.osc.mobile.ui.settings

import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.github.tvbox.osc.mobile.data.health.SourceHealthPrefs
import com.github.tvbox.osc.mobile.data.health.SourceHealthStore
import com.github.tvbox.osc.mobile.ui.player.FallbackWait
import com.github.tvbox.osc.mobile.ui.player.PipController
import com.github.tvbox.osc.mobile.ui.player.FullscreenOrientation
import com.github.tvbox.osc.mobile.ui.player.PlaybackPrefs
import com.github.tvbox.osc.util.DanmuHelper
import com.github.tvbox.osc.util.PlayerHelper

/** 设置页入口副标题：渲染 · 内核 · 自动画中画 */
fun playbackSubtitle(): String = buildList {
    if (PlaybackPrefs.cinema) add("影院界面")
    add(PlayerHelper.getRenderName(PlaybackPrefs.render))
    add(when (PlaybackPrefs.engine) { 1 -> "IJK"; 3 -> "MPV"; else -> "EXO" })
    if (PlaybackPrefs.autoPip) add("自动画中画")
    if (PlaybackPrefs.backgroundPlay) add("后台播放")
}.joinToString(" · ")

/** 持久化开关：写 Hawk 的同时驱动界面重组 */
private class Pref<T>(initial: T, private val write: (T) -> Unit) {
    var value by mutableStateOf(initial)
        private set

    fun set(next: T) {
        value = next
        write(next)
    }
}

private data class Choice<T>(val value: T, val label: String)

private val BufferChoices = listOf(
    Choice(0, "标准"),
    Choice(1, "快速起播"),
    Choice(2, "流畅优先"),
)
private val BufferHints = listOf(
    "Exo 默认参数，适合大多数线路",
    "攒够 1 秒就开播，切集更快；网络差时更容易卡",
    "预读最多 3 分钟，起播稍慢，弱网和高码率更稳",
)
private val ScaleChoices = (0..5).map { Choice(it, PlayerHelper.getScaleName(it)) }
private val SeekChoices = listOf(5, 10, 15, 30).map { Choice(it, "${it}秒") }
private val LongPressChoices = listOf(2f, 3f, 4f).map { Choice(it, "${it.toInt()}.0x") }
private val PrecacheLevelChoices = listOf(
    Choice(0, "轻量"),
    Choice(1, "标准"),
    Choice(2, "充裕"),
)
private val PrecacheLevelHints = listOf(
    "预缓开头 15 秒（上限 16 MB），最省空间和带宽",
    "预缓开头 30 秒（上限 32 MB），平衡秒开与占用",
    "预缓开头 60 秒（上限 64 MB），弱网和高码率更稳",
)

/**
 * 设置 → 播放设置：渲染与解码 / 画中画 / 后台与音频 / 播放行为 / 手势。
 * 点播、直播共用；改动在下次起播时生效（手势、画中画开关即时生效）。
 */
@Composable
fun PlaybackSettingScreen(onBack: () -> Unit, onOpenEpisodeRules: () -> Unit = {}) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    var resetKey by remember { mutableIntStateOf(0) }
    var showReset by remember { mutableStateOf(false) }

    val render = remember(resetKey) { Pref(PlaybackPrefs.render) { PlaybackPrefs.render = it } }
    val engine = remember(resetKey) { Pref(PlaybackPrefs.engine) { PlaybackPrefs.engine = it } }
    val ijkCodec = remember(resetKey) { Pref(PlaybackPrefs.ijkCodec) { PlaybackPrefs.ijkCodec = it } }
    val ffmpeg = remember(resetKey) { Pref(PlaybackPrefs.ffmpegAudio) { PlaybackPrefs.ffmpegAudio = it } }
    val buffer = remember(resetKey) { Pref(PlaybackPrefs.bufferMode) { PlaybackPrefs.bufferMode = it } }
    val videoDecode = remember(resetKey) { Pref(PlaybackPrefs.videoDecode) { PlaybackPrefs.videoDecode = it } }
    val dvOutput = remember(resetKey) { Pref(PlaybackPrefs.dolbyVisionOutput) { PlaybackPrefs.dolbyVisionOutput = it } }
    val scale = remember(resetKey) { Pref(PlaybackPrefs.scale) { PlaybackPrefs.scale = it } }
    val autoPip = remember(resetKey) {
        Pref(PlaybackPrefs.autoPip) {
            PlaybackPrefs.autoPip = it
            PipController.refresh()
        }
    }
    val pipActions = remember(resetKey) {
        Pref(PlaybackPrefs.pipActions) {
            PlaybackPrefs.pipActions = it
            PipController.refresh()
        }
    }
    val pipHideDanmaku = remember(resetKey) { Pref(PlaybackPrefs.pipHideDanmaku) { PlaybackPrefs.pipHideDanmaku = it } }
    val bgPlay = remember(resetKey) { Pref(PlaybackPrefs.backgroundPlay) { PlaybackPrefs.backgroundPlay = it } }
    val audioFocus = remember(resetKey) { Pref(PlaybackPrefs.audioFocus) { PlaybackPrefs.audioFocus = it } }
    val noisyPause = remember(resetKey) { Pref(PlaybackPrefs.noisyPause) { PlaybackPrefs.noisyPause = it } }
    val autoFallback = remember(resetKey) { Pref(PlaybackPrefs.autoFallback) { PlaybackPrefs.autoFallback = it } }
    val fallbackWait = remember(resetKey) { Pref(PlaybackPrefs.fallbackWait) { PlaybackPrefs.fallbackWait = it } }
    val autoNext = remember(resetKey) { Pref(PlaybackPrefs.autoNext) { PlaybackPrefs.autoNext = it } }
    val nextPreload = remember(resetKey) { Pref(PlaybackPrefs.nextEpisodePreload) { PlaybackPrefs.nextEpisodePreload = it } }
    val nextPrecache = remember(resetKey) { Pref(PlaybackPrefs.nextEpisodePrecache) { PlaybackPrefs.nextEpisodePrecache = it } }
    val nextPrecacheWifiOnly = remember(resetKey) {
        Pref(PlaybackPrefs.nextEpisodePrecacheWifiOnly) { PlaybackPrefs.nextEpisodePrecacheWifiOnly = it }
    }
    val nextPrecacheLevel = remember(resetKey) {
        Pref(PlaybackPrefs.nextEpisodePrecacheLevel) { PlaybackPrefs.nextEpisodePrecacheLevel = it }
    }
    val nextSeamless = remember(resetKey) { Pref(PlaybackPrefs.nextEpisodeSeamless) { PlaybackPrefs.nextEpisodeSeamless = it } }
    val autoPlay = remember(resetKey) { Pref(PlaybackPrefs.autoPlay) { PlaybackPrefs.autoPlay = it } }
    val playerBg = remember(resetKey) { Pref(PlaybackPrefs.playerBackground) { PlaybackPrefs.playerBackground = it } }
    val resume = remember(resetKey) { Pref(PlaybackPrefs.resumeProgress) { PlaybackPrefs.resumeProgress = it } }
    val rememberSpeed = remember(resetKey) { Pref(PlaybackPrefs.rememberSpeed) { PlaybackPrefs.rememberSpeed = it } }
    val autoFullscreen = remember(resetKey) { Pref(PlaybackPrefs.autoFullscreen) { PlaybackPrefs.autoFullscreen = it } }
    val fullscreenOrientation = remember(resetKey) {
        Pref(PlaybackPrefs.fullscreenOrientation) { PlaybackPrefs.fullscreenOrientation = it }
    }
    val cellularHint = remember(resetKey) { Pref(PlaybackPrefs.cellularHint) { PlaybackPrefs.cellularHint = it } }
    val danmakuToast = remember(resetKey) { Pref(PlaybackPrefs.danmakuToast) { PlaybackPrefs.danmakuToast = it } }
    val frameDanmaku = remember(resetKey) { Pref(DanmuHelper.useFrameEngine()) { DanmuHelper.setFrameEngine(it) } }
    val doubleTap = remember(resetKey) { Pref(PlaybackPrefs.doubleTap) { PlaybackPrefs.doubleTap = it } }
    val seekStep = remember(resetKey) { Pref(PlaybackPrefs.seekStep) { PlaybackPrefs.seekStep = it } }
    val longPress = remember(resetKey) { Pref(PlaybackPrefs.longPressSpeed) { PlaybackPrefs.longPressSpeed = it } }
    val gestureSeek = remember(resetKey) { Pref(PlaybackPrefs.gestureSeek) { PlaybackPrefs.gestureSeek = it } }
    val gestureLevel = remember(resetKey) { Pref(PlaybackPrefs.gestureLevel) { PlaybackPrefs.gestureLevel = it } }
    val controlStyle = remember(resetKey) { Pref(PlaybackPrefs.controlStyle) { PlaybackPrefs.controlStyle = it } }

    val ijkCodecs = remember {
        runCatching { com.github.tvbox.osc.api.ApiConfig.get().ijkCodes?.map { it.name } }
            .getOrNull()
            ?.takeIf { it.isNotEmpty() }
            ?: listOf("硬解码", "软解码")
    }

    // 画中画能力：设备不支持 / 被用户在系统里关掉；从系统设置回来时重新检查
    val pipSupported = remember { PipController.isSupported(context) }
    var pipAllowed by remember { mutableStateOf(PipController.isAllowedBySystem(context)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) pipAllowed = PipController.isAllowedBySystem(context)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    SettingsPage(
        title = "播放设置",
        onBack = onBack,
        actions = { SettingsTopAction("恢复默认", onClick = { showReset = true }) },
    ) {
        SettingsGroup(
            "播放器界面",
            footer = if (controlStyle.value == PlaybackPrefs.STYLE_CINEMA) {
                "影院：iOS 版式，中央大播放键 + 上下集，全宽进度条按住变粗、全屏标片头片尾；功能与经典相同。"
            } else {
                "经典：原有的控件布局。切换后正在播放的视频即时生效，播放器「更多设置」里也能切。"
            },
        ) {
            SettingsBlock(divider = false) {
                SettingsChoices(
                    listOf(PlaybackPrefs.STYLE_CLASSIC to "经典", PlaybackPrefs.STYLE_CINEMA to "影院"),
                    controlStyle.value,
                    { controlStyle.set(it) },
                )
            }
        }

        SettingsGroup("渲染与解码", footer = "渲染、内核和缓冲在下次起播时生效，点播和直播通用。") {
            SettingsBlock(title = "Exo 渲染方式") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    RenderCard(
                        title = "SurfaceView",
                        tag = "推荐",
                        points = listOf("独立图层，功耗更低", "HDR、高帧率更稳", "小窗缩放更顺滑"),
                        selected = render.value == 1,
                        onClick = { render.set(1) },
                        modifier = Modifier.weight(1f),
                    )
                    RenderCard(
                        title = "TextureView",
                        tag = "兼容",
                        points = listOf("支持左右翻转", "和界面一起做动画", "个别机型黑屏时用"),
                        selected = render.value == 0,
                        onClick = { render.set(0) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            SettingsBlock(title = "点播默认内核", hint = "播放器里临时切换的内核也会记在这里") {
                SettingsChoices(listOf(2 to "EXO", 1 to "IJK", 3 to "MPV"), engine.value, { engine.set(it) })
            }
            if (engine.value == 1) {
                SettingsBlock(title = "IJK 解码方式", hint = "软解兼容性最好，硬解更省电") {
                    SettingsChoices(ijkCodecs.map { it to it }, ijkCodec.value, { ijkCodec.set(it) })
                }
            } else {
                SettingsBlock(title = "EXO 视频解码", hint = "自动优先系统解码；遇到可恢复的视频解码错误时尝试 FFmpeg") {
                    SettingsChoices(listOf(0 to "自动", 1 to "系统", 2 to "FFmpeg 软解"), videoDecode.value, videoDecode::set)
                }
                SettingsBlock(title = "Dolby Vision 输出", hint = "兼容输出按影片配置使用兼容基础层或软件映射") {
                    SettingsChoices(listOf(0 to "自动检测", 2 to "兼容输出"), dvOutput.value, dvOutput::set)
                }
                SettingsSwitchRow(
                    title = "FFmpeg 音频解码优先",
                    subtitle = "AC3 / EAC3 / DTS 等音轨没声音时打开",
                    checked = ffmpeg.value,
                    onCheckedChange = ffmpeg::set,
                )
                SettingsBlock(title = "缓冲策略", hint = BufferHints.getOrElse(buffer.value) { BufferHints[0] }) {
                    SettingsChoices(BufferChoices.map { it.value to it.label }, buffer.value, { buffer.set(it) })
                }
            }
            SettingsBlock(title = "默认画面比例", divider = false) {
                SettingsChoices(ScaleChoices.map { it.value to it.label }, scale.value, { scale.set(it) }, columns = 3)
            }
        }

        SettingsGroup("画中画") {
            if (!pipSupported || !pipAllowed) {
                SettingsBlock {
                    if (!pipSupported) {
                        SettingsNotice("当前设备不支持画中画")
                    } else {
                        SettingsNotice("画中画权限已在系统中关闭", action = "去开启") { PipController.openSystemSettings(context) }
                    }
                }
            }
            SettingsSwitchRow(
                title = "自动画中画",
                icon = Icons.Rounded.PictureInPictureAlt,
                iconColor = SettingsTint.Indigo,
                subtitle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    "播放中回到桌面或切走应用，自动缩成小窗继续播"
                } else {
                    "播放中按 Home 键或切走应用，自动缩成小窗继续播"
                },
                checked = autoPip.value,
                enabled = pipSupported,
                onCheckedChange = autoPip::set,
            )
            SettingsSwitchRow(
                title = "小窗控制按钮",
                subtitle = "上一集 / 播放暂停 / 下一集，没有上下集时换成快退快进",
                checked = pipActions.value,
                enabled = pipSupported,
                onCheckedChange = pipActions::set,
            )
            SettingsSwitchRow(
                title = "小窗隐藏弹幕",
                subtitle = "小窗里弹幕会挡住大半画面",
                checked = pipHideDanmaku.value,
                enabled = pipSupported,
                onCheckedChange = pipHideDanmaku::set,
                divider = false,
            )
        }

        SettingsGroup("后台与音频") {
            SettingsSwitchRow(
                title = "后台播放",
                icon = Icons.Rounded.Headphones,
                iconColor = SettingsTint.Pink,
                subtitle = "锁屏或退到后台继续出声，通知栏可控制；关闭则退后台暂停",
                checked = bgPlay.value,
                onCheckedChange = bgPlay::set,
            )
            SettingsSwitchRow(
                title = "与其他应用互斥",
                subtitle = "其他应用开始放声音、来电时自动暂停",
                checked = audioFocus.value,
                onCheckedChange = audioFocus::set,
            )
            SettingsSwitchRow(
                title = "耳机断开时暂停",
                subtitle = "拔出耳机或蓝牙断开，避免突然外放",
                checked = noisyPause.value,
                onCheckedChange = noisyPause::set,
                divider = false,
            )
        }

        SettingsGroup("播放行为") {
            SettingsSwitchRow(
                title = "自动播放",
                icon = Icons.Rounded.PlayArrow,
                iconColor = SettingsTint.Blue,
                subtitle = "进详情页直接开播第一集；关闭后停在封面，点一下播放键再播",
                checked = autoPlay.value,
                onCheckedChange = autoPlay::set,
            )
            SettingsSwitchRow(
                title = "显示播放背景",
                icon = Icons.Rounded.Image,
                iconColor = SettingsTint.Cyan,
                subtitle = "起播和切集的加载过程中用封面垫底；关闭后只显示黑底和加载圈",
                checked = playerBg.value,
                onCheckedChange = playerBg::set,
            )
            SettingsSwitchRow(
                title = "播放失败自动换源",
                icon = Icons.Rounded.PlayCircle,
                iconColor = SettingsTint.Green,
                subtitle = "点播失败先切换线路，再向其他可搜索站源查询同名影片并续播",
                checked = autoFallback.value,
                onCheckedChange = autoFallback::set,
            )
            if (autoFallback.value) {
                SettingsBlock(
                    title = "自动换源等待时间",
                    hint = when (fallbackWait.value) {
                        FallbackWait.DEFAULT -> "首次起播等待 45 秒，播放中缓冲等待 30 秒。明确报错时提前换源。"
                        FallbackWait.ERROR_ONLY -> "仅在解析失败或播放器报错时换源，持续加载不会触发换源。"
                        else -> "首次起播和中途缓冲使用相同等待时间。明确报错时提前换源。"
                    },
                ) {
                    SettingsChoices(FallbackWait.entries.map { it to it.label }, fallbackWait.value, fallbackWait::set, columns = 2)
                }
            }
            SettingsSwitchRow(
                title = "站源健康排序",
                icon = Icons.Rounded.CheckCircle,
                iconColor = SettingsTint.Green,
                subtitle = "按搜索、详情、播放的成功率与延迟给站源打分，搜索与自动换源优先用更健康的源；只排序不丢源",
                checked = SourceHealthPrefs.enabled,
                onCheckedChange = { SourceHealthPrefs.enabled = it },
            )
            SettingsBlock {
                Text(
                    "清除站源健康数据",
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.clickable {
                        SourceHealthStore.clear()
                        Toast.makeText(context, "站源健康数据已清除", Toast.LENGTH_SHORT).show()
                    },
                )
            }
            SettingsSwitchRow(
                title = "自动播放下一集",
                icon = Icons.Rounded.PlayCircle,
                iconColor = SettingsTint.Green,
                subtitle = "本集播完接着播下一集；单集循环不受影响",
                checked = autoNext.value,
                onCheckedChange = autoNext::set,
            )
            SettingsSwitchRow(
                title = "下一集预加载",
                icon = Icons.Rounded.Bolt,
                iconColor = SettingsTint.Teal,
                subtitle = "本集快播完时提前静默解析下一集播放地址，减少切集等待",
                checked = nextPreload.value,
                onCheckedChange = nextPreload::set,
            )
            if (nextPreload.value) {
                val exoPrecacheReady = engine.value != 1
                SettingsSwitchRow(
                    title = "下一集预缓存",
                    subtitle = if (exoPrecacheReady) {
                        "提前缓冲下一集开头片段实现切集秒开，播完或退页后自动清理"
                    } else {
                        "当前仅 EXO 内核支持预缓存，IJK 下仍可享受下一集地址预加载"
                    },
                    checked = nextPrecache.value && exoPrecacheReady,
                    enabled = exoPrecacheReady,
                    onCheckedChange = nextPrecache::set,
                )
                if (nextPrecache.value && exoPrecacheReady) {
                    SettingsBlock(title = "预缓存网络", hint = "默认仅在 Wi-Fi 下预缓存，避免消耗移动流量") {
                        SettingsChoices(
                            listOf(true to "仅 Wi-Fi", false to "Wi-Fi 和移动网络"),
                            nextPrecacheWifiOnly.value,
                            nextPrecacheWifiOnly::set,
                        )
                    }
                    SettingsBlock(
                        title = "预缓存量",
                        hint = PrecacheLevelHints.getOrElse(nextPrecacheLevel.value) { PrecacheLevelHints[1] },
                    ) {
                        SettingsChoices(
                            PrecacheLevelChoices.map { it.value to it.label },
                            nextPrecacheLevel.value,
                            nextPrecacheLevel::set,
                        )
                    }
                    SettingsSwitchRow(
                        title = "无缝衔播",
                        subtitle = if (autoNext.value) {
                            "本集最后一帧直接接上下一集首帧，不黑屏不转圈；不兼容线路自动回退普通切集"
                        } else {
                            "需先开启「自动播放下一集」；本集最后一帧直连下一集首帧"
                        },
                        checked = nextSeamless.value && autoNext.value,
                        enabled = autoNext.value,
                        onCheckedChange = nextSeamless::set,
                    )
                }
            }
            SettingsSwitchRow(
                title = "记忆播放进度",
                subtitle = "再次打开同一集从上次的位置继续",
                checked = resume.value,
                onCheckedChange = resume::set,
            )
            SettingsSwitchRow(
                title = "记忆播放倍速",
                subtitle = "关闭后每次打开播放器都从 1.0x 开始",
                checked = rememberSpeed.value,
                onCheckedChange = rememberSpeed::set,
            )
            SettingsSwitchRow(
                title = "起播自动全屏",
                subtitle = "点开新的一集，出画面后直接进入全屏",
                checked = autoFullscreen.value,
                onCheckedChange = autoFullscreen::set,
            )
            SettingsBlock(title = "默认全屏方向", hint = "自动按视频宽高选择方向") {
                SettingsChoices(
                    FullscreenOrientation.entries.map { it to it.label },
                    fullscreenOrientation.value,
                    fullscreenOrientation::set,
                )
            }
            SettingsSwitchRow(
                title = "移动网络提醒",
                subtitle = "用流量起播时提示一次",
                checked = cellularHint.value,
                onCheckedChange = cellularHint::set,
            )
            SettingsSwitchRow(
                title = "弹幕提示",
                icon = Icons.Rounded.Subtitles,
                iconColor = SettingsTint.Pink,
                subtitle = "关闭后弹幕加载、搜索、自动匹配、连接等提示都不再弹出",
                checked = danmakuToast.value,
                onCheckedChange = danmakuToast::set,
            )
            SettingsSwitchRow(
                title = "逐帧弹幕引擎",
                subtitle = "跟随屏幕刷新逐帧绘制，高刷屏更顺滑；关闭改用旧引擎，下次打开播放器生效",
                checked = frameDanmaku.value,
                onCheckedChange = frameDanmaku::set,
                divider = false,
            )
        }

        SettingsGroup(
            "集号匹配",
            footer = "从集名里认出这是第几集，弹幕自动匹配和 TMDB 每集信息都靠它。认不准的集名可以在里面加一条自己的正则。",
        ) {
            SettingsRow(
                title = "集号匹配规则",
                subtitle = "自定义正则 + 预制规则 + 自动兜底",
                icon = Icons.Rounded.Tag,
                iconColor = SettingsTint.Indigo,
                onClick = onOpenEpisodeRules,
            )
        }

        SettingsGroup("手势与操作") {
            SettingsBlock(title = "双击画面") {
                SettingsChoices(listOf(0 to "播放 / 暂停", 1 to "两侧快退快进"), doubleTap.value, { doubleTap.set(it) })
            }
            SettingsBlock(title = "快进快退步长", hint = "播放按钮两侧和双击两侧共用") {
                SettingsChoices(SeekChoices.map { it.value to it.label }, seekStep.value, { seekStep.set(it) })
            }
            SettingsBlock(title = "长按倍速", hint = "按住画面临时加速，松手恢复") {
                SettingsChoices(LongPressChoices.map { it.value to it.label }, longPress.value, { longPress.set(it) })
            }
            SettingsSwitchRow(
                title = "左右滑动调节进度",
                icon = Icons.Rounded.Gesture,
                iconColor = SettingsTint.Orange,
                subtitle = "关闭后只能拖进度条",
                checked = gestureSeek.value,
                onCheckedChange = gestureSeek::set,
            )
            SettingsSwitchRow(
                title = "上下滑动调节亮度和音量",
                subtitle = "左侧亮度，右侧音量；中间上下滑切全屏不受影响",
                checked = gestureLevel.value,
                onCheckedChange = gestureLevel::set,
                divider = false,
            )
        }
    }

    if (showReset) {
        com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay {
        val scheme = MaterialTheme.colorScheme
            AlertDialog(
                onDismissRequest = { showReset = false },
                containerColor = scheme.surface,
                title = { Text("恢复默认播放设置", color = scheme.onSurface) },
                text = { Text("渲染方式、内核、画中画、手势等选项都会恢复默认。", color = scheme.onSurfaceVariant) },
                confirmButton = {
                    TextButton(onClick = {
                        showReset = false
                        PlaybackPrefs.reset()
                        PipController.refresh()
                        resetKey++
                        Toast.makeText(context, "已恢复默认", Toast.LENGTH_SHORT).show()
                    }) { Text("恢复", color = scheme.primary) }
                },
                dismissButton = { TextButton(onClick = { showReset = false }) { Text("取消") } },
            )
        }
    }
}

/** 渲染方式二选一：卡片里直接列出各自的长处，选的时候不用查资料 */
@Composable
private fun RenderCard(
    title: String,
    tag: String,
    points: List<String>,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val accent = settingsAccent()
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.14f) else settingsIdleFill())
            .border(if (selected) 1.5.dp else 1.dp, if (selected) accent else settingsBorder(), shape)
            .clickable {
                if (!selected) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = if (selected) accent else scheme.onSurface,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            if (selected) {
                Icon(Icons.Rounded.CheckCircle, null, tint = accent, modifier = Modifier.size(16.dp))
            }
        }
        Spacer(Modifier.height(4.dp))
        SettingsBadge(tag, color = if (selected) accent else scheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        points.forEach { point ->
            Text(
                "· $point",
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

