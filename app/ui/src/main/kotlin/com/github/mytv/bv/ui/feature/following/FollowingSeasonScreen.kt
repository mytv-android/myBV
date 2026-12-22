package com.github.mytv.bv.ui.feature.following

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.BvPaneLayout
import com.github.mytv.bv.ui.designsystem.adaptive.BvTwoPane
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.rememberBvPaneLayout
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvActionMenu
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvIconButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvSelectionBar
import com.github.mytv.bv.ui.designsystem.component.BvSelectionHeader
import com.github.mytv.bv.ui.designsystem.component.BvSelectionMark
import com.github.mytv.bv.ui.designsystem.component.BvSelectionState
import com.github.mytv.bv.ui.designsystem.component.BvTvHints
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.designsystem.component.rememberBvSelection
import com.github.mytv.bv.ui.designsystem.focus.TvColumnPivot
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.library.ActionRow
import com.github.mytv.bv.ui.feature.library.LibraryLogin
import com.github.mytv.bv.ui.feature.library.PageFooter
import com.github.mytv.bv.ui.feature.library.PagedBody
import com.github.mytv.bv.ui.feature.library.rememberTvListFocus
import com.github.mytv.bv.ui.feature.library.tvButtonKey
import com.github.mytv.bv.ui.feature.offline.PaneHeader
import com.github.mytv.bv.ui.feature.pgc.FollowTarget
import com.github.mytv.bv.ui.feature.pgc.FollowedPoster
import com.github.mytv.bv.ui.feature.pgc.SeasonFollowController
import com.github.mytv.bv.ui.feature.pgc.SeasonFollowDialogs
import com.github.mytv.bv.ui.feature.pgc.SeasonProgressLine
import com.github.mytv.bv.ui.feature.pgc.latestBadge
import com.github.mytv.bv.ui.feature.pgc.pressable
import com.github.mytv.bv.ui.feature.pgc.progressText
import com.github.mytv.bv.ui.feature.pgc.rememberSeasonFollowController
import com.github.mytv.bv.ui.feature.timeline.SubGridSpec
import com.github.mytv.bv.ui.feature.timeline.SubPageTvTitle
import com.github.mytv.bv.ui.navigation.PgcTimelineRoute
import com.github.mytv.bv.ui.navigation.SeasonRoute
import com.github.mytv.bv.util.ImageSize
import com.github.mytv.bv.util.getDisplayName
import com.github.mytv.bv.util.resizedImageUrl
import com.github.mytv.bv.viewmodel.user.FollowingSeasonViewModel
import dev.aaa1115910.biliapi.entity.season.FollowedSeason
import dev.aaa1115910.biliapi.entity.season.FollowingSeasonStatus
import dev.aaa1115910.biliapi.entity.season.FollowingSeasonType
import org.koin.androidx.compose.koinViewModel

/** 页面上的动作。单部的菜单里就能换一档，几部一起改走多选 */
@Stable
private class FollowingSeasonActions(
    val vm: FollowingSeasonViewModel,
    val selection: BvSelectionState<Int>,
    val follow: SeasonFollowController,
    val open: (FollowedSeason) -> Unit,
) {
    var menu by mutableStateOf<FollowedSeason?>(null)

    val drama: Boolean get() = vm.type == FollowingSeasonType.Cinema

    fun target(season: FollowedSeason) =
        FollowTarget(setOf(season.seasonId), season.title, vm.status, drama)

    /** 勾中的几部。名字只有一部时才显示 */
    fun picked() = FollowTarget(
        seasonIds = selection.keys,
        title = vm.list.items.firstOrNull { it.seasonId in selection }?.title.orEmpty(),
        status = vm.status,
        drama = drama,
    )
}

