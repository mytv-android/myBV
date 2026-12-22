package com.github.mytv.bv.ui.feature.pgc

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.BvPaneLayout
import com.github.mytv.bv.ui.designsystem.adaptive.BvTwoPane
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.rememberBvPaneLayout
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvActionMenu
import com.github.mytv.bv.ui.designsystem.component.BvAvatar
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvConfirmDialog
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.component.BvSwitch
import com.github.mytv.bv.ui.designsystem.component.BvTabRow
import com.github.mytv.bv.ui.designsystem.component.BvTextField
import com.github.mytv.bv.ui.designsystem.component.BvTvHints
import com.github.mytv.bv.ui.designsystem.component.overlayFocusOnKeys
import com.github.mytv.bv.ui.designsystem.focus.TvColumnPivot
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.designsystem.theme.CoverTheme
import com.github.mytv.bv.ui.feature.comment.BvLinkOpener
import com.github.mytv.bv.ui.feature.comment.rememberBvLinkOpener
import com.github.mytv.bv.ui.feature.library.PageFooter
import com.github.mytv.bv.ui.feature.library.PagedBody
import com.github.mytv.bv.ui.feature.library.TvListFocus
import com.github.mytv.bv.ui.feature.library.countText
import com.github.mytv.bv.ui.feature.library.rememberTvListFocus
import com.github.mytv.bv.ui.feature.message.messageItem
import com.github.mytv.bv.ui.feature.offline.PaneHeader
import com.github.mytv.bv.ui.feature.timeline.SubPageTvTitle
import com.github.mytv.bv.ui.navigation.LocalWriteGate
import com.github.mytv.bv.ui.navigation.PgcReviewRoute
import com.github.mytv.bv.ui.navigation.SpaceRoute
import com.github.mytv.bv.ui.navigation.WriteGate
import com.github.mytv.bv.ui.navigation.userMessage
import com.github.mytv.bv.viewmodel.pgc.ReviewDraft
import com.github.mytv.bv.viewmodel.pgc.SeasonReviewViewModel
import dev.aaa1115910.biliapi.entity.pgc.SeasonReview
import dev.aaa1115910.biliapi.entity.pgc.SeasonReviewSort
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.repositories.PgcReviewRepository
import java.util.Locale
import kotlin.math.roundToInt
import org.koin.androidx.compose.koinViewModel

/** 点评页上的动作：写、改、删、赞、踩，长评的编辑和举报去官方网页 */
@Stable
private class ReviewActions(
    val vm: SeasonReviewViewModel,
    private val gate: WriteGate,
    val links: BvLinkOpener,
    private val mediaId: Long,
    private val posted: String,
    private val saved: String,
    private val deleted: String,
    val openSpace: (Long) -> Unit,
) {
    /** 写短评的账号，编辑框开着时不为空 */
    var writer by mutableStateOf<WriteAccount?>(null)
    var preparing by mutableStateOf(false)
        private set
    var submitting by mutableStateOf(false)
        private set

    /** 没发出去的原因，写在编辑框里 */
    var submitError by mutableStateOf<String?>(null)
        private set
    var menu by mutableStateOf<SeasonReview?>(null)
    var deleting by mutableStateOf<SeasonReview?>(null)

    /** 点开看过的剧透 */
    private val revealed = mutableStateMapOf<Long, Unit>()

    fun isHidden(review: SeasonReview): Boolean = review.spoiler && !revealed.containsKey(review.id)

    fun reveal(review: SeasonReview) {
        revealed[review.id] = Unit
    }

    fun write() {
        if (preparing || submitting) return
        gate.withLogin { account ->
            preparing = true
            gate.run(
                account = account,
                onResult = { error ->
                    preparing = false
                    if (error == null) {
                        submitError = null
                        writer = account
                    }
                },
            ) { vm.prepareDraft() }
        }
    }

    fun submit(draft: ReviewDraft) {
        val account = writer ?: return
        if (submitting) return
        submitting = true
        submitError = null
        gate.run(
            account = account,
            success = if (draft.target == null) posted else saved,
            showError = false,
            onResult = { error ->
                submitting = false
                if (error == null) writer = null else submitError = error.userMessage()
            },
        ) { vm.submit(it, draft) }
    }

    fun delete(review: SeasonReview) = gate.run(success = deleted) { vm.delete(it, review) }

    fun like(review: SeasonReview) = gate.run { vm.toggleLike(it, review) }

    fun dislike(review: SeasonReview) = gate.run { vm.toggleDislike(it, review) }

    /** 长评看全文；有剧透的先点开 */
    fun open(review: SeasonReview) = when {
        isHidden(review) -> reveal(review)
        review.url.isNotBlank() -> links.open(review.url)
        else -> Unit
    }

    /** 官方网页：长评是它自己那一页，短评没有单独的页，开作品的点评页 */
    fun openOfficial(review: SeasonReview) =
        links.open(review.url.ifBlank { "https://www.bilibili.com/bangumi/media/md$mediaId/#short" })
}

