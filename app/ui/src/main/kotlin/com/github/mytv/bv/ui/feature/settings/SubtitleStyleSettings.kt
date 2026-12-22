package com.github.mytv.bv.ui.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.player.entity.PlayerSubtitleStyle
import com.github.mytv.bv.player.ui.SubtitleLine
import com.github.mytv.bv.ui.PreferenceWrites
import com.github.mytv.bv.util.PlayerPanelPrefs
import kotlin.math.roundToInt
import com.github.mytv.bv.player.ui.R as PlayerUiR

private val SubtitleColorNames = listOf(
    PlayerUiR.string.player_ui_color_white,
    PlayerUiR.string.player_ui_color_yellow,
    PlayerUiR.string.player_ui_color_green,
    PlayerUiR.string.player_ui_color_blue,
    PlayerUiR.string.player_ui_color_pink,
    PlayerUiR.string.player_ui_color_orange,
)

/** 字幕设置里的预览、字重、描边、颜色和位置，和播放器字幕面板改的是同一份。字号和背景由调用方传进来。 */
@Composable
internal fun SubtitleStyleSettings(initial: PlayerSubtitleStyle, fontSize: Float, backgroundOpacity: Float) {
    var style by remember { mutableStateOf(initial) }
    val update: (PlayerSubtitleStyle) -> Unit = { value ->
        style = value
        PreferenceWrites.enqueueLatest("subtitle-style") {
            PlayerPanelPrefs.panel = PlayerPanelPrefs.panel.copy(subtitle = value)
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(22.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(180.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF6B8FA8), Color(0xFF16242E))))
                .padding(16.dp),
            contentAlignment = if (style.atTop) Alignment.TopCenter else Alignment.BottomCenter,
        ) {
            SubtitleLine(
                text = stringResource(R.string.settings_subtitle_preview),
                fontSize = fontSize.sp,
                backgroundOpacity = backgroundOpacity,
                style = style,
            )
        }
        SettingSliderGroup(
            label = stringResource(PlayerUiR.string.player_ui_subtitle_weight),
            valueText = (style.weight * 100).toString(),
            value = style.weight.toFloat(),
            onValueChange = { update(style.copy(weight = it.roundToInt())) },
            valueRange = 1f..9f,
            steps = 7,
        )
        SettingSliderGroup(
            label = stringResource(PlayerUiR.string.player_ui_subtitle_stroke),
            valueText = style.stroke.toString(),
            value = style.stroke,
            onValueChange = { update(style.copy(stroke = (it * 2).roundToInt() / 2f)) },
            valueRange = 0f..5f,
            steps = 9,
        )
        SettingChoiceGroup(
            label = stringResource(PlayerUiR.string.player_ui_subtitle_color),
            options = PlayerSubtitleStyle.Colors.zip(SubtitleColorNames),
            isSelected = { (color, _) -> color == style.color },
            optionLabel = { (_, name) -> stringResource(name) },
            onSelect = { (color, _) -> update(style.copy(color = color)) },
        )
        SettingSwitchRow(
            title = stringResource(PlayerUiR.string.player_ui_subtitle_at_top),
            subtitle = null,
            checked = style.atTop,
            onCheckedChange = { update(style.copy(atTop = it)) },
        )
        SettingSwitchRow(
            title = stringResource(PlayerUiR.string.player_ui_subtitle_file_style),
            subtitle = stringResource(PlayerUiR.string.player_ui_subtitle_file_style_note),
            checked = style.useFileStyle,
            onCheckedChange = { update(style.copy(useFileStyle = it)) },
        )
    }
}
