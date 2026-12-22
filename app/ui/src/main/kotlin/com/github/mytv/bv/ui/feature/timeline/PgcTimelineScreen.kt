package com.github.mytv.bv.ui.feature.timeline

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.BvPaneLayout
import com.github.mytv.bv.ui.designsystem.adaptive.BvTwoPane
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.rememberBvPaneLayout
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.BvTvHints
import com.github.mytv.bv.ui.designsystem.component.safeLazyKey
import com.github.mytv.bv.ui.designsystem.focus.TvColumnPivot
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.library.rememberTvListFocus
import com.github.mytv.bv.ui.feature.message.messageItem
import com.github.mytv.bv.ui.feature.offline.PaneHeader
import com.github.mytv.bv.ui.feature.pgc.DayBar
import com.github.mytv.bv.ui.feature.pgc.ScopeChips
import com.github.mytv.bv.ui.feature.pgc.SeasonFollowController
import com.github.mytv.bv.ui.feature.pgc.SeasonFollowDialogs
import com.github.mytv.bv.ui.feature.pgc.TimelineDayList
import com.github.mytv.bv.ui.feature.pgc.TimelineNotice
import com.github.mytv.bv.ui.feature.pgc.dayName
import com.github.mytv.bv.ui.feature.pgc.dayOfMonth
import com.github.mytv.bv.ui.feature.pgc.episodeNote
import com.github.mytv.bv.ui.feature.pgc.rememberSeasonFollowController
import com.github.mytv.bv.ui.navigation.SeasonRoute
import com.github.mytv.bv.util.ImageSize
import com.github.mytv.bv.util.resizedImageUrl
import com.github.mytv.bv.viewmodel.pgc.PgcScheduleViewModel
import dev.aaa1115910.biliapi.entity.season.TimelineDay
import dev.aaa1115910.biliapi.entity.season.TimelineEpisode
import org.koin.androidx.compose.koinViewModel

/**
 * 时间表，番剧和国创合在一起，前后各六天，默认停在今天。
 * 手机：日期横排；平板、折叠屏、双面屏：左边（上半屏）选日期，右边（下半屏）当天的；电视：一屏五天。
 *
 * @param initialDayOfWeek 从桌面卡片进来时指定这一周的星期几，1 是周一
 */
@Composable
fun PgcTimelineScreen(nav: NavController, initialDayOfWeek: Int? = null) {
    val schedule: PgcScheduleViewModel = koinViewModel()
    val follow = rememberSeasonFollowController()
    LifecycleResumeEffect(schedule) {
        schedule.refresh(withUpdates = false)
        onPauseOrDispose { }
    }
    LaunchedEffect(schedule, initialDayOfWeek) { schedule.selectWeekday(initialDayOfWeek) }

    val onOpen: (TimelineEpisode) -> Unit = { nav.navigate(SeasonRoute(seasonId = it.seasonId)) }
    val onBack: () -> Unit = { nav.popBackStack() }
    if (LocalDeviceProfile.current.isTv) {
        TimelineTv(schedule, follow, onOpen)
    } else when (val layout = rememberBvPaneLayout(tabletFirst = 300.dp)) {
        BvPaneLayout.Single -> TimelinePhone(schedule, follow, onOpen, onBack)
        is BvPaneLayout.Split -> BvTwoPane(
            layout,
            Modifier.background(MaterialTheme.colorScheme.surface),
            first = { DaysPane(schedule, onBack) },
            second = { DayPane(schedule, follow, onOpen, belowStatusBar = layout.vertical) },
        )
    }
    SeasonFollowDialogs(follow)
}

@Composable
private fun TimelinePhone(
    schedule: PgcScheduleViewModel,
    follow: SeasonFollowController,
    onOpen: (TimelineEpisode) -> Unit,
    onBack: () -> Unit,
) {
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .statusBarsPadding()
    ) {
        PaneHeader(stringResource(R.string.timeline_title), onBack)
        ScopeRow(schedule)
        DayBar(schedule, Modifier.padding(vertical = 6.dp))
        TimelineDayList(
            schedule,
            follow,
            onOpen = onOpen,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = bottom),
        )
    }
}

