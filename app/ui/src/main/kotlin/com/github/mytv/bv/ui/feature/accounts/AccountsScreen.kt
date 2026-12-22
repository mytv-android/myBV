package com.github.mytv.bv.ui.feature.accounts

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.entity.db.UserDB
import com.github.mytv.bv.ui.designsystem.adaptive.BvPaneLayout
import com.github.mytv.bv.ui.designsystem.adaptive.BvTwoPane
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.rememberBvPaneLayout
import com.github.mytv.bv.ui.designsystem.component.BvAvatar
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.BvTvHints
import com.github.mytv.bv.ui.designsystem.component.FullPageLoading
import com.github.mytv.bv.ui.designsystem.component.SectionHeader
import com.github.mytv.bv.ui.designsystem.component.safeLazyKey
import com.github.mytv.bv.ui.designsystem.focus.BvKey
import com.github.mytv.bv.ui.designsystem.focus.TvColumnPivot
import com.github.mytv.bv.ui.designsystem.focus.onBvKey
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.library.ActionRow
import com.github.mytv.bv.ui.feature.library.TvListFocus
import com.github.mytv.bv.ui.feature.library.rememberTvListFocus
import com.github.mytv.bv.ui.feature.library.tvButtonKey
import com.github.mytv.bv.ui.feature.offline.PaneHeader
import com.github.mytv.bv.ui.feature.timeline.SubPageFrame
import com.github.mytv.bv.ui.navigation.AccountRolesRoute
import com.github.mytv.bv.ui.navigation.BackupRoute
import com.github.mytv.bv.ui.navigation.LoginRoute
import com.github.mytv.bv.ui.navigation.UserLockRoute
import com.github.mytv.bv.viewmodel.UserSwitchViewModel
import dev.aaa1115910.biliapi.repositories.AccountRole
import org.koin.androidx.compose.koinViewModel

internal val RowPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)

/**
 * 账号管理。手机：一列；平板、折叠屏、双面屏：左边账号、右边备份与恢复；
 * 电视：左边账号，右边是「带到手机」的二维码。
 */
@Composable
fun AccountsScreen(nav: NavController) {
    val vm: UserSwitchViewModel = koinViewModel()
    LaunchedEffect(vm) { vm.updateData() }
    val layout = rememberBvPaneLayout(tabletFirst = 480.dp)
    when {
        LocalDeviceProfile.current.isTv -> AccountsTv(nav, vm)
        layout is BvPaneLayout.Split -> AccountsTwoPane(nav, vm, layout)
        else -> SubPageFrame(stringResource(R.string.accounts_list_title), onBack = { nav.popBackStack() }) { spec ->
            AccountsContent(
                vm = vm,
                onAdd = { nav.navigate(LoginRoute) },
                onUserLock = { nav.navigate(UserLockRoute) },
                onSwitched = { nav.popBackStack() },
                onBackup = { nav.navigate(BackupRoute) },
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = spec.top, bottom = spec.bottom),
                modifier = Modifier.weight(1f),
                tv = false,
            )
        }
    }
}

/** 左边账号、右边备份。从「备份与恢复」进来也是这一页 */
@Composable
internal fun AccountsTwoPane(nav: NavController, vm: UserSwitchViewModel, layout: BvPaneLayout.Split) {
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 20.dp
    BvTwoPane(
        layout,
        Modifier.background(MaterialTheme.colorScheme.surface),
        first = {
            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
            ) {
                PaneHeader(stringResource(R.string.accounts_list_title), onBack = { nav.popBackStack() })
                AccountsContent(
                    vm = vm,
                    onAdd = { nav.navigate(LoginRoute) },
                    onUserLock = { nav.navigate(UserLockRoute) },
                    onSwitched = { nav.popBackStack() },
                    contentPadding = PaddingValues(
                        start = 12.dp,
                        end = 12.dp,
                        top = 8.dp,
                        bottom = if (layout.vertical) bottom else 8.dp,
                    ),
                    modifier = Modifier.weight(1f),
                    tv = false,
                )
            }
        },
        second = {
            Column(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .then(if (layout.vertical) Modifier.statusBarsPadding() else Modifier)
            ) {
                Text(
                    stringResource(R.string.backup_title),
                    style = BvType.PaneTitle,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 10.dp),
                )
                BackupContent(
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = bottom),
                    modifier = Modifier.weight(1f),
                )
            }
        },
    )
}

/**
 * 账号列表和相关入口（「我的」平板右栏也用）。
 *
 * @param onSwitched 换账号成功后调用
 * @param tv 电视有自己的布局，这里只用于触屏
 * @param onBackup 为 null 时不显示备份入口（旁边已经有了）
 */
