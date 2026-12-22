package com.github.mytv.bv.ui.feature.pgc

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvSelectionMark
import com.github.mytv.bv.ui.designsystem.component.CardFrame
import com.github.mytv.bv.ui.designsystem.component.FullPageLoading
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.designsystem.component.SectionHeader
import com.github.mytv.bv.ui.designsystem.component.safeLazyKey
import com.github.mytv.bv.ui.designsystem.focus.focusRing
import com.github.mytv.bv.ui.designsystem.focus.showFocus
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.navigation.LocalWriteGate
import com.github.mytv.bv.ui.navigation.userMessage
import com.github.mytv.bv.util.ImageSize
import com.github.mytv.bv.util.resizedImageUrl
import com.github.mytv.bv.viewmodel.pgc.PgcScheduleViewModel
import com.github.mytv.bv.viewmodel.pgc.TimelineScope
import dev.aaa1115910.biliapi.entity.season.FollowedSeason
import dev.aaa1115910.biliapi.entity.season.TimelineDay
import dev.aaa1115910.biliapi.entity.season.TimelineEpisode

/*
 * 追番和时间表的零件，影视首页、时间表页、我的追番共用。
 */

/** 能点能长按的一块，方向键选中时画焦点框。底色写在它后面 */
@Composable
internal fun Modifier.pressable(corner: Dp, onLongClick: (() -> Unit)? = null, onClick: () -> Unit): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    return this
        .focusRing(showFocus(focused), corner)
        .clip(RoundedCornerShape(corner))
        .combinedClickable(
            interactionSource = interaction,
            indication = ripple(),
            onLongClick = onLongClick,
            onClick = onClick,
        )
}

private val LatestRegex = Regex("""^更新[至到]\s*第?\s*(\S+?)\s*[话集期]$""")

/** 海报左上角的角标：「更新至第8话」写成「更新到 8」，「全12话」照写；认不出来就不画 */
internal fun Context.latestBadge(text: String?): String? {
    val value = text?.trim().orEmpty()
    LatestRegex.find(value)?.let { return getString(R.string.pgc2_updated_to, it.groupValues[1]) }
    return value.takeIf { it.startsWith("全") }
}

/** 看到第几话 */
internal fun Context.progressText(season: FollowedSeason): String {
    val watched = season.watched
    return when {
        season.neverWatched -> getString(R.string.pgc2_not_started)
        watched != null -> getString(R.string.pgc2_watched_to, watched)
        else -> season.progressText
    }
}

/** 看完了多少，不知道时为空 */
private fun FollowedSeason.fraction(): Float? {
    val seen = watched?.toFloatOrNull() ?: return null
    val total = latest.toFloatOrNull()?.takeIf { it > 0f } ?: return null
    return (seen / total).coerceIn(0f, 1f)
}

/** 封面底部的进度线 */
@Composable
internal fun BoxScope.SeasonProgressLine(season: FollowedSeason) {
    val fraction = season.fraction() ?: return
    Box(
        Modifier
            .align(Alignment.BottomStart)
            .fillMaxWidth(fraction)
            .height(3.dp)
            .background(MaterialTheme.colorScheme.primary)
    )
}

/**
 * 追的一部，竖海报：左上角更新到哪，下面写看到哪。
 *
 * @param marked 非空时在多选
 */
