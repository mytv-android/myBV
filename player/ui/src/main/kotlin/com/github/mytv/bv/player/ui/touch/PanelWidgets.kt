@file:OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class,
    ExperimentalComposeUiApi::class,
)

package com.github.mytv.bv.player.ui.touch

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.bv.player.ui.PlayerPanelTab
import com.github.mytv.bv.player.ui.design.ExpressiveSlider
import com.github.mytv.bv.player.ui.design.LocalPlayerDpad
import com.github.mytv.bv.player.ui.design.PlayerChip
import com.github.mytv.bv.player.ui.design.PlayerListItem
import com.github.mytv.bv.player.ui.design.PlayerType
import com.github.mytv.bv.player.ui.design.bvFocus
import com.github.mytv.bv.util.rememberBvHapticAction

private val ValueStyle = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontFeatureSettings = PlayerType.TabularNum)
private val NameStyle = TextStyle(fontSize = 13.sp, lineHeight = 18.sp)

/** 面板顶部的六类标签，窄屏可以横滑。 */
@Composable
internal fun PanelTabRow(
    selected: PlayerPanelTab,
    onSelect: (PlayerPanelTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        PlayerPanelTab.entries.forEach { tab ->
            val isSelected = tab == selected
            Column(
                modifier = Modifier
                    .bvFocus(dpad = LocalPlayerDpad.current, corner = 12.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = rememberBvHapticAction { onSelect(tab) })
                    .semantics {
                        role = Role.Tab
                        this.selected = isSelected
                    }
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(tab.labelRes),
                    style = PlayerType.Body.copy(
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                    ),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                )
                Box(
                    Modifier
                        .width(20.dp)
                        .height(3.dp)
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.primary.copy(alpha = 0f),
                            RoundedCornerShape(2.dp),
                        )
                )
            }
        }
    }
}

/** 小节：标题 + 内容。 */
@Composable
internal fun PanelSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text = title, style = PlayerType.Label, color = MaterialTheme.colorScheme.primary)
        content()
    }
}

@Composable
internal fun PanelNote(text: String) {
    Text(text = text, style = PlayerType.Label, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun PanelDivider() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
}

/** 名称 + 数值 + 滑块。[step] 是每一格的大小，拖动时对齐到格。 */
@Composable
internal fun PanelSlider(
    name: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    step: Float = 0f,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = name, style = NameStyle)
            Text(text = valueText, style = ValueStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        ExpressiveSlider(
            value = value,
            onValueChange = { raw ->
                val target = if (step > 0f) {
                    range.start + Math.round((raw - range.start) / step) * step
                } else {
                    raw
                }
                onValueChange(target.coerceIn(range.start, range.endInclusive))
            },
            valueRange = range,
        )
    }
}

@Composable
internal fun PanelSwitch(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = PlayerType.Body)
            if (subtitle != null) PanelNote(subtitle)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
internal fun ChipFlow(content: @Composable () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        content()
    }
}

/** 一组单选标签。 */
@Composable
internal fun <T> ChoiceChips(
    options: List<T>,
    label: @Composable (T) -> String,
    isSelected: (T) -> Boolean,
    onSelect: (T) -> Unit,
) {
    ChipFlow {
        options.forEach { option ->
            PlayerChip(
                text = label(option),
                selected = isSelected(option),
                onClick = { onSelect(option) },
            )
        }
    }
}

/** 带图标的动作行：分享、下载、打开本地字幕…… */
@Composable
internal fun PanelActionRow(
    icon: Painter,
    title: String,
    onClick: () -> Unit,
    subtitle: String? = null,
) {
    PlayerListItem(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
    ) {
        // 行内已经有文字，图标不再单独描述一遍
        Icon(painter = icon, contentDescription = null, modifier = Modifier.size(20.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = PlayerType.BodyBold, maxLines = 1)
            if (subtitle != null) Text(text = subtitle, style = PlayerType.Label)
        }
    }
}
