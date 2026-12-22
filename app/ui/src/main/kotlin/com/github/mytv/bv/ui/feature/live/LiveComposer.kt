package com.github.mytv.bv.ui.feature.live

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvIconButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.component.BvOverlayStyle
import com.github.mytv.bv.ui.designsystem.component.FullPageLoading
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.designsystem.focus.bvFocus
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.comment.ComposerField
import com.github.mytv.bv.ui.feature.comment.ensureLogin
import com.github.mytv.bv.ui.navigation.userMessage
import com.github.mytv.bv.util.bvClickable
import dev.aaa1115910.biliapi.entity.live.LivePackEmote
import dev.aaa1115910.biliapi.http.WriteAccount

private val EmotePanelHeight = 232.dp

/** 聊天下方的输入栏：输入框，加上点赞和更多两个按钮。 */
@Composable
internal fun LiveInputBar(ui: LiveRoomUi, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .navigationBarsPadding()
            .imePadding()
            .padding(8.dp)
    ) {
        LiveComposer(ui) { typing ->
            if (!typing) {
                BvIconButton(
                    icon = painterResource(R.drawable.ic_thumb_up_outlined_24),
                    contentDescription = stringResource(R.string.live_like),
                    onClick = { ui.like() },
                    style = BvIconButtonStyle.Tonal,
                    size = 44.dp,
                )
            }
            BvIconButton(
                icon = painterResource(R.drawable.ic_more_horiz_24),
                contentDescription = stringResource(R.string.live_controls_more),
                onClick = { ui.open(LiveSheet.Settings) },
                style = BvIconButtonStyle.Tonal,
                size = 44.dp,
            )
        }
    }
}

/** 全屏和电视上发弹幕。发出去就关掉，没发出去留着原文。 */
@Composable
internal fun LiveComposeSheet(ui: LiveRoomUi, onDismiss: () -> Unit) {
    val tv = LocalDeviceProfile.current.isTv
    BvOverlay(
        onDismiss = onDismiss,
        style = if (tv) BvOverlayStyle.Center else BvOverlayStyle.Auto,
        maxWidth = 640.dp,
    ) {
        BvOverlayHeader(stringResource(R.string.live_send_title), subtitle = ui.vm.title)
        LiveComposer(ui, onSent = onDismiss)
    }
}

/**
 * 输入框、表情和发送。没登录时是一个“登录后发弹幕”的按钮。
 *
 * 没发出去时原文留在输入框里、写明原因，不自动重发。
 *
 * @param trailing 发送按钮后面的按钮，参数是输入框里有没有字
 */