@Composable
private fun rememberFollowingSeasonActions(
    vm: FollowingSeasonViewModel,
    open: (FollowedSeason) -> Unit,
): FollowingSeasonActions {
    val selection = rememberBvSelection<Int>()
    val follow = rememberSeasonFollowController()
    // 改成功的已经不在这一档了；没改成的还留着勾，可以再试
    LaunchedEffect(vm.list.items) {
        val before = selection.count
        selection.retain(vm.list.items.map { it.seasonId })
        if (before > 0 && selection.count == 0) selection.exit()
    }
    return remember(vm, selection, follow) { FollowingSeasonActions(vm, selection, follow, open) }
}

/**
 * 我的追番，分番剧和影视，各有在看、想看、看过三档，默认在看。
 * 手机：标签 + 列表；平板、折叠屏展开：左边选哪一档，右边内容；
 * 双面屏、桌面半开：一边列表，另一边是选中的那一部；电视：六列海报。
 */
@Composable
fun FollowingSeasonScreen(nav: NavController) {
    val vm: FollowingSeasonViewModel = koinViewModel()
    LifecycleResumeEffect(vm) {
        vm.refresh()
        onPauseOrDispose { }
    }
    if (!vm.loggedIn) {
        LibraryLogin(stringResource(R.string.following_seasons_title), nav)
        return
    }
    val actions = rememberFollowingSeasonActions(vm) { nav.navigate(SeasonRoute(seasonId = it.seasonId)) }
    val back: () -> Unit = { nav.popBackStack() }
    val timeline: () -> Unit = { nav.navigate(PgcTimelineRoute()) }

    if (LocalDeviceProfile.current.isTv) {
        SeasonsTv(actions, timeline)
    } else when (val layout = rememberBvPaneLayout(tabletFirst = 320.dp)) {
        BvPaneLayout.Single -> ListPane(actions, back, timeline, selected = null, onOpen = actions.open)
        is BvPaneLayout.Split -> {
            val detail = layout.fold && (layout.gap > 0.dp || !layout.vertical)
            if (detail) {
                var opened by rememberSaveable { mutableStateOf<Int?>(null) }
                val items = vm.list.items
                val season = items.firstOrNull { it.seasonId == opened } ?: items.firstOrNull()
                BvTwoPane(
                    layout,
                    Modifier.background(MaterialTheme.colorScheme.surface),
                    first = {
                        ListPane(actions, back, timeline, selected = season?.seasonId, onOpen = { opened = it.seasonId })
                    },
                    second = { DetailPane(actions, season, belowStatusBar = layout.vertical) },
                )
            } else {
                BvTwoPane(
                    layout,
                    Modifier.background(MaterialTheme.colorScheme.surface),
                    first = { SidePane(vm, back, timeline) },
                    second = { ResultPane(actions, grid = !layout.fold) },
                )
            }
        }
    }
    SeasonsDialogs(actions, multiSelect = true)
}

/** 「我的」平板右栏里的追番。[onOpen] 参数是 seasonId */
@Composable
internal fun FollowingSeasonContent(
    vm: FollowingSeasonViewModel,
    grid: SubGridSpec,
    chipsPadding: PaddingValues,
    onOpen: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    LifecycleResumeEffect(vm) {
        vm.refresh()
        onPauseOrDispose { }
    }
    val actions = rememberFollowingSeasonActions(vm) { onOpen(it.seasonId) }
    Column(modifier.fillMaxSize()) {
        FilterRow(vm, Modifier.padding(chipsPadding))
        SeasonGrid(actions, grid.columns, grid.contentPadding, grid.spacing, Modifier.weight(1f))
    }
    SeasonsDialogs(actions, multiSelect = false)
}

