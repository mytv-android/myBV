package com.github.mytv.bv.ui.feature.offline

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.offline.OfflineGroupKind
import com.github.mytv.bv.offline.OfflineItem
import com.github.mytv.bv.offline.OfflineLive
import com.github.mytv.bv.offline.OfflineStorage
import com.github.mytv.bv.player.entity.Resolution
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvIconButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvSearchField
import com.github.mytv.bv.ui.designsystem.component.BvSelectionBar
import com.github.mytv.bv.ui.designsystem.component.BvSelectionHeader
import com.github.mytv.bv.ui.designsystem.component.BvSelectionState
import com.github.mytv.bv.ui.designsystem.component.BvTvHints
import com.github.mytv.bv.ui.designsystem.component.FullPageLoading
import com.github.mytv.bv.ui.designsystem.component.rememberBvSelection
import com.github.mytv.bv.ui.designsystem.focus.TvColumnPivot
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.timeline.tryRequestFocus
import com.github.mytv.bv.ui.navigation.OfflineGroupRoute
import com.github.mytv.bv.ui.navigation.OfflinePlayerRoute
import com.github.mytv.bv.viewmodel.offline.OfflineLibraryViewModel
import com.github.mytv.bv.viewmodel.offline.OfflineWork
import org.koin.androidx.compose.koinViewModel

/** 超过这么多集才给倒序和搜索 */
private const val REVERSE_FROM = 6
private const val SEARCH_FROM = 12

/** 一个作品的选集页（手机和电视从列表点进来；两栏时直接显示在右栏）。 */
@Composable
fun OfflineGroupScreen(nav: NavController, route: OfflineGroupRoute) {
    val vm: OfflineLibraryViewModel = koinViewModel()
    val library by vm.library.collectAsStateWithLifecycle()
    val live by vm.live.collectAsStateWithLifecycle()
    val actions = rememberOfflineActions(vm)
    val selection = rememberBvSelection<Long>()
    val work = library?.work(route.groupId)

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        when {
            work != null -> OfflineGroupPane(
                work = work,
                live = live,
                vm = vm,
                actions = actions,
                selection = selection,
                onBack = { nav.popBackStack() },
                onPlay = { nav.navigate(OfflinePlayerRoute(it.id)) },
                modifier = if (LocalDeviceProfile.current.isTv) Modifier else Modifier.statusBarsPadding(),
            )

            library == null -> FullPageLoading()
        }
        if (work != null && !selection.active) {
            BvTvHints(stringResource(R.string.offline_hint_play), stringResource(R.string.offline_hint_menu))
        }
    }
    // 全部移除后作品就没了，回到列表
    val gone = library != null && work == null
    LaunchedEffect(gone) { if (gone) nav.popBackStack() }
    OfflineActionDialogs(vm, actions, onRemoved = selection::exit)
}

