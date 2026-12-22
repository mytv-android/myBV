package com.github.mytv.bv.ui.feature.accounts

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.entity.db.UserDB
import com.github.mytv.bv.repository.UserRepository
import com.github.mytv.bv.ui.designsystem.adaptive.BvPaneLayout
import com.github.mytv.bv.ui.designsystem.adaptive.BvTwoPane
import com.github.mytv.bv.ui.designsystem.adaptive.rememberBvPaneLayout
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvActionMenu
import com.github.mytv.bv.ui.designsystem.component.BvAvatar
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.library.ActionRow
import com.github.mytv.bv.ui.feature.library.NoticeCard
import com.github.mytv.bv.ui.feature.offline.PaneHeader
import com.github.mytv.bv.ui.feature.timeline.SubPageFrame
import com.github.mytv.bv.ui.feature.timeline.tryRequestFocus
import com.github.mytv.bv.ui.navigation.LoginRoute
import com.github.mytv.bv.util.RoleTarget
import com.github.mytv.bv.viewmodel.account.AccountRolesState
import com.github.mytv.bv.viewmodel.account.AccountRolesViewModel
import dev.aaa1115910.biliapi.repositories.AccountRole
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

/**
 * 分开用：记录观看、首页推荐、播放视频各用哪个账号。
 *
 * 手机、电视：点一项弹出可选的账号；平板、折叠屏、双面屏：左边三项，右边直接选。
 */
@Composable
fun AccountRolesScreen(nav: NavController) {
    val roles = rememberRoleActions()
    val login = { nav.navigate(LoginRoute) }
    when (val layout = rememberBvPaneLayout(tabletFirst = 440.dp)) {
        is BvPaneLayout.Split -> {
            var shown by rememberSaveable { mutableStateOf(AccountRole.Record) }
            BvTwoPane(
                layout,
                Modifier.background(MaterialTheme.colorScheme.surface),
                first = {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                    ) {
                        PaneHeader(stringResource(R.string.account_roles_title), onBack = { nav.popBackStack() })
                        RoleList(roles, login, selected = shown, onRole = { shown = it }, Modifier.weight(1f))
                    }
                },
                second = {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .then(if (layout.vertical) Modifier.statusBarsPadding() else Modifier)
                            .verticalScroll(rememberScrollState())
                            .navigationBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) { RoleChoiceList(shown, roles) }
                },
            )
        }

        else -> {
            val first = remember { FocusRequester() }
            SubPageFrame(stringResource(R.string.account_roles_title), onBack = { nav.popBackStack() }) { spec ->
                RoleList(
                    roles = roles,
                    onLogin = login,
                    selected = null,
                    onRole = roles::pick,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = if (spec.tv) 28.dp else 0.dp),
                    first = first,
                )
                if (spec.tv) {
                    LaunchedEffect(Unit) {
                        withFrameNanos { }
                        withFrameNanos { }
                        first.tryRequestFocus()
                    }
                }
            }
        }
    }
    RoleDialogs(roles)
}

@Composable
private fun RoleList(
    roles: RoleActions,
    onLogin: () -> Unit,
    selected: AccountRole?,
    onRole: (AccountRole) -> Unit,
    modifier: Modifier = Modifier,
    first: FocusRequester? = null,
) {
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .focusGroup()
            // 滚动容器会裁剪焦点框
            .padding(horizontal = 12.dp, vertical = 12.dp)
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AccountRole.entries.forEachIndexed { index, role ->
            RoleRow(
                role = role,
                roles = roles,
                onClick = { onRole(role) },
                selected = role == selected,
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .then(if (index == 0 && first != null) Modifier.focusRequester(first) else Modifier),
            )
        }
        RolesNote()
        if (roles.state?.accounts?.isEmpty() == true) {
            Spacer(Modifier.height(8.dp))
            NoticeCard(
                icon = R.drawable.ic_group_24,
                title = stringResource(R.string.account_roles_login_title),
                text = stringResource(R.string.account_roles_login_text),
                action = stringResource(R.string.account_roles_login),
                onAction = onLogin,
                modifier = Modifier.widthIn(max = 720.dp),
            )
        }
    }
}

