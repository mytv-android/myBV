@file:OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class,
    ExperimentalComposeUiApi::class,
)

package com.github.mytv.bv.player.ui.design

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.util.rememberBvHapticAction

internal enum class PlayerButtonStyle { Filled, Tonal, Outlined }

/** 面板和浮动条里的文字按钮（原型 `.m-btn`），可带图标。 */
@Composable
internal fun PlayerButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: Painter? = null,
    style: PlayerButtonStyle = PlayerButtonStyle.Tonal,
    enabled: Boolean = true,
    height: Dp = 36.dp,
) {
    val dpad = LocalPlayerDpad.current
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val showFocus = focused && dpad
    val colors = MaterialTheme.colorScheme
    val effects = MaterialTheme.motionScheme.fastEffectsSpec<Color>()
    val container by animateColorAsState(
        when {
            showFocus -> colors.inverseSurface
            style == PlayerButtonStyle.Filled -> colors.primary
            style == PlayerButtonStyle.Tonal -> colors.secondaryContainer
            else -> Color.Transparent
        },
        effects,
        label = "playerButtonContainer",
    )
    val content by animateColorAsState(
        when {
            showFocus -> colors.inverseOnSurface
            style == PlayerButtonStyle.Filled -> colors.onPrimary
            style == PlayerButtonStyle.Tonal -> colors.onSecondaryContainer
            else -> colors.onSurface
        },
        effects,
        label = "playerButtonContent",
    )
    val alpha = if (enabled) 1f else 0.38f
    Row(
        modifier = modifier
            .bvFocus(dpad = dpad)
            .clip(CircleShape)
            .background(container.copy(alpha = container.alpha * alpha), CircleShape)
            .then(
                if (style == PlayerButtonStyle.Outlined && !showFocus) {
                    Modifier.border(1.dp, colors.outlineVariant, CircleShape)
                } else {
                    Modifier
                }
            )
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(),
                enabled = enabled,
                role = Role.Button,
                onClick = rememberBvHapticAction { onClick() },
            )
            .height(height)
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                painter = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = content.copy(alpha = alpha),
            )
        }
        Text(
            text = text,
            style = PlayerType.Small.copy(fontWeight = FontWeight.SemiBold),
            color = content.copy(alpha = alpha),
            maxLines = 1,
        )
    }
}

/** 圆形图标按钮（原型 `.m-ib.t`），用在滑块两端的加减。 */
@Composable
internal fun PlayerRoundButton(
    icon: Painter,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    container: Color = MaterialTheme.colorScheme.secondaryContainer,
    content: Color = MaterialTheme.colorScheme.onSecondaryContainer,
) {
    val dpad = LocalPlayerDpad.current
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val showFocus = focused && dpad
    Box(
        modifier = modifier
            .bvFocus(dpad = dpad)
            .size(size)
            .clip(CircleShape)
            .background(if (showFocus) MaterialTheme.colorScheme.inverseSurface else container, CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(),
                role = Role.Button,
                onClick = rememberBvHapticAction { onClick() },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = icon,
            contentDescription = contentDescription,
            tint = if (showFocus) MaterialTheme.colorScheme.inverseOnSurface else content,
        )
    }
}
