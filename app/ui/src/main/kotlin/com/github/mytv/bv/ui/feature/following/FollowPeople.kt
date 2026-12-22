package com.github.mytv.bv.ui.feature.following

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.BvPaneLayout
import com.github.mytv.bv.ui.designsystem.adaptive.BvTwoPane
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.rememberBvPaneLayout
import com.github.mytv.bv.ui.designsystem.component.AvatarShape
import com.github.mytv.bv.ui.designsystem.component.BvAvatar
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvIconButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvSelectionBar
import com.github.mytv.bv.ui.designsystem.component.BvSelectionHeader
import com.github.mytv.bv.ui.designsystem.component.BvSelectionMark
import com.github.mytv.bv.ui.designsystem.component.BvTvHints
import com.github.mytv.bv.ui.designsystem.focus.TvColumnPivot
import com.github.mytv.bv.ui.designsystem.focus.focusRing
import com.github.mytv.bv.ui.designsystem.focus.showFocus
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.library.ActionRow
import com.github.mytv.bv.ui.feature.library.LibraryLogin
import com.github.mytv.bv.ui.feature.library.LibrarySearchField
import com.github.mytv.bv.ui.feature.library.MediaGroup
import com.github.mytv.bv.ui.feature.library.MediaList
import com.github.mytv.bv.ui.feature.library.PageFooter
import com.github.mytv.bv.ui.feature.library.PagedBody
import com.github.mytv.bv.ui.feature.library.TvListFocus
import com.github.mytv.bv.ui.feature.library.rememberTvListFocus
import com.github.mytv.bv.ui.feature.offline.PaneHeader
import com.github.mytv.bv.ui.feature.timeline.SubPageTvTitle
import com.github.mytv.bv.viewmodel.following.FollowGroupsViewModel
import com.github.mytv.bv.viewmodel.user.PagedList
import dev.aaa1115910.biliapi.repositories.FollowGroup
import dev.aaa1115910.biliapi.repositories.FollowingOrder
import dev.aaa1115910.biliapi.repositories.RelationUser
import org.koin.androidx.compose.koinViewModel

/** 电视上焦点停在一个分组上这么久才切过去 */
private const val SETTLE_MS = 300L

/**
 * 关注的人。手机：分组标签 + 一行一个人；平板、折叠屏、双面屏：左边分组右边人；
 * 桌面半开：上面人下面分组；电视见 [PeopleTv]。
 */
@Composable
internal fun PeopleScreen(nav: NavController) {
    val vm: FollowGroupsViewModel = koinViewModel()
    LifecycleResumeEffect(vm) {
        vm.resume()
        onPauseOrDispose { }
    }
    if (!vm.loggedIn) {
        LibraryLogin(stringResource(R.string.following2_title), nav)
        return
    }
    val actions = rememberFollowActions(vm, nav)
    val back: () -> Unit = { nav.popBackStack() }
    LaunchedEffect(vm.list.items) { actions.selection.retain(vm.list.items.map { it.mid }) }

    if (LocalDeviceProfile.current.isTv) {
        PeopleTv(actions)
    } else when (val layout = rememberBvPaneLayout(tabletFirst = 348.dp)) {
        BvPaneLayout.Single -> PeoplePane(actions, back)
        is BvPaneLayout.Split -> BvTwoPane(
            layout,
            Modifier.background(MaterialTheme.colorScheme.surface),
            first = {
                if (layout.vertical) GroupPane(actions, back) else GroupPeoplePane(actions, back, grid = true)
            },
            second = {
                if (layout.vertical) GroupPeoplePane(actions, onBack = null, grid = !layout.fold)
                else GroupPane(actions, onBack = null)
            },
        )
    }
    FollowSheets(actions)
}

/**
 * 平板「我的」右栏里的关注列表，分组、搜索和批量管理在完整页面里。
 *
 * @param onManage 打开完整的「关注的人」
 */
@Composable
internal fun FollowingContent(
    vm: FollowGroupsViewModel,
    nav: NavController,
    onManage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LifecycleResumeEffect(vm) {
        vm.resume()
        onPauseOrDispose { }
    }
    val actions = rememberFollowActions(vm, nav)
    Column(modifier.fillMaxSize()) {
        BvChip(
            stringResource(R.string.library_manage),
            selected = false,
            icon = painterResource(R.drawable.ic_open_in_new_24),
            onClick = onManage,
            modifier = Modifier.padding(bottom = 12.dp),
        )
        PeopleList(actions, grid = true, modifier = Modifier.weight(1f))
    }
    FollowSheets(actions)
}

@Composable
private fun emptyText(vm: FollowGroupsViewModel): String = stringResource(
    when {
        vm.keyword.isNotEmpty() -> R.string.library_no_match
        vm.groupId != null -> R.string.following2_group_empty
        else -> R.string.following_empty
    }
)