// ---------- 和账号页共用 ----------

/** 选账号的过程：弹出可选项，上了锁的先验证密码 */
@Stable
internal class RoleActions(
    private val vm: AccountRolesViewModel,
    private val userRepository: UserRepository,
    private val context: Context,
    current: State<AccountRolesState?>,
) {
    /** null 表示还没读出来 */
    val state: AccountRolesState? by current

    var picking by mutableStateOf<AccountRole?>(null)
    var unlocking by mutableStateOf<AccountStep.Unlock?>(null)

    fun pick(role: AccountRole) {
        if (state != null) picking = role
    }

    fun choose(role: AccountRole, choice: RoleChoice) {
        val user = choice.user
        when {
            !choice.enabled || choice.target == targetOf(role) -> Unit
            // 当前账号打开应用时已经验证过了
            user != null && user.lock.isNotBlank() && user.uid != userRepository.uid ->
                unlocking = AccountStep.Unlock(
                    lock = user.lock,
                    title = context.getString(R.string.accounts_list_unlock_title, user.username),
                    then = { vm.assign(role, choice.target) },
                )

            else -> vm.assign(role, choice.target)
        }
    }

    fun targetOf(role: AccountRole): RoleTarget = state?.targets?.get(role) ?: RoleTarget.Follow

    /** 无痕模式开着时，推荐不管怎么设置都用游客 */
    fun forcedGuest(role: AccountRole): Boolean = role == AccountRole.Recommend && state?.incognito == true

    fun nameOf(role: AccountRole): String? {
        val now = state ?: return null
        return when (val target = targetOf(role)) {
            RoleTarget.Follow -> context.getString(R.string.account_roles_follow)
            RoleTarget.Guest -> context.getString(R.string.account_roles_guest)
            is RoleTarget.Account -> now.accounts.find { it.uid == target.uid }?.username
                ?: context.getString(R.string.account_roles_removed)
        }
    }

    /** 一行说完三项设置，都跟随主账号时说明现状 */
    fun summary(): String {
        if (state == null) return context.getString(R.string.account_roles_sub)
        return AccountRole.entries
            .filter { targetOf(it) != RoleTarget.Follow }
            .joinToString(context.getString(R.string.account_roles_summary_separator)) {
                context.getString(R.string.account_roles_summary_one, context.getString(it.title), nameOf(it).orEmpty())
            }
            .ifEmpty { context.getString(R.string.account_roles_summary_follow) }
    }

    fun choices(role: AccountRole): List<RoleChoice> = buildList {
        add(
            RoleChoice(
                target = RoleTarget.Follow,
                title = context.getString(R.string.account_roles_follow),
                text = context.getString(R.string.account_roles_follow_sub),
            )
        )
        add(
            RoleChoice(
                target = RoleTarget.Guest,
                title = context.getString(R.string.account_roles_guest),
                text = context.getString(role.guestText),
            )
        )
        state?.accounts.orEmpty().forEach { user ->
            add(
                RoleChoice(
                    target = RoleTarget.Account(user.uid),
                    title = user.username,
                    text = context.getString(
                        if (user.expired) R.string.accounts_list_expired else R.string.account_roles_account_sub
                    ),
                    user = user,
                    enabled = !user.expired,
                )
            )
        }
    }
}

/** @param user 游客和跟随主账号时为 null */
internal class RoleChoice(
    val target: RoleTarget,
    val title: String,
    val text: String,
    val user: UserDB? = null,
    val enabled: Boolean = true,
)

@Composable
internal fun rememberRoleActions(): RoleActions {
    val vm: AccountRolesViewModel = koinViewModel()
    val userRepository: UserRepository = koinInject()
    val context = LocalContext.current
    val state = vm.state.collectAsStateWithLifecycle()
    return remember(vm, context, state) { RoleActions(vm, userRepository, context, state) }
}

