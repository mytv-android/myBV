package com.github.mytv.bv.player.ui.touch

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.bv.player.entity.PlayerSubtitleStyle
import com.github.mytv.bv.player.ui.ColorDot
import com.github.mytv.bv.player.ui.PlayerExtraActions
import com.github.mytv.bv.player.ui.PlayerMenuState
import com.github.mytv.bv.player.ui.R
import com.github.mytv.bv.player.ui.design.PlayerButton
import com.github.mytv.bv.player.ui.design.PlayerButtonStyle
import com.github.mytv.bv.player.ui.design.PlayerChip
import com.github.mytv.bv.player.ui.design.PlayerType
import com.github.mytv.bv.player.ui.formatPercent
import com.github.mytv.bv.player.ui.formatSubtitleOffset
import com.github.mytv.bv.player.ui.label
import dev.aaa1115910.biliapi.entity.video.Subtitle
import kotlin.math.roundToInt

/** 「关闭」这一项的 id */
internal const val SubtitleOffId = -1L

internal val SubtitleSizeRange = 12f..48f
internal val SubtitleBottomRange = 0f..160f
internal val SubtitleMarginRange = 0f..200f

/** 时间偏移按钮每下的毫秒数 */
private val OffsetSteps = listOf(-500L, -100L, 100L, 500L)

@Composable
internal fun SubtitlePanel(form: PanelForm, menuState: PlayerMenuState, actions: PlayerExtraActions) {
    PanelColumns(
        form = form,
        first = {
            SubtitleTracks(menuState, actions)
            if (actions.subtitleTools) {
                PanelDivider()
                SubtitleFiles(menuState, actions)
            }
        },
        second = {
            if (form != PanelForm.Bottom) PanelDivider()
            Text(text = stringResource(R.string.player_ui_subtitle_style), style = PlayerType.BodyBold)
            SubtitleStyleControls(menuState)
        },
    )
}

@Composable
private fun SubtitleTracks(menuState: PlayerMenuState, actions: PlayerExtraActions) {
    val context = LocalContext.current
    menuState.subtitleError?.let { message ->
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                modifier = Modifier.weight(1f),
                text = message,
                style = PlayerType.Label,
                color = MaterialTheme.colorScheme.error,
            )
            if (actions.subtitleTools) {
                PlayerButton(text = stringResource(R.string.player_ui_retry), onClick = actions::retrySubtitle)
            }
        }
    }
    val tracks = menuState.subtitleTracks
    if (tracks.none { it.id != SubtitleOffId }) {
        PanelNote(stringResource(R.string.player_ui_subtitle_empty))
        return
    }
    PanelSection(stringResource(R.string.player_ui_subtitle_primary)) {
        ChoiceChips(
            options = tracks,
            label = { it.label(context) },
            isSelected = { it.id == menuState.subtitleId },
            onSelect = menuState::selectSubtitle,
        )
    }
    val others = menuState.secondarySubtitleOptions
    if (actions.subtitleTools && others.isNotEmpty() && menuState.subtitleId != SubtitleOffId) {
        PanelSection(stringResource(R.string.player_ui_subtitle_secondary)) {
            ChipFlow {
                PlayerChip(
                    text = stringResource(R.string.player_ui_subtitle_secondary_none),
                    selected = menuState.secondarySubtitleId == SubtitleOffId,
                    onClick = { actions.selectSecondarySubtitle(null) },
                )
                others.forEach { subtitle ->
                    PlayerChip(
                        text = subtitle.label(context),
                        selected = menuState.secondarySubtitleId == subtitle.id,
                        onClick = { actions.selectSecondarySubtitle(subtitle) },
                    )
                }
            }
        }
    }
}

/** 第二字幕能选的：除了「关闭」和正在用的主字幕 */
internal val PlayerMenuState.secondarySubtitleOptions: List<Subtitle>
    get() = subtitleTracks.filter { it.id != SubtitleOffId && it.id != subtitleId }

