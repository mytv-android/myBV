package com.github.mytv.bv.ui.feature.compose

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvActionMenu
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvConfirmDialog
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.component.BvTextField
import com.github.mytv.bv.ui.designsystem.component.FullPageLoading
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.dynamic.dynamicTime
import com.github.mytv.bv.ui.navigation.userMessage
import dev.aaa1115910.biliapi.entity.user.DynamicPost
import dev.aaa1115910.biliapi.entity.user.DynamicReplyRule
import dev.aaa1115910.biliapi.entity.user.DynamicTopic
import dev.aaa1115910.biliapi.entity.user.VoteDraft
import dev.aaa1115910.biliapi.repositories.DynamicRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import java.util.Calendar

/** 写动态时打开的弹层。 */
@Composable
internal fun ComposeSheets(composer: Composer) {
    val draft = composer.draft
    val close: () -> Unit = { composer.sheet = null }
    when (composer.sheet) {
        null -> Unit
        ComposeSheet.Topic -> TopicSheet(onPick = { draft.topic = it }, onDismiss = close)
        ComposeSheet.Vote -> VoteEditorSheet(
            initial = draft.vote?.draft,
            onDone = { draft.vote = ComposeVote(it.title.trim(), it) },
            onDismiss = close,
        )

        ComposeSheet.Schedule -> ScheduleSheet(draft.publishAt, onPick = { draft.publishAt = it }, onDismiss = close)
        ComposeSheet.Audience -> BvActionMenu(
            title = stringResource(R.string.compose2_audience),
            onDismiss = close,
            actions = listOf(
                BvAction(
                    stringResource(R.string.compose2_audience_all),
                    R.drawable.ic_visibility_24,
                    checked = !draft.onlySelf,
                ) { composer.setOnlySelf(false) },
                BvAction(
                    stringResource(R.string.compose2_audience_self),
                    R.drawable.ic_lock_24,
                    description = stringResource(R.string.compose2_audience_self_hint),
                    checked = draft.onlySelf,
                ) { composer.setOnlySelf(true) },
            ),
        )

        ComposeSheet.Reply -> BvActionMenu(
            title = stringResource(R.string.compose2_reply),
            onDismiss = close,
            actions = DynamicReplyRule.entries.map { rule ->
                BvAction(stringResource(rule.label), checked = draft.reply == rule) { draft.reply = rule }
            },
        )

        ComposeSheet.Discard -> BvConfirmDialog(
            title = stringResource(R.string.compose2_discard_title),
            text = stringResource(R.string.compose2_discard_text),
            confirmText = stringResource(R.string.compose2_discard),
            onConfirm = composer::discard,
            onDismiss = close,
        )
    }
}