private val AccountRole.title: Int
    get() = when (this) {
        AccountRole.Record -> R.string.account_roles_record
        AccountRole.Recommend -> R.string.account_roles_recommend
        AccountRole.Play -> R.string.account_roles_play
    }

private val AccountRole.text: Int
    get() = when (this) {
        AccountRole.Record -> R.string.account_roles_record_sub
        AccountRole.Recommend -> R.string.account_roles_recommend_sub
        AccountRole.Play -> R.string.account_roles_play_sub
    }

private val AccountRole.guestText: Int
    get() = when (this) {
        AccountRole.Record -> R.string.account_roles_guest_record
        AccountRole.Recommend -> R.string.account_roles_guest_recommend
        AccountRole.Play -> R.string.account_roles_guest_play
    }

private val AccountRole.icon: Int
    get() = when (this) {
        AccountRole.Record -> R.drawable.ic_history_24
        AccountRole.Recommend -> R.drawable.ic_home_24
        AccountRole.Play -> R.drawable.ic_play_arrow_24
    }

@Composable
internal fun RoleRow(
    role: AccountRole,
    roles: RoleActions,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
) {
    val forced = roles.forcedGuest(role)
    ActionRow(
        title = stringResource(role.title),
        subtitle = stringResource(if (forced) R.string.account_roles_recommend_incognito else role.text),
        icon = role.icon,
        trailing = if (forced) stringResource(R.string.account_roles_guest) else roles.nameOf(role),
        selected = selected,
        onClick = onClick,
        modifier = modifier,
    )
}

@Composable
internal fun RolesNote() {
    Text(
        stringResource(R.string.account_roles_note),
        style = BvType.Label,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
    )
}

/** 右栏里直接选 */
@Composable
private fun RoleChoiceList(role: AccountRole, roles: RoleActions) {
    GroupTitle(stringResource(role.title))
    val target = roles.targetOf(role)
    roles.choices(role).forEach { choice ->
        val chosen = choice.target == target
        val user = choice.user
        BvListItem(
            title = choice.title,
            subtitle = choice.text,
            icon = if (user == null) painterResource(choice.icon) else null,
            leading = if (user == null) null else {
                { BvAvatar(url = user.avatar.ifBlank { null }, size = 40.dp, fallbackText = user.username) }
            },
            selected = chosen,
            onClick = { roles.choose(role, choice) },
            contentPadding = RowPadding,
            trailing = {
                if (chosen) {
                    Icon(
                        painterResource(R.drawable.ic_check_24),
                        contentDescription = stringResource(R.string.common_selected),
                        modifier = Modifier.size(20.dp),
                    )
                }
            },
            focusScale = 1.03f,
        )
    }
}

private val RoleChoice.icon: Int
    get() = when {
        user?.lock?.isNotBlank() == true -> R.drawable.ic_lock_24
        target == RoleTarget.Guest -> R.drawable.ic_no_accounts_24
        else -> R.drawable.ic_person_24
    }

@Composable
internal fun RoleDialogs(roles: RoleActions) {
    val role = roles.picking
    if (role != null) {
        BvActionMenu(
            title = stringResource(role.title),
            subtitle = stringResource(role.text),
            onDismiss = { roles.picking = null },
            actions = roles.choices(role).map { choice ->
                BvAction(
                    label = choice.title,
                    icon = choice.icon,
                    description = choice.text,
                    enabled = choice.enabled,
                    checked = choice.target == roles.targetOf(role),
                ) { roles.choose(role, choice) }
            },
        )
    }
    roles.unlocking?.let { step ->
        AccountUnlockDialog(
            lock = step.lock,
            title = step.title,
            onDismiss = { roles.unlocking = null },
            onUnlocked = {
                roles.unlocking = null
                step.then()
            },
        )
    }
}
