package com.github.mytv.bv.ui.feature.compose

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvActionMenu
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvIconButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.BvSwitch
import com.github.mytv.bv.ui.designsystem.component.BvTextField
import com.github.mytv.bv.ui.designsystem.focus.bvFocus
import com.github.mytv.bv.ui.designsystem.focus.focusRing
import com.github.mytv.bv.ui.designsystem.focus.showFocus
import com.github.mytv.bv.ui.designsystem.focus.tvFieldKeys
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.comment.DraftPicture
import com.github.mytv.bv.ui.feature.comment.EmotePanel
import com.github.mytv.bv.ui.feature.comment.MentionPanel
import com.github.mytv.bv.ui.feature.dynamic.DynamicLinkCard
import com.github.mytv.bv.ui.feature.dynamic.coverUrl
import com.github.mytv.bv.ui.feature.dynamic.dynamicTime
import com.github.mytv.bv.ui.feature.dynamic.effective
import com.github.mytv.bv.ui.feature.dynamic.titleText
import dev.aaa1115910.biliapi.entity.user.DynamicItem
import dev.aaa1115910.biliapi.entity.user.DynamicPost
import dev.aaa1115910.biliapi.entity.user.DynamicReplyRule

/** 写的那一半：标题、正文、图片、工具行，和已经加上的话题、投票、被转发的动态。 */
@Composable
internal fun ComposeEditor(
    composer: Composer,
    modifier: Modifier = Modifier,
    bodyHeight: Dp = 120.dp,
    focus: FocusRequester? = null,
) {
    val draft = composer.draft
    val isTv = LocalDeviceProfile.current.isTv
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (composer.restored) RestoredNotice(composer)
        composer.error?.let { ErrorNotice(composer, it) }
        if (!composer.isRepost && !isTv) {
            BvTextField(
                value = draft.title,
                onValueChange = { draft.title = it },
                placeholder = stringResource(R.string.compose2_title_hint),
                maxLength = DynamicPost.MAX_TITLE,
                enabled = !composer.sending,
            )
        }
        BodyField(composer, bodyHeight, focus)
        if (draft.body.pictures.isNotEmpty()) PictureGrid(composer)
        ToolRow(composer)
        BackHandler(composer.panel != ComposePanel.None) { composer.panel = ComposePanel.None }
        when (composer.panel) {
            ComposePanel.None -> Unit
            ComposePanel.Emote -> EmotePanel(
                onPick = { emote ->
                    // 颜文字没有图，就是普通文字
                    if (emote.url.isNotEmpty() && emote.text !in draft.emotes) draft.emotes.add(emote.text)
                    draft.body.insert(emote.text)
                },
                modifier = Modifier.height(280.dp),
            )

            ComposePanel.Mention -> MentionPanel(
                onPick = { user ->
                    draft.body.mentions[user.name] = user.mid
                    draft.body.insert("@${user.name} ")
                    composer.panel = ComposePanel.None
                },
                modifier = Modifier.height(280.dp),
            )
        }
        draft.topic?.let { topic ->
            Attached(
                icon = R.drawable.ic_topic_24,
                title = topic.name,
                subtitle = null,
                enabled = !composer.sending,
                onClick = { composer.sheet = ComposeSheet.Topic },
                onRemove = { draft.topic = null },
            )
        }
        draft.vote?.let { vote ->
            Attached(
                icon = R.drawable.ic_how_to_vote_24,
                title = vote.title,
                subtitle = vote.draft?.options?.joinToString(" / "),
                enabled = !composer.sending,
                // 已经建好的投票改不了，只能去掉
                onClick = if (vote.id == 0L) {
                    { composer.sheet = ComposeSheet.Vote }
                } else null,
                onRemove = { draft.vote = null },
            )
        }
        composer.source?.let { SourcePreview(it) }
    }
}

@Composable
private fun RestoredNotice(composer: Composer) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.tertiaryContainer)
            .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.compose2_restored),
            modifier = Modifier.weight(1f),
            style = BvType.Small,
            color = scheme.onTertiaryContainer,
        )
        BvButton(
            text = stringResource(R.string.compose2_discard),
            onClick = { composer.sheet = ComposeSheet.Discard },
            style = BvButtonStyle.Tonal,
            height = 34.dp,
            horizontalPadding = 14.dp,
            enabled = !composer.sending,
        )
        BvIconButton(
            icon = painterResource(R.drawable.ic_close_24),
            contentDescription = stringResource(R.string.compose2_got_it),
            onClick = { composer.restored = false },
            size = 34.dp,
            iconSize = 18.dp,
        )
    }
}

