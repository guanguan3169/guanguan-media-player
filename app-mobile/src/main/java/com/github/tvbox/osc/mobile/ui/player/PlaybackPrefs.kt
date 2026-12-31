package com.github.tvbox.osc.mobile.ui.player

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import com.github.tvbox.osc.util.HawkConfig
import com.orhanobut.hawk.Hawk

/**
 * 设置 → 播放设置 的全部开关。渲染方式、内核、比例沿用 core 的 HawkConfig 键（直播/点播共用），
 * 其余是移动端自己的键。播放器每次起播读取，改完下次起播生效。
 */
object PlaybackPrefs {

    private const val KEY_AUTO_PIP = "mobile_auto_pip"
    private const val KEY_PIP_ACTIONS = "mobile_pip_actions"
    private const val KEY_PIP_HIDE_DANMAKU = "mobile_pip_hide_danmaku"
    private const val KEY_BG_PLAY = "mobile_bg_play"
    private const val KEY_AUDIO_FOCUS = "mobile_audio_focus"
    private const val KEY_NOISY_PAUSE = "mobile_noisy_pause"
    private const val KEY_AUTO_PLAY = "mobile_auto_play"
    private const val KEY_PLAYER_BG = "mobile_player_bg"
    private const val KEY_AUTO_FALLBACK = "mobile_auto_fallback"
    private const val KEY_FALLBACK_WAIT = "mobile_fallback_wait"
    private const val KEY_AUTO_NEXT = "mobile_auto_next"
    private const val KEY_NEXT_PRELOAD = "mobile_next_preload"
    private const val KEY_NEXT_PRECACHE = "mobile_next_precache"
    private const val KEY_NEXT_PRECACHE_WIFI_ONLY = "mobile_next_precache_wifi_only"
    private const val KEY_NEXT_PRECACHE_LEVEL = "mobile_next_precache_level"
    private const val KEY_NEXT_SEAMLESS = "mobile_next_seamless"
    private const val KEY_RESUME_PROGRESS = "mobile_resume_progress"
    private const val KEY_REMEMBER_SPEED = "mobile_remember_speed"
    private const val KEY_AUTO_FULLSCREEN = "mobile_auto_fullscreen"
    private const val KEY_FULLSCREEN_ORIENTATION = "mobile_fullscreen_orientation"
    private const val KEY_CELLULAR_HINT = "mobile_cellular_hint"
    private const val KEY_DANMAKU_TOAST = "mobile_danmaku_toast"
    private const val KEY_DOUBLE_TAP = "mobile_double_tap"
    private const val KEY_SEEK_STEP = "mobile_seek_step"
    private const val KEY_LONG_PRESS_SPEED = "mobile_long_press_speed"
    private const val KEY_GESTURE_SEEK = "mobile_gesture_seek"
    private const val KEY_GESTURE_LEVEL = "mobile_gesture_level"
    private const val KEY_CONTROL_STYLE = "mobile_player_style"

    const val STYLE_CLASSIC = 0
    const val STYLE_CINEMA = 1

    /** 播放器控件样式：0 经典（默认），1 影院；包一层 Compose 状态，改了正在播放的控件立即换 */
    private val controlStyleState = mutableIntStateOf(Hawk.get(KEY_CONTROL_STYLE, STYLE_CLASSIC))

    var controlStyle: Int
        get() = controlStyleState.intValue
        set(value) {
            controlStyleState.intValue = value
            Hawk.put(KEY_CONTROL_STYLE, value)
        }

    val cinema: Boolean get() = controlStyle == STYLE_CINEMA

    /**
     * 弹层（面板、下拉菜单）走 iOS 版式：影院控件，或主题里选了「现代」界面风格。
     * 只影响弹层，屏幕上的控件布局和图标仍由 [controlStyle] 决定。
     */
    @androidx.compose.runtime.Composable
    fun iosPanels(): Boolean = cinema || com.github.tvbox.osc.mobile.ui.theme.isModernUi()

