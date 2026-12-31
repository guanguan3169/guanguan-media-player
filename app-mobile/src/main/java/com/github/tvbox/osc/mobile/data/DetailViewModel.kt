package com.github.tvbox.osc.mobile.data

import androidx.lifecycle.ViewModel
import androidx.lifecycle.asFlow
import com.github.tvbox.osc.data.AppDataManager
import androidx.lifecycle.LiveData
import androidx.lifecycle.viewModelScope
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.bean.AbsXml
import com.github.tvbox.osc.bean.Movie
import com.github.tvbox.osc.bean.VodInfo
import com.github.tvbox.osc.cache.RoomDataManger
import com.github.tvbox.osc.mobile.ui.player.PlaybackPrefs
import com.github.tvbox.osc.viewmodel.SourceViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import xyz.doikki.videoplayer.exo.ExoMediaSourceHelper

/** 详情页：详情走 core 的 getDetail，播放地址走 core 的 getPlay */
class DetailViewModel : ViewModel() {

    private var detailJob: Job? = null
    private var recommendJob: Job? = null
    private var searchJob: Job? = null
    private var quickJob: Job? = null
    private var playJob: Job? = null
    private var linkedDetailJob: Job? = null
    private var episodeMetaJob: Job? = null
    private var detailRequestId = 0
    private var playRequestId = 0
    private var resolvingTarget: Triple<String, String, String>? = null
    private val pushRedirects = LinkedHashSet<String>()
    private var quickSession = 0
    private val preloader = NextEpisodePreloader(viewModelScope)
    private fun appContextOrNull(): android.content.Context? =
        runCatching { com.github.tvbox.osc.base.App.getInstance().applicationContext }.getOrNull()

    /** 快搜/搜索页共用的多站源并发上限为 10 */
    private val searchSemaphore = kotlinx.coroutines.sync.Semaphore(10)

    // ---- 自动换源续播（搬上游 70e785c8 + 16b2fd1c，TMDB 站源搜索半不搬）----
    private var fallbackJob: Job? = null
    private val failedLines = mutableSetOf<Pair<String, Int>>()
    private val failedSources = mutableSetOf<String>()
    private var fallbackQuality: String? = null
    /** 健康记账去重：同一线路同一集的成功/失败只记一次 */
    private var lastPlayHealthMark: String? = null

    fun cancelFallbackSearch() {
        fallbackJob?.cancel()
        _state.update { it.copy(searchingFallback = false) }
    }

    private fun resetFallback() {
        cancelFallbackSearch()
        fallbackJob = null
        failedLines.clear()
        failedSources.clear()
        fallbackQuality = null
    }

    private data class Replacement(
        val item: VodItem, val xml: AbsXml, val line: Int, val episode: Int, val position: Long,
    )

    /** 播放器确认失败（报错或等待超时）后回调；返回 true 表示已接手换线路/换源。 */
    fun onPlaybackError(failed: PlayRequest, positionMs: Long): Boolean {
        val current = _state.value
        if (failed.isLive || !failed.autoplay || current.inlinePlay !== failed ||
            current.resolving || current.sourceIndex != current.playingSourceIndex ||
            current.episodeIndex != current.playingEpisodeIndex) return false
        current.info?.sourceKey?.let { key ->
            val mark = "fail:$key:${current.sourceIndex}:${current.episodeIndex}"
            if (lastPlayHealthMark != mark) {
                lastPlayHealthMark = mark
                com.github.tvbox.osc.mobile.data.health.SourceHealthStore.record(
                    key, com.github.tvbox.osc.mobile.data.health.HealthEvent.PLAY, success = false,
                )
            }
        }
        return recover(current, positionMs.coerceAtLeast(0L))
    }

