package com.github.mytv.bv.ui.feature.dynamic

import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em
import coil.compose.AsyncImage
import com.github.mytv.bv.ui.designsystem.adaptive.BvInputMode
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import dev.aaa1115910.biliapi.entity.user.DynamicItem
import dev.aaa1115910.biliapi.entity.user.DynamicTextNode
import dev.aaa1115910.biliapi.entity.user.DynamicType

/** 作者写的话，不含视频标题这些。 */
internal fun DynamicItem.bodyText(): String = when (type) {
    DynamicType.Av, DynamicType.UgcSeason -> video?.text?.takeIf { it != video?.title }
    DynamicType.Draw -> draw?.text
    DynamicType.Article -> article?.text
    DynamicType.Word, DynamicType.Forward, DynamicType.Common -> word?.text
    DynamicType.None -> none?.text
    DynamicType.Pgc, DynamicType.LiveRcmd -> null
}.orEmpty().trim()

/**
 * 动态正文：@、话题、链接变色，表情显示成图。触屏上能点，方向键操作时焦点进不了文字，
 * 链接放在长按菜单里。
 *
 * @param nodes 空的就直接显示 [text]
 * @param dynamicId 正文所在的动态，投票时要用
 */
@Composable
internal fun DynamicRichText(
    nodes: List<DynamicTextNode>,
    text: String,
    modifier: Modifier = Modifier,
    dynamicId: String = "",
    style: TextStyle = DynamicBodyStyle,
    color: Color = MaterialTheme.colorScheme.onSurface,
    maxLines: Int = Int.MAX_VALUE,
) {
    if (nodes.isEmpty()) {
        if (text.isBlank()) return
        Text(text, modifier, style = style, color = color, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
        return
    }
    val actions = LocalDynamicActions.current
        .takeIf { LocalDeviceProfile.current.input != BvInputMode.DPad }
    val linkStyle = SpanStyle(color = MaterialTheme.colorScheme.primary)
    val content = remember(nodes, linkStyle, actions, dynamicId) {
        buildAnnotatedString {
            nodes.forEachIndexed { index, node ->
                when {
                    node.kind == DynamicTextNode.Kind.Text -> append(node.text)
                    node.kind == DynamicTextNode.Kind.Emoji ->
                        if (node.icon.isEmpty()) append(node.text) else appendInlineContent(node.icon, node.text)

                    actions == null -> withStyle(linkStyle) { append(node.text) }
                    else -> withLink(
                        LinkAnnotation.Clickable("node-$index", TextLinkStyles(linkStyle)) {
                            actions.openNode(node, dynamicId)
                        }
                    ) { append(node.text) }
                }
            }
        }
    }
    val emotes = remember(nodes) {
        nodes.filter { it.kind == DynamicTextNode.Kind.Emoji && it.icon.isNotEmpty() }
            .distinctBy { it.icon }
            .associate { node ->
                val size = (if (node.target == "2") 3f else 1.45f).em
                node.icon to InlineTextContent(
                    Placeholder(size, size, PlaceholderVerticalAlign.TextCenter)
                ) { AsyncImage(model = node.icon, contentDescription = node.text) }
            }
    }
    if (content.isBlank()) return
    Text(
        content,
        modifier = modifier,
        style = style,
        color = color,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        inlineContent = emotes,
    )
}
