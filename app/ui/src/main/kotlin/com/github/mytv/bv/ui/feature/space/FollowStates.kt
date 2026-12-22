package com.github.mytv.bv.ui.feature.space

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.puremode.FollowedUpRepository
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvActionMenu
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvMessages
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.navigation.LocalWriteGate
import com.github.mytv.bv.ui.navigation.WriteGate
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.repositories.RelationRepository
import dev.aaa1115910.biliapi.repositories.UserRelation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/**
 * 一页里若干人的关注状态，按需读取；别的页面或弹层改了关系会自动更新。
 * 读不到时 [of] 返回 null，按钮上不猜。
 */
@Stable
internal class FollowStates(
    private val repository: RelationRepository,
    private val followedUps: FollowedUpRepository,
    private val gate: WriteGate,
    private val messages: BvMessages,
    private val context: Context,
    private val scope: CoroutineScope,
) {
    private val relations = mutableStateMapOf<Long, UserRelation>()
    private val busy = mutableStateMapOf<Long, Unit>()
    private val jobs = mutableMapOf<Long, Job>()

    /** 自己不显示关注按钮 */
    fun isSelf(mid: Long): Boolean = repository.isLoggedIn && repository.selfMid == mid

    fun of(mid: Long): UserRelation? = relations[mid]

    fun isBusy(mid: Long): Boolean = busy.containsKey(mid)

    fun ensure(mid: Long) {
        if (repository.isLoggedIn && mid !in relations && jobs[mid]?.isActive != true) refresh(mid)
    }

    fun refresh(mid: Long, delayMs: Long = 0L) {
        if (!repository.isLoggedIn) return
        jobs[mid]?.cancel()
        jobs[mid] = scope.launch {
            delay(delayMs)
            val relation = withContext(Dispatchers.IO) { runCatching { repository.getRelation(mid) }.getOrNull() }
            if (relation != null) relations[mid] = relation
        }
    }

    internal suspend fun watch() {
        repository.changes.collect { mid ->
            // 刚写完马上读，偶尔还是旧的
            if (mid in relations) refresh(mid, delayMs = 800L)
        }
    }

    fun follow(mid: Long) = change(mid, R.string.space_follow_done, true, { it.copy(followed = true) }) { account ->
        // 之前没读到关系的，先读一次，已经关注了就不再发
        val current = relations[mid] ?: repository.getRelation(mid)
        if (!current.followed) repository.follow(account, mid)
    }

    fun unfollow(mid: Long) = change(
        mid,
        R.string.space_unfollow_done,
        false,
        { it.copy(followed = false, whisper = false, special = false, mutual = false, groupIds = emptySet()) },
    ) { repository.unfollow(it, mid) }

    fun setSpecial(mid: Long, special: Boolean) = change(
        mid,
        if (special) R.string.space_special_on else R.string.space_special_off,
        null,
        { it.copy(special = special) },
    ) { repository.setSpecial(it, mid, special) }

    fun setBlocked(mid: Long, blocked: Boolean) = change(
        mid,
        if (blocked) R.string.space_block_done else R.string.space_unblock_done,
        false,
        { if (blocked) UserRelation(blocked = true) else it.copy(blocked = false) },
    ) { repository.setBlocked(it, mid, blocked) }

    fun removeFan(mid: Long) = change(mid, R.string.space_remove_fan_done, null, { it.copy(mutual = false) }) {
        repository.removeFan(it, mid)
    }

    /** 服务器可能已经不支持悄悄关注，改完再读一次，以读到的为准。 */
    fun setWhisper(mid: Long, whisper: Boolean) {
        if (isBusy(mid)) return
        gate.withLogin { account ->
            busy[mid] = Unit
            gate.run(account = account, onResult = { busy.remove(mid) }) {
                repository.setWhisper(it, mid, whisper)
                delay(800L)
                val actual = runCatching { repository.getRelation(mid) }.getOrNull()
                withContext(Dispatchers.Main) {
                    actual?.let { relation -> relations[mid] = relation }
                    messages.show(
                        context.getString(
                            when {
                                actual == null -> R.string.space_whisper_unknown
                                actual.whisper != whisper -> R.string.space_whisper_rejected
                                whisper -> R.string.space_whisper_on
                                else -> R.string.space_whisper_off
                            }
                        )
                    )
                }
            }
        }
    }

    /** @param followed 改完以后是不是关注着，null = 这次操作不影响 */
    private fun change(
        mid: Long,
        success: Int,
        followed: Boolean?,
        update: (UserRelation) -> UserRelation,
        request: suspend (WriteAccount) -> Unit,
    ) {
        if (isBusy(mid)) return
        gate.withLogin { account ->
            busy[mid] = Unit
            gate.run(
                account = account,
                success = context.getString(success),
                onResult = { error ->
                    busy.remove(mid)
                    if (error == null) {
                        val before = relations[mid] ?: if (followed != null) UserRelation() else null
                        if (before != null) relations[mid] = update(before)
                        // 纯净模式的关注名单跟着变
                        if (followed != null) followedUps.onFollowChanged(mid, followed)
                    }
                },
                request = request,
            )
        }
    }
}

