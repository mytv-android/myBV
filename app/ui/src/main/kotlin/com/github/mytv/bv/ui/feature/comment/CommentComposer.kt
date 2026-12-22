package com.github.mytv.bv.ui.feature.comment

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvIconButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.designsystem.focus.focusRing
import com.github.mytv.bv.ui.designsystem.focus.showFocus
import com.github.mytv.bv.ui.designsystem.focus.tvFieldKeys
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.navigation.LocalWriteGate
import com.github.mytv.bv.ui.navigation.WriteGate
import com.github.mytv.bv.ui.navigation.userMessage
import com.github.mytv.bv.util.formatHourMinSec
import dev.aaa1115910.biliapi.entity.reply.CommentDraft
import dev.aaa1115910.biliapi.entity.reply.CommentPublished
import dev.aaa1115910.biliapi.repositories.CommentActionRepository
import org.koin.compose.koinInject

private enum class ComposerPanel { None, Emote, Mention }

private const val MAX_PICTURE_BYTES = 20L * 1024 * 1024

/**
 * 写评论 / 写回复。发不出去时草稿留着，写明原因，不自动重发；
 * 发送途中关掉面板也会发完，结果用底部提示告诉用户。
 *
 * @param hint 评论区自己的提示语，空的用默认
 * @param positionMs 正在播放的位置；null 表示这里没有播放器，不显示「时间点」
 */
