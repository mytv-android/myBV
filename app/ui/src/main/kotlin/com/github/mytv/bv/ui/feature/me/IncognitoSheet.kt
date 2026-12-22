package com.github.mytv.bv.ui.feature.me

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.component.BvSelectionMark
import com.github.mytv.bv.ui.designsystem.component.BvSwitch
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.util.AppScope
import com.github.mytv.bv.util.Incognito
import com.github.mytv.bv.util.IncognitoMode
import kotlinx.coroutines.launch

@Composable
internal fun rememberIncognitoMode(): IncognitoMode {
    val mode by Incognito.flow.collectAsStateWithLifecycle(IncognitoMode.Off)
    return mode
}

private fun setIncognito(mode: IncognitoMode) {
    AppScope.launch { Incognito.set(mode) }
}

/** 列表里的无痕开关：打开前先说清楚哪些会变，关闭不用问。 */
@Composable
internal fun IncognitoRow(iconContainer: Color, modifier: Modifier = Modifier) {
    val mode = rememberIncognitoMode()
    val on = mode != IncognitoMode.Off
    var asking by rememberSaveable { mutableStateOf(false) }
    val toggle = { if (on) setIncognito(IncognitoMode.Off) else asking = true }
    BvListItem(
        title = stringResource(R.string.me_incognito),
        subtitle = stringResource(
            when (mode) {
                IncognitoMode.Off -> R.string.me_incognito_off
                IncognitoMode.Session -> R.string.me_incognito_session
                IncognitoMode.Always -> R.string.me_incognito_always
            }
        ),
        modifier = modifier,
        icon = painterResource(R.drawable.ic_visibility_off_24),
        iconContainerColor = iconContainer,
        onClick = toggle,
        trailing = { BvSwitch(checked = on, onCheckedChange = null) },
    )
    if (asking) IncognitoSheet(onDismiss = { asking = false })
}

/** 电视顶部的无痕按钮。 */
@Composable
internal fun IncognitoButton(modifier: Modifier = Modifier) {
    val on = rememberIncognitoMode() != IncognitoMode.Off
    var asking by rememberSaveable { mutableStateOf(false) }
    BvButton(
        text = stringResource(if (on) R.string.me_incognito_badge else R.string.me_incognito_short),
        onClick = { if (on) setIncognito(IncognitoMode.Off) else asking = true },
        modifier = modifier,
        style = if (on) BvButtonStyle.Filled else BvButtonStyle.Tonal,
        icon = painterResource(R.drawable.ic_visibility_off_24),
    )
    if (asking) IncognitoSheet(onDismiss = { asking = false })
}

@Composable
private fun IncognitoSheet(onDismiss: () -> Unit) {
    var choice by rememberSaveable { mutableStateOf(IncognitoMode.Session) }
    BvOverlay(onDismiss = onDismiss) {
        BvOverlayHeader(title = stringResource(R.string.me_incognito))
        Text(
            stringResource(R.string.me_incognito_explain),
            style = BvType.Body,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf(
                Triple(IncognitoMode.Session, R.string.me_incognito_once, R.string.me_incognito_once_desc),
                Triple(IncognitoMode.Always, R.string.me_incognito_keep, R.string.me_incognito_keep_desc),
            ).forEach { (mode, title, desc) ->
                BvListItem(
                    title = stringResource(title),
                    subtitle = stringResource(desc),
                    selected = choice == mode,
                    onClick = { choice = mode },
                    trailing = if (choice == mode) ({ BvSelectionMark(selected = true) }) else null,
                    focusScale = 1.03f,
                )
            }
        }
        BvButton(
            text = stringResource(R.string.me_incognito_start),
            onClick = {
                setIncognito(choice)
                onDismiss()
            },
            modifier = Modifier.fillMaxWidth(),
            large = true,
        )
    }
}
