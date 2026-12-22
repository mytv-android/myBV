@file:OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class,
    ExperimentalComposeUiApi::class,
)

package com.github.mytv.bv.player.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.player.danmaku.model.Danmaku
import com.github.mytv.bv.player.ui.design.CompactChipPadding
import com.github.mytv.bv.player.ui.design.CompactChipText
import com.github.mytv.bv.player.ui.design.LocalPlayerDpad
import com.github.mytv.bv.player.ui.design.LocalPlayerFocusColor
import com.github.mytv.bv.player.ui.design.PlayerButton
import com.github.mytv.bv.player.ui.design.PlayerButtonStyle
import com.github.mytv.bv.player.ui.design.PlayerChip
import com.github.mytv.bv.player.ui.design.PlayerType
import com.github.mytv.bv.player.ui.design.bvFocus
import com.github.mytv.bv.player.ui.design.rememberDpadMode
import com.github.mytv.bv.util.requestFocus
import kotlinx.coroutines.launch

/** 弹幕输入框的草稿。发送失败时草稿保留，写明原因。 */
@Stable
class DanmakuComposerState internal constructor(initial: DanmakuDraft = DanmakuDraft()) {
    var draft: DanmakuDraft by mutableStateOf(initial)
        internal set
    var sending: Boolean by mutableStateOf(false)
        private set
    var error: String? by mutableStateOf(null)
        private set

    /** 打开输入框那一刻的播放时间，弹幕就发在这里 */
    var positionMs: Long = 0L
        internal set

    internal fun edit(draft: DanmakuDraft) {
        this.draft = draft.copy(text = draft.text.replace('\n', ' ').take(DanmakuDraft.MAX_LENGTH))
        error = null
    }

    /** 返回是否发出去了；样式留给下一条用 */
    internal suspend fun send(actions: PlayerExtraActions): Boolean {
        if (sending || draft.text.isBlank()) return false
        sending = true
        error = null
        try {
            val sent = draft
            val reason = actions.sendDanmaku(sent.copy(text = sent.text.trim()), positionMs)
            if (reason != null) {
                error = reason
                return false
            }
            if (draft.text == sent.text) draft = draft.copy(text = "")
            return true
        } finally {
            sending = false
        }
    }
}

@Composable
fun rememberDanmakuComposerState(): DanmakuComposerState = rememberSaveable(
    saver = listSaver<DanmakuComposerState, Any>(
        save = { with(it.draft) { listOf(text, mode, fontSize, color) } },
        restore = { DanmakuComposerState(DanmakuDraft(it[0] as String, it[1] as Int, it[2] as Int, it[3] as Int)) },
    ),
) { DanmakuComposerState() }

/**
 * 发弹幕：输入框、字数、发送按钮，下面一行选位置、字号和颜色。
 * 全屏底部条、右侧面板底部、详情页和电视弹窗共用。
 *
 * @param currentPositionMs 当前播放进度；输入框获得焦点时记下来
 * @param styleOnTop 样式行放在输入框上面（面板底部用）
 * @param autoFocus 出现时直接弹出键盘
 */
@Composable
fun DanmakuComposer(
    state: DanmakuComposerState,
    actions: PlayerExtraActions,
    currentPositionMs: () -> Long,
    modifier: Modifier = Modifier,
    isTv: Boolean = false,
    styleOnTop: Boolean = false,
    autoFocus: Boolean = false,
    onSent: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val send: () -> Unit = {
        scope.launch {
            if (state.send(actions)) {
                state.positionMs = currentPositionMs()
                onSent()
            }
        }
    }
    CompositionLocalProvider(
        LocalPlayerDpad provides rememberDpadMode(isTv),
        LocalPlayerFocusColor provides MaterialTheme.colorScheme.primary,
        LocalContentColor provides MaterialTheme.colorScheme.onSurface,
    ) {
        Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (styleOnTop) DraftStyleRow(state)
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DraftField(
                    modifier = Modifier.weight(1f),
                    state = state,
                    actions = actions,
                    autoFocus = autoFocus,
                    onOpened = { state.positionMs = currentPositionMs() },
                    onSend = send,
                )
                PlayerButton(
                    text = stringResource(
                        if (state.sending) R.string.player_ui_danmaku_sending else R.string.player_ui_danmaku_send
                    ),
                    icon = painterResource(R.drawable.ic_send_24),
                    style = PlayerButtonStyle.Filled,
                    height = 44.dp,
                    enabled = actions.isLoggedIn && actions.danmakuClosedReason == null &&
                        !state.sending && state.draft.text.isNotBlank(),
                    onClick = send,
                )
            }
            state.error?.let {
                Text(text = it, style = PlayerType.Label, color = MaterialTheme.colorScheme.error)
            }
            if (!styleOnTop) DraftStyleRow(state)
        }
    }
}

