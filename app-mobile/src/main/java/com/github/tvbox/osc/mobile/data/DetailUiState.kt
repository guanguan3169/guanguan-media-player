package com.github.tvbox.osc.mobile.data

import com.github.tvbox.osc.mobile.tmdb.TmdbStore

/** 一集；源可能额外返回副标题/简介/分级图片 */
data class Episode(
    val name: String,
    val url: String,
    val subtitle: String = "",
    val desc: String = "",
    val pic: String = "",
    val cover: String = "",
) {
    val displaySubtitle: String get() = subtitle.ifBlank { desc }.trim()
    val displayImage: String get() = pic.ifBlank { cover }.trim()
    val hasVisualMetadata: Boolean get() = displaySubtitle.isNotBlank() || displayImage.isNotBlank()
}

/** 一条播放线路（对应接口里的 vod_play_from） */
data class PlaySource(
    val flag: String,
    val episodes: List<Episode>,
    /** vod_play_detail 关联的展示详情 ID；切线路时简介区会动态切换。 */
    val linkedDetailId: String = "",
)

/** 一个画质档，由 playerContent 返回的 url 成对数组拆出 */
data class QualityItem(val name: String, val url: String)

/** 详情页要展示的影片信息 */
data class DetailInfo(
    val id: String,
    val tid: String,
    val name: String,
    val pic: String,
    val year: Int,
    val area: String,
    val type: String,
    val remarks: String,
    val actor: String,
    val director: String,
    val content: String,
    val sourceKey: String,
    val sourceName: String,
    /** 结构化图文详情（源返回 vod_content_json 时才有） */
    val article: DetailArticle? = null,
    val historyApi: String = "",
)

/** 图文详情里的一个内容块 */
data class DetailArticleBlock(
    val type: String,
    val text: String = "",
    val title: String = "",
    val url: String = "",
    val poster: String = "",
    val alt: String = "",
    val level: Int? = null,
    val play: String = "",
    val source: String = "",
    /** 正文视频自带的请求头（源里不一定有这条集，直接播原始地址时需要） */
    val headers: Map<String, String> = emptyMap(),
) {
    /** 块里要播的地址：play 优先，其次 url */
    val mediaUrl: String get() = play.ifEmpty { url }
}

/** 图文详情：title + blocks */
data class DetailArticle(
    val title: String,
    val blocks: List<DetailArticleBlock>,
) {
    val isNotEmpty: Boolean get() = blocks.isNotEmpty()

    companion object {
        /** 源可能给对象也可能给 JSON 字符串，解析失败按“没有图文”处理 */
        fun parse(raw: String?): DetailArticle? {
            val text = raw?.trim().orEmpty()
            if (text.isEmpty() || !text.startsWith("{")) return null
            return runCatching {
                val json = org.json.JSONObject(text)
                val array = json.optJSONArray("blocks") ?: return null
                val blocks = ArrayList<DetailArticleBlock>(array.length())
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val type = item.optString("type").trim().lowercase()
                    if (type.isEmpty()) continue
                    val rawLevel = item.opt("level")
                    val level = when (rawLevel) {
                        is Number -> rawLevel.toInt()
                        else -> rawLevel?.toString()?.toIntOrNull()
                    }
                    blocks += DetailArticleBlock(
                        type = type,
                        text = item.optString("text"),
                        title = item.optString("title"),
                        url = item.optString("url"),
                        poster = item.optString("poster").ifEmpty { item.optString("cover") },
                        alt = item.optString("alt"),
                        level = level,
                        play = item.optString("play").ifEmpty { item.optString("play_url") },
                        source = item.optString("source"),
                        headers = headersOf(item.optJSONObject("headers")),
                    )
                }
                if (blocks.isEmpty()) null else DetailArticle(json.optString("title"), blocks)
            }.getOrNull()
        }

        private fun headersOf(json: org.json.JSONObject?): Map<String, String> {
            if (json == null) return emptyMap()
            val out = LinkedHashMap<String, String>()
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                out[key] = json.optString(key)
            }
            return out
        }
    }
}

/** 换解析要用的原始请求：解析前的页面地址 + 接口/源标识 */
data class PlayOrigin(
    val sourceKey: String,
    val flag: String,
    val pageUrl: String,
    val click: String = "",
)

