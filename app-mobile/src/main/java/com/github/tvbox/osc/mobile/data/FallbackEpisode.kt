package com.github.tvbox.osc.mobile.data

/**
 * 自动换源时跨线路/跨站定位同一集（搬上游 70e785c8）。
 * 不用列表下标定位；缺集、重复集号或季度不明确时返回 null，让用户手动选择。
 */
internal class FallbackEpisode(name: String, title: String, private val count: Int) {
    private val label = name.trim()
    private val number: Int? = EpisodeNumber.parse(label)
    private val titleSeason: Int? = EpisodeNumber.season(title)
    private val season: Int? = EpisodeNumber.season(label) ?: titleSeason

    fun find(names: List<String>): Int? {
        if (number == null && label.isBlank()) return null
        return names.indices.singleOrNull { index ->
            val candidate = names[index].trim()
            val otherSeason = EpisodeNumber.season(candidate) ?: titleSeason
            if ((season ?: 1) != (otherSeason ?: 1)) return@singleOrNull false
            if (number != null) EpisodeNumber.parse(candidate) == number
            else candidate == label && (count == 1) == (names.size == 1)
        }
    }
}