/** 搜话题，没输入时列出推荐的 */
@Composable
private fun TopicSheet(onPick: (DynamicTopic) -> Unit, onDismiss: () -> Unit) {
    val repository: DynamicRepository = koinInject()
    var keyword by remember { mutableStateOf("") }
    var topics by remember { mutableStateOf<List<DynamicTopic>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(keyword, attempt) {
        if (keyword.isNotEmpty()) delay(400)
        error = null
        try {
            val word = keyword.trim()
            topics = withContext(Dispatchers.IO) {
                if (word.isEmpty()) repository.getHotTopics() else repository.searchTopics(word)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.userMessage()
        }
    }
    BvOverlay(onDismiss = onDismiss, maxWidth = 460.dp) {
        BvOverlayHeader(stringResource(R.string.compose2_topic))
        BvTextField(
            value = keyword,
            onValueChange = { keyword = it },
            placeholder = stringResource(R.string.compose2_topic_hint),
        )
        Box(
            Modifier
                .fillMaxWidth()
                .height(320.dp)
                .padding(top = 8.dp)
        ) {
            val list = topics
            val message = error
            when {
                message != null -> PageMessage(message, onRetry = { attempt++ })
                list == null -> FullPageLoading()
                list.isEmpty() -> PageMessage(
                    stringResource(if (keyword.isBlank()) R.string.compose2_topic_idle else R.string.compose2_topic_empty)
                )
                else -> LazyColumn(contentPadding = PaddingValues(vertical = 4.dp)) {
                    items(list, key = { it.id }) { topic ->
                        BvListItem(
                            title = topic.name,
                            subtitle = topic.detail.takeIf { it.isNotBlank() },
                            icon = painterResource(R.drawable.ic_topic_24),
                            onClick = {
                                onPick(topic)
                                onDismiss()
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            focusScale = 1.03f,
                        )
                    }
                }
            }
        }
    }
}

private const val DAY_SECONDS = 24 * 3600L

/** 投票多久后截止，最长 90 天 */
private val VoteDays = listOf(1, 3, 7, 30, VoteDraft.MAX_DAYS)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VoteEditorSheet(initial: VoteDraft?, onDone: (VoteDraft) -> Unit, onDismiss: () -> Unit) {
    var title by remember { mutableStateOf(initial?.title.orEmpty()) }
    var desc by remember { mutableStateOf(initial?.desc.orEmpty()) }
    val options = remember {
        mutableStateListOf<String>().apply {
            addAll(initial?.options.orEmpty())
            while (size < VoteDraft.MIN_OPTIONS) add("")
        }
    }
    var maxChoices by remember { mutableIntStateOf(initial?.maxChoices ?: 1) }
    var duration by remember { mutableLongStateOf(initial?.durationSeconds ?: (7 * DAY_SECONDS)) }
    // 空着的选项不算
    val filled = options.map { it.trim() }.filter { it.isNotEmpty() }
    val repeated = filled.size != filled.distinct().size
    val choices = maxChoices.coerceIn(1, filled.size.coerceAtLeast(1))
    val valid = title.isNotBlank() && title.trim().length <= VoteDraft.MAX_TITLE &&
        desc.trim().length <= VoteDraft.MAX_DESC && filled.size >= VoteDraft.MIN_OPTIONS && !repeated &&
        filled.all { it.length <= VoteDraft.MAX_OPTION }

    BvOverlay(onDismiss = onDismiss, maxWidth = 480.dp) {
        BvOverlayHeader(stringResource(R.string.compose2_vote))
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BvTextField(
                value = title,
                onValueChange = { title = it },
                label = stringResource(R.string.compose2_vote_title),
                maxLength = VoteDraft.MAX_TITLE,
            )
            BvTextField(
                value = desc,
                onValueChange = { desc = it },
                label = stringResource(R.string.compose2_vote_desc),
                singleLine = false,
                maxLength = VoteDraft.MAX_DESC,
            )
            options.forEachIndexed { index, option ->
                BvTextField(
                    value = option,
                    onValueChange = { options[index] = it },
                    label = stringResource(R.string.compose2_vote_option, index + 1),
                    maxLength = VoteDraft.MAX_OPTION,
                    trailing = if (options.size > VoteDraft.MIN_OPTIONS) {
                        {
                            BvIconButton(
                                icon = painterResource(R.drawable.ic_close_24),
                                contentDescription = stringResource(R.string.compose2_remove),
                                onClick = { options.removeAt(index) },
                                size = 30.dp,
                                iconSize = 18.dp,
                            )
                        }
                    } else null,
                )
            }
            if (repeated) {
                Text(
                    stringResource(R.string.compose2_vote_repeated),
                    style = BvType.Label,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (options.size < VoteDraft.MAX_OPTIONS) {
                BvButton(
                    text = stringResource(R.string.compose2_vote_add_option),
                    onClick = { options.add("") },
                    style = BvButtonStyle.Tonal,
                    icon = painterResource(R.drawable.ic_add_24),
                    height = 40.dp,
                )
            }
            SheetLabel(stringResource(R.string.compose2_vote_choices))
            ChipFlow {
                (1..filled.size.coerceAtLeast(1)).forEach { count ->
                    BvChip(
                        text = if (count == 1) stringResource(R.string.compose2_vote_single)
                        else stringResource(R.string.dynamic2_vote_max, count),
                        selected = choices == count,
                        onClick = { maxChoices = count },
                    )
                }
            }
            SheetLabel(stringResource(R.string.compose2_vote_duration))
            ChipFlow {
                VoteDays.forEach { days ->
                    BvChip(
                        text = stringResource(R.string.compose2_days, days),
                        selected = duration == days * DAY_SECONDS,
                        onClick = { duration = days * DAY_SECONDS },
                    )
                }
            }
        }
        BvButton(
            text = stringResource(R.string.common_done),
            onClick = {
                onDone(VoteDraft(title.trim(), desc.trim(), filled, choices, duration))
                onDismiss()
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 14.dp),
            enabled = valid,
        )
    }
}

/** 选哪天几点发。只能定在 6 分钟后到 7 天内。 */
@Composable
private fun ScheduleSheet(initial: Long?, onPick: (Long) -> Unit, onDismiss: () -> Unit) {
    val today = remember { Calendar.getInstance() }
    // 没选过时先放到一小时后，分钟取整到 5
    val start = remember {
        Calendar.getInstance().apply {
            if (initial != null) {
                timeInMillis = initial * 1000L
            } else {
                add(Calendar.HOUR_OF_DAY, 1)
                add(Calendar.MINUTE, (5 - get(Calendar.MINUTE) % 5) % 5)
            }
        }
    }
    var day by remember {
        mutableIntStateOf((0..DAYS_AHEAD).firstOrNull { today.plusDays(it).isSameDay(start) } ?: 0)
    }
    var hour by remember { mutableIntStateOf(start.get(Calendar.HOUR_OF_DAY)) }
    var minute by remember { mutableIntStateOf(start.get(Calendar.MINUTE) / 5 * 5) }
    val picked = today.plusDays(day).apply {
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
        set(Calendar.SECOND, 0)
    }.timeInMillis / 1000L
    val valid = canScheduleAt(picked)

    BvOverlay(onDismiss = onDismiss, maxWidth = 480.dp) {
        BvOverlayHeader(stringResource(R.string.compose2_schedule), subtitle = dynamicTime(picked, "M月d日 EEEE HH:mm"))
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SheetLabel(stringResource(R.string.compose2_schedule_day))
            ChipFlow {
                (0..DAYS_AHEAD).forEach { offset ->
                    BvChip(
                        text = when (offset) {
                            0 -> stringResource(R.string.dynamic_today)
                            1 -> stringResource(R.string.compose2_tomorrow)
                            else -> dynamicTime(today.plusDays(offset).timeInMillis / 1000L, "M月d日")
                        },
                        selected = day == offset,
                        onClick = { day = offset },
                    )
                }
            }
            SheetLabel(stringResource(R.string.compose2_schedule_hour))
            ChipFlow {
                (0..23).forEach { value ->
                    BvChip(text = value.twoDigits(), selected = hour == value, onClick = { hour = value })
                }
            }
            SheetLabel(stringResource(R.string.compose2_schedule_minute))
            ChipFlow {
                (0..55 step 5).forEach { value ->
                    BvChip(text = value.twoDigits(), selected = minute == value, onClick = { minute = value })
                }
            }
            Text(
                stringResource(R.string.compose2_schedule_note),
                style = BvType.Label,
                color = if (valid) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
            )
        }
        BvButton(
            text = stringResource(R.string.common_done),
            onClick = {
                onPick(picked)
                onDismiss()
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 14.dp),
            enabled = valid,
        )
    }
}

private val DAYS_AHEAD = (DynamicPost.MAX_DELAY / DAY_SECONDS).toInt()

private fun Calendar.plusDays(days: Int): Calendar =
    (clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, days) }

private fun Calendar.isSameDay(other: Calendar): Boolean =
    get(Calendar.YEAR) == other.get(Calendar.YEAR) && get(Calendar.DAY_OF_YEAR) == other.get(Calendar.DAY_OF_YEAR)

private fun Int.twoDigits(): String = toString().padStart(2, '0')

@Composable
private fun SheetLabel(text: String) {
    Text(text, style = BvType.Label, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipFlow(content: @Composable () -> Unit) {
    FlowRow(
        Modifier.focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}