/**
 * 点评：短评和长评。手机：评分在上，列表在下；平板、折叠屏、双面屏：一边评分和自己写的，另一边列表；
 * 电视：左边评分，右边列表，长按确认键出菜单。
 */
@Composable
fun PgcReviewScreen(nav: NavController, route: PgcReviewRoute) {
    val vm: SeasonReviewViewModel = koinViewModel()
    LifecycleResumeEffect(vm, route.mediaId) {
        vm.open(route.mediaId)
        onPauseOrDispose { }
    }
    val isTv = LocalDeviceProfile.current.isTv
    CoverTheme(vm.head?.media?.cover, forceDark = isTv) {
        val gate = LocalWriteGate.current
        val links = rememberBvLinkOpener()
        val posted = stringResource(R.string.pgc2_review_posted)
        val saved = stringResource(R.string.pgc2_review_saved)
        val deleted = stringResource(R.string.pgc2_review_deleted)
        val actions = remember(vm, gate, links, route.mediaId) {
            ReviewActions(vm, gate, links, route.mediaId, posted, saved, deleted) { nav.navigate(SpaceRoute(it)) }
        }
        val back: () -> Unit = { nav.popBackStack() }
        if (isTv) {
            ReviewTv(actions, route.title)
        } else when (val layout = rememberBvPaneLayout(tabletFirst = 380.dp)) {
            BvPaneLayout.Single -> ReviewPhone(actions, route.title, back)
            is BvPaneLayout.Split -> BvTwoPane(
                layout,
                Modifier.background(MaterialTheme.colorScheme.surface),
                first = { InfoPane(actions, route.title, back) },
                second = { ListPane(actions, belowStatusBar = layout.vertical) },
            )
        }
        ReviewDialogs(actions)
    }
}

// ---------- 弹层 ----------

@Composable
private fun ReviewDialogs(actions: ReviewActions) {
    val vm = actions.vm
    actions.menu?.let { review ->
        BvActionMenu(
            actions = menuActions(actions, vm.shown(review)),
            onDismiss = { actions.menu = null },
            title = review.author,
            subtitle = if (actions.isHidden(review)) stringResource(R.string.pgc2_review_spoiler)
            else review.title.ifBlank { review.content },
        )
    }
    actions.deleting?.let { review ->
        BvConfirmDialog(
            title = stringResource(R.string.pgc2_review_delete_title),
            text = stringResource(R.string.pgc2_review_delete_text),
            confirmText = stringResource(R.string.pgc2_review_delete_confirm),
            onConfirm = { actions.delete(review) },
            onDismiss = { actions.deleting = null },
        )
    }
    val draft = vm.draft
    if (actions.writer != null && draft != null) ReviewEditor(actions, draft)
}