/** 解析好的播放地址，交给播放页 */
data class PlayRequest(
    val title: String,
    val url: String,
    val headers: Map<String, String>,
    val segmentMedia: SegmentMedia? = null,
    /** 弹幕地址或已经拉下来的弹幕内容 */
    var danmaku: String = "",
    /** 外挂字幕地址 */
    var subtitle: String = "",
    /** 播放响应返回的优先封面（音乐/音频源常用） */
    var poster: String = "",
    /** 播放响应返回的 LRC 歌词正文 */
    var lrc: String = "",
    /** 歌手/演唱者信息 */
    var singer: String = "",
    /** 源明确标记为音频或其它无画面媒体 */
    var audioOnly: Boolean = false,
    /** false = 只预置画面（停在首帧）不自动播；图文正文视频默认不自动播放 */
    val autoplay: Boolean = true,
    /**
     * 起播定位（毫秒）：从历史/收藏续播时用 Room 记录里的 playPosition。
     * 与 doikki 的 URL 进度缓存互为兜底，缓存丢了也能真正续播。
     */
    val startPositionMs: Long = 0,
    /** 每次主动播放都更新；切线路得到相同 URL 时也需要重新起播。 */
    val requestId: Int = 0,
    /** 出这条地址的解析器名，空 = 直连；播放器顶部提示「解析来自」，解析面板也按它高亮 */
    val parseFrom: String = "",
    /** 换解析要回原始页面重跑；只有接口按解析列表（jx / VIP flag）要解析时才有，空 = 不给换 */
    val origin: PlayOrigin? = null,
    /** 直播不恢复点播进度；重开时由站源重新获取有效拉流地址。 */
    val isLive: Boolean = LivePlaybackPolicy.isLiveUrl(url),
    val historyApi: String = "",
    val historyEntry: com.github.tvbox.osc.bean.VodInfo? = null,
    /** 命中下一集预加载 / 预缓存，首次起播失败时可静默回退实时重解析。 */
    val fromPreload: Boolean = false,
    val preloadEpisodeIndex: Int = -1,
    val preloadCacheKey: String? = null,
    /** 诊断展示文案，如「地址预加载命中」「预缓存命中 18.4 MB」「无缝衔播 · 预缓 22.1 MB」。 */
    val preloadHitSummary: String = "",
    /** 非空表示 Media3 播放器已无缝过渡到该集，DetailScreen 监听到后不再重复调用 session.play()。 */
    val adoptedSeamlessToken: String? = null,
    /** 自动换源续播：同一次播放切换失败线路，续播位置不受「记忆播放进度」开关影响。 */
    val recoveringPlayback: Boolean = false,
    val externalSubtitles: List<ExternalSubtitle> = emptyList(),
)

/** 详情页 TMDB 匹配信息（剧情 Tab / 播放器 logo / 头部元数据用） */
data class DetailTmdbInfo(
    val tmdbId: Int,
    val isMovie: Boolean,
    val title: String,
    val posterPath: String? = null,
    val logoPath: String? = null,
    val overview: String? = null,
    val rating: Double? = null,
    val year: String? = null,
    val genres: String? = null,
    val actors: String? = null,
    val directors: String? = null,
) {
    val displayLogoPath: String? get() = TmdbStore.lockedLogo(tmdbId, isMovie) ?: logoPath
}

/** 播放器左下角演员头像条的一枚头像，取前 12 位演员 */
data class DetailTmdbCast(val id: Int, val name: String, val profilePath: String?)

/** 刮削对齐后的每集 TMDB 元数据 */
data class EpisodeMeta(
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val name: String? = null,
    val overview: String? = null,
    val stillPath: String? = null,
    val runtime: Int? = null,
    val voteAverage: Double? = null,
    val airDate: String? = null,
)

/** 快搜单站源结果 */
data class QuickSourceResult(
    val sourceKey: String,
    val sourceName: String,
    val items: List<VodItem>,
)

enum class EpisodeDisplayMode(val label: String) {
    SHORT("短集名"), SOURCE("源集名"), TMDB("TMDB 分集资料");

    fun visible(hasTmdb: Boolean) = if (this == TMDB && !hasTmdb) SOURCE else this

    fun next(hasTmdb: Boolean): EpisodeDisplayMode = when (this) {
        SHORT -> SOURCE
        SOURCE -> if (hasTmdb) TMDB else SHORT
        TMDB -> SHORT
    }
}