@Composable
private fun LiveComposer(
    ui: LiveRoomUi,
    onSent: () -> Unit = {},
    trailing: @Composable (typing: Boolean) -> Unit = {},
) {
    val vm = ui.vm
    val scheme = MaterialTheme.colorScheme
    val tv = LocalDeviceProfile.current.isTv
    val keyboard = LocalSoftwareKeyboardController.current
    // 打开直播间时的账号，中途换号就不发
    val account = remember { WriteAccount(ui.myMid) }
    val draft = remember(vm.realRoomId) { ui.draft() }
    var emoting by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    val shown = remember { booleanArrayOf(true) }
    DisposableEffect(Unit) { onDispose { shown[0] = false } }
    BackHandler(enabled = emoting) { emoting = false }

    fun send(content: String, sticker: Boolean) {
        if (sending || content.isBlank() || !ui.gate.ensureLogin()) return
        val reply = ui.reply.takeIf { !sticker }
        sending = true
        ui.composeError = null
        ui.gate.run(
            account = account,
            showError = false,
            onResult = { failure ->
                sending = false
                if (failure == null) {
                    if (!sticker) {
                        // 发送途中可能接着写了下一句，只去掉发出去的那段
                        val rest = draft.field.text.removePrefix(content)
                        draft.field = TextFieldValue(rest, TextRange(rest.length))
                        if (ui.reply == reply) ui.reply = null
                    }
                    if (shown[0]) onSent()
                } else {
                    val reason = ui.text(R.string.live_send_failed, failure.userMessage())
                    ui.composeError = reason
                    if (!shown[0]) ui.show(reason, durationMs = 6_000L)
                }
            },
        ) { current ->
            // 弹幕只有一行
            vm.send(current, if (sticker) content else content.replace('\n', ' ').trim(), reply, sticker)
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ui.composeError?.let {
            Text(it, Modifier.padding(horizontal = 8.dp), style = BvType.Label, color = scheme.error)
        }
        ui.reply?.let { target ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.live_send_reply, target.name),
                    modifier = Modifier.weight(1f),
                    style = BvType.Label,
                    color = scheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                BvIconButton(
                    icon = painterResource(R.drawable.ic_close_24),
                    contentDescription = stringResource(R.string.live_send_reply_cancel),
                    onClick = { ui.reply = null },
                    size = 28.dp,
                    iconSize = 18.dp,
                )
            }
        }
        val typing = draft.field.text.isNotBlank()
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            if (!ui.gate.isLoggedIn) {
                BvButton(
                    text = stringResource(R.string.live_send_login),
                    onClick = { ui.gate.ensureLogin() },
                    modifier = Modifier.weight(1f),
                    style = BvButtonStyle.Tonal,
                    height = 44.dp,
                )
            } else {
                ComposerField(
                    draft = draft,
                    hint = stringResource(R.string.live_send_hint),
                    enabled = true,
                    onPress = { emoting = false },
                    modifier = Modifier.weight(1f),
                    minHeight = 20.dp,
                    maxLines = 3,
                )
                if (tv) LiveVoiceButton { draft.insert(it) }
                BvIconButton(
                    icon = painterResource(R.drawable.ic_mood_24),
                    contentDescription = stringResource(R.string.live_emote),
                    onClick = {
                        emoting = !emoting
                        if (emoting) keyboard?.hide()
                    },
                    style = if (emoting) BvIconButtonStyle.SecondaryTonal else BvIconButtonStyle.Standard,
                    size = 44.dp,
                )
                // 电视上按钮不能忽隐忽现，否则丢焦点
                if (typing || tv) {
                    BvIconButton(
                        icon = painterResource(R.drawable.ic_send_filled_24),
                        contentDescription = stringResource(R.string.common_send),
                        onClick = { send(draft.field.text, sticker = false) },
                        style = BvIconButtonStyle.Filled,
                        size = 44.dp,
                        enabled = tv || !sending,
                    )
                }
            }
            trailing(typing)
        }
        if (emoting) {
            LiveEmotePanel(
                ui = ui,
                onPick = { emote ->
                    when {
                        emote.locked -> ui.show(emote.lockHint.ifBlank { ui.text(R.string.live_emote_locked) })
                        emote.isSticker -> send(emote.key, sticker = true)
                        else -> draft.insert(emote.text)
                    }
                },
            )
        }
    }
}

/** 电视遥控器的语音输入，系统没有语音识别时不显示 */
@Composable
private fun LiveVoiceButton(onText: (String) -> Unit) {
    val context = LocalContext.current
    val intent = remember {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
    }
    val available = remember(context) { intent.resolveActivity(context.packageManager) != null }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let(onText)
        }
    }
    if (!available) return
    BvIconButton(
        icon = painterResource(R.drawable.ic_mic_24),
        contentDescription = stringResource(R.string.ds_voice_search),
        onClick = { launcher.launch(intent) },
        size = 44.dp,
    )
}

/** 房间里能用的表情。文字型插进输入框，图片型点一下直接发出去，没解锁的带锁。 */
@Composable
private fun LiveEmotePanel(ui: LiveRoomUi, onPick: (LivePackEmote) -> Unit) {
    val vm = ui.vm
    LaunchedEffect(vm.realRoomId) { vm.loadEmotes() }
    var selected by remember { mutableIntStateOf(0) }
    val packs = vm.emotes
    val error = vm.emotesError
    Column(
        Modifier
            .fillMaxWidth()
            .height(EmotePanelHeight),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when {
            packs == null && error != null -> PageMessage(error.userMessage(), onRetry = { vm.loadEmotes() })
            packs == null -> FullPageLoading()
            packs.isEmpty() -> PageMessage(stringResource(R.string.live_emote_empty))
            else -> {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(2.dp)) {
                    itemsIndexed(packs, key = { index, pack -> "${pack.id}-$index" }) { index, pack ->
                        BvChip(text = pack.name, selected = index == selected, onClick = { selected = index })
                    }
                }
                val pack = packs[selected.coerceIn(packs.indices)]
                val big = pack.emotes.any { it.isSticker }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(if (big) 64.dp else 44.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(pack.emotes, key = { index, _ -> "${pack.id}-$index" }) { _, emote ->
                        Box(
                            Modifier
                                .bvFocus(scale = 1.15f, corner = 12.dp)
                                .bvClickable(onClickLabel = emote.text) { onPick(emote) }
                                .aspectRatio(1f)
                                .padding(4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            AsyncImage(
                                model = emote.image.url,
                                contentDescription = emote.text,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .alpha(if (emote.locked) .4f else 1f),
                            )
                            if (emote.locked) {
                                Icon(
                                    painterResource(R.drawable.ic_lock_24),
                                    contentDescription = null,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