@Composable
internal fun FollowedPoster(
    season: FollowedSeason,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp? = null,
    marked: Boolean? = null,
) {
    val context = LocalContext.current
    val badge = context.latestBadge(season.latestText)
    CardFrame(
        cover = season.cover.resizedImageUrl(ImageSize.SeasonCoverThumbnail),
        aspectRatio = 3f / 4f,
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier,
        width = width,
        coverContent = {
            if (badge != null) {
                Text(
                    badge,
                    style = BvType.Badge,
                    color = MaterialTheme.colorScheme.onPrimary,
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            if (marked != null) {
                BvSelectionMark(marked, Modifier.align(Alignment.TopEnd).padding(6.dp))
            }
            SeasonProgressLine(season)
        },
    ) {
        Text(
            season.title,
            style = BvType.CardTitle,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            context.progressText(season),
            style = BvType.Meta,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 「有更新 / 全部 23」加一行横滑海报。[inset] 是这一行到边上的距离 */
@Composable
internal fun UpdatesRow(
    schedule: PgcScheduleViewModel,
    follow: SeasonFollowController,
    onOpen: (FollowedSeason) -> Unit,
    onAll: () -> Unit,
    inset: Dp,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        SectionHeader(
            title = stringResource(R.string.pgc2_updates),
            action = stringResource(R.string.pgc2_all_count, schedule.watchingTotal),
            onAction = onAll,
            modifier = Modifier.padding(start = inset, end = inset, top = 14.dp, bottom = 8.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = inset),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            itemsIndexed(schedule.updates, key = { index, it -> safeLazyKey(it.seasonId, index) }) { _, season ->
                FollowedPoster(
                    season,
                    onClick = { onOpen(season) },
                    onLongClick = { follow.click(season.seasonId, season.title) },
                    width = 116.dp,
                )
            }
        }
    }
}

// ---------- 时间表 ----------

@Composable
internal fun scopeNames(): List<Pair<TimelineScope, String>> = listOf(
    TimelineScope.All to stringResource(R.string.pgc2_scope_all),
    TimelineScope.Bangumi to stringResource(R.string.pgc_tab_anime),
    TimelineScope.GuoChuang to stringResource(R.string.pgc_tab_guochuang),
    TimelineScope.Mine to stringResource(R.string.pgc2_scope_mine),
)

/** 全部、番剧、国创、只看追的。外层决定怎么排 */
@Composable
internal fun ScopeChips(schedule: PgcScheduleViewModel, first: Modifier = Modifier) {
    val gate = LocalWriteGate.current
    scopeNames().forEachIndexed { index, (scope, name) ->
        BvChip(
            name,
            selected = schedule.scope == scope,
            onClick = {
                if (scope == TimelineScope.Mine) gate.withLogin { schedule.show(scope) } else schedule.show(scope)
            },
            modifier = if (index == 0) first else Modifier,
        )
    }
}

/** 「周一 21」「今天 22」 */
@Composable
internal fun dayName(day: TimelineDay): String =
    if (day.isToday) stringResource(R.string.timeline_today)
    else stringArrayResource(R.array.timeline_weekday).getOrElse(day.dayOfWeek - 1) { "" }

/** 「12-22」里的 22 */
internal val TimelineDay.dayOfMonth: String get() = dateText.substringAfterLast('-').trimStart('0')

/** 横排的日期，点一下看那一天 */
@Composable
internal fun DayBar(schedule: PgcScheduleViewModel, modifier: Modifier = Modifier, inset: Dp = 16.dp) {
    val state = rememberLazyListState()
    LaunchedEffect(schedule.days, schedule.selected) {
        val visible = state.layoutInfo.visibleItemsInfo
        // 选中的那天已经露出来就不动
        if (visible.drop(1).dropLast(1).none { it.index == schedule.selected }) {
            state.scrollToItem((schedule.selected - 1).coerceAtLeast(0))
        }
    }
    LazyRow(
        state = state,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = inset),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        itemsIndexed(schedule.days, key = { index, day -> safeLazyKey(day.dateText, index) }) { index, day ->
            val scheme = MaterialTheme.colorScheme
            val selected = index == schedule.selected
            val content = when {
                selected -> scheme.onPrimary
                day.isToday -> scheme.primary
                else -> scheme.onSurface
            }
            Column(
                Modifier
                    .width(48.dp)
                    .pressable(16.dp) { schedule.selected = index }
                    .background(if (selected) scheme.primary else scheme.surfaceContainerHigh)
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Text(dayName(day), style = BvType.Meta, color = content.copy(alpha = .8f), maxLines = 1)
                Text(day.dayOfMonth, style = BvType.Section, color = content, maxLines = 1)
            }
        }
    }
}

/** 「第10话」，延期时加上原因 */
@Composable
internal fun episodeNote(episode: TimelineEpisode): String {
    if (!episode.delayed) return episode.index
    val delayed = if (episode.delayReason.isBlank()) stringResource(R.string.pgc2_delayed)
    else stringResource(R.string.pgc2_delayed_reason, episode.delayReason)
    return listOf(episode.index, delayed).filter { it.isNotBlank() }.joinToString(" · ")
}

/** 时间表的一行：时间、封面、标题和第几话、追番按钮 */
@Composable
internal fun TimelineRow(
    episode: TimelineEpisode,
    schedule: PgcScheduleViewModel,
    follow: SeasonFollowController,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val toggle: () -> Unit = { follow.click(episode.seasonId, episode.title) }
    Row(
        modifier
            .fillMaxWidth()
            .pressable(14.dp, onLongClick = toggle, onClick = onOpen)
            .padding(vertical = 5.dp, horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            episode.time,
            style = TextStyle(
                fontSize = 13.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum",
            ),
            // 还没播的用主题色
            color = if (episode.published) scheme.onSurfaceVariant else scheme.primary,
            maxLines = 1,
            modifier = Modifier.width(40.dp),
        )
        AsyncImage(
            model = episode.cover.resizedImageUrl(ImageSize.SeasonCoverThumbnail),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(width = 44.dp, height = 58.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(scheme.surfaceContainerHigh),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                episode.title,
                style = BvType.BodyBold,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                episodeNote(episode),
                style = BvType.Meta,
                color = if (episode.delayed) scheme.error else scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        FollowButton(
            followed = schedule.isFollowed(episode),
            busy = follow.isBusy(episode.seasonId),
            onClick = toggle,
        )
    }
}

/** 时间表读不到、这一天没有内容时说明原因；有内容时返回 false */
@Composable
internal fun TimelineNotice(schedule: PgcScheduleViewModel, empty: Boolean, modifier: Modifier = Modifier): Boolean {
    val error = schedule.error
    val store = schedule.follow
    val mine = schedule.scope == TimelineScope.Mine
    val storeError = store.error
    when {
        schedule.days.isEmpty() && error != null -> PageMessage(error.userMessage(), modifier, onRetry = schedule::loadDays)
        schedule.days.isEmpty() -> FullPageLoading(modifier)
        !empty -> return false
        mine && storeError != null -> PageMessage(storeError.userMessage(), modifier, onRetry = store::ensureLoaded)
        mine && !store.loaded -> FullPageLoading(modifier)
        mine -> PageMessage(stringResource(R.string.pgc2_day_empty_mine), modifier)
        else -> PageMessage(stringResource(R.string.pgc_day_empty), modifier)
    }
    return true
}

/** 选中那一天的列表。宽的地方自动排成几列 */
@Composable
internal fun TimelineDayList(
    schedule: PgcScheduleViewModel,
    follow: SeasonFollowController,
    onOpen: (TimelineEpisode) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
) {
    val episodes = schedule.days.getOrNull(schedule.selected)?.let(schedule::episodesOf).orEmpty()
    val state = rememberLazyGridState()
    LaunchedEffect(schedule.selected, schedule.scope) { state.scrollToItem(0) }
    Box(modifier.fillMaxSize()) {
        if (TimelineNotice(schedule, empty = episodes.isEmpty())) return@Box
        LazyVerticalGrid(
            columns = GridCells.Adaptive(300.dp),
            state = state,
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            itemsIndexed(episodes, key = { index, it -> safeLazyKey(it.seasonId, index) }) { _, episode ->
                TimelineRow(episode, schedule, follow, onOpen = { onOpen(episode) })
            }
        }
    }
}

/** 影视首页右边的整块时间表：标题和筛选、日期、当天的列表 */
@Composable
internal fun TimelinePane(
    schedule: PgcScheduleViewModel,
    follow: SeasonFollowController,
    nav: NavController,
    bottomPadding: Dp,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxHeight(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.timeline_title),
                style = BvType.Section,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                modifier = Modifier.widthIn(min = 48.dp),
            )
            Row(
                Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState())
                    .padding(end = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) { ScopeChips(schedule) }
        }
        DayBar(schedule)
        TimelineDayList(
            schedule,
            follow,
            onOpen = { nav.openSeason(it.seasonId) },
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 2.dp, bottom = bottomPadding),
        )
    }
}