    private fun recover(current: DetailUiState, positionMs: Long): Boolean {
        val info = current.info ?: return false
        if (!PlaybackPrefs.autoFallback || info.article != null || info.sourceKey == "push_fallback" ||
            info.name.isBlank() ||
            ApiConfig.get().getSource(info.sourceKey)?.isChangeable != true) return false
        if (fallbackJob?.isActive == true) return true
        val line = current.currentSource ?: return false
        val episode = line.episodes.getOrNull(current.episodeIndex) ?: return false
        if (!failedLines.add(info.sourceKey to current.sourceIndex)) return false
        val target = FallbackEpisode(episode.name, info.name, line.episodes.size)
        if (fallbackQuality == null) fallbackQuality = current.currentQuality?.name
        // 先换同一详情里的其他线路
        for ((index, other) in current.sources.withIndex()) {
            if ((info.sourceKey to index) in failedLines) continue
            val match = target.find(other.episodes.map { it.name }) ?: continue
            switchLine(index)
            _state.update { it.copy(message = "播放失败，切换线路 ${other.flag}") }
            resumeFallback(match, positionMs)
            return true
        }
        // 线路都试过，再跨站源搜同名同年份，候选按健康分排序先试健康的
        failedSources.add(info.sourceKey)
        _state.update { it.copy(searchingFallback = true) }
        val generation = playRequestId
        fallbackJob = viewModelScope.launch {
            kotlinx.coroutines.yield()
            val replacement = withTimeoutOrNull(20_000L) {
                kotlinx.coroutines.flow.channelFlow {
                    val candidates = ApiConfig.get().sourceBeanList.visibleSources()
                        .sortedByDescending {
                            com.github.tvbox.osc.mobile.data.health.SourceHealthStore.scoreOf(it.key)
                        }
                    for (bean in candidates) {
                        if (!bean.isSearchable() || !bean.isChangeable || bean.key in failedSources) continue
                        launch {
                            val result = try {
                                searchSemaphore.withPermit {
                                    findReplacement(bean.key, info, target, positionMs)
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) { null }
                            if (result != null) send(result)
                        }
                    }
                }.firstOrNull()
            }
            ensureActive()
            _state.update { it.copy(searchingFallback = false) }
            if (generation != playRequestId || _state.value.info !== info) return@launch
            if (replacement == null || !PlaybackPrefs.autoFallback) {
                _state.update { it.copy(message = "播放失败，未找到匹配的剧集，请手动选择") }
                return@launch
            }
            val item = replacement.item
            linkedDetailCache.clear()
            linkedDetailJob?.cancel()
            preloader.resetAll(appContextOrNull())
            fallbackJob = null
            fetch(item.sourceKey, item.id, sourceNameOf(item.sourceKey), item, replacement = replacement)
        }
        return true
    }

    private fun resumeFallback(index: Int, position: Long) {
        pendingResumeEpisode = index
        pendingResumeSource = _state.value.sourceIndex
        pendingResumePosition = position
        resolveEpisode(index, true, preferredQualityName = fallbackQuality, bypassPreload = true, recovering = true)
    }

    private suspend fun findReplacement(
        key: String, info: DetailInfo, target: FallbackEpisode, position: Long,
    ): Replacement? {
        val source = SourceViewModel().apply { setResolvePushDetails(false) }
        val search = source.detailFallbackSearchResult.request(6000L) {
            withContext(Dispatchers.IO) { source.getDetailFallbackSearch(key, info.name, "autoFallback") }
        }
        fun matches(video: Movie.Video) = video.name.orEmpty().trim() == info.name.trim() &&
            (info.year <= 0 || video.year <= 0 || video.year == info.year)
        for (hit in search?.movie?.videoList.orEmpty()) {
            if (hit.id.isNullOrBlank() || hit.tag == "folder" || !matches(hit)) continue
            val details = SourceViewModel().apply { setResolvePushDetails(false) }
            val xml = details.detailResult.request(6000L) {
                withContext(Dispatchers.IO) { details.getDetail(key, hit.id, true) }
            } ?: continue
            val video = xml.movie?.videoList?.firstOrNull() ?: continue
            if (!matches(video) || DetailArticle.parse(video.contentJson) != null) continue
            if (!video.sourceKey.isNullOrBlank() && video.sourceKey != key) continue
            val lines = video.urlBean?.infoList.orEmpty().filter { !it.beanList.isNullOrEmpty() }
            for ((index, line) in lines.withIndex()) {
                val episode = target.find(line.beanList.map { it.name.orEmpty() }) ?: continue
                return Replacement(hit.toVodItem(key), xml, index, episode, position)
            }
        }
        return null
    }


    /** 快搜「搜索中」最多亮这么久，没回完的源在后台继续补结果 */
    private val quickHintMillis = 8_000L

    /** 单站源快搜等回包的时长 */
    private val quickSourceTimeoutMillis = 15_000L

    private fun savedEpisodeMode(): EpisodeDisplayMode {
        val saved = Hawk.get<String?>(EPISODE_DISPLAY_MODE_KEY, null)
        return EpisodeDisplayMode.entries.firstOrNull { it.name == saved }
            ?: if (Hawk.get("detailEpisodeGrid", true)) EpisodeDisplayMode.SHORT else EpisodeDisplayMode.TMDB
    }

    private val _state = MutableStateFlow(DetailUiState(episodeDisplayMode = savedEpisodeMode()))
    val state: StateFlow<DetailUiState> = _state.asStateFlow()

    private val _openingItem = MutableStateFlow<VodItem?>(null)
    val openingItem: StateFlow<VodItem?> = _openingItem.asStateFlow()

    /**
     * 界面立刻进详情页（秒进，页面自身显示加载态），数据到了再填。
     * resumeFlag/resumeIndex：从播放历史进来时定位到上次的线路和集。
     */
    fun open(
        item: VodItem,
        sourceName: String,
        onReady: () -> Unit,
        onError: (String) -> Unit,
        resumeFlag: String? = null,
        resumeIndex: Int = -1,
        requestedAutoplay: Boolean? = null,
    ) {
        resetFallback()
        pushRedirects.clear()
        preloader.resetAll(appContextOrNull())
        pendingTmdbMeta = null
        linkedDetailCache.clear()
        linkedDetailJob?.cancel()
        endQuickSearch()
        pendingResumePosition = 0L
        pendingResumeEpisode = -1
        _state.value = DetailUiState(phase = LoadPhase.Loading, episodeDisplayMode = _state.value.episodeDisplayMode)
        fetch(item.sourceKey, item.id, sourceName, item, onReady, onError, resumeFlag, resumeIndex, requestedAutoplay)
    }

    /** 从 TMDB 详情页播放进入：详情就绪后把 TMDB 元数据并入详情页 */
    fun openWithTmdb(
        item: VodItem,
        sourceName: String,
        meta: com.github.tvbox.osc.mobile.ui.TmdbPlayMeta,
        onReady: () -> Unit,
        onError: (String) -> Unit,
    ) {
        resetFallback()
        pushRedirects.clear()
        preloader.resetAll(appContextOrNull())
        if (item.id.isNotBlank()) {
            TmdbStore.saveMatch(
                item.sourceKey, item.id,
                TmdbStore.SavedMatch(meta.tmdbId, meta.isMovie, meta.title, meta.posterPath, meta.logoPath),
            )
        }
        pendingTmdbMeta = DetailTmdbInfo(
            tmdbId = meta.tmdbId,
            isMovie = meta.isMovie,
            title = meta.title,
            posterPath = meta.posterPath,
            logoPath = meta.logoPath,
            overview = meta.overview,
            rating = meta.rating,
            year = meta.year,
            genres = meta.genres,
        )
        linkedDetailCache.clear()
        linkedDetailJob?.cancel()
        endQuickSearch()
        pendingResumePosition = 0L
        pendingResumeEpisode = -1
        _state.value = DetailUiState(phase = LoadPhase.Loading, episodeDisplayMode = _state.value.episodeDisplayMode)
        fetch(item.sourceKey, item.id, sourceName, item, onReady, onError)
    }

    /** TMDB 元数据（从 TMDB 详情页带入），详情加载成功后并入 state */
    private var pendingTmdbMeta: DetailTmdbInfo? = null

    /** 详情加载出的完整 VodInfo，收藏/历史记录都以它为载体 */
    private var lastVodInfo: VodInfo? = null
    private var historyFactory: (() -> VodInfo)? = null

    /** 进详情时从 Room 记录恢复的续播进度（毫秒）与对应集号；play() 起播这一集时消费 */
    private var pendingResumePosition = 0L
    private var pendingResumeEpisode = -1
    private var pendingResumeSource = -1

    /** 演员头像缓存：movie:id / tv:id -> cast，避免重试重复请求 */
    private val tmdbCastCache = HashMap<String, List<DetailTmdbCast>>()

    /** 沉浸背景缓存：movie:id / tv:id -> 剧照 url 列表 */
    private val tmdbAmbientCache = HashMap<String, Pair<List<String>, List<String>>>()
    private val linkedDetailCache = HashMap<String, DetailInfo>()

    /** 拉详情页沉浸背景：backdrops w1280，取 8 张轮换 */
    private fun loadTmdbAmbient(info: DetailTmdbInfo) {
        val key = "${if (info.isMovie) "movie" else "tv"}:${info.tmdbId}"
        tmdbAmbientCache[key]?.let { (portrait, landscape) ->
            _state.update { it.copy(tmdbAmbient = portrait, tmdbAmbientLandscape = landscape) }
            return
        }
        viewModelScope.launch {
            try {
                val images = if (info.isMovie) {
                    com.github.tvbox.osc.mobile.tmdb.TmdbApi.getMovieImages(info.tmdbId, allLanguages = true)
                } else {
                    com.github.tvbox.osc.mobile.tmdb.TmdbApi.getTvImages(info.tmdbId, allLanguages = true)
                }
                // 竖屏优先海报轮换：
                // 海报（匹配海报 + posters 前 4）不足 2 张再退回背景图
                val paths = LinkedHashSet<String>()
                fun add(path: String?) {
                    if (!path.isNullOrEmpty()) paths.add(path)
                }
                add(info.posterPath)
                images.posters.forEach { img ->
                    if (paths.size >= 4) return@forEach
                    add(img.filePath)
                }
                if (paths.size < 2) {
                    images.backdrops.forEach { img ->
                        if (paths.size >= 4) return@forEach
                        add(img.filePath)
                    }
                }
                val urls = paths.map { com.github.tvbox.osc.mobile.tmdb.TmdbApi.getImageUrl(it, "w1280") }
                    .filter { it.isNotEmpty() }
                // 横屏：横版剧照铺满（backdrops 前 6 张），没有横图再用竖版海报兜底
                val landscape = images.backdrops.asSequence()
                    .mapNotNull { it.filePath?.takeIf { p -> p.isNotEmpty() } }
                    .distinct().take(6)
                    .map { com.github.tvbox.osc.mobile.tmdb.TmdbApi.getImageUrl(it, "w1280") }
                    .filter { it.isNotEmpty() }
                    .toList()
                    .ifEmpty { urls }
                tmdbAmbientCache[key] = urls to landscape
                if (_state.value.tmdb?.tmdbId == info.tmdbId) {
                    _state.update { it.copy(tmdbAmbient = urls, tmdbAmbientLandscape = landscape) }
                }
            } catch (_: Exception) {
                // 背景拉不到就保持普通底色
            }
        }
    }

    private fun loadTmdbCast(info: DetailTmdbInfo) {
        val key = "${if (info.isMovie) "movie" else "tv"}:${info.tmdbId}"
        tmdbCastCache[key]?.let { cached ->
            _state.update { it.copy(tmdbCast = cached) }
            return
        }
        viewModelScope.launch {
            try {
                val credits = if (info.isMovie) {
                    com.github.tvbox.osc.mobile.tmdb.TmdbApi.getMovieCredits(info.tmdbId)
                } else {
                    com.github.tvbox.osc.mobile.tmdb.TmdbApi.getTvCredits(info.tmdbId)
                }
                val cast = credits.cast.take(12).map {
                    DetailTmdbCast(it.id, it.name, it.profilePath)
                }
                tmdbCastCache[key] = cast
                if (_state.value.tmdb?.tmdbId == info.tmdbId) {
                    _state.update { it.copy(tmdbCast = cast) }
                }
            } catch (_: Exception) {
                // 头像条拉不到就保持为空，左下角回退快照卡
            }
        }
    }

    /** 详情加载后按保存的匹配补全 TMDB 信息（决定「剧情」Tab 是否显示） */
    private fun tmdbInfoFor(sourceKey: String, vodId: String, requestedId: String?): DetailTmdbInfo? {
        pendingTmdbMeta?.let { return it }
        if (!com.github.tvbox.osc.mobile.tmdb.TmdbApi.isConfigured) return null
        if (!TmdbStore.integrationEnabled) return null
        if (!TmdbStore.isSourceMatchEnabled(sourceKey)) return null
        val saved = TmdbStore.getSavedMatch(sourceKey, vodId)
            ?: requestedId?.takeIf { it != vodId }?.let { TmdbStore.getSavedMatch(sourceKey, it) }
            ?: return null
        return DetailTmdbInfo(
            tmdbId = saved.tmdbId,
            isMovie = saved.isMovie,
            title = saved.title,
            posterPath = saved.posterPath,
            logoPath = saved.logoPath,
        )
    }

    /** 对应 TV 关闭临时 DetailActivity；原页面及其播放状态保持在原位。 */
    fun cancelOpening(): Boolean {
        val item = _openingItem.value ?: return false
        android.util.Log.i("MobileVodClick", "detail-request=cancelled source=${item.sourceKey} id=${item.id}")
        ++detailRequestId
        _openingItem.value = null
        detailJob?.cancel()
        detailJob = null
        return true
    }

    fun close() {
        resetFallback()
        episodeMetaJob?.cancel()
        ++detailRequestId
        ++playRequestId
        resolvingTarget = null
        pushRedirects.clear()
        preloader.resetAll(appContextOrNull())
        endQuickSearch()
        _openingItem.value = null
        detailJob?.cancel()
        recommendJob?.cancel()
        searchJob?.cancel()
        playJob?.cancel()
        linkedDetailJob?.cancel()
    }

    /** 结束快搜会话：还在跑的源回包直接丢弃 */
    private fun endQuickSearch() {
        ++quickSession
        quickJob?.cancel()
    }

    fun retry() {
        // 秒进流程下失败时 info 还是空，用最近一次请求参数重试
        val last = lastRequest
        if (_state.value.info == null && last != null) {
            _state.update { it.copy(phase = LoadPhase.Loading, message = "", detailLoading = true) }
            fetch(last.first, last.second, last.third)
            return
        }
        val info = _state.value.info ?: return
        _state.update { it.copy(detailLoading = true, message = "") }
        fetch(info.sourceKey, info.id, info.sourceName)
    }

    /** 最近一次详情请求参数（sourceKey, vodId, sourceName），失败重试用 */
    private var lastRequest: Triple<String, String, String>? = null

    private fun fetch(
        sourceKey: String,
        vodId: String,
        sourceName: String,
        openingItem: VodItem? = null,
        onReady: (() -> Unit)? = null,
        onError: ((String) -> Unit)? = null,
        resumeFlag: String? = null,
        resumeIndex: Int = -1,
        requestedAutoplay: Boolean? = null,
        replacement: Replacement? = null,
    ) {
        if (replacement == null) resetFallback()
        val historyApi = RoomDataManger.currentHistoryApi()
        episodeMetaJob?.cancel()
        val requestId = ++detailRequestId
        detailJob?.cancel()
        ++playRequestId
        playJob?.cancel()
        resolvingTarget = null
        _openingItem.value = openingItem
        if (openingItem != null) {
            lastRequest = Triple(sourceKey, vodId, sourceName)
        }
        detailJob = viewModelScope.launch {
            try {
                android.util.Log.i("MobileVodClick", "detail-request=start source=$sourceKey id=$vodId")
                val source = SourceViewModel().apply { setResolvePushDetails(false) }
                val detailStartedAt = System.currentTimeMillis()
                val xml = replacement?.xml ?: source.detailResult.request { withContext(Dispatchers.IO) { source.getDetail(sourceKey, vodId) } }
                if (requestId != detailRequestId) return@launch
                val video = xml?.movie?.videoList?.firstOrNull()
                if (replacement == null) {
                    com.github.tvbox.osc.mobile.data.health.SourceHealthStore.record(
                        sourceKey, com.github.tvbox.osc.mobile.data.health.HealthEvent.DETAIL,
                        success = video != null,
                        latencyMs = System.currentTimeMillis() - detailStartedAt,
                    )
                }
                android.util.Log.i("MobileVodClick", "detail-request=result source=$sourceKey id=$vodId hasVideo=${video != null}")
                // 壳层提示：node/HTTP 源在详情里用 msg 带回错误或通知（TV DetailActivity 同判据）
                val detailNotice = xml?.msg?.trim().orEmpty()
                    .takeIf { it.isNotEmpty() && it != "数据列表" }
                if (video == null) {
                    val message = detailNotice ?: "详情加载失败，检查接口或网络"
                    _state.update { it.copy(phase = LoadPhase.Error, detailLoading = false, message = message) }
                    if (openingItem != null && detailNotice == null) onError?.invoke(message)
                    return@launch
                }
                // push:// 和直链兜底可能已改用另一站点，播放器、历史必须跟随实际解析源。
                val resolvedSourceKey = video.sourceKey?.takeIf { it.isNotBlank() }
                    ?: xml?.sourceKey?.takeIf { it.isNotBlank() } ?: sourceKey
                val resolvedSourceName = if (resolvedSourceKey == sourceKey) sourceName
                    else sourceNameOf(resolvedSourceKey).ifBlank { sourceName }
                if (openingItem != null) {
                    recommendJob?.cancel()
                    searchJob?.cancel()
                    playJob?.cancel()
                    _state.value = DetailUiState(phase = LoadPhase.Ready, episodeDisplayMode = _state.value.episodeDisplayMode)
                }
                if (detailNotice != null) {
                    _state.update { it.copy(message = detailNotice) }
                }
                val sourceEpisodeMeta = parseEpisodeVisualMetadata(video.episodeMetaJson)
                val playSources = video.urlBean?.infoList.orEmpty()
                    .mapIndexed { sourceIndex, urlInfo ->
                        PlaySource(
                            flag = urlInfo.flag.orEmpty(),
                            linkedDetailId = urlInfo.linkedDetailId.orEmpty(),
                            episodes = urlInfo.beanList.orEmpty().mapIndexed { episodeIndex, bean ->
                                val visual = sourceEpisodeMeta
                                    .getOrNull(sourceIndex)
                                    ?.getOrNull(episodeIndex)
                                Episode(
                                    name = bean.name.orEmpty(),
                                    url = bean.url.orEmpty(),
                                    subtitle = bean.subtitle.orEmpty().ifBlank { visual?.subtitle.orEmpty() },
                                    desc = bean.desc.orEmpty().ifBlank { visual?.desc.orEmpty() },
                                    pic = bean.pic.orEmpty().ifBlank { visual?.pic.orEmpty() },
                                    cover = bean.cover.orEmpty().ifBlank { visual?.cover.orEmpty() },
                                )
                            },
                        )
                    }
                    .filter { it.episodes.isNotEmpty() }

                // 收藏/历史记录用的完整 VodInfo，通过 setVideo 建立剧集表
                historyFactory = {
                    playbackHistoryInfo(video, resolvedSourceKey, vodId, openingItem?.name.orEmpty(), openingItem?.pic.orEmpty())
                }
                lastVodInfo = historyFactory?.invoke()
                val vId = video.id.orEmpty().ifEmpty { vodId }
                val record = if (replacement == null) PlaybackHistory.read(historyApi, resolvedSourceKey, vId) else null
                if (requestId != detailRequestId) return@launch
                val target = record?.let {
                    com.github.tvbox.osc.mobile.ui.tmdb.HistoryResume(historyApi, it).target(playSources)
                }
                val fallback = playSources.indexOfFirst { it.flag == resumeFlag }
                val resumeSource = replacement?.line ?: target?.first ?: fallback.coerceAtLeast(0)
                val episodes = playSources.getOrNull(resumeSource)?.episodes.orEmpty()
                val startEpisode = replacement?.episode ?: target?.second
                    ?: resumeIndex.takeIf { record == null && fallback >= 0 && it in episodes.indices }
                    ?: if (episodes.isEmpty()) -1 else 0
                pendingResumePosition = if (target != null && record != null) record.playPosition.coerceAtLeast(0L) else 0L
                pendingResumeEpisode = if (pendingResumePosition > 0) startEpisode else -1
                pendingResumeSource = resumeSource
                _state.update {
                    it.copy(
                        detailLoading = false,
                        info = DetailInfo(
                            id = video.id.orEmpty().ifEmpty { vodId },
                            tid = video.tid.takeIf { it > 0 }?.toString().orEmpty(),
                            name = video.name.orEmpty().ifEmpty { openingItem?.name.orEmpty() },
                            pic = video.pic.orEmpty().ifEmpty { openingItem?.pic.orEmpty() },
                            year = video.year,
                            area = video.area.orEmpty(),
                            type = video.type.orEmpty(),
                            remarks = video.note.orEmpty(),
                            actor = video.actor.orEmpty(),
                            director = video.director.orEmpty(),
                            content = video.des.orEmpty(),
                            sourceKey = resolvedSourceKey,
                            historyApi = historyApi,
                            sourceName = resolvedSourceName,
                            article = DetailArticle.parse(video.contentJson),
                        ),
                        sources = playSources,
                        sourceIndex = resumeSource,
                        // 选中态只代表已经实际交给播放器的线路/集；自动播放成功后由 play() 写入。
                        episodeIndex = -1,
                        episodeMeta = emptyList(),
                        tmdb = tmdbInfoFor(
                            resolvedSourceKey,
                            vId,
                            vodId.takeIf { resolvedSourceKey == sourceKey },
                        ),
                    )
                }
                // 有匹配时拉演员头像（播放器左下角头像条，取前 12 个）+ 沉浸背景剧照
                _state.value.tmdb?.let {
                    loadTmdbCast(it)
                    loadTmdbAmbient(it)
                }
                loadLinkedDisplayDetail(resumeSource)
                // 每集 TMDB 元数据按线路匹配
                ensureEpisodeMeta()
                checkFavorite()
                _openingItem.value = null
                onReady?.invoke()
                // 进页面直接放第一集（关掉「自动播放」就只选中这一集、铺封面等用户点）；
                // 图文详情不自动起播，正文视频由文章页预置首帧
                if (_state.value.info?.article == null && startEpisode >= 0) {
                    if (replacement != null) {
                        _state.update { it.copy(message = "已切换到 $resolvedSourceName") }
                        resumeFallback(startEpisode, replacement.position)
                    } else if (record != null && target == null && resumeIndex >= 0) {
                        _state.update { it.copy(episodeIndex = -1) }
                        onError?.invoke("上次播放的线路或剧集已变更，请重新选集")
                    } else if (requestedAutoplay != null || PlaybackPrefs.autoPlay) {
                        play(startEpisode, requestedAutoplay ?: true)
                    } else {
                        _state.update { it.copy(episodeIndex = startEpisode) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (requestId != detailRequestId) return@launch
                android.util.Log.e("MobileVodClick", "detail-request=failed source=$sourceKey id=$vodId", e)
                val message = "详情加载失败，检查接口或网络"
                _state.update { it.copy(phase = LoadPhase.Error, detailLoading = false, message = message) }
                if (openingItem != null) onError?.invoke(message)
            } finally {
                if (requestId == detailRequestId) _openingItem.value = null
            }
        }
    }

    /** 优先同分类；分类缺失或空时，按 T4 用首页推荐、首页分类兜底。 */
    fun loadRecommend() {
        val info = _state.value.info ?: return
        if (_state.value.detailLoading || _state.value.recommendLoading || _state.value.recommend.isNotEmpty()) return
        _state.update { it.copy(recommendLoading = true, recommendMessage = "") }
        recommendJob = viewModelScope.launch {
            try {
                val category = info.tid.takeIf { it.isNotBlank() && it != "0" }
                val result = category?.let { categoryResult(info.sourceKey, it) }
                var received = result != null
                fun eligible(videos: List<Movie.Video>) = videos.filter {
                    !it.id.isNullOrBlank() && it.id != info.id && it.tag != "folder"
                }.distinctBy { it.id }
                var videos = eligible(result?.movie?.videoList.orEmpty())
                if (videos.isEmpty()) {
                    val source = SourceViewModel()
                    val home = source.sortResult.request { withContext(Dispatchers.IO) { source.getSort(info.sourceKey) } }
                    received = received || home != null
                    videos = eligible(home?.videoList.orEmpty() + home?.list?.videoList.orEmpty())
                    if (videos.isEmpty()) {
                        val fallback = home?.classes?.sortList.orEmpty()
                            .filter { !it.id.isNullOrBlank() && it.id != "0" && it.id != category }
                            .let { classes -> classes.firstOrNull { it.name == info.type } ?: classes.firstOrNull() }
                        if (fallback != null) {
                            val fallbackResult = categoryResult(info.sourceKey, fallback.id)
                            received = received || fallbackResult != null
                            videos = eligible(fallbackResult?.movie?.videoList.orEmpty())
                        }
                    }
                }
                _state.update {
                    it.copy(recommend = videos.map { video -> video.toVodItem(info.sourceKey) }, recommendLoading = false,
                        recommendMessage = if (received) "" else "推荐加载失败，请重试")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(recommendLoading = false, recommendMessage = "推荐加载失败，请重试") }
            }
        }
    }

    /**
     * 快搜：所有可搜索源并发搜索、按源分组，首页当前源排最前；
     * 结果按返回顺序追加，源 chips 切换查看。
     */
    fun quickSearchMulti(keywordRaw: String?) {
        val info = _state.value.info ?: return
        val word = (keywordRaw ?: info.name).trim()
        if (word.isEmpty()) return
        // 同关键词且已在搜/已有结果时不重复发
        val current = _state.value
        if (word == current.quickKeyword && (current.quickSearching || current.quickResults.isNotEmpty())) return
        val mySession = ++quickSession
        quickJob?.cancel()
        _state.update {
            it.copy(
                quickKeyword = word, quickSearching = true,
                quickResults = emptyList(), quickSelected = 0,
            )
        }
        quickJob = viewModelScope.launch {
            val beans = runCatching {
                ApiConfig.get().sourceBeanList.orEmpty().filter { it.isSearchable() }
            }.getOrDefault(emptyList())
            val ordered = beans.sortedByDescending { it.key == info.sourceKey }
            val jobs = ordered.map { bean ->
                launch {
                    searchSemaphore.withPermit {
                        quickSearchSource(bean.key, bean.name, word, info.sourceKey, mySession)
                    }
                }
            }
            // 慢源不拖指示器：到点先收起，晚到的分组照常补进来
            withTimeoutOrNull(quickHintMillis) { jobs.forEach { it.join() } }
            if (mySession == quickSession) {
                _state.update { it.copy(quickSearching = false) }
            }
        }
    }

    /** 单站源快搜：先返回的先回填（当前站源的分组始终排最前） */
    private suspend fun quickSearchSource(
        sourceKey: String,
        sourceName: String,
        word: String,
        currentKey: String,
        mySession: Int,
    ) {
        val items = try {
            val source = SourceViewModel()
            val xml = source.detailFallbackSearchResult.request(quickSourceTimeoutMillis) {
                withContext(Dispatchers.IO) {
                    source.getDetailFallbackSearch(sourceKey, word, "q$mySession")
                }
            }
            xml?.movie?.videoList.orEmpty()
                .filter { !it.id.isNullOrBlank() && it.tag != "folder" }
                .distinctBy { it.id }
                .map { video -> video.toVodItem(sourceKey) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
        if (items.isEmpty() || mySession != quickSession) return
        _state.update { st ->
            val entry = QuickSourceResult(sourceKey, sourceName, items)
            val list = st.quickResults.toMutableList()
            if (sourceKey == currentKey) list.add(0, entry) else list.add(entry)
            st.copy(quickResults = list)
        }
    }

    fun selectQuickSource(index: Int) {
        if (index in _state.value.quickResults.indices) {
            _state.update { it.copy(quickSelected = index) }
        }
    }

    private suspend fun categoryResult(sourceKey: String, categoryId: String): AbsXml? {
        val source = SourceViewModel()
        return source.listResult.request { withContext(Dispatchers.IO) { source.getList(sourceKey, categoryId) } }
    }

    /** 先注册观察者再发请求，避免同步结果/缓存回调丢失；每个请求实例隔离旧回包。 */
    private suspend fun <T> LiveData<T>.request(timeoutMillis: Long = 30_000L, start: suspend () -> Unit): T? =
        withTimeoutOrNull(timeoutMillis) {
            coroutineScope {
                val result = async(start = CoroutineStart.UNDISPATCHED) { awaitNext() }
                start()
                result.await()
            }
        }

    fun selectSource(index: Int) {
        resetFallback()
        switchLine(index)
    }

    private fun switchLine(index: Int) {
        if (index !in _state.value.sources.indices) return
        if (index == _state.value.sourceIndex) return
        val previous = _state.value
        ++playRequestId
        playJob?.cancel()
        resolvingTarget = null
        preloader.cancelPending(appContextOrNull(), evictReady = true)
        _state.update {
            val selectedEpisode = if (index == it.playingSourceIndex) {
                it.playingEpisodeIndex
            } else {
                -1
            }
            it.copy(
                sourceIndex = index,
                resolving = false,
                episodeIndex = selectedEpisode.takeIf { episode ->
                    episode >= 0 && episode < it.sources[index].episodes.size
                } ?: -1,
                episodeMeta = emptyList(),
                qualities = emptyList(),
                qualityIndex = 0,
                displayInfo = null,
            )
        }
        loadLinkedDisplayDetail(index)
        // 换线路重新对齐每集元数据，缓存 key 包含线路名
        ensureEpisodeMeta()
        // 内置推送的两条线路只是同一地址的播放方式，切换时直接重试当前集。
        if (previous.info?.sourceKey == "push_fallback" && previous.episodeIndex >= 0 &&
            (previous.inlinePlay != null || previous.resolving)) {
            play(previous.episodeIndex, previous.inlinePlay?.autoplay ?: true)
        }
    }

    /** vod_play_detail 为每条线路关联另一条详情时，简介区动态切换。 */
    private fun loadLinkedDisplayDetail(sourceIndex: Int) {
        val snapshot = _state.value
        val base = snapshot.info ?: return
        val source = snapshot.sources.getOrNull(sourceIndex)
        val linkedId = source?.linkedDetailId?.trim().orEmpty()
        if (linkedId.isEmpty() || linkedId == base.id) {
            _state.update { it.copy(displayInfo = null) }
            return
        }
        linkedDetailCache[linkedId]?.let { cached ->
            if (_state.value.sourceIndex == sourceIndex &&
                _state.value.sources.getOrNull(sourceIndex)?.linkedDetailId?.trim() == linkedId
            ) {
                _state.update { it.copy(displayInfo = cached) }
            }
            return
        }
        linkedDetailJob?.cancel()
        linkedDetailJob = viewModelScope.launch {
            val sourceVm = SourceViewModel().apply { setResolvePushDetails(false) }
            val xml = sourceVm.detailResult.request {
                withContext(Dispatchers.IO) { sourceVm.getDetail(base.sourceKey, linkedId) }
            }
            val video = xml?.movie?.videoList?.firstOrNull() ?: return@launch
            val linked = detailInfoFromVideo(video, base.sourceKey, base.sourceName, linkedId, base.name)
            linkedDetailCache[linkedId] = linked
            val current = _state.value
            if (current.sourceIndex == sourceIndex &&
                current.sources.getOrNull(sourceIndex)?.linkedDetailId?.trim() == linkedId
            ) {
                _state.update { it.copy(displayInfo = linked) }
            }
        }
    }

    private fun detailInfoFromVideo(
        video: Movie.Video,
        sourceKey: String,
        sourceName: String,
        fallbackId: String,
        fallbackName: String,
    ): DetailInfo = DetailInfo(
        id = video.id.orEmpty().ifBlank { fallbackId },
        tid = video.tid.takeIf { it > 0 }?.toString().orEmpty(),
        name = video.name.orEmpty().ifBlank { fallbackName },
        pic = video.pic.orEmpty(),
        year = video.year,
        area = video.area.orEmpty(),
        type = video.type.orEmpty(),
        remarks = video.note.orEmpty(),
        actor = video.actor.orEmpty(),
        director = video.director.orEmpty(),
        content = video.des.orEmpty(),
        sourceKey = sourceKey,
        sourceName = sourceName,
        article = DetailArticle.parse(video.contentJson),
    )

    fun selectEpisode(index: Int) {
        resetFallback()
        if (index < 0) return
        _state.update { it.copy(episodeIndex = index) }
    }

    fun toggleReversed() {
        _state.update { it.copy(reversed = !it.reversed) }
        preloader.cancelPending(appContextOrNull(), evictReady = true)
    }

    fun toggleEpisodeLayout() {
        val state = _state.value
        val next = state.episodeDisplayMode.next(state.hasTmdbEpisodeText)
        Hawk.put(EPISODE_DISPLAY_MODE_KEY, next.name)
        _state.update { it.copy(episodeDisplayMode = next) }
    }

    fun toggleSummary() {
        _state.update { it.copy(summaryExpanded = !it.summaryExpanded) }
    }



    /** 解析当前集；优先复用已命中的 L1/L2 预加载结果（或合并在途请求），未命中再走实时解析。 */
    fun play(episodeIndex: Int, autoplay: Boolean = true) {
        resetFallback()
        val current = _state.value
        val preferredName = if (current.sourceIndex == current.playingSourceIndex) {
            current.qualities.getOrNull(current.qualityIndex)?.name
        } else null
        val preferredIndex = if (current.sourceIndex == current.playingSourceIndex) current.qualityIndex else 0
        resolveEpisode(episodeIndex, autoplay, preferredName, preferredIndex, bypassPreload = false)
    }

    /** 绑定播放器无缝入队驱动器（DetailScreen 挂载 PlayerSession 时注册）。 */
    fun attachSeamlessDriver(driver: SeamlessQueueDriver?) {
        preloader.attachSeamlessDriver(driver)
    }

    /** 播放器 400ms 心跳驱动 L1 预加载 / L2 预缓存 / L3 无缝衔播入队。 */
    fun onPreloadProgress(context: android.content.Context, snapshot: PreloadProgressSnapshot) {
        val stateSnapshot = _state.value
        val info = stateSnapshot.info ?: return
        preloader.onProgressTick(context, stateSnapshot, snapshot) { target ->
            val playSource = _state.value.sources.getOrNull(target.sourceIndex) ?: return@onProgressTick null
            val episode = playSource.episodes.getOrNull(target.episodeIndex) ?: return@onProgressTick null
            if (playSource.flag != target.flag || episode.url != target.episodeUrl) return@onProgressTick null
            when (val outcome = resolveEpisodePayload(
                sourceInfo = info,
                sourceIndex = target.sourceIndex,
                playSource = playSource,
                episodeIndex = target.episodeIndex,
                episode = episode,
                preferredQualityName = target.preferredQualityName,
                preferredQualityIndex = target.preferredQualityIndex,
                autoplay = true,
                requestId = 0,
                resumeAt = 0L,
                allowInteractiveChallenge = false,
            )) {
                is ResolveOutcome.Success -> outcome.payload
                is ResolveOutcome.PushRedirect, is ResolveOutcome.Failure -> null
            }
        }
    }

    /** L3 无缝衔播已由 Media3 原地切入时，同步更新 DetailUiState、Room 历史并滚动释放旧缓存。 */
    fun adoptSeamlessTransition(context: android.content.Context, token: String) {
        val payload = preloader.consumeSeamlessTransition(context, token) ?: return
        val newRequestId = ++playRequestId
        playJob?.cancel()
        resolvingTarget = null
        val adoptedRequest = payload.request.copy(requestId = newRequestId)
        _state.update {
            it.copy(
                resolving = false,
                qualities = payload.qualities,
                qualityIndex = if (payload.qualities.isEmpty()) 0 else payload.qualityIndex,
                playingSourceIndex = payload.sourceIndex,
                playingEpisodeIndex = payload.episodeIndex,
                episodeIndex = if (it.sourceIndex == payload.sourceIndex) payload.episodeIndex else it.episodeIndex,
                inlinePlay = adoptedRequest,
            )
        }
    }

    /** 预加载或无缝衔播的集首包报错时，静默清缓存并实时重解析兜底，绝不把错误暴露给用户。 */
    fun recoverFailedPreload(context: android.content.Context, failed: PlayRequest): Boolean {
        val current = _state.value
        val info = current.info ?: return false
        val targetEpisodeIndex = failed.preloadEpisodeIndex.takeIf { it >= 0 }
            ?: current.playingEpisodeIndex.takeIf { it >= 0 }
            ?: return false
        val sourceIdx = current.playingSourceIndex.takeIf { it >= 0 } ?: current.sourceIndex
        val playSource = current.sources.getOrNull(sourceIdx) ?: return false
        if (targetEpisodeIndex !in playSource.episodes.indices) return false
        preloader.recordPreloadFailure(context, info.sourceKey, playSource.flag, failed.preloadCacheKey)
        if (current.sourceIndex != sourceIdx) {
            _state.update { it.copy(sourceIndex = sourceIdx) }
        }
        val preferredName = current.qualities.getOrNull(current.qualityIndex)?.name
        resolveEpisode(
            episodeIndex = targetEpisodeIndex,
            autoplay = failed.autoplay,
            preferredQualityName = preferredName,
            preferredQualityIndex = current.qualityIndex,
            bypassPreload = true,
        )
        return true
    }

    /** 本集仍在播、但后台队列里的下一集预读出错：只清缓存与退避计数，不打断当前集。 */
    fun abortQueuedPreload(context: android.content.Context, failed: PlayRequest) {
        val current = _state.value
        val info = current.info ?: return
        val sourceIdx = current.playingSourceIndex.takeIf { it >= 0 } ?: current.sourceIndex
        val playSource = current.sources.getOrNull(sourceIdx) ?: return
        preloader.recordPreloadFailure(context, info.sourceKey, playSource.flag, failed.preloadCacheKey)
    }

    /** 供「播放信息」展示当前下一集预载/预缓/无缝入队的实时状态。 */
    fun preloadStatusText(): String = preloader.liveStatus

    /** 集成功进入 PREPARED 后清零当前线路的预载失败退避计数。 */
    fun onEpisodePlaybackReady() {
        val current = _state.value
        val info = current.info ?: return
        val source = current.sources.getOrNull(current.playingSourceIndex) ?: return
        preloader.markRouteHealthy(info.sourceKey, source.flag)
        val mark = "ok:${info.sourceKey}:${current.playingSourceIndex}:${current.playingEpisodeIndex}"
        if (lastPlayHealthMark != mark) {
            lastPlayHealthMark = mark
            com.github.tvbox.osc.mobile.data.health.SourceHealthStore.record(
                info.sourceKey, com.github.tvbox.osc.mobile.data.health.HealthEvent.PLAY, success = true,
            )
        }
    }

    override fun onCleared() {
        preloader.resetAll(appContextOrNull())
        super.onCleared()
    }

    private sealed interface ResolveOutcome {
        data class PushRedirect(val targetUrl: String) : ResolveOutcome
        data class Success(val payload: ResolvedEpisodePayload) : ResolveOutcome
        data class Failure(val message: String) : ResolveOutcome
    }

    /** 纯解析管线（无 UI / 历史 / 全局 VodInfo 副作用），前台起播与后台 L1 预加载共用。 */
    private suspend fun resolveEpisodePayload(
        sourceInfo: DetailInfo,
        sourceIndex: Int,
        playSource: PlaySource,
        episodeIndex: Int,
        episode: Episode,
        preferredQualityName: String?,
        preferredQualityIndex: Int,
        autoplay: Boolean,
        requestId: Int,
        resumeAt: Long,
        allowInteractiveChallenge: Boolean,
    ): ResolveOutcome {
        val createHistory = historyFactory
        val source = SourceViewModel().apply { setResolvePushDetails(false) }
        val result = source.playResult.request {
            withContext(Dispatchers.IO) { source.getPlay(sourceInfo.sourceKey, playSource.flag, "", episode.url, "") }
        } ?: return ResolveOutcome.Failure("解析播放地址失败")

        val rawUrl = result.optString("url", "")
        if (rawUrl.isEmpty()) return ResolveOutcome.Failure("没有拿到播放地址")

        var (playUrl, qualities) = parsePlayUrlAndQualities(rawUrl)
        val qualityIndex = refreshedQualityIndex(
            qualities.map { it.name }, preferredQualityName, preferredQualityIndex,
        )
        playUrl = qualities.getOrNull(qualityIndex)?.url ?: playUrl
        if (playUrl.startsWith("push://")) {
            return ResolveOutcome.PushRedirect(playUrl)
        }
        val resolved = com.github.tvbox.osc.mobile.data.push.MobilePlayResolver.resolve(
            result,
            sourceInfo.sourceKey,
            playSource.flag,
            playUrl,
            parseHeaders(result),
            allowInteractiveChallenge = allowInteractiveChallenge,
        )
        val pageUrl = playUrl
        playUrl = resolved.url
        val headers = resolved.headers
        qualities = if (resolved.parsed) emptyList() else qualities.map {
            it.copy(url = result.optString("playUrl") + it.url)
        }
        val extra = result.optJSONObject("extra")
        val responseLrc = result.optString("lrc").ifBlank {
            result.optString("lyric").ifBlank { extra?.optString("lrc").orEmpty() }
        }
        val isLive = result.optBoolean("isLive") || result.optBoolean("live") ||
            LivePlaybackPolicy.isLiveUrl(playUrl)
        val audioOnly = isAudioPlayback(result, playUrl) || responseLrc.isNotBlank()
        val qualityName = qualities.getOrNull(qualityIndex)?.name.orEmpty()
        val cacheKey = NextEpisodePreloadPolicy.stableCacheKey(
            sourceInfo.sourceKey, playSource.flag, episode.url, qualityName,
        )
        val candidateUrls = buildList {
            add(playUrl)
            qualities.forEach { add(it.url) }
        }
        val expiresAtMs = PlayUrlExpiry.computeExpiresAtMs(candidateUrls, System.currentTimeMillis())
        val subtitles = com.github.tvbox.osc.mobile.data.parseExternalSubtitles(result)
        val request = PlayRequest(
            segmentMedia = _state.value.tmdb?.let {
                SegmentMedia(it.tmdbId, it.isMovie, sourceInfo.sourceKey, playSource, sourceInfo.name, episodeIndex)
            },
            historyApi = sourceInfo.historyApi,
            historyEntry = createHistory?.invoke()?.apply { recordEpisode(playSource, episodeIndex) },
            title = "${sourceInfo.name} · ${episode.name}",
            url = playUrl,
            headers = headers,
            danmaku = result.optString("danmaku").ifBlank {
                result.optJSONObject("extra")?.optString("danmaku").orEmpty()
            },
            subtitle = subtitles.firstOrNull()?.url.orEmpty(),
            externalSubtitles = subtitles,
            poster = result.optString("pic").ifBlank {
                result.optString("cover").ifBlank { extra?.optString("pic").orEmpty() }
            },
            lrc = responseLrc,
            singer = result.optString("singer").ifBlank {
                extra?.optString("singer").orEmpty()
            },
            audioOnly = audioOnly,
            isLive = isLive,
            autoplay = autoplay,
            startPositionMs = resumeAt,
            requestId = requestId,
            parseFrom = resolved.from,
            origin = if (resolved.switchable) PlayOrigin(
                sourceKey = sourceInfo.sourceKey,
                flag = playSource.flag,
                pageUrl = pageUrl,
                click = result.optString("click"),
            ) else null,
        )
        return ResolveOutcome.Success(
            ResolvedEpisodePayload(
                sourceIndex = sourceIndex,
                episodeIndex = episodeIndex,
                sourceKey = sourceInfo.sourceKey,
                flag = playSource.flag,
                episodeUrl = episode.url,
                episodeName = episode.name,
                qualities = qualities,
                qualityIndex = qualityIndex,
                request = request,
                expiresAtMs = expiresAtMs,
                cacheKey = cacheKey,
                adaptive = NextEpisodePreloadPolicy.isAdaptiveStream(playUrl, headers),
                precacheEligible = NextEpisodePreloadPolicy.isPrecacheEligible(playUrl, headers, isLive),
            ),
        )
    }

    /** Refresh signed live URLs while retaining the selected quality in the new response. */
    fun refreshLivePlayback(active: PlayRequest): Boolean {
        if (!active.isLive) return false
        val current = _state.value
        // A user may switch engines again while this or another episode is resolving.
        // Its result will use the latest engine; do not reopen the previous signed URL.
        if (current.resolving) return true
        val playing = current.inlinePlay ?: return false
        if (playing.requestId != active.requestId || playing.url != active.url ||
            current.sourceIndex != current.playingSourceIndex || current.info == null ||
            current.currentSource?.episodes?.getOrNull(current.playingEpisodeIndex) == null
        ) return false
        resolveEpisode(
            current.playingEpisodeIndex,
            active.autoplay,
            current.qualities.getOrNull(current.qualityIndex)?.name,
            current.qualityIndex,
            bypassPreload = true,
        )
        return true
    }

    private fun resolveEpisode(
        episodeIndex: Int,
        autoplay: Boolean,
        preferredQualityName: String? = null,
        preferredQualityIndex: Int = 0,
        bypassPreload: Boolean = false,
        recovering: Boolean = false,
    ) {
        val current = _state.value
        val sourceInfo = current.info ?: return
        val playSource = current.currentSource ?: return
        val episode = playSource.episodes.getOrNull(episodeIndex) ?: return
        val target = Triple(sourceInfo.sourceKey, playSource.flag, episode.url)
        if (current.resolving && resolvingTarget == target) return

        val requestId = ++playRequestId
        playJob?.cancel()
        resolvingTarget = target
        _state.update { it.copy(episodeIndex = episodeIndex, resolving = true) }
        val appCtx = appContextOrNull()
        val preloadTarget = NextEpisodePreloader.TargetKey(
            sourceKey = sourceInfo.sourceKey,
            flag = playSource.flag,
            sourceIndex = current.sourceIndex,
            episodeIndex = episodeIndex,
            episodeUrl = episode.url,
            preferredQualityName = preferredQualityName,
            preferredQualityIndex = preferredQualityIndex,
        )
        playJob = viewModelScope.launch {
            var resumeAt = 0L
            try {
                // 续播：只有要起的这一集正好是进页面时从 Room 恢复的那一集，才带起播定位，
                // 用一次即清，手动切集不会带着旧进度。自动换源也走这条带回失败位置。
                resumeAt = if (pendingResumeSource == current.sourceIndex && pendingResumeEpisode == episodeIndex) {
                    pendingResumePosition
                } else {
                    0L
                }

                // 优先消费 L1/L2 预加载结果（或合并在途解析请求）
                val preloaded = if (!bypassPreload && appCtx != null) {
                    preloader.consumeOrAwait(appCtx, preloadTarget)
                } else null
                if (requestId != playRequestId) return@launch
                if (preloaded != null) {
                    pendingResumePosition = 0L
                    appCtx?.let { preloader.onEpisodeActivated(it, preloaded.request.preloadCacheKey) }
                    val readyRequest = preloaded.request.copy(
                        autoplay = autoplay,
                        startPositionMs = resumeAt,
                        requestId = requestId,
                    )
                    _state.update {
                        it.copy(
                            qualities = preloaded.qualities,
                            qualityIndex = if (preloaded.qualities.isEmpty()) 0 else preloaded.qualityIndex,
                            playingSourceIndex = current.sourceIndex,
                            playingEpisodeIndex = episodeIndex,
                            episodeIndex = episodeIndex,
                            inlinePlay = readyRequest,
                        )
                    }
                    return@launch
                }

                // 未命中预载（如手动跳集）：清理旧槽位，走实时解析
                preloader.cancelPending(appCtx, evictReady = true)
                when (val outcome = resolveEpisodePayload(
                    sourceInfo = sourceInfo,
                    sourceIndex = current.sourceIndex,
                    playSource = playSource,
                    episodeIndex = episodeIndex,
                    episode = episode,
                    preferredQualityName = preferredQualityName,
                    preferredQualityIndex = preferredQualityIndex,
                    autoplay = autoplay,
                    requestId = requestId,
                    resumeAt = resumeAt,
                    allowInteractiveChallenge = true,
                )) {
                    is ResolveOutcome.Failure -> {
                        if (requestId != playRequestId) return@launch
                        if (!autoplay || !recover(_state.value, resumeAt)) {
                            _state.update { it.copy(message = outcome.message) }
                        }
                    }
                    is ResolveOutcome.PushRedirect -> {
                        if (requestId != playRequestId) return@launch
                        val pushUrl = outcome.targetUrl
                        val redirectTarget = pushUrl.removePrefix("push://").trim()
                        if (redirectTarget.isEmpty() || redirectTarget == sourceInfo.id ||
                            pushRedirects.size >= 8 || !pushRedirects.add(pushUrl)
                        ) {
                            _state.update { it.copy(message = "推送地址为空或出现循环跳转") }
                            return@launch
                        }
                        val pushSource = ApiConfig.get().getSource(sourceInfo.sourceKey)?.takeIf { it.isPush }
                            ?: ApiConfig.get().pushSourceBean
                        pendingTmdbMeta = null
                        _state.value = DetailUiState(phase = LoadPhase.Loading, episodeDisplayMode = _state.value.episodeDisplayMode)
                        fetch(pushSource.key, pushUrl, pushSource.name, openingItem = VodItem(
                            id = pushUrl, name = sourceInfo.name, pic = sourceInfo.pic, note = "",
                            year = 0, type = "推送", area = "", sourceKey = pushSource.key, tag = "",
                        ), requestedAutoplay = autoplay)
                    }
                    is ResolveOutcome.Success -> {
                        if (requestId != playRequestId) return@launch
                        pendingResumePosition = 0L
                        val payload = outcome.payload
                        if (appCtx != null) preloader.onEpisodeActivated(appCtx, null)
                        _state.update {
                            it.copy(
                                qualities = payload.qualities,
                                qualityIndex = if (payload.qualities.isEmpty()) 0 else payload.qualityIndex,
                                playingSourceIndex = current.sourceIndex,
                                playingEpisodeIndex = episodeIndex,
                                episodeIndex = episodeIndex,
                                inlinePlay = if (recovering) payload.request.copy(recoveringPlayback = true) else payload.request,
                            )
                        }
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (requestId == playRequestId && (!autoplay || !recover(_state.value, resumeAt))) _state.update {
                    it.copy(message = error.message?.takeIf(String::isNotBlank) ?: "解析播放地址失败")
                }
            } finally {
                if (requestId == playRequestId) {
                    resolvingTarget = null
                    _state.update { it.copy(resolving = false) }
                }
            }
        }
    }
    /**
     * 切画质：不重新请求 spider，直接换当前集的播放地址重新起播；
     * 换线路/换集时列表会重置。
     */
    fun selectQuality(index: Int) {
        resetFallback()
        val current = _state.value
        val quality = current.qualities.getOrNull(index) ?: return
        val request = current.inlinePlay ?: return
        if (index == current.qualityIndex && request.url == quality.url) return
        preloader.cancelPending(appContextOrNull(), evictReady = true)
        _state.update { it.copy(qualityIndex = index) }
        // 同集同弹幕同字幕，只换地址；PlayerSession 切址会自动带进度
        _state.update {
            it.copy(inlinePlay = request.copy(url = quality.url, startPositionMs = 0L))
        }
    }

    /**
     * playerContent 的 url 数组解析：偶数长度 ≥4 的 ["画质名","url",...] 成对数组为多画质，返回画质列表并播第一个；
     * 其余数组形态（含不成对/单项）取第一个含 http 的项直接播。
     */
    private fun parsePlayUrlAndQualities(rawUrl: String): Pair<String, List<QualityItem>> {
        if (!rawUrl.startsWith("[") || !rawUrl.endsWith("]")) return rawUrl to emptyList()
        return try {
            val array = JSONArray(rawUrl)
            val items = ArrayList<QualityItem>()
            var i = 0
            while (i + 1 < array.length()) {
                val name = array.optString(i).trim()
                val url = array.optString(i + 1).trim()
                if (name.isNotEmpty() && url.isNotEmpty()) items.add(QualityItem(name, url))
                i += 2
            }
            if (array.length() >= 4 && array.length() % 2 == 0 && items.size > 1) {
                items.first().url to items
            } else {
                // 不成对的单数组：找第一个像播放地址的项（TV firstUrlByArray 找含 http 的）
                val fallback = (0 until array.length())
                    .map { array.optString(it).trim() }
                    .firstOrNull { it.contains("http") }
                    ?: array.optString(0).trim()
                fallback to emptyList()
            }
        } catch (_: Throwable) {
            rawUrl to emptyList()
        }
    }

    /** 解析结果里的外挂字幕地址，字段在不同源里叫法不一 */
    private data class EpisodeVisualMeta(
        val subtitle: String = "",
        val desc: String = "",
        val pic: String = "",
        val cover: String = "",
    )

    /** vodFlags/vod_flags：每条线路的 episodes 保留源自带的副标题和分级图片。 */
    private fun parseEpisodeVisualMetadata(raw: String?): List<List<EpisodeVisualMeta>> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val root = if (raw.trimStart().startsWith("[")) JSONArray(raw) else JSONObject(raw)
            val sources = when (root) {
                is JSONArray -> root
                is JSONObject -> root.optJSONArray("sources")
                    ?: root.optJSONArray("playSources")
                    ?: root.optJSONArray("vodFlags")
                    ?: root.optJSONArray("vod_flags")
                    ?: JSONArray().put(root)
                else -> JSONArray()
            }
            List(sources.length()) { sourceIndex ->
                val source = sources.optJSONObject(sourceIndex)
                val episodes = source?.optJSONArray("episodes")
                    ?: source?.optJSONArray("items")
                    ?: JSONArray()
                List(episodes.length()) { episodeIndex ->
                    val item = episodes.optJSONObject(episodeIndex)
                    EpisodeVisualMeta(
                        subtitle = item?.optString("subtitle").orEmpty(),
                        desc = item?.optString("desc").orEmpty(),
                        pic = item?.optString("pic").orEmpty(),
                        cover = item?.optString("cover").orEmpty(),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun isAudioPlayback(result: JSONObject, url: String): Boolean {
        val format = result.optString("format").lowercase()
        if (format.startsWith("audio/") || format.contains("audio") || format.contains("mp3")) return true
        val extra = result.optJSONObject("extra")
        if (extra?.optBoolean("audioOnly", false) == true || extra?.optBoolean("audio_only", false) == true) return true
        val path = url.substringBefore('?').lowercase()
        return listOf(".mp3", ".flac", ".m4a", ".aac", ".wav", ".ogg", ".opus")
            .any(path::endsWith) || path.startsWith("mp3://")
    }

    private fun parseHeaders(json: JSONObject): Map<String, String> {
        val headers = playHeaders(json).toMutableMap()
        // ExoMediaSourceHelper 靠这个内部头识别 HLS/DASH，spider 的 format 转过来
        val format = json.optString("format").trim()
        if (format.isNotEmpty()) headers[ExoMediaSourceHelper.HEADER_FORMAT] = format
        return headers
    }

    /** 站源名，详情页头部标签用 */
    fun sourceNameOf(key: String): String = ApiConfig.get().getSource(key)?.name.orEmpty()

    // ---- 收藏 / 播放历史（RoomDataManger） ----

    private var favoriteObserver: Job? = null
    private var favoriteWrite: Job? = null

    private fun checkFavorite() {
        favoriteObserver?.cancel()
        val info = _state.value.info ?: return
        favoriteObserver = viewModelScope.launch {
            AppDataManager.get().vodCollectDao.observeSaved(info.sourceKey, info.id).asFlow().collect { saved ->
                _state.update { current ->
                    if (current.info?.id == info.id && current.info.sourceKey == info.sourceKey) current.copy(isFavorite = saved) else current
                }
            }
        }
    }

    fun toggleFavorite() {
        val info = _state.value.info ?: return
        val vodInfo = lastVodInfo ?: VodInfo().apply {
            id = info.id
            name = info.name
            pic = info.pic
            sourceKey = info.sourceKey
        }
        val saved = !_state.value.isFavorite
        _state.update { it.copy(isFavorite = saved) }
        val previous = favoriteWrite
        favoriteWrite = viewModelScope.launch(Dispatchers.IO) {
            previous?.join()
            RoomDataManger.setVodCollect(info.sourceKey, vodInfo, saved)
        }
    }

    private fun com.github.tvbox.osc.bean.Movie.Video.toVodItem(sourceKey: String) = VodItem(
        id = id.orEmpty(),
        name = name.orEmpty(),
        pic = pic.orEmpty(),
        note = note.orEmpty(),
        year = year,
        type = type.orEmpty(),
        area = area.orEmpty(),
        sourceKey = sourceKey,
        tag = tag.orEmpty(),
        yearText = yearText.orEmpty(),
        action = action,
    )

    private fun ensureEpisodeMeta() {
        episodeMetaJob?.cancel()
        val detail = _state.value
        val tmdb = detail.tmdb?.takeUnless { it.isMovie } ?: return
        val source = detail.currentSource ?: return
        val generation = detailRequestId
        episodeMetaJob = viewModelScope.launch {
            try {
                val titles = loadEpisodeMetadata(tmdb.tmdbId, source, detail.info?.name.orEmpty())
                if (generation == detailRequestId && _state.value.currentSource === source) {
                    _state.update { it.copy(episodeMeta = titles) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                android.util.Log.w("DetailVM", "TMDB episode metadata unavailable for TV ${tmdb.tmdbId}", error)
            }
        }
    }
}

private const val EPISODE_DISPLAY_MODE_KEY = "detailEpisodeDisplayMode"