/** @param onBack null = 两栏里的右栏，不显示返回 */
@Composable
internal fun OfflineGroupPane(
    work: OfflineWork,
    live: Map<Long, OfflineLive>,
    vm: OfflineLibraryViewModel,
    actions: OfflineActions,
    selection: BvSelectionState<Long>,
    onBack: (() -> Unit)?,
    onPlay: (OfflineItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tv = LocalDeviceProfile.current.isTv
    val context = LocalContext.current
    var reversed by rememberSaveable(work.group.id) { mutableStateOf(false) }
    var searching by rememberSaveable(work.group.id) { mutableStateOf(false) }
    var query by rememberSaveable(work.group.id) { mutableStateOf("") }
    val closeSearch = {
        searching = false
        query = ""
    }
    val toggleSearch: () -> Unit = { if (searching) closeSearch() else searching = true }
    BackHandler(searching && !selection.active) { closeSearch() }

    val items = remember(work, query, reversed) {
        val words = query.trim()
        val found = if (words.isEmpty()) work.items
        else work.items.filter { it.title.contains(words, ignoreCase = true) || it.label.contains(words, ignoreCase = true) }
        if (reversed) found.reversed() else found
    }
    LaunchedEffect(work) { selection.retain(work.items.map { it.id }) }

    // 电视：进页面落在播放键；从播放页回来、退出多选或删掉当前卡之后，焦点回到刚才那一集
    val playFocus = remember { FocusRequester() }
    val cardFocus = remember { FocusRequester() }
    var lastId by rememberSaveable(work.group.id) { mutableLongStateOf(0L) }
    var hasFocus by remember { mutableStateOf(false) }
    if (tv) {
        LaunchedEffect(selection.active, items.size) {
            withFrameNanos { }
            if (hasFocus || searching || selection.active) return@LaunchedEffect
            val onCard = items.any { it.id == lastId } && cardFocus.tryRequestFocus()
            if (!onCard) playFocus.tryRequestFocus()
        }
    }

    fun openMenu(item: OfflineItem) {
        actions.menu = OfflineMenu(
            title = item.fullTitle,
            subtitle = context.offlineStateText(item, live[item.id]),
            items = listOf(item),
            onPlay = if (item.completed) ({ onPlay(item) }) else null,
            onSelect = { selection.enter(item.id) },
        )
    }

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .onFocusChanged { hasFocus = it.hasFocus }
    ) {
        val narrow = maxWidth < 400.dp
        val columns = if (tv || maxWidth >= 640.dp) 4 else if (narrow) 2 else 3
        val side = if (tv) 48.dp else 16.dp
        Column(Modifier.fillMaxSize()) {
            if (selection.active) {
                BvSelectionHeader(
                    selection,
                    all = items.map { it.id },
                    modifier = Modifier.padding(horizontal = if (tv) 48.dp else 8.dp, vertical = if (tv) 18.dp else 0.dp),
                )
            } else if (onBack != null && !tv) {
                PaneHeader(stringResource(R.string.offline_title), onBack)
            }
            TvColumnPivot {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .focusGroup(),
                    contentPadding = PaddingValues(
                        start = side,
                        end = side,
                        top = if (tv) 27.dp else 16.dp,
                        bottom = if (tv) 60.dp
                        else 16.dp + if (selection.active) 0.dp else WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                    ),
                    horizontalArrangement = Arrangement.spacedBy(if (tv) 18.dp else 12.dp),
                    verticalArrangement = Arrangement.spacedBy(if (tv) 22.dp else 16.dp),
                ) {
                    item(key = "header", span = { GridItemSpan(maxLineSpan) }) {
                        GroupHeader(
                            work = work,
                            storage = vm.storage,
                            narrow = narrow,
                            playModifier = Modifier.focusRequester(playFocus),
                            actions = actions,
                            onPlay = onPlay,
                            onSelect = { selection.enter() },
                        )
                    }
                    if (work.items.size > REVERSE_FROM) {
                        item(key = "tools", span = { GridItemSpan(maxLineSpan) }) {
                            EpisodeTools(
                                reversed = reversed,
                                onReverse = { reversed = !reversed },
                                searching = searching,
                                onSearch = if (work.items.size > SEARCH_FROM) toggleSearch else null,
                                query = query,
                                onQuery = { query = it },
                                fieldModifier = if (tv) Modifier.width(420.dp) else Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    items(items, key = { it.id }) { item ->
                        OfflineItemCard(
                            item = item,
                            live = live[item.id],
                            storage = vm.storage,
                            marked = if (selection.active) item.id in selection else null,
                            onClick = {
                                lastId = item.id
                                when {
                                    selection.active -> selection.toggle(item.id)
                                    item.completed -> onPlay(item)
                                    item.canPause -> actions.pause(listOf(item))
                                    item.canResume -> actions.resume(listOf(item))
                                    else -> openMenu(item)
                                }
                            },
                            onLongClick = {
                                lastId = item.id
                                if (!selection.active) openMenu(item)
                            },
                            modifier = if (item.id == lastId) Modifier.focusRequester(cardFocus) else Modifier,
                        )
                    }
                    if (items.isEmpty()) {
                        item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                stringResource(R.string.offline_empty_search),
                                style = BvType.Body,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            if (selection.active) {
                val picked = work.items.filter { it.id in selection }
                BvSelectionBar(actions.actionsFor(picked, afterClick = selection::exit))
            }
        }
    }
}

/** 封面、标题、「7 话 · 1080P · 2.9 GB」和播放、更新、多选按钮。 */
@Composable
private fun GroupHeader(
    work: OfflineWork,
    storage: OfflineStorage,
    narrow: Boolean,
    playModifier: Modifier,
    actions: OfflineActions,
    onPlay: (OfflineItem) -> Unit,
    onSelect: () -> Unit,
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val poster = work.group.kind == OfflineGroupKind.Pgc
    val meta = remember(work) {
        listOfNotNull(
            context.offlineCountText(work),
            work.items.maxOf { it.quality }.let { Resolution.fromCode(it)?.getShortDisplayName(context) },
            context.offlineSize(work.bytes),
        ).joinToString(" · ")
    }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(if (poster) (if (narrow) 104.dp else 136.dp) else if (narrow) 128.dp else 200.dp)
                .aspectRatio(if (poster) 3f / 4f else 16f / 10f)
                .clip(RoundedCornerShape(18.dp))
                .background(scheme.surfaceContainerHigh)
        ) {
            OfflineImage(
                remember(work.group.id) { storage.groupCover(work.group.id) },
                work.group.cover,
                work.items.size,
                Modifier.fillMaxSize(),
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                work.group.title,
                style = if (narrow) BvType.TitleLarge else BvType.PaneTitle,
                color = scheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(meta, style = BvType.Label, color = scheme.onSurfaceVariant)
            FlowRow(
                Modifier
                    .padding(top = 4.dp)
                    .focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val resume = work.resume
                when {
                    resume != null -> BvButton(
                        // 看过的写明接着看哪一集
                        text = if (work.lastPlayed != null && resume.label.isNotBlank()) resume.label
                        else stringResource(R.string.offline_play),
                        icon = painterResource(R.drawable.ic_play_arrow_24),
                        onClick = { onPlay(resume) },
                        modifier = playModifier,
                    )

                    work.pending.any { it.canPause } -> BvButton(
                        text = stringResource(R.string.offline_pause_all),
                        icon = painterResource(R.drawable.ic_pause_24),
                        onClick = { actions.pause(work.pending) },
                        modifier = playModifier,
                    )

                    work.pending.any { it.canResume } -> BvButton(
                        text = stringResource(R.string.offline_resume_all),
                        icon = painterResource(R.drawable.ic_file_download_24),
                        onClick = { actions.resume(work.pending) },
                        modifier = playModifier,
                    )
                }
                if (narrow) {
                    BvIconButton(
                        icon = painterResource(R.drawable.ic_more_horiz_24),
                        contentDescription = stringResource(R.string.offline_more),
                        style = BvIconButtonStyle.Tonal,
                        onClick = {
                            actions.menu = OfflineMenu(work.group.title, meta, work.items, onPlay = null, onSelect = onSelect)
                        },
                    )
                } else {
                    if (work.completed.isNotEmpty()) {
                        BvButton(
                            text = stringResource(R.string.offline_update_extras),
                            icon = painterResource(R.drawable.ic_refresh_24),
                            style = BvButtonStyle.Tonal,
                            onClick = { actions.updating = work.completed },
                        )
                    }
                    BvButton(
                        text = stringResource(R.string.offline_select),
                        icon = painterResource(R.drawable.ic_check_24),
                        style = BvButtonStyle.Tonal,
                        onClick = onSelect,
                        modifier = if (work.resume == null && work.pending.none { it.canPause || it.canResume }) playModifier else Modifier,
                    )
                }
            }
        }
    }
}

@Composable
private fun EpisodeTools(
    reversed: Boolean,
    onReverse: () -> Unit,
    searching: Boolean,
    onSearch: (() -> Unit)?,
    query: String,
    onQuery: (String) -> Unit,
    fieldModifier: Modifier,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.offline_episodes),
                style = BvType.Section,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (onSearch != null) {
                BvIconButton(
                    icon = painterResource(if (searching) R.drawable.ic_close_24 else R.drawable.ic_search_24),
                    contentDescription = stringResource(R.string.offline_search),
                    onClick = onSearch,
                )
            }
            BvButton(
                text = stringResource(if (reversed) R.string.offline_order_desc else R.string.offline_order_asc),
                icon = painterResource(R.drawable.ic_swap_vert_24),
                style = BvButtonStyle.Tonal,
                height = 36.dp,
                horizontalPadding = 14.dp,
                onClick = onReverse,
            )
        }
        if (searching) {
            BvSearchField(
                value = query,
                placeholder = stringResource(R.string.offline_search_episode_hint),
                onValueChange = onQuery,
                autoFocus = true,
                modifier = fieldModifier,
            )
        }
    }
}
