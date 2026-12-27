package com.github.tvbox.osc.util;

/**
 * @author pj567
 * @date :2020/12/23
 * @description:
 */
public class HawkConfig {
    public static final String API_URL = "api_url";
    public static final String EPG_URL = "epg_url";
    public static final String SHOW_PREVIEW = "show_preview";
    public static final String API_HISTORY = "api_history";
    public static final String API_LINE_LIST = "api_line_list";
    public static final String API_LINE_SOURCE = "api_line_source";
    public static final String LIVE_API_HISTORY = "live_api_history";
    public static final String EPG_HISTORY = "epg_history";
    public static final String HOME_API = "home_api";
    public static final String DEFAULT_PARSE = "parse_default";
    public static final String DEBUG_OPEN = "debug_open";
    public static final String PARSE_WEBVIEW = "parse_webview"; // true 系统 false xwalk
    public static final String IJK_CODEC = "ijk_codec";
    public static final String PLAY_TYPE = "play_type";//1 ijk 2 exo 10 MXPlayer
    public static final String LIVE_PLAY_TYPE = "live_play_type";//1 ijk 2 exo 10 MXPlayer
    public static final String PLAY_RENDER = "play_render"; //0 texture 2
    public static final String PLAY_SCALE = "play_scale"; //0 texture 2
    public static final String PLAY_SPEED = "play_speed";
    public static final String LIVE_PLAY_SCALE = "live_play_scale";
    public static final String PLAY_TIME_STEP = "play_time_step"; //0 texture 2
    public static final String EXO_FFMPEG_AUDIO = "exo_ffmpeg_audio"; // true 优先 FFmpeg 音频解码
    public static final String EXO_BUFFER_MODE = "exo_buffer_mode"; // 0 标准 1 快速起播 2 流畅优先
    public static final String DOH_URL = "doh_url";
    public static final int DEFAULT_HOME_REC = 1;
    public static final String HOME_REC = "home_rec"; // 0 豆瓣热播 1 数据源推荐 2 历史
    public static final String HISTORY_NUM = "history_num";
    public static final String HISTORY_MERGE = "history_merge";
    public static final String SEARCH_VIEW = "search_view"; // 0 列表 1 缩略图
    public static final String LIVE_CHANNEL = "last_live_channel_name";
    public static final String LIVE_CHANNEL_REVERSE = "live_channel_reverse";
    public static final String LIVE_CROSS_GROUP = "live_cross_group";
    public static final String LIVE_CONNECT_TIMEOUT = "live_connect_timeout";
    public static final String LIVE_SHOW_NET_SPEED = "live_show_net_speed";
    public static final String LIVE_SHOW_RESOLUTION = "live_show_resolution";
    public static final String LIVE_SHOW_TIME = "live_show_time";
    public static final String FAST_SEARCH_MODE = "fast_search_mode";
    public static final String SUBTITLE_TEXT_SIZE = "subtitle_text_size";
    public static final String SUBTITLE_TIME_DELAY = "subtitle_time_delay";
    public static final String SUBTITLE_EXO_SCALE = "subtitle_exo_scale";
    public static final String SUBTITLE_EXO_POSITION = "subtitle_exo_position";
    public static final String SOURCES_FOR_SEARCH = "checked_sources_for_search";
    public static final String HOME_REC_STYLE = "home_rec_style";
    public static final String NOW_DATE = "now_date"; //当前日期
    public static final String REMOTE_TVBOX = "remote_tvbox_host";
    public static final String IJK_CACHE_PLAY = "ijk_cache_play";
    public static final String PLAYER_IS_LIVE = "player_is_live";
    public static final String DOH_JSON = "doh_json";
    public static final String LIVE_GROUP_INDEX = "live_group_index";
    public static final String LIVE_GROUP_LIST = "live_group_list";
    public static final String LIVE_API_URL = "live_api_url";
    public static final String M3U8_PURIFY = "m3u8_purify";
    public static final String AUTO_SWITCH_LINE = "auto_switch_line";
    public static final String SCREEN_DISPLAY = "screen_display";
    public static final String LIVE_WEB_HEADER = "live_web_header";
    public static final String DEFAULT_LOAD_LIVE = "DEFAULT_LOAD_LIVE";
    public static final String SEARCH_HISTORY = "search_history";
    public static final String DANMU_OPEN = "danmu_open";
    public static final String DANMU_MAX_LINE = "danmu_max_line";
    public static final String DANMU_SPEED = "danmu_speed";
    public static final String DANMU_ALPHA = "danmu_alpha";
    public static final String DANMU_SIZE_SCALE = "danmu_size_scale";
    public static final String DANMU_RANDOM_COLOR = "danmu_random_color";
    public static final String DANMU_STROKE = "danmu_stroke";
    public static final String DANMU_MARGIN = "danmu_margin";
    public static final String DANMU_GRADIENT_COLOR = "danmu_gradient_color";
    public static final String DANMU_KEEP_CUSTOM_COLOR = "danmu_keep_custom_color";
    public static final String DANMU_COLOR_POOL = "danmu_color_pool";
    public static final String DANMU_GRADIENT_POOL = "danmu_gradient_pool";
    public static final String DANMU_GRADIENT_DIRECTION = "danmu_gradient_direction";
    public static final String DANMU_FONT = "danmu_font";
    public static final String DANMU_BOLD = "danmu_bold";
    public static final String DANMU_STROKE_STYLE = "danmu_stroke_style";
    public static final String DANMU_EFFECT_ENABLED = "danmu_effect_enabled";
    public static final String DANMU_EFFECT_STEP = "danmu_effect_step";
    public static final String DANMU_EFFECT_HEART = "danmu_effect_heart";
    public static final String DANMU_EFFECT_BLOSSOM = "danmu_effect_blossom";
    public static final String DANMU_EFFECT_BADGE = "danmu_effect_badge";
    public static final String DANMU_EFFECT_AURORA = "danmu_effect_aurora";
    public static final String DANMU_EFFECT_CANDY = "danmu_effect_candy";
    public static final String DANMU_EFFECT_SWORD = "danmu_effect_sword";
    public static final String DANMU_API = "danmu_api";
    public static final String DANMU_BUILTIN = "danmu_builtin";
    public static final String DANMU_CUSTOM = "danmu_custom";
    /** 弹幕渲染引擎：0 = 逐帧引擎（默认），1 = 旧引擎 DFM */
    public static final String DANMU_ENGINE = "danmu_engine";
    /** 问题排查：是否把调试链路（接口/爬虫源解析过程）同时写入本机日志文件；崩溃日志始终记录，不受此项控制 */
    public static final String DIAGNOSTIC_LOG_VERBOSE = "diagnostic_log_verbose";
    /** 悬浮实时日志球：开启后常驻在 App 最上层，可拖动，点开看滚动日志，不用跳回设置页 */
    public static final String DIAGNOSTIC_LOG_FLOATING_OVERLAY = "diagnostic_log_floating_overlay";
    public static boolean hotVodDelete;
}
