package com.github.mytv.bv.ui.feature.harness

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvQrLinkDialog
import com.github.mytv.bv.ui.designsystem.theme.BvType

@Composable
internal fun HarnessMarkdown(text: String, modifier: Modifier = Modifier) {
    val blocks = remember(text) { HarnessMarkdownParser.blocks(text) }
    val uriHandler = LocalUriHandler.current
    val tv = LocalDeviceProfile.current.isTv
    var qrLink by remember { mutableStateOf<String?>(null) }
    val openLink: (String) -> Unit = { url -> if (tv) qrLink = url else runCatching { uriHandler.openUri(url) } }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEach { MarkdownBlockView(it, openLink) }
    }
    qrLink?.let { BvQrLinkDialog(title = "打开回答中的链接", link = it, onDismiss = { qrLink = null }) }
}

@Composable
private fun MarkdownBlockView(block: MarkdownBlock, onLink: (String) -> Unit) {
    when (block) {
        is MarkdownBlock.Paragraph -> MarkdownText(block.inline, onLink = onLink)
        is MarkdownBlock.Heading -> MarkdownText(
            block.inline, onLink = onLink,
            style = when (block.level) {
                1 -> BvType.PanelTitle
                2 -> BvType.Title
                else -> BvType.BodyBold
            },
        )
        is MarkdownBlock.Code -> Surface(
            shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest,
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (block.language.isNotBlank()) Text(block.language, style = BvType.Meta, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SelectionContainer {
                    Text(
                        block.code.ifEmpty { " " }, style = BvType.Small, fontFamily = FontFamily.Monospace,
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    )
                }
            }
        }
        is MarkdownBlock.Bullets -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            block.items.forEach { item -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("•", style = BvType.Body, color = MaterialTheme.colorScheme.primary)
                MarkdownText(item, Modifier.weight(1f), onLink = onLink)
            } }
        }
        is MarkdownBlock.Ordered -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            block.items.forEachIndexed { index, item -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${index + 1}.", style = BvType.BodyBold)
                MarkdownText(item, Modifier.weight(1f), onLink = onLink)
            } }
        }
        is MarkdownBlock.Quote -> Row {
            Box(Modifier.width(3.dp).height(20.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)))
            Column(Modifier.padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                block.blocks.forEach { MarkdownBlockView(it, onLink) }
            }
        }
        is MarkdownBlock.Table -> Surface(
            shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(8.dp)) {
                MarkdownTableRow(block.headers, onLink, true)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                block.rows.forEach { MarkdownTableRow(it, onLink, false) }
            }
        }
        MarkdownBlock.Divider -> HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
private fun MarkdownTableRow(row: List<MarkdownInline>, onLink: (String) -> Unit, header: Boolean) {
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        row.forEach { item ->
            MarkdownText(item, Modifier.width(156.dp).padding(horizontal = 8.dp), if (header) BvType.BodyBold else BvType.Body, onLink)
        }
    }
}

@Composable
private fun MarkdownText(
    inline: MarkdownInline,
    modifier: Modifier = Modifier,
    style: androidx.compose.ui.text.TextStyle = BvType.Body,
    onLink: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val content = remember(inline, scheme.primary, scheme.onSurface, scheme.surfaceContainerHighest) {
        inline.annotated(scheme.primary, onLink)
    }
    Text(content, modifier = modifier, style = style, color = scheme.onSurface)
}

private fun MarkdownInline.annotated(
    linkColor: androidx.compose.ui.graphics.Color,
    onLink: (String) -> Unit,
): AnnotatedString = buildAnnotatedString {
    append(text)
    spans.forEach { span ->
        val style = when (span.style) {
            MarkdownStyle.Bold -> SpanStyle(fontWeight = FontWeight.Bold)
            MarkdownStyle.Italic -> SpanStyle(fontStyle = FontStyle.Italic)
            MarkdownStyle.Code -> SpanStyle(fontFamily = FontFamily.Monospace)
            MarkdownStyle.Strikethrough -> SpanStyle(textDecoration = TextDecoration.LineThrough)
            MarkdownStyle.Link -> SpanStyle(textDecoration = TextDecoration.Underline)
        }
        addStyle(style, span.start, span.end)
        if (span.style == MarkdownStyle.Link) {
            addLink(
                LinkAnnotation.Clickable(
                    span.url,
                    TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)),
                ) { onLink(span.url) },
                span.start, span.end,
            )
        }
    }
}
