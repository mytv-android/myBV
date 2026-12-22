package com.github.mytv.bv.ui.feature.pgc

import android.content.Context
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LoadingIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.repository.SeasonFollowStore
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvActionMenu
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvConfirmDialog
import com.github.mytv.bv.ui.designsystem.component.BvMessages
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.navigation.LocalWriteGate
import com.github.mytv.bv.ui.navigation.WriteGate
import com.github.mytv.bv.ui.navigation.userMessage
import com.github.mytv.bv.util.getDisplayName
import com.github.mytv.bv.viewmodel.user.BatchResult
import com.github.mytv.bv.viewmodel.user.FollowingSeasonViewModel
import dev.aaa1115910.biliapi.entity.CarouselData
import dev.aaa1115910.biliapi.entity.season.FollowingSeasonStatus
import dev.aaa1115910.biliapi.entity.season.SeasonFollowState
import org.koin.compose.koinInject

/**
 * 正在改追番状态的一部或几部。
 *
 * @param status 现在是哪一档，几部一起改或者不知道时为空
 * @param drama 电影、电视剧、综艺、纪录片叫「追剧」，番剧和国创叫「追番」
 */
@Immutable
internal class FollowTarget(
    val seasonIds: Set<Int>,
    val title: String,
    val status: FollowingSeasonStatus?,
    val drama: Boolean,
)

/** 追番、换一档、取消追番，影视首页、时间表、我的追番、作品页共用。弹层由 [SeasonFollowDialogs] 画。 */
@Stable
internal class SeasonFollowController(
    val store: SeasonFollowStore,
    private val context: Context,
    private val gate: WriteGate,
    private val messages: BvMessages,
) {
    var choosing by mutableStateOf<FollowTarget?>(null)
    var cancelling by mutableStateOf<FollowTarget?>(null)
    private val busy = mutableStateMapOf<Int, Unit>()

    fun isBusy(seasonId: Int): Boolean = busy.containsKey(seasonId)

    fun isFollowed(seasonId: Int): Boolean = store.isFollowed(seasonId)

    /** 追番按钮：没追就追上，追了就选哪一档。不知道追没追时先读一次，不猜 */
    fun click(seasonId: Int, title: String, drama: Boolean = false) {
        if (seasonId <= 0 || isBusy(seasonId)) return
        val known = store.stateOf(seasonId)
        if (known?.followed == true && known.status != FollowingSeasonStatus.All) {
            choose(seasonId, title, known, drama)
            return
        }
        gate.withLogin { account ->
            var state: SeasonFollowState? = null
            var added = false
            busy[seasonId] = Unit
            gate.run(
                account = account,
                onResult = {
                    busy.remove(seasonId)
                    state?.let { now ->
                        if (added) showFollowed(seasonId, title, now, drama) else choose(seasonId, title, now, drama)
                    }
                },
            ) {
                val now = store.read(seasonId)
                state = if (now.followed) now else store.follow(seasonId, it).also { added = true }
            }
        }
    }

    private fun showFollowed(seasonId: Int, title: String, state: SeasonFollowState, drama: Boolean) {
        val text = when {
            state.status != FollowingSeasonStatus.All ->
                context.getString(R.string.pgc2_followed_into, state.status.getDisplayName(context))

            drama -> context.getString(R.string.pgc2_followed_drama)
            else -> context.getString(R.string.pgc2_followed)
        }
        messages.show(text, action = context.getString(R.string.pgc2_change_status), durationMs = 5_000L) {
            choose(seasonId, title, state, drama)
        }
    }

    private fun choose(seasonId: Int, title: String, state: SeasonFollowState, drama: Boolean) {
        choosing = FollowTarget(
            seasonIds = setOf(seasonId),
            title = title,
            status = state.status.takeIf { it != FollowingSeasonStatus.All },
            drama = drama,
        )
    }

    fun change(target: FollowTarget, status: FollowingSeasonStatus) {
        if (target.status == status) return
        val name = status.getDisplayName(context)
        val success = if (target.seasonIds.size == 1) context.getString(R.string.pgc2_moved_to, name)
        else context.getString(R.string.pgc2_moved_count, target.seasonIds.size, name)
        gate.run(success = success) { store.changeStatus(target.seasonIds, status, it) }
    }

    fun cancel(target: FollowTarget) {
        var result: BatchResult? = null
        gate.run(
            onResult = { result?.let { messages.show(cancelText(target, it), durationMs = 4_000L) } },
        ) { result = store.unfollow(target.seasonIds, it) }
    }

    private fun cancelText(target: FollowTarget, result: BatchResult): String {
        val reason = result.error?.userMessage().orEmpty()
        return when {
            result.failed == 0 && target.seasonIds.size == 1 ->
                context.getString(if (target.drama) R.string.pgc2_unfollowed_drama else R.string.pgc2_unfollowed)

            result.failed == 0 -> context.getString(R.string.pgc2_unfollowed_count, result.done)
            result.done == 0 -> context.getString(R.string.pgc2_unfollow_failed, reason)
            else -> context.getString(R.string.pgc2_unfollow_partial, result.done, result.failed, reason)
        }
    }
}

