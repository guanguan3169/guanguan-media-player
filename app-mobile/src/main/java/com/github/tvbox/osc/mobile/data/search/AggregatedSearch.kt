package com.github.tvbox.osc.mobile.data.search

import com.github.tvbox.osc.mobile.data.EpisodeNumber
import com.github.tvbox.osc.mobile.data.VodItem

/**
 * 聚合搜索去重与质量排序（搬上游 d34e6e8c + 50176c88，适配 SYMPL）。
 *
 * 搜索页「全部」把同一作品（规范化标题 + 年份 + 季号）跨源合并成一组，
 * 只展示代表条目并标注「N 个源 · 最高画质 · 更新至 X 集」。
 * 组内全部条目保留，各站源页签结果完整——合并不丢结果，只是「全部」不平铺重复。
 *
 * 保守原则：年份明确不同绝不合并；年份缺失只在候选组唯一时并入；
 * 季号不同不合并；文件夹/分类/action 入口不参与合并。
 *
 * SYMPL 没有上游 history 包的 normalizeTitle/seasonOf，本地实现：
 * 季号复用 EpisodeNumber.season，标题规范化去掉画质/季号/标点空白后比对。
 */
data class AggregatedGroup(
    val key: String,
    /** 代表条目：组内健康分/画质/集数/海报综合最优，点击默认进它 */
    val representative: VodItem,
    /** 组内全部条目，按代表分降序 */
    val items: List<VodItem>,
    val sourceCount: Int,
    val bestQuality: String,
    val maxEpisode: Int,
    val finished: Boolean,
    val score: Double,
) {
    /** 卡片副标题，如「5 个源 · 4K · 更新至 24 集」 */
    val summary: String
        get() = buildList {
            if (sourceCount > 1) add("$sourceCount 个源")
            if (bestQuality.isNotEmpty()) add(bestQuality)
            when {
                finished && maxEpisode > 0 -> add("全 $maxEpisode 集")
                finished -> add("已完结")
                maxEpisode > 0 -> add("更新至 $maxEpisode 集")
            }
        }.joinToString(" · ")
}

object AggregatedSearch {

    fun group(
        items: List<VodItem>,
        keyword: String,
        actionSources: Set<String> = emptySet(),
        healthScore: (String) -> Int = { 50 },
    ): List<AggregatedGroup> {
        if (items.isEmpty()) return emptyList()
        val kw = normalizeTitle(keyword)
        val healthCache = HashMap<String, Int>()
        val health: (String) -> Int = { key -> healthCache.getOrPut(key) { healthScore(key) } }
        val metrics = HashMap<VodItem, Pair<Int, Int>>()
        fun metric(item: VodItem): Pair<Int, Int> =
            metrics.getOrPut(item) { qualityRank(item) to episodeOf(item) }

        val groups = LinkedHashMap<String, MutableList<VodItem>>()
        val pendingNoYear = ArrayList<Pair<String, VodItem>>()
        // 每个标题+季号只记录一个明确年份，空串表示多个年份有歧义（50176c88）
        val uniqueYear = HashMap<String, String>()
        for (item in items) {
            val title = normalizeTitle(item.name)
            if (title.isEmpty() || item.isCategoryEntry || item.tag == "action" ||
                !item.action.isNullOrBlank() || item.sourceKey in actionSources
            ) {
                groups.getOrPut("solo:${item.sourceKey}:${item.id}") { mutableListOf() } += item
                continue
            }
            val identity = "title:$title:s${seasonOf(item.name)}"
            if (item.year <= 0) {
                pendingNoYear += identity to item
                continue
            }
            val key = "$identity:${item.year}"
            val previous = uniqueYear[identity]
            uniqueYear[identity] = if (previous == null || previous == key) key else ""
            groups.getOrPut(key) { mutableListOf() } += item
        }
        for ((identity, item) in pendingNoYear) {
            val key = uniqueYear[identity].orEmpty().ifEmpty { "$identity:0" }
            groups.getOrPut(key) { mutableListOf() } += item
        }

        return groups.map { (key, list) ->
            val deduped = list.distinctBy { it.sourceKey to it.id }
            val ranked = deduped.sortedByDescending { itemScore(it, health, metric(it)) }
            val rep = ranked.first()
            val bestQuality = deduped.maxByOrNull { metric(it).first }
                ?.let { qualityLabel(it) }.orEmpty()
            val maxEpisode = deduped.maxOf { metric(it).second }
            val finished = deduped.any { isFinished(it) }
            val sourceCount = deduped.map { it.sourceKey }.distinct().size
            AggregatedGroup(
                key = key,
                representative = rep,
                items = ranked,
                sourceCount = sourceCount,
                bestQuality = bestQuality,
                maxEpisode = maxEpisode,
                finished = finished,
                score = groupScore(rep, sourceCount, kw, health, metric(rep)),
            )
        }.sortedByDescending { it.score }
    }