@Composable
private fun SubtitleFiles(menuState: PlayerMenuState, actions: PlayerExtraActions) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        PanelActionRow(
            icon = painterResource(R.drawable.ic_folder_open_24),
            title = stringResource(R.string.player_ui_subtitle_open_file),
            subtitle = stringResource(R.string.player_ui_subtitle_open_file_note),
            onClick = actions::openLocalSubtitle,
        )
        val current = menuState.subtitleTracks.find { it.id == menuState.subtitleId && it.id != SubtitleOffId }
        if (current != null && menuState.config.currentSubtitleData.isNotEmpty()) {
            PanelActionRow(
                icon = painterResource(R.drawable.ic_download_24),
                title = stringResource(R.string.player_ui_subtitle_save_file),
                subtitle = stringResource(R.string.player_ui_subtitle_save_file_note, current.label(context)),
                onClick = actions::exportSubtitle,
            )
        }
    }
    PanelSection(stringResource(R.string.player_ui_subtitle_offset)) {
        PanelNote(formatSubtitleOffset(context, menuState.subtitleOffsetMs))
        ChipFlow {
            OffsetSteps.forEach { step ->
                PlayerButton(
                    text = stringResource(
                        R.string.player_ui_subtitle_offset_step,
                        if (step > 0) "+" else "-",
                        (kotlin.math.abs(step) / 1000f).toString(),
                    ),
                    onClick = { actions.setSubtitleOffset(menuState.subtitleOffsetMs + step) },
                )
            }
            if (menuState.subtitleOffsetMs != 0L) {
                PlayerButton(
                    text = stringResource(R.string.player_ui_subtitle_offset_reset),
                    style = PlayerButtonStyle.Outlined,
                    onClick = { actions.setSubtitleOffset(0L) },
                )
            }
        }
    }
}

@Composable
private fun SubtitleStyleControls(menuState: PlayerMenuState) {
    val style = menuState.panel.subtitle
    val fontSize = menuState.subtitleFontSize.value.roundToInt()
    PanelSlider(
        name = stringResource(R.string.player_ui_subtitle_size),
        valueText = fontSize.toString(),
        value = fontSize.toFloat(),
        range = SubtitleSizeRange,
        step = 1f,
        onValueChange = { menuState.setSubtitleFontSize(it.roundToInt().sp) },
    )
    PanelSlider(
        name = stringResource(R.string.player_ui_subtitle_weight),
        valueText = (style.weight * 100).toString(),
        value = style.weight.toFloat(),
        range = 1f..9f,
        step = 1f,
        onValueChange = { value -> menuState.updateSubtitleStyle { it.copy(weight = value.roundToInt()) } },
    )
    PanelSlider(
        name = stringResource(R.string.player_ui_subtitle_stroke),
        valueText = style.stroke.toString(),
        value = style.stroke,
        range = 0f..5f,
        step = 0.5f,
        onValueChange = { value -> menuState.updateSubtitleStyle { it.copy(stroke = value) } },
    )
    PanelSlider(
        name = stringResource(R.string.player_ui_subtitle_background),
        valueText = formatPercent(menuState.subtitleBackgroundOpacity),
        value = menuState.subtitleBackgroundOpacity,
        range = 0f..1f,
        step = 0.05f,
        onValueChange = menuState::setSubtitleBackgroundOpacity,
    )
    PanelSection(stringResource(R.string.player_ui_subtitle_position)) {
        ChoiceChips(
            options = listOf(false, true),
            label = {
                stringResource(
                    if (it) R.string.player_ui_danmaku_type_top else R.string.player_ui_danmaku_type_bottom
                )
            },
            isSelected = { it == style.atTop },
            onSelect = { top -> menuState.updateSubtitleStyle { it.copy(atTop = top) } },
        )
    }
    val padding = menuState.subtitleBottomPadding.value.roundToInt()
    PanelSlider(
        name = stringResource(
            if (style.atTop) R.string.player_ui_subtitle_top_padding else R.string.player_ui_subtitle_padding
        ),
        valueText = padding.toString(),
        value = padding.toFloat(),
        range = SubtitleBottomRange,
        step = 2f,
        onValueChange = { menuState.setSubtitleBottomPadding(it.roundToInt().dp) },
    )
    PanelSlider(
        name = stringResource(R.string.player_ui_subtitle_margin),
        valueText = style.horizontalMargin.toString(),
        value = style.horizontalMargin.toFloat(),
        range = SubtitleMarginRange,
        step = 4f,
        onValueChange = { value -> menuState.updateSubtitleStyle { it.copy(horizontalMargin = value.roundToInt()) } },
    )
    PanelSection(stringResource(R.string.player_ui_subtitle_color)) {
        ChipFlow {
            PlayerSubtitleStyle.Colors.forEach { argb ->
                ColorDot(
                    color = Color(argb),
                    selected = style.color == argb,
                    onClick = { menuState.updateSubtitleStyle { it.copy(color = argb) } },
                )
            }
        }
    }
    PanelSwitch(
        title = stringResource(R.string.player_ui_subtitle_file_style),
        subtitle = stringResource(R.string.player_ui_subtitle_file_style_note),
        checked = style.useFileStyle,
        onCheckedChange = { on -> menuState.updateSubtitleStyle { it.copy(useFileStyle = on) } },
    )
}

internal fun PlayerMenuState.updateSubtitleStyle(change: (PlayerSubtitleStyle) -> PlayerSubtitleStyle) {
    updatePanel { it.copy(subtitle = change(it.subtitle)) }
}