@Composable
internal fun rememberSeasonFollowController(): SeasonFollowController {
    val store: SeasonFollowStore = koinInject()
    val context = LocalContext.current
    val gate = LocalWriteGate.current
    val messages = LocalBvMessages.current
    return remember(store, context, gate, messages) { SeasonFollowController(store, context, gate, messages) }
}

/** 「追番状态」和取消前的确认 */
@Composable
internal fun SeasonFollowDialogs(controller: SeasonFollowController) {
    controller.choosing?.let { target ->
        val context = LocalContext.current
        val several = target.seasonIds.size > 1
        val actions = FollowingSeasonViewModel.Tiers.map { tier ->
            BvAction(
                label = tier.getDisplayName(context),
                description = stringResource(tier.hint()),
                checked = target.status == tier,
                onClick = { controller.change(target, tier) },
            )
        } + BvAction(
            label = stringResource(if (target.drama) R.string.pgc2_unfollow_drama else R.string.pgc2_unfollow),
            danger = true,
            onClick = { controller.cancelling = target },
        )
        BvActionMenu(
            actions = actions,
            onDismiss = { controller.choosing = null },
            title = stringResource(if (target.drama) R.string.pgc2_status_title_drama else R.string.pgc2_status_title),
            subtitle = if (several) stringResource(R.string.pgc2_picked, target.seasonIds.size) else target.title,
        )
    }
    controller.cancelling?.let { target ->
        val count = target.seasonIds.size
        BvConfirmDialog(
            title = stringResource(if (target.drama) R.string.pgc2_unfollow_title_drama else R.string.pgc2_unfollow_title),
            text = if (count == 1) stringResource(R.string.pgc2_unfollow_text, target.title)
            else stringResource(R.string.pgc2_unfollow_text_count, count),
            confirmText = stringResource(R.string.pgc2_unfollow_confirm, count),
            onConfirm = { controller.cancel(target) },
            onDismiss = { controller.cancelling = null },
        )
    }
}

/** 选这一档会怎样 */
private fun FollowingSeasonStatus.hint(): Int = when (this) {
    FollowingSeasonStatus.Want -> R.string.pgc2_hint_want
    FollowingSeasonStatus.Watched -> R.string.pgc2_hint_watched
    else -> R.string.pgc2_hint_watching
}

/** 行尾的「追番 / 已追」。正在提交时转圈 */
@Composable
internal fun FollowButton(followed: Boolean, busy: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    if (busy) {
        LoadingIndicator(modifier.size(32.dp))
        return
    }
    BvButton(
        text = stringResource(if (followed) R.string.timeline_followed else R.string.timeline_follow),
        onClick = onClick,
        style = if (followed) BvButtonStyle.Outlined else BvButtonStyle.Tonal,
        height = 32.dp,
        horizontalPadding = 14.dp,
        textStyle = BvType.Label,
        modifier = modifier,
    )
}

/** 精选上的「追番 / 已追番」 */
@Composable
internal fun FeaturedFollowButton(
    state: PgcUiState,
    item: CarouselData.CarouselItem,
    seasonId: Int,
    large: Boolean = false,
) {
    val drama = !state.type.isBangumi
    val followed = state.follow.isFollowed(seasonId)
    BvButton(
        text = stringResource(
            when {
                followed && drama -> R.string.pgc2_label_followed_drama
                followed -> R.string.pgc_followed
                drama -> R.string.pgc2_label_follow_drama
                else -> R.string.pgc_follow
            }
        ),
        onClick = { state.follow.click(seasonId, item.title, drama) },
        style = BvButtonStyle.Tonal,
        icon = painterResource(if (followed) R.drawable.ic_check_24 else R.drawable.ic_add_24),
        large = large,
    )
}