    /** 0 TextureView，1 SurfaceView（默认） */
    var render: Int
        get() = Hawk.get(HawkConfig.PLAY_RENDER, 1)
        set(value) { Hawk.put(HawkConfig.PLAY_RENDER, value) }

    /** 1 IJK，2 EXO */
    var engine: Int
        get() = Hawk.get(HawkConfig.PLAY_TYPE, 2)
        set(value) { Hawk.put(HawkConfig.PLAY_TYPE, value) }

    var ijkCodec: String
        get() = Hawk.get(HawkConfig.IJK_CODEC, "硬解码")
        set(value) { Hawk.put(HawkConfig.IJK_CODEC, value) }

    /** VideoView.SCREEN_SCALE_* */
    var scale: Int
        get() = Hawk.get(HawkConfig.PLAY_SCALE, 0)
        set(value) { Hawk.put(HawkConfig.PLAY_SCALE, value) }

    var ffmpegAudio: Boolean
        get() = Hawk.get(HawkConfig.EXO_FFMPEG_AUDIO, false)
        set(value) {
            Hawk.put(HawkConfig.EXO_FFMPEG_AUDIO, value)
            audioDecode = if (value) 2 else 0
        }

    var videoDecode: Int
        get() = Hawk.get(com.github.tvbox.osc.player.ExoPlayer.VIDEO_DECODE_KEY, 0)
        set(value) { Hawk.put(com.github.tvbox.osc.player.ExoPlayer.VIDEO_DECODE_KEY, value.coerceIn(0, 2)) }

    var audioDecode: Int
        get() = Hawk.get(com.github.tvbox.osc.player.ExoPlayer.AUDIO_DECODE_KEY, if (ffmpegAudio) 2 else 0)
        set(value) {
            Hawk.put(com.github.tvbox.osc.player.ExoPlayer.AUDIO_DECODE_KEY, value.coerceIn(0, 2))
            Hawk.put(HawkConfig.EXO_FFMPEG_AUDIO, value == 2)
        }

    var dolbyVisionOutput: Int
        get() = Hawk.get(com.github.tvbox.osc.player.ExoPlayer.DV_OUTPUT_KEY, 0)
        set(value) { Hawk.put(com.github.tvbox.osc.player.ExoPlayer.DV_OUTPUT_KEY, value.coerceIn(0, 2)) }

    /** 0 标准，1 快速起播，2 流畅优先 */
    var bufferMode: Int
        get() = Hawk.get(HawkConfig.EXO_BUFFER_MODE, 0)
        set(value) { Hawk.put(HawkConfig.EXO_BUFFER_MODE, value) }

    var autoPip: Boolean
        get() = Hawk.get(KEY_AUTO_PIP, false)
        set(value) { Hawk.put(KEY_AUTO_PIP, value) }

    var pipActions: Boolean
        get() = Hawk.get(KEY_PIP_ACTIONS, true)
        set(value) { Hawk.put(KEY_PIP_ACTIONS, value) }

    var pipHideDanmaku: Boolean
        get() = Hawk.get(KEY_PIP_HIDE_DANMAKU, true)
        set(value) { Hawk.put(KEY_PIP_HIDE_DANMAKU, value) }

    /** 与播放器「更多设置 → 后台播放」是同一个开关 */
    private val backgroundPlayState = mutableStateOf(Hawk.get(KEY_BG_PLAY, false))
    var backgroundPlay: Boolean
        get() = backgroundPlayState.value
        set(value) {
            backgroundPlayState.value = value
            Hawk.put(KEY_BG_PLAY, value)
        }

    var audioFocus: Boolean
        get() = Hawk.get(KEY_AUDIO_FOCUS, true)
        set(value) { Hawk.put(KEY_AUDIO_FOCUS, value) }

    var noisyPause: Boolean
        get() = Hawk.get(KEY_NOISY_PAUSE, true)
        set(value) { Hawk.put(KEY_NOISY_PAUSE, value) }