@Composable
internal fun rememberFollowStates(): FollowStates {
    val repository: RelationRepository = koinInject()
    val followedUps: FollowedUpRepository = koinInject()
    val gate = LocalWriteGate.current
    val messages = LocalBvMessages.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val states = remember(repository, followedUps, gate, messages, context, scope) {
        FollowStates(repository, followedUps, gate, messages, context, scope)
    }
    LaunchedEffect(states) { states.watch() }
    return states
}

/** 关注按钮。没关注时点一下就关注；已关注时点开 [RelationMenu]（特别关注、分组、取消关注）。 */
@Composable
internal fun FollowButton(
    mid: Long,
    name: String,
    states: FollowStates,
    modifier: Modifier = Modifier,
    large: Boolean = false,
) {
    if (mid <= 0L || states.isSelf(mid)) return
    LaunchedEffect(mid, states) { states.ensure(mid) }
    var menu by remember(mid) { mutableStateOf(false) }
    val relation = states.of(mid)
    val followed = relation?.followed == true
    BvButton(
        text = stringResource(
            when {
                relation == null || !followed -> R.string.space_follow
                relation.special -> R.string.space_special
                relation.whisper -> R.string.space_whisper
                relation.mutual -> R.string.space_mutual
                else -> R.string.space_followed
            }
        ),
        onClick = {
            when {
                states.isBusy(mid) -> Unit
                followed -> menu = true
                else -> states.follow(mid)
            }
        },
        modifier = modifier,
        style = if (followed) BvButtonStyle.Tonal else BvButtonStyle.Filled,
        icon = painterResource(if (followed) R.drawable.ic_arrow_drop_down_24 else R.drawable.ic_add_24),
        large = large,
    )
    if (menu) RelationMenu(mid, name, states, onDismiss = { menu = false })
}

/** 已关注的人能做什么：特别关注、设置分组、悄悄关注、取消关注。 */
@Composable
internal fun RelationMenu(mid: Long, name: String, states: FollowStates, onDismiss: () -> Unit) {
    var grouping by remember { mutableStateOf(false) }
    if (grouping) {
        RelationSheet(mid, name, onDismiss)
        return
    }
    val relation = states.of(mid) ?: UserRelation(followed = true)
    BvActionMenu(
        title = name,
        onDismiss = onDismiss,
        actions = listOf(
            BvAction(
                stringResource(R.string.space_special),
                icon = R.drawable.ic_star_24,
                checked = relation.special,
            ) { states.setSpecial(mid, !relation.special) },
            BvAction(
                stringResource(R.string.space_set_groups),
                icon = R.drawable.ic_group_24,
                closeOnClick = false,
            ) { grouping = true },
            BvAction(
                stringResource(R.string.space_whisper),
                icon = R.drawable.ic_visibility_off_24,
                description = stringResource(R.string.space_whisper_desc),
                checked = relation.whisper,
            ) { states.setWhisper(mid, !relation.whisper) },
            BvAction(
                stringResource(R.string.space_unfollow),
                icon = R.drawable.ic_person_remove_24,
                danger = true,
            ) { states.unfollow(mid) },
        ),
    )
}