@Composable
private fun SeasonsDialogs(actions: FollowingSeasonActions, multiSelect: Boolean) {
    val context = LocalContext.current
    actions.menu?.let { season ->
        val target = actions.target(season)
        val tiers = FollowingSeasonViewModel.Tiers.map { tier ->
            BvAction(
                label = tier.getDisplayName(context),
                checked = tier == target.status,
                onClick = { actions.follow.change(target, tier) },
            )
        }
        val select = BvAction(
            label = stringResource(R.string.common_multi_select),
            icon = R.drawable.ic_select_all_24,
            onClick = { actions.selection.enter(season.seasonId) },
        )
        val cancel = BvAction(
            label = stringResource(if (actions.drama) R.string.pgc2_unfollow_drama else R.string.pgc2_unfollow),
            danger = true,
            onClick = { actions.follow.cancelling = target },
        )
        BvActionMenu(
            actions = if (multiSelect) tiers + select + cancel else tiers + cancel,
            onDismiss = { actions.menu = null },
            title = season.title,
            subtitle = context.progressText(season),
        )
    }
    SeasonFollowDialogs(actions.follow)
}

// ---------- 筛选 ----------

/** 「在看 12」，还没读到总数时只写名字 */
@Composable
private fun tierName(vm: FollowingSeasonViewModel, tier: FollowingSeasonStatus): String {
    val name = tier.getDisplayName(LocalContext.current)
    val count = vm.countOf(tier) ?: return name
    return stringResource(R.string.pgc2_tier_count, name, count)
}

@Composable
private fun FilterChips(vm: FollowingSeasonViewModel, first: Modifier = Modifier) {
    val context = LocalContext.current
    FollowingSeasonType.entries.forEachIndexed { index, type ->
        BvChip(
            type.getDisplayName(context),
            selected = vm.type == type,
            onClick = { vm.show(type) },
            modifier = if (index == 0) first else Modifier,
        )
    }
    Spacer(Modifier.width(10.dp))
    FollowingSeasonViewModel.Tiers.forEach { tier ->
        BvChip(tierName(vm, tier), selected = vm.status == tier, onClick = { vm.show(tier) })
    }
}

@Composable
private fun FilterRow(vm: FollowingSeasonViewModel, modifier: Modifier = Modifier) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .then(modifier),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { FilterChips(vm) }
}

@Composable
private fun emptyText(vm: FollowingSeasonViewModel): String =
    stringResource(R.string.pgc2_tier_empty, vm.status.getDisplayName(LocalContext.current))

@Composable
private fun selectionActions(actions: FollowingSeasonActions): List<BvAction> {
    val some = actions.selection.count > 0
    return listOf(
        BvAction(
            label = stringResource(R.string.pgc2_change_tier),
            icon = R.drawable.ic_swap_vert_24,
            enabled = some,
            onClick = { actions.follow.choosing = actions.picked() },
        ),
        BvAction(
            label = stringResource(if (actions.drama) R.string.pgc2_unfollow_drama else R.string.pgc2_unfollow),
            icon = R.drawable.ic_delete_24,
            danger = true,
            enabled = some,
            onClick = { actions.follow.cancelling = actions.picked() },
        ),
    )
}

// ---------- 手机、折叠屏外屏、双面屏左屏 ----------

@Composable
private fun ListPane(
    actions: FollowingSeasonActions,
    onBack: () -> Unit,
    onTimeline: () -> Unit,
    selected: Int?,
    onOpen: (FollowedSeason) -> Unit,
) {
    val vm = actions.vm
    val selection = actions.selection
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .statusBarsPadding()
    ) {
        if (selection.active) {
            SelectionHeader(actions, Modifier.padding(horizontal = 8.dp))
        } else {
            PaneHeader(stringResource(R.string.following_seasons_title), onBack) {
                BvIconButton(
                    icon = painterResource(R.drawable.ic_calendar_month_24),
                    contentDescription = stringResource(R.string.timeline_title),
                    onClick = onTimeline,
                )
                BvIconButton(
                    icon = painterResource(R.drawable.ic_select_all_24),
                    contentDescription = stringResource(R.string.common_multi_select),
                    onClick = { selection.enter() },
                )
            }
        }
        FilterRow(vm, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        SeasonList(actions, selected, onOpen, Modifier.weight(1f))
        if (selection.active) BvSelectionBar(selectionActions(actions))
    }
}