private fun FollowingOrder.label(): Int = when (this) {
    FollowingOrder.Recent -> R.string.following2_order_recent
    FollowingOrder.Frequent -> R.string.following2_order_frequent
}

/** 点一下换成另一种排序。只有「全部」能排。 */
@Composable
private fun OrderChip(vm: FollowGroupsViewModel, modifier: Modifier = Modifier) {
    if (vm.groupId != null || vm.keyword.isNotEmpty()) return
    BvChip(
        stringResource(vm.order.label()),
        selected = false,
        icon = painterResource(R.drawable.ic_sort_24),
        onClick = {
            vm.sortBy(if (vm.order == FollowingOrder.Recent) FollowingOrder.Frequent else FollowingOrder.Recent)
        },
        modifier = modifier,
    )
}

@Composable
private fun chipText(name: String, count: Int?): String =
    if (count == null) name else stringResource(R.string.following2_chip, name, count)

// ---------- 手机、折叠屏外屏 ----------

@Composable
private fun PeoplePane(actions: FollowActions, onBack: () -> Unit) {
    val vm = actions.vm
    val selection = actions.selection
    var searching by rememberSaveable { mutableStateOf(vm.keyword.isNotEmpty()) }
    val toggleSearch: () -> Unit = {
        if (searching) vm.search("")
        searching = !searching
    }
    BackHandler(searching && !selection.active, toggleSearch)

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .statusBarsPadding()
    ) {
        if (selection.active) {
            BvSelectionHeader(
                selection,
                all = vm.list.items.map { it.mid },
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        } else {
            PaneHeader(stringResource(R.string.following2_title), onBack) {
                BvIconButton(
                    icon = painterResource(if (searching) R.drawable.ic_close_24 else R.drawable.ic_search_24),
                    contentDescription = stringResource(if (searching) R.string.library_close_search else R.string.library_search),
                    onClick = toggleSearch,
                )
                GroupButtons(actions)
            }
        }
        if (searching) {
            LibrarySearchField(
                value = vm.keyword,
                placeholder = stringResource(R.string.following2_search_hint),
                onSearch = vm::search,
                autoFocus = vm.keyword.isEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BvChip(
                chipText(stringResource(R.string.following2_all), vm.total),
                selected = vm.groupId == null,
                onClick = { vm.select(null) },
            )
            vm.groups.forEach { group ->
                BvChip(
                    chipText(group.label(), group.count),
                    selected = vm.groupId == group.id,
                    onClick = { vm.select(group.id) },
                    onLongClick = if (group.isEditable) {
                        { actions.sheet = FollowSheet.Group(group) }
                    } else null,
                )
            }
        }
        OrderChip(vm, Modifier.padding(start = 16.dp, bottom = 4.dp))
        PeopleList(actions, grid = false, modifier = Modifier.weight(1f))
        if (selection.active) BvSelectionBar(followSelectionActions(actions))
    }
}

/** 新建分组、更多 */
@Composable
private fun GroupButtons(actions: FollowActions) {
    BvIconButton(
        icon = painterResource(R.drawable.ic_add_24),
        contentDescription = stringResource(R.string.space_group_new),
        onClick = { actions.ask { FollowSheet.Create(it) } },
    )
    BvIconButton(
        icon = painterResource(R.drawable.ic_more_vert_24),
        contentDescription = stringResource(R.string.common_more),
        onClick = { actions.sheet = FollowSheet.Manage },
    )
}

@Composable
private fun PeopleList(actions: FollowActions, grid: Boolean, modifier: Modifier = Modifier) {
    val vm = actions.vm
    val selection = actions.selection
    PersonGrid(vm.list, emptyText(vm), grid, modifier) { user ->
        PersonRow(
            user,
            onClick = { if (selection.active) selection.toggle(user.mid) else actions.openSpace(user.mid) },
            onLongClick = { actions.sheet = FollowSheet.Person(user) },
            marked = if (selection.active) user.mid in selection else null,
        ) {
            val special = actions.states.of(user.mid)?.special ?: (vm.groupId == FollowGroup.SPECIAL_ID)
            BvButton(
                text = stringResource(if (special) R.string.space_special else R.string.space_followed),
                onClick = { actions.openRelation(user) },
                style = BvButtonStyle.Tonal,
                height = 36.dp,
                horizontalPadding = 14.dp,
            )
        }
    }
}

// ---------- 一个人、一列人，黑名单也用 ----------

@Composable
internal fun PersonGrid(
    list: PagedList<RelationUser, *>,
    empty: String,
    grid: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable (RelationUser) -> Unit,
) = PagedBody(list, empty, modifier) {
    val groups = remember(list.items) { listOf(MediaGroup(null, list.items)) }
    MediaList(groups, list, keyOf = RelationUser::mid, grid = grid, minCell = 300.dp, content = content)
}

/**
 * 头像、名字、签名，触屏时右边放 [trailing]。
 *
 * @param marked 非空时在多选，盖在头像上
 */
@Composable
internal fun PersonRow(
    user: RelationUser,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    marked: Boolean? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val tv = LocalDeviceProfile.current.isTv
    Row(
        modifier
            .fillMaxWidth()
            .focusRing(showFocus(focused), 16.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (tv) scheme.surfaceContainer else Color.Transparent)
            .indication(interaction, ripple())
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .padding(horizontal = if (tv) 14.dp else 8.dp, vertical = if (tv) 12.dp else 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            BvAvatar(
                url = user.avatar.ifBlank { null },
                size = 44.dp,
                fallbackText = user.name,
                shape = AvatarShape.Sunny,
            )
            if (marked != null) BvSelectionMark(marked, Modifier.align(Alignment.Center))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                user.name,
                style = BvType.BodyBold,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val note = user.sign.ifBlank { user.verified }
            if (note.isNotBlank()) {
                Text(
                    note,
                    style = BvType.Label,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null && marked == null) trailing()
    }
}

// ---------- 平板、折叠屏展开、双面屏 ----------

/** 分组、搜索和管理。[onBack] 为空时在桌面半开的下半屏，标题在上半屏 */
@Composable
private fun GroupPane(actions: FollowActions, onBack: (() -> Unit)?) {
    val vm = actions.vm
    Column(
        Modifier
            .fillMaxSize()
            .then(if (onBack != null) Modifier.statusBarsPadding() else Modifier)
    ) {
        if (onBack != null) PaneHeader(stringResource(R.string.following2_title), onBack) { GroupButtons(actions) }
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            LibrarySearchField(
                value = vm.keyword,
                placeholder = stringResource(R.string.following2_search_hint),
                onSearch = vm::search,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
            )
            ActionRow(
                title = stringResource(R.string.following2_all),
                icon = R.drawable.ic_group_24,
                selected = vm.groupId == null,
                trailing = vm.total?.toString(),
                onClick = { vm.select(null) },
            )
            vm.groups.forEach { group ->
                ActionRow(
                    title = group.label(),
                    icon = when {
                        group.isSpecial -> R.drawable.ic_star_24
                        group.isDefault -> R.drawable.ic_person_outlined_24
                        else -> R.drawable.ic_folder_24
                    },
                    selected = vm.groupId == group.id,
                    trailing = group.count.toString(),
                    onClick = { vm.select(group.id) },
                )
            }
            HorizontalDivider(Modifier.padding(horizontal = 8.dp, vertical = 8.dp))
            ActionRow(
                title = stringResource(R.string.following2_blacklist),
                icon = R.drawable.ic_block_24,
                onClick = actions::openBlacklist,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
    }
}

/** 选中的分组里的人。[onBack] 非空时在桌面半开的上半屏，标题也在这边 */
@Composable
private fun GroupPeoplePane(actions: FollowActions, onBack: (() -> Unit)?, grid: Boolean) {
    val vm = actions.vm
    val selection = actions.selection
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .statusBarsPadding()
    ) {
        if (selection.active) {
            BvSelectionHeader(
                selection,
                all = vm.list.items.map { it.mid },
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        } else if (onBack != null) {
            PaneHeader(stringResource(R.string.following2_title), onBack) {
                OrderChip(vm)
                GroupButtons(actions)
            }
        } else {
            val group = actions.currentGroup
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 28.dp, end = 20.dp, top = 12.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    when {
                        vm.keyword.isNotEmpty() -> stringResource(R.string.following2_search_title, vm.keyword)
                        group != null -> group.label()
                        else -> stringResource(R.string.following2_all)
                    },
                    style = BvType.PaneTitle,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                OrderChip(vm)
                BvChip(
                    stringResource(R.string.common_multi_select),
                    selected = false,
                    icon = painterResource(R.drawable.ic_select_all_24),
                    onClick = { selection.enter() },
                )
                if (group != null && group.isEditable && vm.keyword.isEmpty()) {
                    BvIconButton(
                        icon = painterResource(R.drawable.ic_more_vert_24),
                        contentDescription = stringResource(R.string.following2_manage_group),
                        onClick = { actions.sheet = FollowSheet.Group(group) },
                    )
                }
            }
        }
        PeopleList(actions, grid = grid, modifier = Modifier.weight(1f))
        if (selection.active) BvSelectionBar(followSelectionActions(actions))
    }
}

// ---------- 电视 ----------

/** 电视：标题右边是分组标签和按钮，下面三列人。确认键看空间，长按确认键打开菜单。 */
@Composable
private fun PeopleTv(actions: FollowActions) {
    val vm = actions.vm
    val list = vm.list
    val selection = actions.selection
    var searching by rememberSaveable { mutableStateOf(vm.keyword.isNotEmpty()) }
    val toggleSearch: () -> Unit = {
        if (searching) vm.search("")
        searching = !searching
    }
    BackHandler(searching && !selection.active, toggleSearch)
    val focus = rememberTvListFocus(
        keys = list.items.map { it.mid },
        ready = list.loaded || list.error != null,
        busy = searching || selection.active,
    )
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .then(focus.page)
    ) {
        Column(Modifier.fillMaxSize()) {
            if (selection.active) {
                BvSelectionHeader(
                    selection,
                    all = list.items.map { it.mid },
                    modifier = Modifier.padding(start = 48.dp, end = 48.dp, top = 23.dp),
                )
            } else {
                SubPageTvTitle(stringResource(R.string.following2_title)) {
                    GroupChips(actions, focus, Modifier.weight(1f))
                    OrderChip(vm)
                    BvIconButton(
                        icon = painterResource(if (searching) R.drawable.ic_close_24 else R.drawable.ic_search_24),
                        contentDescription = stringResource(if (searching) R.string.library_close_search else R.string.library_search),
                        style = BvIconButtonStyle.Tonal,
                        onClick = toggleSearch,
                    )
                    BvIconButton(
                        icon = painterResource(R.drawable.ic_more_horiz_24),
                        contentDescription = stringResource(R.string.common_more),
                        style = BvIconButtonStyle.Tonal,
                        onClick = { actions.sheet = FollowSheet.Manage },
                    )
                }
            }
            if (searching) {
                LibrarySearchField(
                    value = vm.keyword,
                    placeholder = stringResource(R.string.following2_search_hint),
                    onSearch = vm::search,
                    autoFocus = vm.keyword.isEmpty(),
                    modifier = Modifier
                        .fillMaxWidth(.5f)
                        .padding(start = 48.dp, top = 14.dp),
                )
            }
            PagedBody(list, emptyText(vm), Modifier.weight(1f)) {
                TvPersonGrid(list, focus) { user, modifier ->
                    PersonRow(
                        user,
                        onClick = {
                            focus.opened(user.mid)
                            if (selection.active) selection.toggle(user.mid) else actions.openSpace(user.mid)
                        },
                        onLongClick = {
                            focus.opened(user.mid)
                            actions.sheet = FollowSheet.Person(user)
                        },
                        modifier = modifier,
                        marked = if (selection.active) user.mid in selection else null,
                    )
                }
            }
            if (selection.active) BvSelectionBar(followSelectionActions(actions))
        }
        if (!selection.active && list.items.isNotEmpty()) {
            BvTvHints(stringResource(R.string.following2_hint_open), stringResource(R.string.following2_hint_menu))
        }
    }
}

@Composable
private fun GroupChips(actions: FollowActions, focus: TvListFocus, modifier: Modifier = Modifier) {
    val vm = actions.vm
    Row(
        modifier
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 6.dp)
            // 从下面上来时落在选中的分组上，不会顺带换了分组
            .focusRestorer(focus.top)
            .focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BvChip(
            chipText(stringResource(R.string.following2_all), vm.total),
            selected = vm.groupId == null,
            selectOnFocus = true,
            onClick = { vm.select(null, SETTLE_MS) },
            modifier = if (vm.groupId == null) Modifier.focusRequester(focus.top) else Modifier,
        )
        vm.groups.forEach { group ->
            val selected = vm.groupId == group.id
            BvChip(
                chipText(group.label(), group.count),
                selected = selected,
                selectOnFocus = true,
                onClick = { vm.select(group.id, SETTLE_MS) },
                onLongClick = if (group.isEditable) {
                    { actions.sheet = FollowSheet.Group(group) }
                } else null,
                modifier = if (selected) Modifier.focusRequester(focus.top) else Modifier,
            )
        }
    }
}

/** 电视上的三列人，黑名单也用 */
@Composable
internal fun TvPersonGrid(
    list: PagedList<RelationUser, *>,
    focus: TvListFocus,
    content: @Composable (RelationUser, Modifier) -> Unit,
) {
    TvColumnPivot {
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier
                .fillMaxSize()
                .focusRestorer()
                .focusGroup(),
            contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 16.dp, bottom = 60.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(list.items, key = { it.mid }) { user -> content(user, focus.on(user.mid)) }
            item(span = { GridItemSpan(maxLineSpan) }, contentType = "footer") { PageFooter(list) }
        }
    }
}