@Composable
internal fun AccountsContent(
    vm: UserSwitchViewModel,
    onAdd: () -> Unit,
    onUserLock: () -> Unit,
    onSwitched: () -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    tv: Boolean = LocalDeviceProfile.current.isTv,
    onBackup: (() -> Unit)? = null,
) {
    val actions = rememberAccountActions(vm, onLogin = onAdd, onSwitched = onSwitched)
    val roles = rememberRoleActions()
    Box(modifier.fillMaxSize()) {
        AccountList(vm, actions, contentPadding, focus = null) {
            item(key = "add", contentType = "action") { AddAccountRow(onAdd) }
            item(key = "roles", contentType = "title") { GroupTitle(stringResource(R.string.account_roles_title)) }
            AccountRole.entries.forEach { role ->
                item(key = "role_$role", contentType = "action") {
                    RoleRow(role, roles, onClick = { roles.pick(role) }, modifier = Modifier.widthIn(max = 720.dp))
                }
            }
            item(key = "roles_note", contentType = "note") { RolesNote() }
            item(key = "lock", contentType = "action") { UserLockRow(vm, onUserLock) }
            if (onBackup != null) {
                item(key = "backup", contentType = "action") {
                    ActionRow(
                        title = stringResource(R.string.accounts_list_backup),
                        subtitle = stringResource(R.string.accounts_list_backup_sub),
                        icon = R.drawable.ic_settings_backup_restore_24,
                        onClick = onBackup,
                        modifier = Modifier.widthIn(max = 720.dp),
                    )
                }
            }
        }
        Busy(actions)
    }
    AccountDialogs(actions, inlineTransfer = false)
    RoleDialogs(roles)
}

// ---------- 电视 ----------

private val ROLES_ROW = tvButtonKey("roles")
private val LOCK_ROW = tvButtonKey("lock")
private val BACKUP_ROW = tvButtonKey("backup")