@Composable
private fun ScopeRow(schedule: PgcScheduleViewModel) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) { ScopeChips(schedule) }
}

// ---------- 平板、折叠屏、双面屏 ----------

/** 选日期，每天写明几部、追了几部 */
@Composable
private fun DaysPane(schedule: PgcScheduleViewModel, onBack: () -> Unit) {
    val state = rememberLazyListState()
    LaunchedEffect(schedule.days, schedule.selected) {
        // 选中的那天已经露出来就不动
        if (state.layoutInfo.visibleItemsInfo.none { it.index == schedule.selected }) {
            state.scrollToItem((schedule.selected - 1).coerceAtLeast(0))
        }
    }
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        PaneHeader(stringResource(R.string.timeline_title), onBack)
        ScopeRow(schedule)
        LazyColumn(
            state = state,
            modifier = Modifier
                .weight(1f)
                .focusGroup(),
            contentPadding = PaddingValues(
                start = 12.dp,
                end = 12.dp,
                top = 4.dp,
                bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp,
            ),
        ) {
            itemsIndexed(schedule.days, key = { index, day -> safeLazyKey(day.dateText, index) }) { index, day ->
                val total = schedule.episodesOf(day).size
                val followed = day.episodes.count(schedule::isFollowed)
                BvListItem(
                    title = stringResource(R.string.timeline_day_label, dayName(day), day.dateText),
                    subtitle = if (followed > 0) stringResource(R.string.pgc2_day_count_followed, total, followed)
                    else stringResource(R.string.pgc2_day_count, total),
                    selected = index == schedule.selected,
                    onClick = { schedule.selected = index },
                    focusScale = 1.03f,
                )
            }
        }
    }
}

@Composable
private fun DayPane(
    schedule: PgcScheduleViewModel,
    follow: SeasonFollowController,
    onOpen: (TimelineEpisode) -> Unit,
    belowStatusBar: Boolean,
) {
    val day = schedule.days.getOrNull(schedule.selected)
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 20.dp
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .then(if (belowStatusBar) Modifier.statusBarsPadding() else Modifier)
    ) {
        if (day != null) {
            Text(
                stringResource(R.string.timeline_day_label, dayName(day), day.dateText),
                style = BvType.PanelTitle,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp),
            )
        }
        TimelineDayList(
            schedule,
            follow,
            onOpen = onOpen,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = bottom),
        )
    }
}

// ---------- 电视 ----------

private const val TV_DAYS = 5
private val TvGap = 14.dp

/** 横向移动时，看得见的那一天不滚；看不见的滚到正好露出来。[inset] 是内容到屏幕边的距离 */
private class EdgeSpec(private val inset: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = when {
        offset < inset -> offset - inset
        offset + size > containerSize - inset -> offset + size - (containerSize - inset)
        else -> 0f
    }
}

