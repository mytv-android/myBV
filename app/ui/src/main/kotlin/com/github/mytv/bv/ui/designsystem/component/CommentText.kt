package com.github.mytv.bv.ui.designsystem.component

import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em
import coil.compose.AsyncImage
import dev.aaa1115910.biliapi.entity.reply.Comment

/** 正文里可以点的东西。 */
sealed interface CommentTarget {
    data class User(val mid: Long, val name: String) : CommentTarget

    /** 视频里的时间点 */
    data class Time(val label: String, val positionMs: Long) : CommentTarget
    data class Link(val label: String, val url: String) : CommentTarget
    data class Search(val word: String) : CommentTarget
}

/** 正文里的一段特殊文字：表情（[target] 为 null）或可点的内容。 */
internal class CommentSpan(val start: Int, val end: Int, val label: String, val target: CommentTarget?)

private val urlRegex = Regex("""(?:https?://|bilibili://|b23\.tv/)[^\s<>"'，。！？；：、（）【】《》「」『』]+""")
private val videoIdRegex = Regex("""(?<![0-9A-Za-z/])(?:BV1[0-9A-Za-z]{9}|[aA][vV]\d{4,})(?![0-9A-Za-z])""")
private val timeRegex = Regex("""(?<![\d:：.])(?:(\d{1,2})[:：])?(\d{1,3})[:：]([0-5]\d)(?![\d:：])""")

/**
 * 找出正文里的表情、@、链接、BV 号和时间点，按位置排好、互不重叠。
 *
 * @param timeLinks 评论属于正在看的视频时才把时间点变成可点
 */
internal fun Comment.spans(timeLinks: Boolean): List<CommentSpan> =
    findSpans(text, emotes.map { it.text }, links, mentions, timeLinks)

private fun findSpans(
    text: String,
    emotes: Collection<String>,
    links: List<Comment.Link> = emptyList(),
    mentions: Map<String, Long> = emptyMap(),
    timeLinks: Boolean = false,
): List<CommentSpan> {
    val spans = mutableListOf<CommentSpan>()
    fun add(start: Int, end: Int, label: String, target: CommentTarget?) {
        if (start < end && spans.none { start < it.end && it.start < end }) {
            spans += CommentSpan(start, end, label, target)
        }
    }

    fun each(word: String, block: (Int, Int) -> Unit) {
        if (word.isEmpty()) return
        var index = text.indexOf(word)
        while (index >= 0) {
            block(index, index + word.length)
            index = text.indexOf(word, index + word.length)
        }
    }
    emotes.forEach { emote -> each(emote) { start, end -> add(start, end, emote, null) } }
    links.sortedByDescending { it.key.length }.forEach { link ->
        // BV 号、网址显示成服务器给的标题，热词保持原样
        val label = link.title.takeIf { it.isNotBlank() && !link.isSearch } ?: link.key
        val target = if (link.isSearch) CommentTarget.Search(link.key) else CommentTarget.Link(label, link.url)
        each(link.key) { start, end -> add(start, end, label, target) }
    }
    mentions.entries.sortedByDescending { it.key.length }.forEach { (name, mid) ->
        if (name.isNotEmpty()) each("@$name") { start, end ->
            add(start, end, "@$name", CommentTarget.User(mid, name))
        }
    }
    urlRegex.findAll(text).forEach { match ->
        val url = match.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}')
        add(
            match.range.first, match.range.first + url.length, url,
            CommentTarget.Link(url, if (url.startsWith("b23.tv")) "https://$url" else url),
        )
    }
    videoIdRegex.findAll(text).forEach { match ->
        add(
            match.range.first, match.range.last + 1, match.value,
            CommentTarget.Link(match.value, "https://www.bilibili.com/video/${match.value}"),
        )
    }
    if (timeLinks) timeRegex.findAll(text).forEach { match ->
        val (hours, minutes, seconds) = match.destructured
        val total = (hours.toLongOrNull() ?: 0L) * 3600 + minutes.toLong() * 60 + seconds.toLong()
        add(match.range.first, match.range.last + 1, match.value, CommentTarget.Time(match.value, total * 1000L))
    }
    return spans.sortedBy { it.start }
}

/** 正文里全部可点的内容，去重。电视上焦点进不了正文，放进长按菜单。 */
internal fun Comment.targets(timeLinks: Boolean): List<CommentTarget> =
    spans(timeLinks).mapNotNull { it.target }.distinct()

/**
 * 拼出带表情和链接的正文。
 *
 * @param prefix 前面加的名字，楼中楼预览用
 * @param onTarget 为 null 时只变色不可点
 */
internal fun Comment.annotatedText(
    linkColor: Color,
    timeLinks: Boolean,
    prefix: String? = null,
    onTarget: ((CommentTarget) -> Unit)? = null,
): AnnotatedString = buildSpans(text, spans(timeLinks), SpanStyle(color = linkColor), prefix, onTarget)

/**
 * 私信、系统通知的正文：表情、网址和 BV 号，没有评论特有的 @ 和热词。
 *
 * @param emotes 正文里可能出现的表情文字，图片由调用方的 inlineContent 给
 */
internal fun plainRichText(
    text: String,
    emotes: Collection<String>,
    linkStyle: SpanStyle,
    onTarget: ((CommentTarget) -> Unit)?,
): AnnotatedString = buildSpans(text, findSpans(text, emotes), linkStyle, prefix = null, onTarget = onTarget)

/** 私信、系统通知正文里可点的内容。 */
internal fun plainTargets(text: String): List<CommentTarget> =
    findSpans(text, emptyList()).mapNotNull { it.target }.distinct()

private fun buildSpans(
    text: String,
    spans: List<CommentSpan>,
    style: SpanStyle,
    prefix: String?,
    onTarget: ((CommentTarget) -> Unit)?,
): AnnotatedString {
    return buildAnnotatedString {
        if (prefix != null) withStyle(style) { append(prefix) }
        var index = 0
        spans.forEach { span ->
            append(text, index, span.start)
            val target = span.target
            when {
                target == null -> appendInlineContent(span.label, span.label)
                onTarget == null -> withStyle(style) { append(span.label) }
                else -> withLink(LinkAnnotation.Clickable(span.label, TextLinkStyles(style)) { onTarget(target) }) {
                    append(span.label)
                }
            }
            index = span.end
        }
        append(text, index, text.length)
    }
}

/** 表情的占位和图片，配合 [annotatedText] 用。 */
internal fun List<Comment.Emote>.inlineContent(): Map<String, InlineTextContent> = associate { emote ->
    val size = (emote.size.fontSize / 13f).em
    emote.text to InlineTextContent(
        Placeholder(width = size, height = size, placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter)
    ) { AsyncImage(model = emote.url, contentDescription = emote.text) }
}

/** 点赞数、回复数的缩写：3.1万、2亿。 */
internal fun compactCount(count: Long): String = when {
    count >= 100_000_000L -> trimZero(count / 100_000_000.0) + "亿"
    count >= 10_000L -> trimZero(count / 10_000.0) + "万"
    else -> count.coerceAtLeast(0L).toString()
}

private fun trimZero(value: Double): String =
    String.format(java.util.Locale.US, "%.1f", value).removeSuffix(".0")