/** 详情页状态 */
data class DetailUiState(
    val phase: LoadPhase = LoadPhase.Loading,
    /** 自动换源正在跨站源查找同名影片 */
    val searchingFallback: Boolean = false,
    val message: String = "",
    val info: DetailInfo? = null,
    val sources: List<PlaySource> = emptyList(),
    val sourceIndex: Int = 0,
    val episodeIndex: Int = -1,
    /** 实际已经交给播放器播放的线路与集；切换线路时只在该线路恢复选中态。 */
    val playingSourceIndex: Int = -1,
    val playingEpisodeIndex: Int = -1,
    /** 当前集的多画质列表：playerContent url 为偶数长度且 ≥4 的成对数组 */
    val qualities: List<QualityItem> = emptyList(),
    val qualityIndex: Int = 0,
    val reversed: Boolean = false,
    val episodeDisplayMode: EpisodeDisplayMode = EpisodeDisplayMode.SHORT,
    val summaryExpanded: Boolean = false,
    val detailLoading: Boolean = false,
    val resolving: Boolean = false,
    /** 内嵌播放框里正在播的地址 */
    val inlinePlay: PlayRequest? = null,
    val recommend: List<VodItem> = emptyList(),
    val recommendLoading: Boolean = false,
    val recommendMessage: String = "",
    val searchKeyword: String = "",
    val searchResults: List<VodItem> = emptyList(),
    val searchLoading: Boolean = false,
    val searchMessage: String = "",
    /** TMDB 匹配（保存的记录或从 TMDB 详情页带入），有值时详情页显示「剧情」Tab */
    val tmdb: DetailTmdbInfo? = null,
    /** 有匹配时播放器左下角显示的演员头像条 */
    val tmdbCast: List<DetailTmdbCast> = emptyList(),
    /** 有匹配时详情页的沉浸背景图（TMDB 剧照 w1280，12s 轮换） */
    val tmdbAmbient: List<String> = emptyList(),
    /** 横屏用的横版剧照（backdrops），沉浸背景按窗口方向二选一 */
    val tmdbAmbientLandscape: List<String> = emptyList(),
    /** 当前线路每集对齐后的 TMDB 元数据，无则空表 */
    val episodeMeta: List<EpisodeMeta?> = emptyList(),
    /** 当前播放线路关联的详情展示数据，播放列表仍保留基础详情。 */
    val displayInfo: DetailInfo? = null,
    /** 已收藏 */
    val isFavorite: Boolean = false,
    /** 快搜：全站源并发结果按源分组 */
    val quickKeyword: String = "",
    val quickSearching: Boolean = false,
    val quickResults: List<QuickSourceResult> = emptyList(),
    val quickSelected: Int = 0,
) {
    val hasTmdbEpisodeText: Boolean get() = episodeMeta.hasTmdbEpisodeText()
    val currentSource: PlaySource? get() = sources.getOrNull(sourceIndex)

    val currentEpisode: Episode? get() = currentSource?.episodes?.getOrNull(episodeIndex)

    /** 详情简介区实际展示的数据：关联详情只覆盖非空字段。 */
    val effectiveInfo: DetailInfo?
        get() {
            val base = info ?: return null
            val linked = displayInfo ?: return base
            return base.copy(
                id = linked.id.ifBlank { base.id },
                tid = linked.tid.ifBlank { base.tid },
                name = linked.name.ifBlank { base.name },
                pic = linked.pic.ifBlank { base.pic },
                year = linked.year.takeIf { it > 0 } ?: base.year,
                area = linked.area.ifBlank { base.area },
                type = linked.type.ifBlank { base.type },
                remarks = linked.remarks.ifBlank { base.remarks },
                actor = linked.actor.ifBlank { base.actor },
                director = linked.director.ifBlank { base.director },
                content = linked.content.ifBlank { base.content },
                article = linked.article ?: base.article,
            )
        }

    /** 当前选中的画质：无选择时取第一个 */
    val currentQuality: QualityItem? get() = qualities.getOrNull(qualityIndex) ?: qualities.firstOrNull()

    /** 倒序只影响展示顺序，返回的是原始下标 */
    val visibleEpisodes: List<Pair<Int, Episode>>
        get() {
            val list = currentSource?.episodes.orEmpty()
            val indexed = list.mapIndexed { index, episode -> index to episode }
            return if (reversed) indexed.reversed() else indexed
        }
}
