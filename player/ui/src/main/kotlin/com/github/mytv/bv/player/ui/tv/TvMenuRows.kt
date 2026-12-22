@file:OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class,
    ExperimentalComposeUiApi::class,
)

package com.github.mytv.bv.player.ui.tv

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.bv.player.ui.R
import com.github.mytv.bv.player.ui.design.BvKey
import com.github.mytv.bv.player.ui.design.PlayerListItem
import com.github.mytv.bv.player.ui.design.PlayerType
import com.github.mytv.bv.player.ui.design.onBvKey

/** 电视右侧面板的宽度 */
internal val TvPanelWidth = 380.dp

private val PanelMargin = 16.dp
private val CompactMaxHeight = 330.dp
private val PanelShape = RoundedCornerShape(28.dp)
private val RowPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
private val TitleText = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
private val ValueText = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontFeatureSettings = PlayerType.TabularNum)

/**
 * 菜单面板外壳：靠右、上下各留 16dp、圆角 28。
 *
 * @param compact 退到右下角、只占一小块，让出画面看字幕样式
 */
@Composable
internal fun TvPanelShell(
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Box(
            modifier = modifier
                .padding(top = PanelMargin, end = PanelMargin, bottom = PanelMargin)
                .width(TvPanelWidth)
                .fillMaxHeight(),
            contentAlignment = Alignment.BottomEnd,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (compact) Modifier.heightIn(max = CompactMaxHeight) else Modifier.fillMaxHeight())
                    .clip(PanelShape)
                    .background(MaterialTheme.colorScheme.surfaceContainer, PanelShape)
            ) {
                content()
            }
        }
    }
}

@Composable
internal fun Eyebrow(text: String, top: Dp) {
    Text(
        modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = top, bottom = 6.dp),
        text = text.uppercase(),
        style = PlayerType.Eyebrow,
        color = MaterialTheme.colorScheme.primary,
        maxLines = 1,
    )
}

/** 单选项：选中显示 ✓ 并 secondaryContainer。 */
@Composable
internal fun OptionItem(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    note: String? = null,
) {
    PlayerListItem(
        modifier = modifier.fillMaxWidth(),
        onClick = onClick,
        selected = selected,
        contentPadding = RowPadding,
    ) {
        if (selected) {
            Icon(
                painter = painterResource(R.drawable.ic_check_24),
                contentDescription = null,
                modifier = Modifier.size(24.dp),
            )
        } else {
            Spacer(modifier = Modifier.size(24.dp))
        }
        RowTexts(title = text, note = note, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun RowTexts(title: String, note: String?, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(text = title, style = TitleText, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!note.isNullOrBlank()) {
            Text(text = note, style = PlayerType.Meta, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 标题 + 当前值；确认后进下一页或直接做事。 */
@Composable
internal fun TvActionRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    value: String? = null,
    note: String? = null,
    opensPage: Boolean = false,
) {
    PlayerListItem(modifier = modifier.fillMaxWidth(), onClick = onClick, contentPadding = RowPadding) {
        RowTexts(title = title, note = note, modifier = Modifier.weight(1f))
        if (value != null) {
            Text(
                modifier = Modifier.widthIn(max = 130.dp),
                text = value,
                style = ValueText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (opensPage) {
            Icon(
                painter = painterResource(R.drawable.ic_chevron_right_24),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
internal fun TvSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    note: String? = null,
) {
    TvActionRow(
        modifier = modifier,
        title = title,
        note = note,
        value = stringResource(if (checked) R.string.player_ui_on else R.string.player_ui_off),
        onClick = { onCheckedChange(!checked) },
    )
}

/** 左右键直接改数值，按住连续改；确认键复原。 */
@Composable
internal fun TvAdjustRow(
    title: String,
    value: String,
    onStep: (direction: Int) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
    note: String? = null,
) {
    PlayerListItem(
        modifier = modifier
            .fillMaxWidth()
            .onBvKey { key ->
                when (key) {
                    BvKey.Left -> onStep(-1)
                    BvKey.Right -> onStep(1)
                    else -> return@onBvKey false
                }
                true
            },
        onClick = onReset,
        contentPadding = RowPadding,
    ) {
        RowTexts(title = title, note = note, modifier = Modifier.weight(1f))
        Icon(
            painter = painterResource(R.drawable.ic_remove_24),
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Text(text = value, style = ValueText.copy(fontWeight = FontWeight.Bold), maxLines = 1)
        Icon(
            painter = painterResource(R.drawable.ic_add_24),
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
    }
}