    /** 进详情页自动起播第一集；关掉只铺封面，点播放键才播 */
    var autoPlay: Boolean
        get() = Hawk.get(KEY_AUTO_PLAY, true)
        set(value) { Hawk.put(KEY_AUTO_PLAY, value) }

    /** 起播准备期间用封面垫底；关掉是黑底加加载圈 */
    var playerBackground: Boolean
        get() = Hawk.get(KEY_PLAYER_BG, true)
        set(value) { Hawk.put(KEY_PLAYER_BG, value) }

    /** 播放失败自动换源续播（上游默认关，手动开启） */
    var autoFallback: Boolean
        get() = Hawk.get(KEY_AUTO_FALLBACK, false)
        set(value) { Hawk.put(KEY_AUTO_FALLBACK, value) }

    internal var fallbackWait: FallbackWait
        get() {
            val stored = Hawk.get(KEY_FALLBACK_WAIT, FallbackWait.DEFAULT.name)
            return FallbackWait.entries.firstOrNull { it.name == stored } ?: FallbackWait.DEFAULT
        }
        set(value) { Hawk.put(KEY_FALLBACK_WAIT, value.name) }

    var autoNext: Boolean
        get() = Hawk.get(KEY_AUTO_NEXT, true)
        set(value) { Hawk.put(KEY_AUTO_NEXT, value) }

    /** L1：本集快播完时提前静默解析下一集播放地址（EXO / IJK 通用） */
    var nextEpisodePreload: Boolean
        get() = Hawk.get(KEY_NEXT_PRELOAD, true)
        set(value) { Hawk.put(KEY_NEXT_PRELOAD, value) }

    /** L2：拿到下一集直链后提前缓存开头一段媒体到本地磁盘（仅 EXO / Media3） */
    var nextEpisodePrecache: Boolean
        get() = Hawk.get(KEY_NEXT_PRECACHE, true)
        set(value) { Hawk.put(KEY_NEXT_PRECACHE, value) }

    /** L2 网络限制：默认仅 Wi-Fi 预缓存，防止偷跑移动流量 */
    var nextEpisodePrecacheWifiOnly: Boolean
        get() = Hawk.get(KEY_NEXT_PRECACHE_WIFI_ONLY, true)
        set(value) { Hawk.put(KEY_NEXT_PRECACHE_WIFI_ONLY, value) }

    /** L2 预缓存档位：0 轻量(15s/16MB)，1 标准(30s/32MB，默认)，2 充裕(60s/64MB) */
    var nextEpisodePrecacheLevel: Int
        get() = Hawk.get(KEY_NEXT_PRECACHE_LEVEL, 1).coerceIn(0, 2)
        set(value) { Hawk.put(KEY_NEXT_PRECACHE_LEVEL, value.coerceIn(0, 2)) }

    /** L3：无缝衔播，依赖 L2 预缓存，利用 Media3 播放列表接力做到尾帧直连下集首帧 */
    var nextEpisodeSeamless: Boolean
        get() = Hawk.get(KEY_NEXT_SEAMLESS, true)
        set(value) { Hawk.put(KEY_NEXT_SEAMLESS, value) }

    data class PrecacheBudget(val durationMs: Long, val maxBytes: Long)

    fun precacheBudget(level: Int = nextEpisodePrecacheLevel): PrecacheBudget = when (level.coerceIn(0, 2)) {
        0 -> PrecacheBudget(15_000L, 16L * 1024 * 1024)
        2 -> PrecacheBudget(60_000L, 64L * 1024 * 1024)
        else -> PrecacheBudget(30_000L, 32L * 1024 * 1024)
    }

    var resumeProgress: Boolean
        get() = Hawk.get(KEY_RESUME_PROGRESS, true)
        set(value) { Hawk.put(KEY_RESUME_PROGRESS, value) }

    var rememberSpeed: Boolean
        get() = Hawk.get(KEY_REMEMBER_SPEED, true)
        set(value) { Hawk.put(KEY_REMEMBER_SPEED, value) }