@Composable
private fun AccountsTv(nav: NavController, vm: UserSwitchViewModel) {
    val actions = rememberAccountActions(
        vm = vm,
        onLogin = { nav.navigate(LoginRoute) },
        onSwitched = { nav.popBackStack() },
    )
    val roles = rememberRoleActions()
    val transfer = actions.transfer
    val focus = rememberTvListFocus(
        keys = vm.userDbList.map { it.uid },
        ready = !vm.loading,
        busy = transfer != null,
    )
    // 从打开的页面回来，焦点还在原来那一行
    fun open(key: String, route: Any): () -> Unit = {
        focus.opened(key)
        nav.navigate(route)
    }
    BackHandler(transfer != null) { actions.closeTransfer() }
    Box(
        Modifier
            .fillMaxSize()
            .then(focus.page)
    ) {
        SubPageFrame(stringResource(R.string.accounts_list_title), onBack = { nav.popBackStack() }) { spec ->
            Row(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 36.dp),
            ) {
                Box(Modifier.width(432.dp)) {
                    AccountList(
                        vm = vm,
                        actions = actions,
                        // 给焦点框留出位置，列表文字仍然从 48dp 开始
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = spec.top, bottom = 60.dp),
                        focus = focus,
                    ) {
                        item(key = "add", contentType = "action") {
                            AddAccountRow(
                                onClick = { nav.navigate(LoginRoute) },
                                modifier = Modifier.focusRequester(focus.top),
                            )
                        }
                        item(key = "roles", contentType = "action") {
                            ActionRow(
                                title = stringResource(R.string.account_roles_title),
                                subtitle = roles.summary(),
                                icon = R.drawable.ic_group_24,
                                onClick = open(ROLES_ROW, AccountRolesRoute),
                                modifier = focus.on(ROLES_ROW),
                            )
                        }
                        item(key = "lock", contentType = "action") {
                            UserLockRow(vm, onClick = open(LOCK_ROW, UserLockRoute), modifier = focus.on(LOCK_ROW))
                        }
                        item(key = "backup", contentType = "action") {
                            ActionRow(
                                title = stringResource(R.string.accounts_list_backup),
                                subtitle = stringResource(R.string.accounts_list_backup_sub),
                                icon = R.drawable.ic_settings_backup_restore_24,
                                onClick = open(BACKUP_ROW, BackupRoute),
                                modifier = focus.on(BACKUP_ROW),
                            )
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                TransferCard(actions, Modifier.padding(top = spec.top, end = 12.dp, bottom = spec.bottom))
            }
        }
        Busy(actions)
        if (transfer == null) BvTvHints(stringResource(R.string.accounts_list_tv_hint))
    }
    AccountDialogs(actions, inlineTransfer = true)
}

/** 右边的卡片：没选账号时说明怎么用 */
@Composable
private fun TransferCard(actions: AccountActions, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val code = actions.transfer
    Column(
        modifier
            .width(380.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(scheme.surfaceContainer)
            .verticalScroll(rememberScrollState())
            .focusGroup()
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(R.string.accounts_transfer_title),
            style = BvType.PanelTitle,
            color = scheme.onSurface,
        )
        if (code == null) {
            Icon(
                painterResource(R.drawable.ic_qr_code_24),
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(vertical = 12.dp)
                    .size(72.dp),
            )
            Text(
                stringResource(R.string.accounts_transfer_tv_idle),
                style = BvType.Body,
                color = scheme.onSurfaceVariant,
            )
        } else {
            Text(code.user.username, style = BvType.Label, color = scheme.onSurfaceVariant)
            TransferContent(
                code = code,
                onAgain = { actions.bringToPhone(code.user) },
                onClose = actions::closeTransfer,
            )
        }
    }
}

// ---------- 共用 ----------

/** @param focus 电视上记住焦点在哪个账号；触屏为 null */
@Composable
private fun AccountList(
    vm: UserSwitchViewModel,
    actions: AccountActions,
    contentPadding: PaddingValues,
    focus: TvListFocus?,
    entries: LazyListScope.() -> Unit,
) {
    val users = vm.userDbList
    if (vm.loading && users.isEmpty()) {
        FullPageLoading()
        return
    }
    TvColumnPivot {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .then(if (focus != null) Modifier.focusRestorer().focusGroup() else Modifier),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(if (focus != null) 8.dp else 2.dp),
        ) {
            if (users.isEmpty()) {
                item(key = "empty", contentType = "note") {
                    Text(
                        stringResource(R.string.accounts_list_empty),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                        style = BvType.Body,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            itemsIndexed(
                items = users,
                key = { index, user -> safeLazyKey(user.uid, index) },
                contentType = { _, _ -> "account" },
            ) { _, user ->
                AccountRow(user, actions, focus)
            }
            entries()
        }
    }
}

/** 触屏右边是「更多」按钮；电视长按确认键或按菜单键 */
@Composable
private fun AccountRow(user: UserDB, actions: AccountActions, focus: TvListFocus?) {
    val current = actions.isCurrent(user)
    Row(
        Modifier
            .widthIn(max = 720.dp)
            .fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BvListItem(
            title = user.username,
            modifier = Modifier
                .weight(1f)
                .then(
                    if (focus == null) Modifier else focus
                        .on(user.uid)
                        .onBvKey { key ->
                            val menu = key == BvKey.CenterLong || key == BvKey.Menu
                            if (menu) {
                                focus.opened(user.uid)
                                actions.openMenu(user)
                            }
                            menu
                        }
                ),
            subtitle = accountSubtitle(user, current),
            selected = current,
            onClick = {
                focus?.opened(user.uid)
                actions.click(user)
            },
            contentPadding = RowPadding,
            leading = { BvAvatar(url = user.avatar.ifBlank { null }, size = 44.dp, fallbackText = user.username) },
            trailing = { AccountMarks(user, current) },
            focusScale = 1.03f,
        )
        if (focus == null) {
            BvIconButton(
                icon = painterResource(R.drawable.ic_more_vert_24),
                contentDescription = stringResource(R.string.accounts_list_more),
                onClick = { actions.openMenu(user) },
            )
        }
    }
}

/** 会员、上锁、当前 */
@Composable
private fun AccountMarks(user: UserDB, current: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (user.vip > 0) {
            Mark(
                R.drawable.ic_workspace_premium_24,
                if (user.vip == 2) R.string.accounts_list_vip_year else R.string.accounts_list_vip,
            )
        }
        if (user.lock.isNotBlank()) Mark(R.drawable.ic_lock_24, R.string.accounts_list_locked)
        if (current) Mark(R.drawable.ic_check_24, R.string.accounts_list_main)
    }
}

@Composable
private fun Mark(icon: Int, description: Int) {
    Icon(
        painterResource(icon),
        contentDescription = stringResource(description),
        tint = LocalContentColor.current,
        modifier = Modifier.size(20.dp),
    )
}

@Composable
internal fun accountSubtitle(user: UserDB, current: Boolean): String = stringResource(
    when {
        user.expired -> R.string.accounts_list_expired
        current -> R.string.accounts_list_current
        else -> R.string.accounts_list_uid
    },
    user.uid,
)

@Composable
private fun AddAccountRow(onClick: () -> Unit, modifier: Modifier = Modifier) {
    ActionRow(
        title = stringResource(R.string.accounts_list_add),
        subtitle = stringResource(R.string.accounts_list_add_sub),
        icon = R.drawable.ic_person_add_24,
        onClick = onClick,
        modifier = modifier.widthIn(max = 720.dp),
    )
}

@Composable
private fun UserLockRow(vm: UserSwitchViewModel, onClick: () -> Unit, modifier: Modifier = Modifier) {
    ActionRow(
        title = stringResource(R.string.accounts_list_lock),
        subtitle = stringResource(
            if (vm.currentUser.lock.isNotBlank()) R.string.accounts_list_lock_on else R.string.accounts_list_lock_sub
        ),
        icon = R.drawable.ic_lock_24,
        onClick = onClick,
        modifier = modifier.widthIn(max = 720.dp),
    )
}

@Composable
internal fun GroupTitle(text: String) {
    SectionHeader(text, Modifier.padding(start = 8.dp, end = 8.dp, top = 14.dp, bottom = 4.dp))
}

@Composable
private fun Busy(actions: AccountActions) {
    if (actions.busy) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
    }
}
