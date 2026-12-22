package com.github.mytv.bv.ui.feature.following

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.BvPaneLayout
import com.github.mytv.bv.ui.designsystem.adaptive.BvTwoPane
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.rememberBvPaneLayout
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvActionMenu
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvConfirmDialog
import com.github.mytv.bv.ui.designsystem.component.BvTvHints
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.library.ActionRow
import com.github.mytv.bv.ui.feature.library.LibraryLogin
import com.github.mytv.bv.ui.feature.library.PagedBody
import com.github.mytv.bv.ui.feature.library.rememberTvListFocus
import com.github.mytv.bv.ui.feature.offline.PaneHeader
import com.github.mytv.bv.ui.feature.timeline.SubPageTvTitle
import com.github.mytv.bv.ui.navigation.LocalWriteGate
import com.github.mytv.bv.ui.navigation.SpaceRoute
import com.github.mytv.bv.ui.navigation.WriteGate
import com.github.mytv.bv.viewmodel.following.BlacklistViewModel
import com.github.mytv.bv.viewmodel.following.PeopleTab
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.repositories.RelationUser
import org.koin.androidx.compose.koinViewModel

/** 关注的人：分组、排序、搜索、批量移动和取消关注，和 [FollowingScreen] 是同一页。 */
@Composable
fun FollowGroupsScreen(nav: NavController) = PeopleScreen(nav)

private val PeopleTab.label: Int
    get() = when (this) {
        PeopleTab.Blocked -> R.string.following2_blocked
        PeopleTab.Fans -> R.string.following2_fans
    }

private val PeopleTab.empty: Int
    get() = when (this) {
        PeopleTab.Blocked -> R.string.following2_blocked_empty
        PeopleTab.Fans -> R.string.following2_fans_empty
    }

private val PeopleTab.icon: Int
    get() = when (this) {
        PeopleTab.Blocked -> R.drawable.ic_block_24
        PeopleTab.Fans -> R.drawable.ic_group_24
    }

/** 要从黑名单或粉丝里移走谁，记着点按钮时的账号 */
private class Removal(val account: WriteAccount, val tab: PeopleTab, val user: RelationUser)

@Stable
private class BlacklistActions(val vm: BlacklistViewModel, val nav: NavController, private val gate: WriteGate) {
    var removal by mutableStateOf<Removal?>(null)

    /** 电视长按打开的菜单 */
    var menu by mutableStateOf<RelationUser?>(null)

    fun open(user: RelationUser) = nav.navigate(SpaceRoute(user.mid))

    fun ask(user: RelationUser) = gate.withLogin { removal = Removal(it, vm.tab, user) }

    fun remove(removal: Removal, success: String) = gate.run(
        account = removal.account,
        success = success,
        onResult = { error -> if (error == null) vm.onRemoved(removal.tab, removal.user.mid) },
    ) { vm.remove(it, removal.tab, removal.user.mid) }
}

/** 黑名单和粉丝，移出都要确认。布局和「关注的人」一样：分栏时左边两个分类，右边是人。 */
@Composable
fun BlacklistScreen(nav: NavController) {
    val vm: BlacklistViewModel = koinViewModel()
    LifecycleResumeEffect(vm) {
        vm.resume()
        onPauseOrDispose { }
    }
    val title = stringResource(R.string.following2_blacklist)
    if (!vm.loggedIn) {
        LibraryLogin(title, nav)
        return
    }
    val gate = LocalWriteGate.current
    val actions = remember(vm, nav, gate) { BlacklistActions(vm, nav, gate) }
    val back: () -> Unit = { nav.popBackStack() }

    if (LocalDeviceProfile.current.isTv) {
        BlacklistTv(actions, title)
    } else when (val layout = rememberBvPaneLayout(tabletFirst = 348.dp)) {
        BvPaneLayout.Single -> Column(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
                .statusBarsPadding()
        ) {
            PaneHeader(title, back)
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PeopleTab.entries.forEach { tab ->
                    BvChip(stringResource(tab.label), selected = vm.tab == tab, onClick = { vm.select(tab) })
                }
            }
            RemovableList(actions, grid = false, modifier = Modifier.weight(1f))
        }

        is BvPaneLayout.Split -> BvTwoPane(
            layout,
            Modifier.background(MaterialTheme.colorScheme.surface),
            first = {
                if (layout.vertical) TabPane(vm, title, back)
                else ListPane(actions, grid = true) { PaneHeader(title, back) }
            },
            second = {
                if (layout.vertical) {
                    ListPane(actions, grid = !layout.fold) {
                        Text(
                            stringResource(vm.tab.label),
                            style = BvType.PaneTitle,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(start = 28.dp, end = 20.dp, top = 16.dp, bottom = 12.dp),
                        )
                    }
                } else TabPane(vm, title = null, onBack = null)
            },
        )
    }
    BlacklistDialogs(actions)
}