@Composable
private fun menuActions(actions: ReviewActions, review: SeasonReview): List<BvAction> {
    val long = review.url.isNotBlank()
    val list = mutableListOf<BvAction>()
    if (actions.isHidden(review)) {
        list += BvAction(
            label = stringResource(R.string.pgc2_review_reveal),
            icon = R.drawable.ic_visibility_24,
            onClick = { actions.reveal(review) },
        )
    }
    if (long) {
        list += BvAction(
            label = stringResource(R.string.pgc2_review_read),
            icon = R.drawable.ic_open_in_new_24,
            onClick = { actions.openOfficial(review) },
        )
    }
    if (actions.vm.isMine(review)) {
        if (long) {
            list += BvAction(
                label = stringResource(R.string.pgc2_review_edit_official),
                icon = R.drawable.ic_edit_24,
                onClick = { actions.openOfficial(review) },
            )
        } else {
            list += BvAction(
                label = stringResource(R.string.pgc2_review_edit),
                icon = R.drawable.ic_edit_24,
                onClick = actions::write,
            )
            list += BvAction(
                label = stringResource(R.string.pgc2_review_delete),
                icon = R.drawable.ic_delete_24,
                danger = true,
                onClick = { actions.deleting = review },
            )
        }
        return list
    }
    if (!long) {
        list += BvAction(
            label = stringResource(if (review.liked) R.string.pgc2_review_unlike else R.string.pgc2_review_like),
            icon = if (review.liked) R.drawable.ic_thumb_up_24 else R.drawable.ic_thumb_up_outlined_24,
            checked = review.liked,
            onClick = { actions.like(review) },
        )
        list += BvAction(
            label = stringResource(if (review.disliked) R.string.pgc2_review_undislike else R.string.pgc2_review_dislike),
            icon = if (review.disliked) R.drawable.ic_thumb_down_filled_24 else R.drawable.ic_thumb_down_24,
            checked = review.disliked,
            onClick = { actions.dislike(review) },
        )
    }
    if (review.mid > 0L) {
        list += BvAction(
            label = stringResource(R.string.pgc2_review_author),
            icon = R.drawable.ic_person_24,
            onClick = { actions.openSpace(review.mid) },
        )
    }
    list += BvAction(
        label = stringResource(R.string.pgc2_review_report),
        description = stringResource(R.string.pgc2_review_official_hint),
        icon = R.drawable.ic_flag_24,
        onClick = { actions.openOfficial(review) },
    )
    return list
}

/** 写短评：先选几颗星，正文可以不写。关掉时内容还留着 */
@Composable
private fun ReviewEditor(actions: ReviewActions, draft: ReviewDraft) {
    val scheme = MaterialTheme.colorScheme
    val target = draft.target
    BvOverlay(onDismiss = { actions.writer = null }, autoFocus = overlayFocusOnKeys) {
        BvOverlayHeader(
            title = stringResource(if (target == null) R.string.pgc2_review_write else R.string.pgc2_review_edit),
            subtitle = actions.vm.head?.media?.title,
        )
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (target != null && draft.conflict) {
                Text(
                    stringResource(R.string.pgc2_review_conflict, target.stars, target.content.ifBlank { "-" }),
                    style = BvType.Label,
                    color = scheme.error,
                )
            }
            Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (star in 1..5) {
                    BvIconButton(
                        icon = painterResource(if (star <= draft.stars) R.drawable.ic_star_24 else R.drawable.ic_star_outlined_24),
                        contentDescription = stringResource(R.string.pgc2_stars, star),
                        onClick = { draft.stars = star },
                        size = 48.dp,
                        iconSize = 32.dp,
                        contentColor = if (star <= draft.stars) scheme.primary else scheme.onSurfaceVariant,
                    )
                }
            }
            BvTextField(
                value = draft.text,
                onValueChange = { draft.text = it },
                placeholder = stringResource(R.string.pgc2_review_placeholder),
                singleLine = false,
                minLines = 3,
                maxLines = 6,
                maxLength = PgcReviewRepository.MAX_LENGTH,
                modifier = Modifier.fillMaxWidth(),
            )
            if (target == null) {
                BvListItem(
                    title = stringResource(R.string.pgc2_review_share),
                    onClick = { draft.share = !draft.share },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    trailing = { BvSwitch(checked = draft.share, onCheckedChange = null) },
                    focusScale = 1.02f,
                )
            }
            actions.submitError?.let { Text(it, style = BvType.Small, color = scheme.error) }
            Row(
                Modifier.align(Alignment.End),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (actions.submitting) LoadingIndicator(Modifier.size(32.dp))
                BvButton(
                    text = stringResource(if (target == null) R.string.pgc2_review_publish else R.string.pgc2_review_save),
                    onClick = { actions.submit(draft) },
                    enabled = draft.stars > 0 && !actions.submitting && (target == null || draft.edited),
                )
            }
        }
    }
}

// ---------- 评分和自己写的 ----------

@Composable
private fun Stars(count: Int, size: Dp, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Row(modifier) {
        for (star in 1..5) {
            Icon(
                painterResource(if (star <= count) R.drawable.ic_star_24 else R.drawable.ic_star_outlined_24),
                contentDescription = if (star == 1) stringResource(R.string.pgc2_stars, count) else null,
                tint = if (star <= count) scheme.primary else scheme.outlineVariant,
                modifier = Modifier.size(size),
            )
        }
    }
}

private val ScoreStyle = TextStyle(fontSize = 46.sp, lineHeight = 50.sp, fontWeight = FontWeight.ExtraBold)

