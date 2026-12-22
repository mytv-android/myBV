package com.github.mytv.bv.ui.feature.dynamic

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.component.BvSelectionMark
import com.github.mytv.bv.ui.designsystem.component.BvSwitch
import com.github.mytv.bv.ui.designsystem.component.BvTextField
import com.github.mytv.bv.ui.designsystem.component.FullPageLoading
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.designsystem.component.compactCount
import com.github.mytv.bv.ui.designsystem.component.overlayFocusOnKeys
import com.github.mytv.bv.ui.designsystem.focus.bvFocus
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.navigation.LocalWriteGate
import com.github.mytv.bv.ui.navigation.userMessage
import com.github.mytv.bv.util.AppScope
import com.github.mytv.bv.util.DynamicMute
import com.github.mytv.bv.util.DynamicPrefs
import com.github.mytv.bv.viewmodel.dynamic.DynamicMarks
import dev.aaa1115910.biliapi.entity.user.DynamicAdditional
import dev.aaa1115910.biliapi.entity.user.DynamicItem
import dev.aaa1115910.biliapi.entity.user.DynamicReportReason
import dev.aaa1115910.biliapi.entity.user.VoteInfo
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.repositories.DynamicRepository
import dev.aaa1115910.biliapi.repositories.RelationRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 「12 月 25 日 20:00」，[seconds] 是秒 */
internal fun dynamicTime(seconds: Long, pattern: String): String =
    SimpleDateFormat(pattern, Locale.CHINA).format(Date(seconds * 1000L))

// ---------- 正文下面的投票和预约卡 ----------

@Composable
private fun AttachedCard(
    icon: Int,
    title: String,
    text: String,
    onClick: (() -> Unit)?,
    trailing: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.bvFocus(scale = 1.02f, corner = 16.dp) else Modifier)
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.surfaceContainerHigh)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = scheme.primary, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                style = BvType.BodyBold,
                color = scheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (text.isNotEmpty()) {
                Text(text, style = BvType.Meta, color = scheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing()
    }
}