@Composable
private fun TabPane(vm: BlacklistViewModel, title: String?, onBack: (() -> Unit)?) {
    Column(
        Modifier
            .fillMaxSize()
            .then(if (onBack != null) Modifier.statusBarsPadding() else Modifier)
    ) {
        if (title != null && onBack != null) PaneHeader(title, onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            PeopleTab.entries.forEach { tab ->
                ActionRow(
                    title = stringResource(tab.label),
                    icon = tab.icon,
                    selected = vm.tab == tab,
                    onClick = { vm.select(tab) },
                )
            }
        }
    }
}

@Composable
private fun ListPane(actions: BlacklistActions, grid: Boolean, header: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .statusBarsPadding()
    ) {
        header()
        RemovableList(actions, grid, Modifier.weight(1f))
    }
}

@Composable
private fun RemovableList(actions: BlacklistActions, grid: Boolean, modifier: Modifier = Modifier) {
    val vm = actions.vm
    PersonGrid(vm.list, stringResource(vm.tab.empty), grid, modifier) { user ->
        PersonRow(user, onClick = { actions.open(user) }, onLongClick = { actions.menu = user }) {
            BvButton(
                text = stringResource(R.string.following2_remove),
                onClick = { actions.ask(user) },
                style = BvButtonStyle.Tonal,
                height = 36.dp,
                horizontalPadding = 14.dp,
            )
        }
    }
}

@Composable
private fun BlacklistTv(actions: BlacklistActions, title: String) {
    val vm = actions.vm
    val list = vm.list
    val focus = rememberTvListFocus(
        keys = list.items.map { it.mid },
        ready = list.loaded || list.error != null,
        busy = false,
    )
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .then(focus.page)
    ) {
        Column(Modifier.fillMaxSize()) {
            SubPageTvTitle(title) {
                Row(
                    Modifier
                        .weight(1f)
                        .focusGroup(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PeopleTab.entries.forEachIndexed { index, tab ->
                        BvChip(
                            stringResource(tab.label),
                            selected = vm.tab == tab,
                            onClick = { vm.select(tab) },
                            modifier = if (index == 0) Modifier.focusRequester(focus.top) else Modifier,
                        )
                    }
                }
            }
            PagedBody(list, stringResource(vm.tab.empty), Modifier.weight(1f).fillMaxWidth()) {
                TvPersonGrid(list, focus) { user, modifier ->
                    PersonRow(
                        user,
                        onClick = {
                            focus.opened(user.mid)
                            actions.open(user)
                        },
                        onLongClick = {
                            focus.opened(user.mid)
                            actions.menu = user
                        },
                        modifier = modifier,
                    )
                }
            }
        }
        if (list.items.isNotEmpty()) {
            BvTvHints(stringResource(R.string.following2_hint_open), stringResource(R.string.following2_hint_menu))
        }
    }
}

@Composable
private fun BlacklistDialogs(actions: BlacklistActions) {
    val vm = actions.vm
    actions.menu?.let { user ->
        BvActionMenu(
            title = user.name,
            onDismiss = { actions.menu = null },
            actions = listOf(
                BvAction(stringResource(R.string.following2_open_space), icon = R.drawable.ic_person_outlined_24) {
                    actions.open(user)
                },
                BvAction(
                    stringResource(
                        if (vm.tab == PeopleTab.Blocked) R.string.space_unblock else R.string.space_remove_fan
                    ),
                    icon = R.drawable.ic_person_remove_24,
                    danger = vm.tab == PeopleTab.Fans,
                ) { actions.ask(user) },
            ),
        )
    }
    actions.removal?.let { removal ->
        val blocked = removal.tab == PeopleTab.Blocked
        val success = stringResource(if (blocked) R.string.space_unblock_done else R.string.space_remove_fan_done)
        BvConfirmDialog(
            title = stringResource(
                if (blocked) R.string.following2_unblock_title else R.string.space_remove_fan_title,
                removal.user.name,
            ),
            text = stringResource(if (blocked) R.string.following2_unblock_text else R.string.space_remove_fan_text),
            confirmText = stringResource(if (blocked) R.string.space_unblock else R.string.space_remove_fan),
            onConfirm = { actions.remove(removal, success) },
            onDismiss = { actions.removal = null },
            danger = !blocked,
        )
    }
}