@Composable
internal fun CommentComposer(
    target: CommentComposeTarget,
    hint: String,
    onDismiss: () -> Unit,
    onPublished: (CommentPublished) -> Unit,
    positionMs: (() -> Long?)? = null,
) {
    val context = LocalContext.current
    val gate = LocalWriteGate.current
    val messages = LocalBvMessages.current
    val keyboard = LocalSoftwareKeyboardController.current
    val repository: CommentActionRepository = koinInject()
    val isTv = LocalDeviceProfile.current.isTv
    val scheme = MaterialTheme.colorScheme
    val draft = remember(target) { CommentDrafts.of(target) }
    val isReply = target.replyTo != null
    var panel by remember { mutableStateOf(ComposerPanel.None) }
    var sending by remember { mutableStateOf(false) }
    var uploading by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    val shown = remember { booleanArrayOf(true) }
    DisposableEffect(Unit) { onDispose { shown[0] = false } }

    val text = draft.field.text
    val tooLong = text.length > CommentActionRepository.MAX_LENGTH
    // 只发图也可以，服务器要求至少有一个字，用「分享图片」顶上
    val canSend = !draft.isEmpty && !tooLong && !sending
    val sent = stringResource(R.string.comment_sent)
    val sentWithoutId = stringResource(R.string.comment_sent_without_id)
    val failedKeepDraft = stringResource(R.string.comment_failed_keep_draft)
    val pictureOnly = stringResource(R.string.comment_picture_only)

    val pickPictures = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(CommentActionRepository.MAX_PICTURES)
    ) { uris ->
        val room = CommentActionRepository.MAX_PICTURES - draft.pictures.size
        uris.filter { uri -> draft.pictures.none { it.uri == uri } }
            .take(room)
            .forEach { draft.pictures.add(DraftPicture(it)) }
    }

    fun send() {
        if (!canSend) return
        if (!gate.ensureLogin()) return
        keyboard?.hide()
        sending = true
        error = null
        var published: CommentPublished? = null
        gate.run(
            account = target.account,
            showError = false,
            onResult = { failure ->
                sending = false
                uploading = 0
                if (failure == null) {
                    CommentDrafts.clear(target)
                    published?.let {
                        if (it.rpid == 0L) messages.show(sentWithoutId, durationMs = 5_000L) else messages.show(sent)
                        onPublished(it)
                    }
                    if (shown[0]) onDismiss()
                } else {
                    error = failure.userMessage()
                    if (!shown[0]) messages.show("$failedKeepDraft${failure.userMessage()}", durationMs = 6_000L)
                }
            },
        ) { account ->
            val pictures = if (isReply) emptyList() else draft.pictures.toList().mapIndexed { index, picture ->
                picture.uploaded ?: run {
                    uploading = index + 1
                    val image = context.readPickedImage(picture.uri, MAX_PICTURE_BYTES)
                    repository.uploadImage(account, image.name, image.bytes, image.mimeType)
                        .also { picture.uploaded = it }
                }
            }
            published = repository.publish(
                account,
                CommentDraft(
                    oid = target.oid,
                    type = target.type,
                    message = text.ifBlank { pictureOnly },
                    replyTo = target.replyTo,
                    mentions = draft.mentions.filterKeys { "@$it" in text },
                    pictures = pictures,
                    syncToDynamic = draft.syncToDynamic && !isReply,
                ),
            )
        }
    }

    fun togglePanel(next: ComposerPanel) {
        panel = if (panel == next) ComposerPanel.None else next
        if (panel != ComposerPanel.None) keyboard?.hide()
    }

    BvOverlay(onDismiss = onDismiss, maxWidth = 640.dp, tvWidth = 480.dp) {
        BvOverlayHeader(
            title = target.replyTo?.let { stringResource(R.string.comment_reply_to, it.member.name) }
                ?: stringResource(R.string.comment_write),
            subtitle = when {
                uploading > 0 -> stringResource(R.string.comment_uploading, uploading, draft.pictures.size)
                sending -> stringResource(R.string.comment_sending)
                !draft.isEmpty -> stringResource(R.string.comment_draft_saved)
                else -> null
            },
        )
        ComposerField(
            draft = draft,
            hint = hint.ifBlank { stringResource(R.string.comment_hint) },
            enabled = !sending,
            onPress = { panel = ComposerPanel.None },
        )
        if (error != null || text.length > CommentActionRepository.MAX_LENGTH - 100) {
            Row(Modifier.padding(top = 6.dp)) {
                Text(error.orEmpty(), style = BvType.Label, color = scheme.error, modifier = Modifier.weight(1f))
                Text(
                    "${text.length} / ${CommentActionRepository.MAX_LENGTH}",
                    style = BvType.Label,
                    color = if (tooLong) scheme.error else scheme.onSurfaceVariant,
                )
            }
        }
        if (!isReply && draft.pictures.isNotEmpty()) {
            LazyRow(
                Modifier.padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(draft.pictures, key = { it.uri.toString() }) { picture ->
                    Box {
                        AsyncImage(
                            model = picture.uri,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(76.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(scheme.surfaceContainerHighest),
                        )
                        BvIconButton(
                            icon = painterResource(R.drawable.ic_close_24),
                            contentDescription = stringResource(R.string.comment_remove_picture),
                            onClick = { draft.pictures.remove(picture) },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(2.dp),
                            size = 26.dp,
                            iconSize = 16.dp,
                            enabled = !sending,
                            containerColor = scheme.surface.copy(alpha = .8f),
                        )
                    }
                }
            }
        }
        if (!isReply) {
            BvChip(
                text = stringResource(R.string.comment_sync_dynamic),
                selected = draft.syncToDynamic,
                onClick = { draft.syncToDynamic = !draft.syncToDynamic },
                modifier = Modifier.padding(top = 10.dp),
                icon = if (draft.syncToDynamic) painterResource(R.drawable.ic_check_24) else null,
                enabled = !sending,
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            BvIconButton(
                icon = painterResource(R.drawable.ic_mood_24),
                contentDescription = stringResource(R.string.comment_emote),
                onClick = { togglePanel(ComposerPanel.Emote) },
                style = if (panel == ComposerPanel.Emote) BvIconButtonStyle.SecondaryTonal else BvIconButtonStyle.Standard,
                enabled = !sending,
            )
            BvIconButton(
                icon = painterResource(R.drawable.ic_alternate_email_24),
                contentDescription = stringResource(R.string.comment_mention),
                onClick = { togglePanel(ComposerPanel.Mention) },
                style = if (panel == ComposerPanel.Mention) BvIconButtonStyle.SecondaryTonal else BvIconButtonStyle.Standard,
                enabled = !sending,
            )
            if (positionMs != null) {
                BvIconButton(
                    icon = painterResource(R.drawable.ic_schedule_24),
                    contentDescription = stringResource(R.string.comment_insert_time),
                    onClick = { positionMs()?.let { draft.insert("${it.formatHourMinSec()} ") } },
                    enabled = !sending,
                )
            }
            // 电视上没有相册；回复不能带图，按钮置灰
            if (!isTv) {
                BvIconButton(
                    icon = painterResource(R.drawable.ic_image_24),
                    contentDescription = stringResource(R.string.comment_add_picture),
                    onClick = {
                        pickPictures.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    enabled = !sending && !isReply && draft.pictures.size < CommentActionRepository.MAX_PICTURES,
                )
            }
            Spacer(Modifier.weight(1f))
            BvButton(
                text = stringResource(R.string.comment_publish),
                onClick = ::send,
                icon = painterResource(R.drawable.ic_send_filled_24),
                enabled = canSend,
            )
        }
        when (panel) {
            ComposerPanel.None -> Unit
            ComposerPanel.Emote -> {
                Spacer(Modifier.height(8.dp))
                EmotePanel(onPick = { draft.insert(it.text) }, modifier = Modifier.weight(1f, fill = false))
            }

            ComposerPanel.Mention -> {
                Spacer(Modifier.height(8.dp))
                MentionPanel(
                    onPick = { user ->
                        draft.mentions[user.name] = user.mid
                        draft.insert("@${user.name} ")
                        panel = ComposerPanel.None
                    },
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
        }
    }
}

/** 登录还有效时返回 true，否则弹登录入口。要在界面进入「发送中」之前调用。 */
internal fun WriteGate.ensureLogin(): Boolean {
    var ok = false
    withLogin { ok = true }
    return ok
}

/** 评论和私信的输入框。表情从面板插到光标处，所以用 [CommentDraftState] 而不是普通字符串。 */
@Composable
internal fun ComposerField(
    draft: CommentDraftState,
    hint: String,
    enabled: Boolean,
    onPress: () -> Unit,
    modifier: Modifier = Modifier,
    minHeight: Dp = 72.dp,
    maxLines: Int = 8,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    LaunchedEffect(interaction) {
        // 再点输入框时键盘会回来，表情面板让位
        interaction.interactions.collect { if (it is PressInteraction.Press) onPress() }
    }
    LaunchedEffect(draft) {
        // 接着上次的草稿写，光标放到最后
        draft.field = draft.field.copy(selection = TextRange(draft.field.text.length))
    }
    Box(
        modifier
            .fillMaxWidth()
            .focusRing(showFocus(focused), 20.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(scheme.surfaceContainerHighest)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        BasicTextField(
            value = draft.field,
            onValueChange = { draft.field = it },
            modifier = Modifier
                .fillMaxWidth()
                .tvFieldKeys()
                .heightIn(min = minHeight),
            enabled = enabled,
            maxLines = maxLines,
            textStyle = BvType.Body.copy(color = scheme.onSurface),
            cursorBrush = SolidColor(scheme.primary),
            interactionSource = interaction,
            decorationBox = { inner ->
                if (draft.field.text.isEmpty()) {
                    Text(hint, style = BvType.Body, color = scheme.onSurfaceVariant)
                }
                inner()
            },
        )
    }
}