    var autoFullscreen: Boolean
        get() = Hawk.get(KEY_AUTO_FULLSCREEN, false)
        set(value) { Hawk.put(KEY_AUTO_FULLSCREEN, value) }

    internal var fullscreenOrientation: FullscreenOrientation
        get() {
            val saved = Hawk.get<String?>(KEY_FULLSCREEN_ORIENTATION, null)
            return FullscreenOrientation.entries.firstOrNull { it.name == saved } ?: FullscreenOrientation.AUTO
        }
        set(value) { Hawk.put(KEY_FULLSCREEN_ORIENTATION, value.name) }

    var cellularHint: Boolean
        get() = Hawk.get(KEY_CELLULAR_HINT, true)
        set(value) { Hawk.put(KEY_CELLULAR_HINT, value) }

    /** 弹幕加载、搜索、连接等提示是否弹 toast */
    var danmakuToast: Boolean
        get() = Hawk.get(KEY_DANMAKU_TOAST, true)
        set(value) { Hawk.put(KEY_DANMAKU_TOAST, value) }

    /** 0 播放/暂停，1 左右两侧快退快进、中间播放/暂停 */
    var doubleTap: Int
        get() = Hawk.get(KEY_DOUBLE_TAP, 0)
        set(value) { Hawk.put(KEY_DOUBLE_TAP, value) }

    /** 快进快退步长，秒 */
    var seekStep: Int
        get() = Hawk.get(KEY_SEEK_STEP, 10)
        set(value) { Hawk.put(KEY_SEEK_STEP, value) }

    var longPressSpeed: Float
        get() = Hawk.get(KEY_LONG_PRESS_SPEED, 3f)
        set(value) { Hawk.put(KEY_LONG_PRESS_SPEED, value) }

    var gestureSeek: Boolean
        get() = Hawk.get(KEY_GESTURE_SEEK, true)
        set(value) { Hawk.put(KEY_GESTURE_SEEK, value) }

    var gestureLevel: Boolean
        get() = Hawk.get(KEY_GESTURE_LEVEL, true)
        set(value) { Hawk.put(KEY_GESTURE_LEVEL, value) }

    fun reset() {
        Hawk.delete(com.github.tvbox.osc.player.ExoPlayer.VIDEO_DECODE_KEY)
        Hawk.delete(com.github.tvbox.osc.player.ExoPlayer.AUDIO_DECODE_KEY)
        Hawk.delete(com.github.tvbox.osc.player.ExoPlayer.DV_OUTPUT_KEY)
        listOf(
            HawkConfig.PLAY_SCALE, HawkConfig.EXO_FFMPEG_AUDIO, HawkConfig.EXO_BUFFER_MODE,
            KEY_AUTO_PIP, KEY_PIP_ACTIONS, KEY_PIP_HIDE_DANMAKU, KEY_BG_PLAY, KEY_AUDIO_FOCUS,
            KEY_NOISY_PAUSE, KEY_AUTO_PLAY, KEY_PLAYER_BG, KEY_AUTO_NEXT, KEY_AUTO_FALLBACK, KEY_FALLBACK_WAIT,
            KEY_NEXT_PRELOAD, KEY_NEXT_PRECACHE, KEY_NEXT_PRECACHE_WIFI_ONLY,
            KEY_NEXT_PRECACHE_LEVEL, KEY_NEXT_SEAMLESS,
            KEY_RESUME_PROGRESS, KEY_REMEMBER_SPEED,
            KEY_AUTO_FULLSCREEN, KEY_FULLSCREEN_ORIENTATION, KEY_CELLULAR_HINT, KEY_DANMAKU_TOAST, KEY_DOUBLE_TAP, KEY_SEEK_STEP,
            KEY_LONG_PRESS_SPEED, KEY_GESTURE_SEEK, KEY_GESTURE_LEVEL,
        ).forEach { Hawk.delete(it) }
        backgroundPlayState.value = false
        controlStyle = STYLE_CLASSIC
        render = 1
        engine = 2
        ijkCodec = "硬解码"
    }
}