@Composable
internal fun VoteCard(vote: DynamicAdditional.Vote, onClick: (() -> Unit)?) {
    val ended = vote.endTime > 0L && vote.endTime * 1000L < System.currentTimeMillis()
    AttachedCard(
        icon = R.drawable.ic_how_to_vote_24,
        title = vote.title,
        text = listOfNotNull(
            stringResource(R.string.dynamic2_vote_joined, compactCount(vote.joined)),
            when {
                vote.endTime <= 0L -> null
                ended -> stringResource(R.string.dynamic2_vote_ended)
                else -> stringResource(R.string.dynamic2_vote_until, dynamicTime(vote.endTime, "M月d日 HH:mm"))
            },
        ).joinToString(" · "),
        onClick = onClick,
    ) {
        if (onClick != null) {
            Text(
                stringResource(if (ended) R.string.dynamic2_vote_result else R.string.dynamic2_vote_open),
                style = BvType.Label,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
internal fun ReserveCard(source: DynamicAdditional.Reserve, onClick: (() -> Unit)?) {
    val reserve = DynamicMarks.reserveOf(source)
    AttachedCard(
        icon = R.drawable.ic_notifications_24,
        title = reserve.title,
        text = (reserve.lines + reserve.prize).filter { it.isNotBlank() }.joinToString(" · "),
        onClick = null,
    ) {
        val label = reserve.buttonText()
        if (onClick != null && reserve.enabled) {
            BvChip(text = label, selected = !reserve.reserved, onClick = onClick)
        } else {
            Text(label, style = BvType.Label, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ---------- 投票 ----------

/** 参与投票、看结果。已经投过或者截止了就显示票数。 */
@Composable
internal fun VoteSheet(id: Long, dynamicId: String, onDismiss: () -> Unit) {
    val repository: DynamicRepository = koinInject()
    val gate = LocalWriteGate.current
    val done = stringResource(R.string.dynamic2_vote_done)
    var attempt by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<VoteInfo?>(null) }
    var picked by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var anonymous by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }

    LaunchedEffect(id, attempt) {
        error = null
        try {
            info = withContext(Dispatchers.IO) { repository.getVote(id) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.userMessage()
        }
    }

    BvOverlay(onDismiss = onDismiss, maxWidth = 460.dp) {
        val vote = info
        if (vote == null) {
            BvOverlayHeader(stringResource(R.string.dynamic2_vote))
            Box(Modifier.height(180.dp)) {
                val message = error
                if (message != null) PageMessage(message, onRetry = { attempt++ }) else FullPageLoading()
            }
            return@BvOverlay
        }
        val closed = vote.voted || vote.finished
        BvOverlayHeader(
            title = vote.title.ifBlank { stringResource(R.string.dynamic2_vote) },
            subtitle = listOfNotNull(
                vote.desc.takeIf { it.isNotBlank() },
                stringResource(R.string.dynamic2_vote_joined, compactCount(vote.joined)),
                when {
                    vote.finished -> stringResource(R.string.dynamic2_vote_ended)
                    vote.endTime > 0L ->
                        stringResource(R.string.dynamic2_vote_until, dynamicTime(vote.endTime, "M月d日 HH:mm"))

                    else -> null
                },
                if (vote.maxChoices > 1) stringResource(R.string.dynamic2_vote_max, vote.maxChoices) else null,
            ).joinToString(" · "),
        )
        val total = vote.options.sumOf { it.count ?: 0L }
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            vote.options.forEach { option ->
                val selected = option.index in if (closed) vote.myVotes else picked
                VoteOption(
                    text = option.text,
                    count = option.count.takeIf { closed },
                    total = total,
                    selected = selected,
                    onClick = {
                        if (!closed) {
                            picked = when {
                                selected -> picked - option.index
                                vote.maxChoices == 1 -> setOf(option.index)
                                picked.size < vote.maxChoices -> picked + option.index
                                else -> picked
                            }
                        }
                    },
                )
            }
        }
        if (closed) return@BvOverlay
        BvListItem(
            title = stringResource(R.string.dynamic2_vote_anonymous),
            onClick = { anonymous = !anonymous },
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            focusScale = 1.03f,
            trailing = { BvSwitch(checked = anonymous, onCheckedChange = null) },
        )
        BvButton(
            text = stringResource(R.string.dynamic2_vote_submit),
            onClick = {
                val choices = picked
                sending = true
                var result: VoteInfo? = null
                gate.run(
                    success = done,
                    onResult = { failure ->
                        sending = false
                        if (failure == null) result?.let { info = it }
                    },
                ) { result = repository.vote(it, vote, choices, anonymous, dynamicId) }
                if (!gate.isLoggedIn) sending = false
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            enabled = picked.isNotEmpty() && !sending,
        )
    }
}

/** 一个选项，有票数时背景按比例填色。 */
@Composable
private fun VoteOption(text: String, count: Long?, total: Long, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val share = if (count != null && total > 0L) count.toFloat() / total else 0f
    Box(Modifier.clip(RoundedCornerShape(16.dp))) {
        if (count != null) {
            Box(Modifier.matchParentSize()) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(share.coerceIn(0f, 1f))
                        .background(scheme.secondaryContainer)
                )
            }
        }
        BvListItem(
            title = text,
            subtitle = count?.let {
                stringResource(R.string.dynamic2_vote_count, compactCount(it), (share * 100).toInt())
            },
            onClick = onClick,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            focusScale = 1.02f,
            trailing = if (count == null || selected) {
                { BvSelectionMark(selected = selected) }
            } else null,
        )
    }
}

// ---------- 举报 ----------

private val DynamicReportReason.label: Int
    get() = when (this) {
        DynamicReportReason.Advert -> R.string.dynamic2_report_advert
        DynamicReportReason.Provoke -> R.string.dynamic2_report_provoke
        DynamicReportReason.Vulgar -> R.string.dynamic2_report_vulgar
        DynamicReportReason.Attack -> R.string.dynamic2_report_attack
        DynamicReportReason.Illegal -> R.string.dynamic2_report_illegal
        DynamicReportReason.PoliticalRumor -> R.string.dynamic2_report_political
        DynamicReportReason.SocialRumor -> R.string.dynamic2_report_social
        DynamicReportReason.FalseInfo -> R.string.dynamic2_report_false
        DynamicReportReason.IllegalLink -> R.string.dynamic2_report_link
        DynamicReportReason.Other -> R.string.dynamic2_report_other
    }

/** 选原因，可以顺便把作者加入黑名单。两件事的结果分开说，没交成功时选的还在。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DynamicReportSheet(item: DynamicItem, onDismiss: () -> Unit) {
    val repository: DynamicRepository = koinInject()
    val relations: RelationRepository = koinInject()
    val gate = LocalWriteGate.current
    val messages = LocalBvMessages.current
    val context = LocalContext.current
    // 记住打开时的账号，中途换号就不提交
    var account by remember { mutableStateOf<WriteAccount?>(null) }
    LaunchedEffect(Unit) { gate.withLogin { account = it } }
    var reason by remember { mutableStateOf<DynamicReportReason?>(null) }
    var detail by remember { mutableStateOf("") }
    var block by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    val needsDetail = reason?.needsDetail == true

    BvOverlay(onDismiss = onDismiss, maxWidth = 460.dp, autoFocus = overlayFocusOnKeys) {
        BvOverlayHeader(
            stringResource(R.string.dynamic2_report_title),
            subtitle = stringResource(R.string.dynamic2_report_hint, item.author.author),
        )
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FlowRow(
                Modifier.focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DynamicReportReason.entries.forEach { option ->
                    BvChip(
                        text = stringResource(option.label),
                        selected = reason == option,
                        onClick = { reason = option },
                    )
                }
            }
            if (needsDetail) {
                BvTextField(
                    value = detail,
                    onValueChange = { detail = it },
                    label = stringResource(R.string.dynamic2_report_detail),
                    singleLine = false,
                    minLines = 2,
                    maxLength = 200,
                )
            }
            BvListItem(
                title = stringResource(R.string.dynamic2_report_block),
                onClick = { block = !block },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                focusScale = 1.03f,
                trailing = { BvSwitch(checked = block, onCheckedChange = null) },
            )
        }
        BvButton(
            text = stringResource(R.string.space_report_submit),
            onClick = {
                val why = reason
                val id = item.id
                val by = account
                if (why != null && id != null && by != null) {
                    val alsoBlock = block
                    sending = true
                    var blockError: Throwable? = null
                    gate.run(
                        account = by,
                        onResult = { failure ->
                            sending = false
                            if (failure == null) {
                                val text = when {
                                    !alsoBlock -> context.getString(R.string.space_report_done)
                                    blockError == null -> context.getString(R.string.dynamic2_reported_and_blocked)
                                    else -> context.getString(
                                        R.string.dynamic2_reported_block_failed, blockError?.userMessage().orEmpty(),
                                    )
                                }
                                messages.show(text, durationMs = if (blockError == null) 3_000L else 6_000L)
                                onDismiss()
                            }
                        },
                    ) { current ->
                        repository.report(current, id, item.author.mid, why, detail)
                        if (alsoBlock) {
                            try {
                                relations.setBlocked(current, item.author.mid, true)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                blockError = e
                            }
                        }
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp),
            enabled = reason != null && !sending && (!needsDetail || detail.isNotBlank()),
        )
    }
}

// ---------- 不想看的 ----------

/**
 * 本机的过滤：带货动态、关键词、屏蔽的 UP 主。改了立刻存。
 *
 * @param onLoosened 放宽了条件，之前拦下的要重新加载
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DynamicMuteSheet(mute: DynamicMute, onLoosened: () -> Unit, onDismiss: () -> Unit) {
    var word by remember { mutableStateOf("") }
    val invalid = word.isNotBlank() && DynamicMute.ruleOf(word) == null
    fun save(next: DynamicMute, loosened: Boolean) {
        // 点完马上关掉也要存下来
        AppScope.launch {
            DynamicPrefs.save(next)
            if (loosened) onLoosened()
        }
    }

    val add: () -> Unit = {
        val text = word.trim()
        if (text.isNotEmpty() && !invalid) {
            if (text !in mute.words) save(mute.copy(words = mute.words + text), loosened = false)
            word = ""
        }
    }
    BvOverlay(onDismiss = onDismiss, maxWidth = 460.dp, autoFocus = overlayFocusOnKeys) {
        BvOverlayHeader(
            stringResource(R.string.dynamic2_mute_title),
            subtitle = stringResource(R.string.dynamic2_mute_hint),
        )
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BvListItem(
                title = stringResource(R.string.dynamic2_mute_goods),
                onClick = { save(mute.copy(hideGoods = !mute.hideGoods), loosened = mute.hideGoods) },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                focusScale = 1.03f,
                trailing = { BvSwitch(checked = mute.hideGoods, onCheckedChange = null) },
            )
            BvTextField(
                value = word,
                onValueChange = { word = it },
                label = stringResource(R.string.dynamic2_mute_words),
                placeholder = stringResource(R.string.dynamic2_mute_words_hint),
                error = if (invalid) stringResource(R.string.dynamic2_mute_words_invalid) else null,
                onImeAction = add,
                trailing = {
                    BvIconButton(
                        icon = painterResource(R.drawable.ic_add_24),
                        contentDescription = stringResource(R.string.dynamic2_mute_add),
                        onClick = add,
                        enabled = word.isNotBlank() && !invalid,
                        size = 36.dp,
                    )
                },
            )
            if (mute.words.isNotEmpty()) {
                RemovableChips(mute.words, label = { it }) { save(mute.copy(words = mute.words - it), loosened = true) }
            }
            if (mute.users.isNotEmpty()) {
                Text(
                    stringResource(R.string.dynamic2_mute_users),
                    style = BvType.Label,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                RemovableChips(mute.users.entries.toList(), label = { it.value.ifBlank { it.key.toString() } }) {
                    save(mute.copy(users = mute.users - it.key), loosened = true)
                }
            }
        }
    }
}

/** 点一下就去掉的一组标签 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> RemovableChips(items: List<T>, label: (T) -> String, onRemove: (T) -> Unit) {
    FlowRow(
        Modifier.focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items.forEach { item ->
            BvChip(
                text = label(item),
                selected = false,
                icon = painterResource(R.drawable.ic_close_24),
                onClick = { onRemove(item) },
            )
        }
    }
}