@Composable
private fun DraftField(
    state: DanmakuComposerState,
    actions: PlayerExtraActions,
    autoFocus: Boolean,
    onOpened: () -> Unit,
    onSend: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val closedReason = actions.danmakuClosedReason
    val editable = actions.isLoggedIn && closedReason == null
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val box = modifier
        .height(44.dp)
        .clip(CircleShape)
        .background(colors.surfaceContainerHighest, CircleShape)
        .border(
            width = 2.dp,
            color = if (focused) colors.primary else Color.Transparent,
            shape = CircleShape,
        )

    if (!editable) {
        Box(
            modifier = box
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    enabled = closedReason == null,
                    onClick = actions::openLogin,
                )
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                text = closedReason ?: stringResource(R.string.player_ui_danmaku_login),
                style = PlayerType.Body,
                color = colors.onSurfaceVariant,
                maxLines = 1,
            )
        }
        return
    }

    val focusRequester = remember { FocusRequester() }
    if (autoFocus) {
        val scope = rememberCoroutineScope()
        LaunchedEffect(Unit) { focusRequester.requestFocus(scope) }
    }
    BasicTextField(
        value = state.draft.text,
        onValueChange = { state.edit(state.draft.copy(text = it)) },
        modifier = box
            .focusRequester(focusRequester)
            .onFocusChanged { if (it.isFocused) onOpened() },
        textStyle = PlayerType.Body.copy(color = colors.onSurface),
        singleLine = true,
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
        keyboardActions = KeyboardActions(onSend = { onSend() }),
        interactionSource = interactionSource,
        decorationBox = { field ->
            Row(
                modifier = Modifier.padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    if (state.draft.text.isEmpty()) {
                        Text(
                            text = stringResource(R.string.player_ui_danmaku_input_hint),
                            style = PlayerType.Body,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    field()
                }
                Text(
                    text = stringResource(
                        R.string.player_ui_danmaku_input_count,
                        state.draft.text.length,
                        DanmakuDraft.MAX_LENGTH,
                    ),
                    style = PlayerType.Meta,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        },
    )
}

private val DraftModes = listOf(
    Danmaku.MODE_SCROLL to R.string.player_ui_danmaku_type_rolling,
    Danmaku.MODE_TOP to R.string.player_ui_danmaku_type_top,
    Danmaku.MODE_BOTTOM to R.string.player_ui_danmaku_type_bottom,
)
private val DraftSizes = listOf(
    DanmakuDraft.FONT_STANDARD to R.string.player_ui_danmaku_font_standard,
    DanmakuDraft.FONT_SMALL to R.string.player_ui_danmaku_font_small,
)

@Composable
private fun DraftStyleRow(state: DanmakuComposerState) {
    val draft = state.draft
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            // 给焦点描边留出位置
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DraftModes.forEach { (mode, label) ->
            PlayerChip(
                text = stringResource(label),
                selected = draft.mode == mode,
                onClick = { state.edit(draft.copy(mode = mode)) },
                contentPadding = CompactChipPadding,
                textStyle = CompactChipText,
            )
        }
        RowDivider()
        DraftSizes.forEach { (size, label) ->
            PlayerChip(
                text = stringResource(label),
                selected = draft.fontSize == size,
                onClick = { state.edit(draft.copy(fontSize = size)) },
                contentPadding = CompactChipPadding,
                textStyle = CompactChipText,
            )
        }
        RowDivider()
        DanmakuDraft.Colors.forEach { rgb ->
            ColorDot(
                color = Color(0xFF000000 or rgb.toLong()),
                selected = draft.color == rgb,
                onClick = { state.edit(draft.copy(color = rgb)) },
            )
        }
    }
}

@Composable
private fun RowDivider() {
    Box(
        Modifier
            .width(1.dp)
            .height(22.dp)
            .background(MaterialTheme.colorScheme.outlineVariant)
    )
}

/** 颜色圆点：选中时外面套一圈主色。 */
@Composable
internal fun ColorDot(color: Color, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.player_ui_cd_color, colorHex(color))
    Box(
        modifier = modifier
            .bvFocus(dpad = LocalPlayerDpad.current)
            .size(28.dp)
            .border(
                width = 2.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                shape = CircleShape,
            )
            .padding(4.dp)
            .clip(CircleShape)
            .background(color, CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = label
                this.selected = selected
            }
    )
}

private fun colorHex(color: Color): String {
    fun channel(value: Float) = (value * 255 + 0.5f).toInt().toString(16).padStart(2, '0').uppercase()
    return "#" + channel(color.red) + channel(color.green) + channel(color.blue)
}
