package com.github.mytv.bv.ui.feature.search

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.github.mytv.bv.appui.R

/** 输入框里填的不是搜索词，而是能直接打开的东西。 */
internal sealed interface SearchTarget {
    /** 视频、番剧、直播间、空间、动态的链接，或 b23.tv 短链接 */
    data class Link(val url: String) : SearchTarget

    /** 专栏 */
    data class Article(val id: Long) : SearchTarget
    data class User(val mid: Long) : SearchTarget
    data class Room(val id: Long) : SearchTarget
}

private val urlRegex =
    Regex("""(?:https?://)?(?:[\w-]+\.)*(?:bilibili\.com|b23\.tv|bili2233\.cn)/[^\s\u4e00-\u9fff，。）】]+""", RegexOption.IGNORE_CASE)
private val shortLinkRegex = Regex("""^https?://(?:www\.)?(?:b23\.tv|bili2233\.cn)/""", RegexOption.IGNORE_CASE)
private val articleUrlRegex = Regex("""/read/(?:cv|mobile/|native\?id=)(\d+)""", RegexOption.IGNORE_CASE)
private val bvRegex = Regex("""bv(1[0-9A-Za-z]{9})""", RegexOption.IGNORE_CASE)
private val codeRegex = Regex("""(av|ss|ep|cv)(\d{1,18})""", RegexOption.IGNORE_CASE)
private val uidRegex = Regex("""uid\s*[:：]?\s*(\d{1,18})""", RegexOption.IGNORE_CASE)

/** 一眼就能确定要打开什么：链接（可以混在分享文字里）、BV / av / ss / ep / cv 号、`UID:123`。 */
internal fun directTarget(input: String): SearchTarget? {
    val text = input.trim()
    urlRegex.find(text)?.let { match ->
        val url = match.value.let { if (it.startsWith("http", ignoreCase = true)) it else "https://$it" }
        val article = articleUrlRegex.find(url)?.groupValues?.get(1)?.toLongOrNull()
        return if (article != null) SearchTarget.Article(article) else SearchTarget.Link(url)
    }
    bvRegex.matchEntire(text)?.let { return SearchTarget.Link("https://www.bilibili.com/video/BV${it.groupValues[1]}") }
    codeRegex.matchEntire(text)?.let { match ->
        val (kind, id) = match.destructured
        return when (kind.lowercase()) {
            "av" -> SearchTarget.Link("https://www.bilibili.com/video/av$id")
            "cv" -> SearchTarget.Article(id.toLong())
            else -> SearchTarget.Link("https://www.bilibili.com/bangumi/play/${kind.lowercase()}$id")
        }
    }
    return uidRegex.matchEntire(text)?.let { SearchTarget.User(it.groupValues[1].toLong()) }
}

/** 联想列表最上面的直达项。纯数字分不清是 UID 还是房间号，两个都列出来，也照样能搜。 */
internal fun searchTargets(input: String): List<SearchTarget> {
    directTarget(input)?.let { return listOf(it) }
    val number = input.trim().takeIf { text -> text.length <= 18 && text.isNotEmpty() && text.all { it in '0'..'9' } }
        ?.toLong()?.takeIf { it > 0L } ?: return emptyList()
    return buildList {
        add(SearchTarget.User(number))
        if (number <= Int.MAX_VALUE) add(SearchTarget.Room(number))
    }
}

internal val SearchTarget.isShortLink: Boolean
    get() = this is SearchTarget.Link && shortLinkRegex.containsMatchIn(url)

internal val SearchTarget.icon: Int
    get() = when (this) {
        is SearchTarget.Link -> R.drawable.ic_link_24
        is SearchTarget.Article -> R.drawable.ic_article_24
        is SearchTarget.User -> R.drawable.ic_person_24
        is SearchTarget.Room -> R.drawable.ic_live_tv_24
    }

@Composable
internal fun SearchTarget.label(): String = when (this) {
    is SearchTarget.Link -> stringResource(R.string.search_open_link)
    is SearchTarget.Article -> stringResource(R.string.search_open_article, id.toString())
    is SearchTarget.User -> stringResource(R.string.search_open_uid, mid.toString())
    is SearchTarget.Room -> stringResource(R.string.search_open_room, id.toString())
}