@Composable
private fun SelectionHeader(actions: FollowingSeasonActions, modifier: Modifier = Modifier) = BvSelectionHeader(
    actions.selection,
    all = actions.vm.list.items.map { it.seasonId },
    modifier = modifier,
)

/** 一行一部；宽的地方自动排成两列 */
@Composable
private fun SeasonList(
    actions: FollowingSeasonActions,
    selected: Int?,
    onOpen: (FollowedSeason) -> Unit,
    modifier: Modifier = Modifier,
) {
    val vm = actions.vm
    val selection = actions.selection
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    PagedBody(vm.list, emptyText(vm), modifier) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(300.dp),
            modifier = Modifier
                .fillMaxSize()
                .focusGroup(),
            contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = bottom + 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(vm.list.items, key = { it.seasonId }) { season ->
                SeasonRow(
                    season = season,
                    drama = actions.drama,
                    onClick = { if (selection.active) selection.toggle(season.seasonId) else onOpen(season) },
                    onMenu = { actions.menu = season },
                    highlighted = selected == season.seasonId,
                    marked = if (selection.active) season.seasonId in selection else null,
                )
            }
            item(span = { GridItemSpan(maxLineSpan) }) { PageFooter(vm.list) }
        }
    }
}

/** 「看到第 7 话，更新到 8」，没看过的那一话用主题色 */
@Composable
private fun progressLine(season: FollowedSeason, accent: Color): AnnotatedString {
    val context = LocalContext.current
    val latest = context.latestBadge(season.latestText) ?: season.latestText
    val progress = context.progressText(season)
    return buildAnnotatedString {
        append(progress)
        if (latest.isBlank()) return@buildAnnotatedString
        if (progress.isNotBlank()) append("，")
        if (season.hasUnseen) {
            withStyle(SpanStyle(color = accent, fontWeight = FontWeight.SemiBold)) { append(latest) }
        } else {
            append(latest)
        }
    }
}

/** 影视：类型、地区、风格各写几个 */
private fun FollowedSeason.about(): String = listOf(
    typeName,
    areas.take(3).joinToString("/"),
    styles.take(3).joinToString("/"),
).filter { it.isNotBlank() }.joinToString(" · ")