@Composable
private fun ScoreHead(actions: ReviewActions, title: String, button: Boolean, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val vm = actions.vm
    val media = vm.head?.media
    val error = vm.headError
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            media?.title ?: title,
            style = BvType.Title,
            color = scheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (media == null && error != null) {
            Text(error.userMessage(), style = BvType.Small, color = scheme.onSurfaceVariant)
            BvButton(
                stringResource(R.string.common_retry),
                onClick = vm::loadHead,
                style = BvButtonStyle.Tonal,
                height = 36.dp,
            )
            return@Column
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val score = media?.score ?: 0f
            if (score > 0f) {
                Text(String.format(Locale.US, "%.1f", score), style = ScoreStyle, color = scheme.onSurface, maxLines = 1)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Stars((score / 2).roundToInt(), size = 18.dp)
                    Text(
                        stringResource(R.string.pgc2_score_count, context.countText(media?.scoreCount ?: 0L)),
                        style = BvType.Label,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            } else {
                Text(
                    if (media == null) "" else stringResource(R.string.pgc2_no_score),
                    style = BvType.Body,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
            }
            if (button) WriteButton(actions)
        }
        if (vm.canWrite == false) {
            Text(
                stringResource(R.string.pgc2_review_not_allowed),
                style = BvType.Label,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

/** 写短评；写过的是改短评。作品不让点评时不出现 */
@Composable
private fun WriteButton(actions: ReviewActions, modifier: Modifier = Modifier) {
    if (actions.vm.canWrite == false) return
    if (actions.preparing) {
        LoadingIndicator(modifier.size(36.dp))
        return
    }
    BvButton(
        text = stringResource(if (actions.vm.mine == null) R.string.pgc2_review_write else R.string.pgc2_review_edit),
        onClick = actions::write,
        height = 40.dp,
        horizontalPadding = 18.dp,
        modifier = modifier,
    )
}

/** 自己写过的短评，触屏上直接有改和删 */
@Composable
private fun MineCard(actions: ReviewActions, review: SeasonReview, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val isTv = LocalDeviceProfile.current.isTv
    val openMenu: () -> Unit = { actions.menu = review }
    Column(
        modifier
            .fillMaxWidth()
            .background(scheme.secondaryContainer, RoundedCornerShape(20.dp))
            .then(if (isTv) Modifier.messageItem(openMenu, openMenu, corner = 20.dp) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.pgc2_review_mine),
                style = BvType.BodyBold,
                color = scheme.onSecondaryContainer,
                modifier = Modifier.weight(1f),
            )
            Stars(review.stars, size = 16.dp)
        }
        if (review.content.isNotBlank()) {
            Text(review.content, style = BvType.Small, color = scheme.onSecondaryContainer)
        }
        if (!isTv) {
            Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BvButton(
                    stringResource(R.string.pgc2_review_delete),
                    onClick = { actions.deleting = review },
                    style = BvButtonStyle.Outlined,
                    height = 32.dp,
                    horizontalPadding = 14.dp,
                    textStyle = BvType.Label,
                )
                if (actions.vm.canWrite != false) {
                    BvButton(
                        stringResource(R.string.pgc2_review_edit),
                        onClick = actions::write,
                        style = BvButtonStyle.Tonal,
                        height = 32.dp,
                        horizontalPadding = 14.dp,
                        textStyle = BvType.Label,
                    )
                }
            }
        }
    }
}

// ---------- 列表 ----------

@Composable
private fun ReviewTabs(vm: SeasonReviewViewModel, modifier: Modifier = Modifier, first: Modifier = Modifier) {
    val context = LocalContext.current
    val shortName = stringResource(R.string.pgc2_review_short)
    val longName = stringResource(R.string.pgc2_review_long)
    fun label(name: String, total: Int) = if (total > 0) "$name ${context.countText(total.toLong())}" else name
    Column(modifier.fillMaxWidth()) {
        BvTabRow(
            tabs = listOf(label(shortName, vm.shortTotal), label(longName, vm.longTotal)),
            selected = if (vm.showLong) 1 else 0,
            onSelect = { vm.switchTo(it == 1) },
        )
        Row(
            Modifier
                .align(Alignment.End)
                .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 6.dp)
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BvChip(
                stringResource(R.string.pgc2_sort_default),
                selected = vm.sort == SeasonReviewSort.Default,
                onClick = { vm.sortBy(SeasonReviewSort.Default) },
                modifier = first,
            )
            BvChip(
                stringResource(R.string.pgc2_sort_newest),
                selected = vm.sort == SeasonReviewSort.Newest,
                onClick = { vm.sortBy(SeasonReviewSort.Newest) },
            )
        }
    }
}

@Composable
private fun emptyText(vm: SeasonReviewViewModel): String =
    stringResource(if (vm.showLong) R.string.pgc2_review_long_empty else R.string.pgc2_review_short_empty)

private fun LazyListScope.reviewItems(actions: ReviewActions, focus: TvListFocus? = null) {
    val vm = actions.vm
    items(vm.list.items, key = { it.id }, contentType = { "review" }) { item ->
        ReviewCard(actions, vm.shown(item), focus)
    }
    item(key = "footer", contentType = "footer") { PageFooter(vm.list) }
}

@Composable
private fun ReviewCard(actions: ReviewActions, review: SeasonReview, focus: TvListFocus?) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val openMenu: () -> Unit = {
        focus?.opened(review.id)
        actions.menu = review
    }
    // 电视上短评没有可打开的，确认键也出菜单
    val open: () -> Unit = {
        focus?.opened(review.id)
        if (focus != null && review.url.isBlank() && !actions.isHidden(review)) openMenu() else actions.open(review)
    }
    val hidden = actions.isHidden(review)
    Row(
        Modifier
            .fillMaxWidth()
            .then(
                if (focus != null) {
                    focus.on(review.id)
                        .background(scheme.surfaceContainer, RoundedCornerShape(16.dp))
                        .messageItem(open, openMenu)
                } else {
                    Modifier.pressable(16.dp, onLongClick = openMenu, onClick = open)
                }
            )
            .padding(horizontal = 12.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BvAvatar(url = review.avatar, size = 36.dp, fallbackText = review.author)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    review.author,
                    style = BvType.Label,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (review.stars > 0) Stars(review.stars, size = 14.dp)
            }
            if (review.title.isNotBlank()) {
                Text(
                    review.title,
                    style = BvType.BodyBold,
                    color = scheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (hidden) {
                Text(stringResource(R.string.pgc2_review_spoiler_tap), style = BvType.Small, color = scheme.primary)
            } else if (review.content.isNotBlank()) {
                Text(
                    review.content,
                    style = BvType.Small,
                    color = scheme.onSurface,
                    maxLines = if (review.url.isBlank()) Int.MAX_VALUE else 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val meta = listOf(review.timeText, review.progress).filter { it.isNotBlank() }.joinToString(" · ")
            if (focus != null || review.url.isNotBlank()) {
                val counts = listOfNotNull(
                    review.likes.takeIf { it > 0 }?.let { stringResource(R.string.pgc2_likes, context.countText(it)) },
                    review.replies.takeIf { it > 0 }?.let { stringResource(R.string.pgc2_replies, context.countText(it)) },
                )
                Text(
                    (listOf(meta).filter { it.isNotBlank() } + counts).joinToString(" · "),
                    style = BvType.Meta,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        meta,
                        style = BvType.Meta,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    CountButton(
                        icon = if (review.liked) R.drawable.ic_thumb_up_24 else R.drawable.ic_thumb_up_outlined_24,
                        label = stringResource(R.string.pgc2_review_like),
                        count = if (review.likes > 0) context.countText(review.likes) else "",
                        active = review.liked,
                        onClick = { actions.like(review) },
                    )
                    CountButton(
                        icon = if (review.disliked) R.drawable.ic_thumb_down_filled_24 else R.drawable.ic_thumb_down_24,
                        label = stringResource(R.string.pgc2_review_dislike),
                        count = "",
                        active = review.disliked,
                        onClick = { actions.dislike(review) },
                    )
                    CountButton(
                        icon = R.drawable.ic_more_vert_24,
                        label = stringResource(R.string.pgc2_more),
                        count = "",
                        active = false,
                        onClick = openMenu,
                    )
                }
            }
        }
    }
}

@Composable
private fun CountButton(icon: Int, label: String, count: String, active: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val color = if (active) scheme.primary else scheme.onSurfaceVariant
    Row(
        Modifier
            .pressable(18.dp, onClick = onClick)
            .padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = label, tint = color, modifier = Modifier.size(18.dp))
        if (count.isNotEmpty()) Text(count, style = BvType.Meta, color = color, maxLines = 1)
    }
}

// ---------- 手机 ----------

@Composable
private fun ReviewPhone(actions: ReviewActions, title: String, onBack: () -> Unit) {
    val vm = actions.vm
    val mine = vm.mine
    val scheme = MaterialTheme.colorScheme
    val state = rememberLazyListState()
    val tabsAt = if (mine == null) 1 else 2
    LaunchedEffect(vm.showLong, vm.sort) {
        // 换一栏时停在标签那里，不留在上一栏的半截
        if (state.firstVisibleItemIndex > tabsAt) state.scrollToItem(tabsAt)
    }
    Column(
        Modifier
            .fillMaxSize()
            .background(scheme.surface)
            .statusBarsPadding()
    ) {
        PaneHeader(stringResource(R.string.pgc2_review), onBack) {
            if (vm.canWrite != false) {
                BvIconButton(
                    icon = painterResource(R.drawable.ic_edit_24),
                    contentDescription = stringResource(R.string.pgc2_review_write),
                    onClick = actions::write,
                    enabled = !actions.preparing,
                )
            }
        }
        LazyColumn(
            state = state,
            modifier = Modifier
                .weight(1f)
                .focusGroup(),
            contentPadding = PaddingValues(
                bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp,
            ),
        ) {
            item(key = "score") {
                ScoreHead(actions, title, button = true, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
            if (mine != null) {
                item(key = "mine") { MineCard(actions, mine, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
            }
            stickyHeader(key = "tabs") { ReviewTabs(vm, Modifier.background(scheme.surface)) }
            if (vm.list.items.isEmpty()) {
                item(key = "state") { PagedBody(vm.list, emptyText(vm), Modifier.height(260.dp)) { } }
            } else {
                reviewItems(actions)
            }
        }
    }
}

// ---------- 平板、折叠屏、双面屏 ----------

@Composable
private fun InfoPane(actions: ReviewActions, title: String, onBack: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        PaneHeader(stringResource(R.string.pgc2_review), onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ScoreHead(actions, title, button = true)
            actions.vm.mine?.let { MineCard(actions, it) }
        }
    }
}

@Composable
private fun ListPane(actions: ReviewActions, belowStatusBar: Boolean) {
    val vm = actions.vm
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .then(if (belowStatusBar) Modifier.statusBarsPadding() else Modifier)
    ) {
        ReviewTabs(vm, Modifier.padding(top = 8.dp))
        PagedBody(vm.list, emptyText(vm), Modifier.weight(1f)) {
            val state = rememberLazyListState()
            LaunchedEffect(vm.showLong, vm.sort) { state.scrollToItem(0) }
            LazyColumn(
                state = state,
                modifier = Modifier
                    .fillMaxSize()
                    .focusGroup(),
                contentPadding = PaddingValues(
                    start = 8.dp,
                    end = 8.dp,
                    bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp,
                ),
            ) { reviewItems(actions) }
        }
    }
}

// ---------- 电视 ----------

@Composable
private fun ReviewTv(actions: ReviewActions, title: String) {
    val vm = actions.vm
    val list = vm.list
    val focus = rememberTvListFocus(
        keys = list.items.map { it.id },
        ready = list.loaded || list.error != null,
        busy = actions.writer != null,
    )
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .then(focus.page)
    ) {
        Column(Modifier.fillMaxSize()) {
            SubPageTvTitle(stringResource(R.string.pgc2_review))
            Row(Modifier.weight(1f)) {
                Column(
                    Modifier
                        .width(340.dp)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .focusGroup()
                        // 滚动容器会裁切，给焦点框留出位置
                        .padding(start = 48.dp, end = 20.dp, top = 24.dp, bottom = 40.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    ScoreHead(actions, title, button = false)
                    WriteButton(actions)
                    vm.mine?.let { MineCard(actions, it) }
                }
                Column(Modifier.weight(1f)) {
                    Spacer(Modifier.height(10.dp))
                    ReviewTabs(vm, Modifier.padding(end = 32.dp), first = Modifier.focusRequester(focus.top))
                    PagedBody(list, emptyText(vm), Modifier.weight(1f)) {
                        TvColumnPivot {
                            LazyColumn(
                                Modifier
                                    .fillMaxSize()
                                    .focusGroup(),
                                contentPadding = PaddingValues(start = 16.dp, end = 48.dp, top = 8.dp, bottom = 60.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) { reviewItems(actions, focus) }
                        }
                    }
                }
            }
        }
        if (list.items.isNotEmpty()) BvTvHints(stringResource(R.string.pgc2_hint_review_menu))
    }
}