    /** 标题规范化：去标签、季号、画质词、年份括号与标点空白，小写比对。 */
    internal fun normalizeTitle(raw: String): String {
        var text = raw.replace(TAG_PATTERN, " ").lowercase()
        text = SEASON_PATTERN.replace(text, " ")
        text = QUALITY_WORDS.replace(text, " ")
        text = BRACKET_YEAR.replace(text, " ")
        return text.replace(NON_WORD, "")
    }

    internal fun seasonOf(name: String): Int = EpisodeNumber.season(name) ?: 1

    private fun groupScore(
        rep: VodItem, sourceCount: Int, kw: String,
        healthScore: (String) -> Int, metric: Pair<Int, Int>,
    ): Double {
        val title = normalizeTitle(rep.name)
        var s = when {
            kw.isEmpty() -> 0.0
            title == kw -> 100.0
            title.startsWith(kw) -> 60.0
            title.contains(kw) -> 30.0
            else -> 0.0
        }
        s += minOf(sourceCount, 10) * 2.0
        s += metric.first * 1.5
        s += minOf(metric.second, 100) * 0.05
        s += healthScore(rep.sourceKey) * 0.1
        if (rep.pic.isNotBlank()) s += 2.0
        return s
    }

    private fun itemScore(item: VodItem, healthScore: (String) -> Int, metric: Pair<Int, Int>): Double =
        healthScore(item.sourceKey) * 1.0 +
            metric.first * 4.0 +
            minOf(metric.second, 100) * 0.1 +
            if (item.pic.isNotBlank()) 3.0 else 0.0

    internal fun qualityRank(item: VodItem): Int {
        val text = (item.name + " " + item.note).lowercase()
        return when {
            CAM_PATTERN.containsMatchIn(text) -> -2
            UHD_PATTERN.containsMatchIn(text) -> 5
            BLURAY_PATTERN.containsMatchIn(text) -> 4
            text.contains("1080") -> 3
            HD_PATTERN.containsMatchIn(text) -> 2
            SD_PATTERN.containsMatchIn(text) -> 1
            else -> 0
        }
    }

    internal fun qualityLabel(item: VodItem): String {
        val text = (item.name + " " + item.note).lowercase()
        return when {
            UHD_LABEL_PATTERN.containsMatchIn(text) -> "4K"
            text.contains("原盘") -> "原盘"
            BLURAY_LABEL_PATTERN.containsMatchIn(text) -> "蓝光"
            text.contains("1080") -> "1080P"
            text.contains("720") -> "720P"
            else -> ""
        }
    }

    internal fun episodeOf(item: VodItem): Int {
        val text = item.note + " " + item.name
        for (p in EPISODE_PATTERNS) {
            val n = p.find(text)?.groupValues?.get(1)?.toIntOrNull() ?: continue
            if (n in 1..2000) return n
        }
        return 0
    }

    internal fun isFinished(item: VodItem): Boolean =
        FINISHED_PATTERN.containsMatchIn(item.note + item.name)

    private val TAG_PATTERN = Regex("<[^>]+>")
    private val SEASON_PATTERN = Regex("第\\s*[0-9零〇一二三四五六七八九十百两]+\\s*季|(?i)(?<![a-z0-9])s(?:eason)?\\s*\\d{1,3}(?!\\d)")
    private val QUALITY_WORDS = Regex("(?i)4k|2160p?|1080p?|720p?|480p?|蓝光|原盘|高清|标清|枪版|抢先版?|杜比|dolby|bluray|bdrip|web-?dl|hdr")
    private val BRACKET_YEAR = Regex("[\\[【(（]\\s*(?:19|20)\\d{2}\\s*[\\]】)）]")
    private val NON_WORD = Regex("[^\\p{L}\\p{N}]")
    private val CAM_PATTERN = Regex("枪版|\\bts\\b|tc版|抢先")
    private val UHD_PATTERN = Regex("4k|2160|原盘|杜比|dolby")
    private val BLURAY_PATTERN = Regex("蓝光|bluray|bdrip")
    private val HD_PATTERN = Regex("720|高清|\\bhd\\b")
    private val SD_PATTERN = Regex("480|标清|\\bsd\\b")
    private val UHD_LABEL_PATTERN = Regex("4k|2160")
    private val BLURAY_LABEL_PATTERN = Regex("蓝光|bluray")
    private val FINISHED_PATTERN = Regex("完结|全\\d+集|已完")
    private val EPISODE_PATTERNS = listOf(
        Regex("更新至\\s*(\\d+)"),
        Regex("全\\s*(\\d+)\\s*集"),
        Regex("第\\s*(\\d+)\\s*集"),
        Regex("(?i)\\bep\\s*(\\d+)\\b"),
    )
}