@Composable
private fun SeasonRow(
    season: FollowedSeason,
    drama: Boolean,
    onClick: () -> Unit,
    onMenu: () -> Unit,
    highlighted: Boolean,
    marked: Boolean?,
) {
    val scheme = MaterialTheme.colorScheme
    val content = if (highlighted) scheme.onSecondaryContainer else scheme.onSurface
    val minor = if (highlighted) scheme.onSecondaryContainer else scheme.onSurfaceVariant
    Row(
        Modifier
            .fillMaxWidth()
            .pressable(16.dp, onLongClick = onMenu, onClick = onClick)
            .background(if (highlighted) scheme.secondaryContainer else Color.Transparent)
            .padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(width = 60.dp, height = 80.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(scheme.surfaceContainerHigh)
        ) {
            AsyncImage(
                model = season.cover.resizedImageUrl(ImageSize.SeasonCoverThumbnail),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (marked != null) BvSelectionMark(marked, Modifier.padding(5.dp))
            SeasonProgressLine(season)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                season.title,
                style = BvType.BodyBold,
                color = content,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                progressLine(season, scheme.primary),
                style = BvType.Label,
                color = minor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (drama && season.about().isNotEmpty()) {
                Text(
                    season.about(),
                    style = BvType.Meta,
                    color = minor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (marked == null) {
            BvIconButton(
                icon = painterResource(R.drawable.ic_more_vert_24),
                contentDescription = stringResource(R.string.pgc2_change_tier),
                onClick = onMenu,
            )
        }
    }
}

// ---------- 平板、折叠屏展开 ----------

private val FollowingSeasonStatus.icon: Int
    get() = when (this) {
        FollowingSeasonStatus.Want -> R.drawable.ic_bookmark_24
        FollowingSeasonStatus.Watched -> R.drawable.ic_check_circle_24
        else -> R.drawable.ic_play_arrow_24
    }

@Composable
private fun SidePane(vm: FollowingSeasonViewModel, onBack: () -> Unit, onTimeline: () -> Unit) {
    val context = LocalContext.current
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        PaneHeader(stringResource(R.string.following_seasons_title), onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                Modifier.padding(start = 8.dp, top = 6.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FollowingSeasonType.entries.forEach { type ->
                    BvChip(type.getDisplayName(context), selected = vm.type == type, onClick = { vm.show(type) })
                }
            }
            FollowingSeasonViewModel.Tiers.forEach { tier ->
                ActionRow(
                    title = tier.getDisplayName(context),
                    icon = tier.icon,
                    selected = vm.status == tier,
                    trailing = vm.countOf(tier)?.toString(),
                    onClick = { vm.show(tier) },
                )
            }
            HorizontalDivider(Modifier.padding(horizontal = 8.dp, vertical = 8.dp))
            ActionRow(
                title = stringResource(R.string.timeline_title),
                icon = R.drawable.ic_calendar_month_24,
                onClick = onTimeline,
            )
        }
    }
}

@Composable
private fun ResultPane(actions: FollowingSeasonActions, grid: Boolean) {
    val vm = actions.vm
    val selection = actions.selection
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .statusBarsPadding()
    ) {
        if (selection.active) {
            SelectionHeader(actions, Modifier.padding(horizontal = 16.dp))
        } else {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    tierName(vm, vm.status),
                    style = BvType.Section,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                BvChip(
                    stringResource(R.string.common_multi_select),
                    selected = false,
                    icon = painterResource(R.drawable.ic_select_all_24),
                    onClick = { selection.enter() },
                )
            }
        }
        if (grid) {
            SeasonGrid(
                actions,
                columns = GridCells.Adaptive(130.dp),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = bottom + 24.dp),
                spacing = 16.dp,
                modifier = Modifier.weight(1f),
            )
        } else {
            SeasonList(actions, selected = null, onOpen = actions.open, modifier = Modifier.weight(1f))
        }
        if (selection.active) BvSelectionBar(selectionActions(actions))
    }
}

@Composable
private fun SeasonGrid(
    actions: FollowingSeasonActions,
    columns: GridCells,
    contentPadding: PaddingValues,
    spacing: Dp,
    modifier: Modifier = Modifier,
) {
    val vm = actions.vm
    val selection = actions.selection
    PagedBody(vm.list, emptyText(vm), modifier) {
        LazyVerticalGrid(
            columns = columns,
            modifier = Modifier
                .fillMaxSize()
                .focusGroup(),
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(spacing),
            verticalArrangement = Arrangement.spacedBy(spacing),
        ) {
            items(vm.list.items, key = { it.seasonId }) { season ->
                FollowedPoster(
                    season,
                    onClick = { if (selection.active) selection.toggle(season.seasonId) else actions.open(season) },
                    onLongClick = { actions.menu = season },
                    marked = if (selection.active) season.seasonId in selection else null,
                )
            }
            item(span = { GridItemSpan(maxLineSpan) }) { PageFooter(vm.list) }
        }
    }
}

// ---------- 双面屏右屏、桌面半开下半屏 ----------

