package dev.aaa1115910.biliapi.entity.season

/**
 * 「我的追番」里的一部。
 *
 * @param typeName 番剧、国创、电影…
 * @param latest 最新一话的短名，例如 `16`
 * @param latestText 服务器的说法，例如「更新至第16话」「全12话」
 * @param latestAt 最新一话什么时候出的，秒；没读到是 0
 * @param progressText 看到哪里，例如「看到第7话 12:03」；没看过是空的
 */
data class FollowedSeason(
    val seasonId: Int,
    val title: String,
    val cover: String,
    val typeName: String,
    val areas: List<String>,
    val styles: List<String>,
    val finished: Boolean,
    val latest: String,
    val latestText: String,
    val latestAt: Long,
    val progressText: String,
    val status: FollowingSeasonStatus,
) {
    /** 看到第几话，例如 `7`；没看过，或者原文里没写话数时为空 */
    val watched: String? get() = EpisodeRegex.find(progressText)?.groupValues?.get(1)

    val neverWatched: Boolean get() = progressText.isBlank()

    /** 最新一话还没看到。看到哪里读不明白时按没有算 */
    val hasUnseen: Boolean
        get() {
            if (latest.isBlank()) return false
            if (neverWatched) return true
            val seen = watched ?: return false
            val seenNumber = seen.toFloatOrNull()
            val latestNumber = latest.toFloatOrNull()
            return if (seenNumber != null && latestNumber != null) latestNumber > seenNumber else seen != latest
        }

    private companion object {
        val EpisodeRegex = Regex("""第\s*(\S+?)\s*[话集期]""")
    }
}

/** 追没追一部作品。[status] 是 [FollowingSeasonStatus.All] 表示追了，但不知道是哪一档 */
data class SeasonFollowState(
    val followed: Boolean,
    val status: FollowingSeasonStatus = FollowingSeasonStatus.All,
)