@Composable
private fun ErrorNotice(composer: Composer, text: String) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.errorContainer)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, modifier = Modifier.weight(1f), style = BvType.Small, color = scheme.onErrorContainer)
        if (composer.conflict) {
            BvButton(
                text = stringResource(R.string.compose2_reload),
                onClick = composer::discard,
                height = 34.dp,
                horizontalPadding = 14.dp,
            )
        }
    }
}

@Composable
private fun BodyField(composer: Composer, minHeight: Dp, focus: FocusRequester?) {
    val draft = composer.draft.body
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    LaunchedEffect(interaction) {
        // 再点输入框时键盘会回来，表情面板让位
        interaction.interactions.collect { if (it is PressInteraction.Press) composer.panel = ComposePanel.None }
    }
    val hint = stringResource(if (composer.isRepost) R.string.compose2_repost_hint else R.string.compose2_body_hint)
    BasicTextField(
        value = draft.field,
        onValueChange = { draft.field = it },
        modifier = Modifier
            .fillMaxWidth()
            .tvFieldKeys()
            .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .focusRing(showFocus(focused), 20.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(scheme.surfaceContainerHigh)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .heightIn(min = minHeight),
        enabled = !composer.sending,
        textStyle = BvType.Body.copy(color = scheme.onSurface),
        cursorBrush = SolidColor(scheme.primary),
        interactionSource = interaction,
        decorationBox = { inner ->
            Box {
                if (draft.field.text.isEmpty()) Text(hint, style = BvType.Body, color = scheme.onSurfaceVariant)
                inner()
            }
        },
    )
}

private const val PICTURE_COLUMNS = 4

@Composable
private fun PictureGrid(composer: Composer) {
    val pictures = composer.draft.body.pictures
    var menu by remember { mutableStateOf<DraftPicture?>(null) }
    val pick = rememberPicturePicker(composer)
    val scheme = MaterialTheme.colorScheme
    // 最后一格是加号
    val cells = buildList<DraftPicture?> {
        addAll(pictures)
        if (pictures.size < DynamicPost.MAX_PICTURES) add(null)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        cells.chunked(PICTURE_COLUMNS).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { picture ->
                    Box(
                        Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                            .bvFocus(scale = 1.05f, corner = 14.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(scheme.surfaceContainerHigh)
                            .clickable(enabled = !composer.sending) { if (picture == null) pick() else menu = picture },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (picture == null) {
                            Icon(
                                painterResource(R.drawable.ic_add_24),
                                contentDescription = stringResource(R.string.comment_add_picture),
                                tint = scheme.onSurfaceVariant,
                            )
                        } else {
                            AsyncImage(
                                model = picture.uri,
                                contentDescription = stringResource(R.string.compose2_picture_index, pictures.indexOf(picture) + 1),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                            BvIconButton(
                                icon = painterResource(R.drawable.ic_close_24),
                                contentDescription = stringResource(R.string.comment_remove_picture),
                                onClick = { pictures.remove(picture) },
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(4.dp),
                                size = 26.dp,
                                iconSize = 16.dp,
                                enabled = !composer.sending,
                                containerColor = scheme.surface.copy(alpha = .8f),
                            )
                        }
                    }
                }
                repeat(PICTURE_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    menu?.let { picture ->
        val index = pictures.indexOf(picture)
        BvActionMenu(
            title = stringResource(R.string.compose2_picture_index, index + 1),
            onDismiss = { menu = null },
            actions = buildList {
                if (index > 0) add(
                    BvAction(stringResource(R.string.compose2_picture_forward), R.drawable.ic_arrow_back_24) {
                        composer.movePicture(picture, -1)
                    }
                )
                if (index in 0 until pictures.lastIndex) add(
                    BvAction(stringResource(R.string.compose2_picture_backward), R.drawable.ic_chevron_right_24) {
                        composer.movePicture(picture, 1)
                    }
                )
                add(
                    BvAction(stringResource(R.string.comment_remove_picture), R.drawable.ic_delete_24, danger = true) {
                        pictures.remove(picture)
                    }
                )
            },
        )
    }
}

@Composable
private fun rememberPicturePicker(composer: Composer): () -> Unit {
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(DynamicPost.MAX_PICTURES)
    ) { composer.addPictures(it) }
    return { launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}

/** 图片、表情、@、话题、投票。转发只能带文字；电视没有相册，也不提供话题和投票。 */
@Composable
private fun ToolRow(composer: Composer) {
    val draft = composer.draft
    val keyboard = LocalSoftwareKeyboardController.current
    val isTv = LocalDeviceProfile.current.isTv
    val full = !composer.isRepost && !isTv
    val pick = rememberPicturePicker(composer)
    val enabled = !composer.sending
    fun toggle(panel: ComposePanel) {
        composer.panel = if (composer.panel == panel) ComposePanel.None else panel
        if (composer.panel != ComposePanel.None) keyboard?.hide()
    }
    Row(
        Modifier
            .fillMaxWidth()
            .focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (full) {
            BvIconButton(
                icon = painterResource(R.drawable.ic_image_24),
                contentDescription = stringResource(R.string.comment_add_picture),
                onClick = pick,
                enabled = enabled && !composer.copying && draft.body.pictures.size < DynamicPost.MAX_PICTURES,
            )
        }
        BvIconButton(
            icon = painterResource(R.drawable.ic_mood_24),
            contentDescription = stringResource(R.string.comment_emote),
            onClick = { toggle(ComposePanel.Emote) },
            style = if (composer.panel == ComposePanel.Emote) BvIconButtonStyle.SecondaryTonal else BvIconButtonStyle.Standard,
            enabled = enabled,
        )
        BvIconButton(
            icon = painterResource(R.drawable.ic_alternate_email_24),
            contentDescription = stringResource(R.string.comment_mention),
            onClick = { toggle(ComposePanel.Mention) },
            style = if (composer.panel == ComposePanel.Mention) BvIconButtonStyle.SecondaryTonal else BvIconButtonStyle.Standard,
            enabled = enabled,
        )
        if (full) {
            BvIconButton(
                icon = painterResource(R.drawable.ic_topic_24),
                contentDescription = stringResource(R.string.compose2_topic),
                onClick = { composer.sheet = ComposeSheet.Topic },
                enabled = enabled,
            )
            BvIconButton(
                icon = painterResource(R.drawable.ic_how_to_vote_24),
                contentDescription = stringResource(R.string.compose2_vote),
                onClick = { composer.sheet = ComposeSheet.Vote },
                enabled = enabled && draft.vote == null,
            )
        }
        if (!draft.isEmpty && !composer.isEdit) {
            BvIconButton(
                icon = painterResource(R.drawable.ic_delete_24),
                contentDescription = stringResource(R.string.compose2_discard),
                onClick = { composer.sheet = ComposeSheet.Discard },
                enabled = enabled,
            )
        }
        Spacer(Modifier.weight(1f))
        val length = draft.body.field.text.length
        Text(
            when {
                composer.copying -> stringResource(R.string.compose2_copying)
                draft.body.pictures.isNotEmpty() ->
                    stringResource(R.string.compose2_picture_count, draft.body.pictures.size, DynamicPost.MAX_PICTURES)

                length > 0 -> stringResource(R.string.compose2_length, length)
                else -> ""
            },
            style = BvType.Label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** 已经加上的话题或投票 */
@Composable
private fun Attached(
    icon: Int,
    title: String,
    subtitle: String?,
    enabled: Boolean,
    onClick: (() -> Unit)?,
    onRemove: () -> Unit,
) {
    BvListItem(
        title = title,
        subtitle = subtitle?.takeIf { it.isNotBlank() },
        icon = painterResource(icon),
        onClick = if (enabled) onClick else null,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
        focusScale = 1.03f,
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        trailing = {
            BvIconButton(
                icon = painterResource(R.drawable.ic_close_24),
                contentDescription = stringResource(R.string.compose2_remove),
                onClick = onRemove,
                size = 34.dp,
                iconSize = 18.dp,
                enabled = enabled,
            )
        },
    )
}

/** 被转发的那条 */
@Composable
internal fun SourcePreview(item: DynamicItem) {
    DynamicLinkCard(
        cover = item.coverUrl().orEmpty(),
        title = item.effective().titleText() ?: stringResource(R.string.dynamic_action_dynamic),
        text = stringResource(R.string.dynamic_at, item.effective().author.author),
    )
}

/** 设置的那一半：谁能看、谁能评论、定时；转发时是要不要同时评论。 */
@Composable
internal fun ComposeOptions(composer: Composer, modifier: Modifier = Modifier) {
    val draft = composer.draft
    val scheme = MaterialTheme.colorScheme
    if (composer.isEdit) {
        Text(
            stringResource(R.string.compose2_edit_note),
            modifier = modifier.padding(horizontal = 8.dp),
            style = BvType.Meta,
            color = scheme.onSurfaceVariant,
        )
        return
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(scheme.surfaceContainer)
                .padding(6.dp)
        ) {
            if (composer.isRepost) {
                OptionRow(
                    icon = R.drawable.ic_comment_outlined_24,
                    title = stringResource(R.string.compose2_also_comment),
                    subtitle = stringResource(R.string.compose2_also_comment_hint),
                    enabled = !composer.sending,
                    onClick = { draft.alsoComment = !draft.alsoComment },
                ) { BvSwitch(checked = draft.alsoComment, onCheckedChange = null) }
                return@Column
            }
            OptionRow(
                icon = if (draft.onlySelf) R.drawable.ic_lock_24 else R.drawable.ic_visibility_24,
                title = stringResource(R.string.compose2_audience),
                subtitle = null,
                enabled = !composer.sending,
                onClick = { composer.sheet = ComposeSheet.Audience },
            ) { OptionValue(stringResource(if (draft.onlySelf) R.string.compose2_audience_self else R.string.compose2_audience_all)) }
            OptionRow(
                icon = R.drawable.ic_comment_outlined_24,
                title = stringResource(R.string.compose2_reply),
                subtitle = null,
                enabled = !composer.sending,
                onClick = { composer.sheet = ComposeSheet.Reply },
            ) { OptionValue(stringResource(draft.reply.label)) }
            val publishAt = draft.publishAt
            OptionRow(
                icon = R.drawable.ic_schedule_24,
                title = stringResource(R.string.compose2_schedule),
                subtitle = if (publishAt == null) stringResource(R.string.compose2_schedule_now)
                else dynamicTime(publishAt, "M月d日 HH:mm"),
                enabled = !composer.sending && !draft.onlySelf,
                onClick = { composer.sheet = ComposeSheet.Schedule },
            ) {
                BvSwitch(
                    checked = publishAt != null,
                    onCheckedChange = { on -> if (on) composer.sheet = ComposeSheet.Schedule else draft.publishAt = null },
                    enabled = !composer.sending && !draft.onlySelf,
                )
            }
        }
        if (!composer.isRepost) {
            Text(
                stringResource(R.string.compose2_schedule_note),
                modifier = Modifier.padding(horizontal = 8.dp),
                style = BvType.Meta,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

internal val DynamicReplyRule.label: Int
    get() = when (this) {
        DynamicReplyRule.Open -> R.string.compose2_reply_open
        DynamicReplyRule.Closed -> R.string.compose2_reply_closed
        DynamicReplyRule.Selected -> R.string.compose2_reply_selected
    }

@Composable
private fun OptionRow(
    icon: Int,
    title: String,
    subtitle: String?,
    enabled: Boolean,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit,
) {
    BvListItem(
        title = title,
        subtitle = subtitle,
        icon = painterResource(icon),
        onClick = if (enabled) onClick else null,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        focusScale = 1.03f,
        trailing = trailing,
    )
}

@Composable
private fun OptionValue(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text,
            style = BvType.Small,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Icon(
            painterResource(R.drawable.ic_chevron_right_24),
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 发布按钮，发的时候写着进度 */
@Composable
internal fun SendButton(composer: Composer, modifier: Modifier = Modifier) {
    val keyboard = LocalSoftwareKeyboardController.current
    BvButton(
        text = when {
            composer.uploading > 0 ->
                stringResource(R.string.compose2_uploading, composer.uploading, composer.draft.body.pictures.size)

            composer.sending -> stringResource(R.string.compose2_sending)
            composer.isEdit -> stringResource(R.string.common_save)
            composer.target.kind == ComposeTarget.Kind.Repost -> stringResource(R.string.dynamic_forward)
            composer.draft.publishAt != null -> stringResource(R.string.compose2_schedule)
            else -> stringResource(R.string.compose2_publish)
        },
        onClick = {
            keyboard?.hide()
            composer.send()
        },
        modifier = modifier,
        enabled = composer.canSend,
        height = 40.dp,
        horizontalPadding = 20.dp,
    )
}