/** 一屏五天，今天在第二列，左右移动看前后几天。确认键打开，长按确认键追番。 */
@Composable
private fun TimelineTv(
    schedule: PgcScheduleViewModel,
    follow: SeasonFollowController,
    onOpen: (TimelineEpisode) -> Unit,
) {
    val days = schedule.days
    val start = schedule.selected.coerceIn(0, (days.size - 1).coerceAtLeast(0))
    // 焦点先落在今天，今天没有就往后找
    val keys = (days.drop(start) + days.take(start)).flatMap { day ->
        schedule.episodesOf(day).mapIndexed { index, episode -> tvKey(day, episode, index) }
    }
    val focus = rememberTvListFocus(
        keys = keys,
        ready = days.isNotEmpty() || schedule.error != null,
        busy = false,
    )
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .then(focus.page)
    ) {
        Column(Modifier.fillMaxSize()) {
            SubPageTvTitle(stringResource(R.string.timeline_title)) {
                Row(
                    Modifier
                        .weight(1f)
                        .focusGroup(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) { ScopeChips(schedule, first = Modifier.focusRequester(focus.top)) }
            }
            Box(Modifier.weight(1f)) {
                if (TimelineNotice(schedule, empty = keys.isEmpty())) return@Box
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val columnWidth = (maxWidth - 96.dp - TvGap * (TV_DAYS - 1)) / TV_DAYS
                    val state = rememberLazyListState(initialFirstVisibleItemIndex = (start - 1).coerceAtLeast(0))
                    // 列里的条目离列边还有 8dp
                    val inset = with(LocalDensity.current) { 56.dp.toPx() }
                    val spec = remember(inset) { EdgeSpec(inset) }
                    CompositionLocalProvider(LocalBringIntoViewSpec provides spec) {
                        LazyRow(
                            state = state,
                            modifier = Modifier
                                .fillMaxSize()
                                .focusGroup(),
                            contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(TvGap),
                        ) {
                            itemsIndexed(days, key = { index, day -> safeLazyKey(day.dateText, index) }) { _, day ->
                                TvDay(day, schedule, Modifier.width(columnWidth)) { index, episode ->
                                    val key = tvKey(day, episode, index)
                                    TvEpisode(
                                        episode,
                                        followed = schedule.isFollowed(episode),
                                        onClick = {
                                            focus.opened(key)
                                            onOpen(episode)
                                        },
                                        onLongClick = {
                                            focus.opened(key)
                                            follow.click(episode.seasonId, episode.title)
                                        },
                                        modifier = focus.on(key),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        if (keys.isNotEmpty()) {
            BvTvHints(stringResource(R.string.pgc2_hint_open), stringResource(R.string.pgc2_hint_follow))
        }
    }
}

private fun tvKey(day: TimelineDay, episode: TimelineEpisode, index: Int): String =
    "${day.dateText}/${episode.seasonId}/$index"

@Composable
private fun TvDay(
    day: TimelineDay,
    schedule: PgcScheduleViewModel,
    modifier: Modifier = Modifier,
    content: @Composable (Int, TimelineEpisode) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val episodes = schedule.episodesOf(day)
    Column(
        modifier
            .fillMaxHeight()
            .background(
                if (day.isToday) scheme.surfaceContainer else Color.Transparent,
                RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            )
            .padding(top = 12.dp)
    ) {
        Text(
            stringResource(R.string.timeline_day_label, dayName(day), day.dayOfMonth),
            style = BvType.Section,
            color = if (day.isToday) scheme.primary else scheme.onSurface,
            maxLines = 1,
            modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 5.dp),
        )
        if (episodes.isEmpty()) {
            Text(
                stringResource(R.string.pgc2_day_none),
                style = BvType.Label,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            )
            return@Column
        }
        TvColumnPivot {
            LazyColumn(
                Modifier.fillMaxHeight(),
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 60.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                itemsIndexed(episodes, key = { index, it -> safeLazyKey(it.seasonId, index) }) { index, episode ->
                    content(index, episode)
                }
            }
        }
    }
}

@Composable
private fun TvEpisode(
    episode: TimelineEpisode,
    followed: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .background(scheme.surfaceContainerHigh, RoundedCornerShape(16.dp))
            .messageItem(onClick, onLongClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(width = 42.dp, height = 56.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(scheme.surfaceContainerHighest)
        ) {
            AsyncImage(
                model = episode.cover.resizedImageUrl(ImageSize.SeasonCoverThumbnail),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (followed) {
                Text(
                    stringResource(R.string.pgc2_mark_followed),
                    style = BvType.Badge,
                    color = scheme.onPrimary,
                    modifier = Modifier
                        .padding(3.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(scheme.primary)
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                episode.title,
                style = BvType.Label.copy(fontWeight = FontWeight.SemiBold),
                color = scheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOf(episode.time, episodeNote(episode)).filter { it.isNotBlank() }.joinToString(" "),
                style = BvType.Meta.copy(fontFeatureSettings = "tnum"),
                color = if (episode.delayed) scheme.error else scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