@Composable
private fun DetailPane(actions: FollowingSeasonActions, season: FollowedSeason?, belowStatusBar: Boolean) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxSize()
            .background(scheme.surfaceContainerLow)
            .then(if (belowStatusBar) Modifier.statusBarsPadding() else Modifier)
    ) {
        if (season == null) {
            if (actions.vm.list.loaded) PageMessage(emptyText(actions.vm))
            return@Box
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Box(
                    Modifier
                        .width(132.dp)
                        .aspectRatio(3f / 4f)
                        .clip(RoundedCornerShape(20.dp))
                        .background(scheme.surfaceContainerHigh)
                ) {
                    AsyncImage(
                        model = season.cover.resizedImageUrl(ImageSize.SeasonCoverThumbnail),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    SeasonProgressLine(season)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        season.title,
                        style = BvType.PanelTitle,
                        color = scheme.onSurface,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(progressLine(season, scheme.primary), style = BvType.Small, color = scheme.onSurfaceVariant)
                    if (season.about().isNotEmpty()) {
                        Text(season.about(), style = BvType.Label, color = scheme.onSurfaceVariant)
                    }
                    BvButton(
                        text = stringResource(R.string.pgc2_open_season),
                        icon = painterResource(R.drawable.ic_play_arrow_24),
                        onClick = { actions.open(season) },
                    )
                }
            }
            HorizontalDivider()
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val target = actions.target(season)
                FollowingSeasonViewModel.Tiers.forEach { tier ->
                    ActionRow(
                        title = tier.getDisplayName(context),
                        icon = tier.icon,
                        selected = tier == target.status,
                        onClick = { actions.follow.change(target, tier) },
                    )
                }
                ActionRow(
                    title = stringResource(if (actions.drama) R.string.pgc2_unfollow_drama else R.string.pgc2_unfollow),
                    icon = R.drawable.ic_delete_24,
                    danger = true,
                    onClick = { actions.follow.cancelling = target },
                )
            }
        }
    }
}

// ---------- 电视 ----------

private val TIMELINE_BUTTON = tvButtonKey("timeline")

@Composable
private fun SeasonsTv(actions: FollowingSeasonActions, onTimeline: () -> Unit) {
    val vm = actions.vm
    val list = vm.list
    val selection = actions.selection
    val focus = rememberTvListFocus(
        keys = list.items.map { it.seasonId },
        ready = list.loaded || list.error != null,
        busy = selection.active,
    )
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .then(focus.page)
    ) {
        Column(Modifier.fillMaxSize()) {
            if (selection.active) {
                SelectionHeader(actions, Modifier.padding(start = 48.dp, end = 48.dp, top = 23.dp))
            } else {
                SubPageTvTitle(stringResource(R.string.following_seasons_title)) {
                    Row(
                        Modifier
                            .weight(1f)
                            .focusGroup(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) { FilterChips(vm, first = Modifier.focusRequester(focus.top)) }
                    BvIconButton(
                        icon = painterResource(R.drawable.ic_calendar_month_24),
                        contentDescription = stringResource(R.string.timeline_title),
                        style = BvIconButtonStyle.Tonal,
                        onClick = {
                            focus.opened(TIMELINE_BUTTON)
                            onTimeline()
                        },
                        modifier = focus.on(TIMELINE_BUTTON),
                    )
                }
            }
            PagedBody(list, emptyText(vm), Modifier.weight(1f)) {
                TvColumnPivot {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(6),
                        modifier = Modifier
                            .fillMaxSize()
                            .focusGroup(),
                        contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 18.dp, bottom = 60.dp),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                        verticalArrangement = Arrangement.spacedBy(22.dp),
                    ) {
                        items(list.items, key = { it.seasonId }) { season ->
                            FollowedPoster(
                                season,
                                onClick = {
                                    focus.opened(season.seasonId)
                                    if (selection.active) selection.toggle(season.seasonId) else actions.open(season)
                                },
                                onLongClick = {
                                    focus.opened(season.seasonId)
                                    actions.menu = season
                                },
                                modifier = focus.on(season.seasonId),
                                marked = if (selection.active) season.seasonId in selection else null,
                            )
                        }
                        item(span = { GridItemSpan(maxLineSpan) }) { PageFooter(list) }
                    }
                }
            }
            if (selection.active) BvSelectionBar(selectionActions(actions))
        }
        if (!selection.active && list.items.isNotEmpty()) {
            BvTvHints(stringResource(R.string.pgc2_hint_open), stringResource(R.string.pgc2_hint_menu))
        }
    }
}
