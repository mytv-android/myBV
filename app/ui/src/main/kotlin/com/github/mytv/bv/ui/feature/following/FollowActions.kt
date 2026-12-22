package com.github.mytv.bv.ui.feature.following

import android.content.Context
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvActionMenu
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvConfirmDialog
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.BvMessages
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.component.BvSelectionMark
import com.github.mytv.bv.ui.designsystem.component.BvSelectionState
import com.github.mytv.bv.ui.designsystem.component.BvTextField
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.designsystem.component.rememberBvSelection
import com.github.mytv.bv.ui.feature.library.ReorderSheet
import com.github.mytv.bv.ui.feature.space.FollowStates
import com.github.mytv.bv.ui.feature.space.RelationMenu
import com.github.mytv.bv.ui.feature.space.rememberFollowStates
import com.github.mytv.bv.ui.navigation.BlacklistRoute
import com.github.mytv.bv.ui.navigation.LocalWriteGate
import com.github.mytv.bv.ui.navigation.SpaceRoute
import com.github.mytv.bv.ui.navigation.WriteGate
import com.github.mytv.bv.ui.navigation.userMessage
import com.github.mytv.bv.viewmodel.following.FollowGroupsViewModel
import com.github.mytv.bv.viewmodel.user.BatchResult
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.repositories.FollowGroup
import dev.aaa1115910.biliapi.repositories.RelationUser

/** 「关注的人」打开着哪个弹层。带账号的那几个，记的是打开时的账号。 */
internal sealed interface FollowSheet {
    class Person(val user: RelationUser) : FollowSheet
    class Relation(val user: RelationUser) : FollowSheet
    data object Manage : FollowSheet
    class Group(val group: FollowGroup) : FollowSheet
    class Create(val account: WriteAccount) : FollowSheet
    class Rename(val account: WriteAccount, val group: FollowGroup) : FollowSheet
    class Delete(val account: WriteAccount, val group: FollowGroup) : FollowSheet
    class Sort(val account: WriteAccount, val groups: List<FollowGroup>) : FollowSheet
    class Move(val account: WriteAccount, val mids: List<Long>) : FollowSheet
    class Unfollow(val account: WriteAccount, val mids: List<Long>) : FollowSheet
}

/** 「关注的人」页面上的操作，手机、分栏和电视共用。 */
@Stable
internal class FollowActions(
    val vm: FollowGroupsViewModel,
    val nav: NavController,
    val states: FollowStates,
    val selection: BvSelectionState<Long>,
    private val gate: WriteGate,
    private val messages: BvMessages,
    private val context: Context,
) {
    var sheet by mutableStateOf<FollowSheet?>(null)

    /** 批量操作还没做完 */
    var working by mutableStateOf(false)
        private set

    /** 自己建的分组 */
    val ownGroups: List<FollowGroup> get() = vm.groups.filter { it.isEditable }

    /** 正在看的分组，看全部时为 null */
    val currentGroup: FollowGroup? get() = vm.groupId?.let { id -> vm.groups.firstOrNull { it.id == id } }

    fun openSpace(mid: Long) = nav.navigate(SpaceRoute(mid))

    fun openBlacklist() = nav.navigate(BlacklistRoute)

    fun openRelation(user: RelationUser) {
        states.ensure(user.mid)
        sheet = FollowSheet.Relation(user)
    }

    /** 要写的操作：记下现在的账号再打开弹层 */
    fun ask(sheet: (WriteAccount) -> FollowSheet) = gate.withLogin { this.sheet = sheet(it) }

    fun createGroup(account: WriteAccount, name: String, onDone: (Long?) -> Unit) {
        var created = 0L
        gate.run(
            account = account,
            success = context.getString(R.string.following2_created, name),
            onResult = { error ->
                if (error == null) vm.loadGroups()
                onDone(created.takeIf { error == null })
            },
        ) { created = vm.createGroup(it, name) }
    }

    fun renameGroup(account: WriteAccount, group: FollowGroup, name: String, onDone: (Boolean) -> Unit) = gate.run(
        account = account,
        success = context.getString(R.string.following2_renamed),
        onResult = { error ->
            if (error == null) vm.loadGroups()
            onDone(error == null)
        },
    ) { vm.renameGroup(it, group.id, name) }

    fun deleteGroup(account: WriteAccount, group: FollowGroup) = gate.run(
        account = account,
        success = context.getString(R.string.following2_deleted, group.name),
        onResult = { error -> if (error == null) vm.onGroupDeleted(group.id) },
    ) { vm.deleteGroup(it, group.id) }

    fun sortGroups(account: WriteAccount, groups: List<FollowGroup>) = gate.run(
        account = account,
        success = context.getString(R.string.following2_sorted),
        onResult = { error -> if (error == null) vm.loadGroups() },
    ) { vm.sortGroups(it, groups.map(FollowGroup::id)) }

    fun move(account: WriteAccount, mids: List<Long>, target: Set<Long>) = batch(
        account,
        done = R.string.following2_moved,
        failed = R.string.following2_move_failed,
        partial = R.string.following2_move_partial,
    ) { vm.moveAll(it, mids, target) }

    fun unfollow(account: WriteAccount, mids: List<Long>) = batch(
        account,
        done = R.string.following2_unfollowed,
        failed = R.string.following2_unfollow_failed,
        partial = R.string.following2_unfollow_partial,
    ) { vm.unfollowAll(it, mids) }

    /** 成功和失败的人数分开告诉用户 */
    private fun batch(
        account: WriteAccount,
        done: Int,
        failed: Int,
        partial: Int,
        request: suspend (WriteAccount) -> BatchResult,
    ) {
        if (working) return
        gate.withLogin {
            working = true
            var result: BatchResult? = null
            gate.run(
                account = account,
                onResult = {
                    working = false
                    selection.exit()
                    vm.afterBatch()
                    result?.let { messages.show(it.text(done, failed, partial), durationMs = if (it.failed == 0) 3_000L else 5_000L) }
                },
            ) { result = request(it) }
        }
    }

    private fun BatchResult.text(done: Int, failed: Int, partial: Int): String {
        val reason = error?.userMessage().orEmpty()
        return when {
            this.failed == 0 -> context.getString(done, this.done)
            this.done == 0 -> context.getString(failed, reason)
            else -> context.getString(partial, this.done, this.failed, reason)
        }
    }
}

@Composable
internal fun rememberFollowActions(vm: FollowGroupsViewModel, nav: NavController): FollowActions {
    val states = rememberFollowStates()
    val selection = rememberBvSelection<Long>()
    val gate = LocalWriteGate.current
    val messages = LocalBvMessages.current
    val context = LocalContext.current
    return remember(vm, nav, states, selection, gate, messages, context) {
        FollowActions(vm, nav, states, selection, gate, messages, context)
    }
}

/** 分组在界面上叫什么：服务器的「默认分组」写成「未分组」 */
@Composable
internal fun FollowGroup.label(): String = when {
    isSpecial -> stringResource(R.string.space_special)
    isDefault -> stringResource(R.string.following2_ungrouped)
    else -> name
}

@Composable
internal fun followSelectionActions(actions: FollowActions): List<BvAction> {
    val ready = actions.selection.count > 0 && !actions.working
    return listOf(
        BvAction(
            stringResource(R.string.following2_move),
            icon = R.drawable.ic_move_item_24,
            enabled = ready,
        ) {
            val mids = actions.selection.keys.toList()
            actions.ask { FollowSheet.Move(it, mids) }
        },
        BvAction(
            stringResource(R.string.space_unfollow),
            icon = R.drawable.ic_person_remove_24,
            danger = true,
            enabled = ready,
        ) {
            val mids = actions.selection.keys.toList()
            actions.ask { FollowSheet.Unfollow(it, mids) }
        },
    )
}

// ---------- 弹层 ----------

@Composable
internal fun FollowSheets(actions: FollowActions) {
    val close: () -> Unit = { actions.sheet = null }
    when (val sheet = actions.sheet) {
        null -> Unit
        is FollowSheet.Person -> PersonMenu(sheet.user, actions, close)
        is FollowSheet.Relation -> RelationMenu(sheet.user.mid, sheet.user.name, actions.states, close)
        FollowSheet.Manage -> ManageMenu(actions, close)
        is FollowSheet.Group -> BvActionMenu(
            title = sheet.group.name,
            subtitle = stringResource(R.string.space_group_count, sheet.group.count),
            actions = groupActions(sheet.group, actions),
            onDismiss = close,
        )

        is FollowSheet.Create -> GroupNameSheet(
            title = stringResource(R.string.space_group_new),
            confirm = stringResource(R.string.space_group_create),
            onDismiss = close,
        ) { name, onDone -> actions.createGroup(sheet.account, name) { onDone(it != null) } }

        is FollowSheet.Rename -> GroupNameSheet(
            title = stringResource(R.string.following2_rename),
            confirm = stringResource(R.string.common_save),
            initial = sheet.group.name,
            onDismiss = close,
        ) { name, onDone -> actions.renameGroup(sheet.account, sheet.group, name, onDone) }

        is FollowSheet.Delete -> BvConfirmDialog(
            title = stringResource(R.string.following2_delete_title, sheet.group.name),
            text = stringResource(R.string.following2_delete_text, sheet.group.count),
            confirmText = stringResource(R.string.following2_delete),
            onConfirm = { actions.deleteGroup(sheet.account, sheet.group) },
            onDismiss = close,
        )

        is FollowSheet.Sort -> ReorderSheet(
            title = stringResource(R.string.following2_sort_groups),
            items = sheet.groups,
            keyOf = { it.id },
            labelOf = { it.name },
            onSave = { actions.sortGroups(sheet.account, it) },
            onDismiss = close,
        )

        is FollowSheet.Move -> MoveSheet(sheet, actions, close)
        is FollowSheet.Unfollow -> BvConfirmDialog(
            title = stringResource(R.string.following2_unfollow_title, sheet.mids.size),
            text = stringResource(R.string.following2_unfollow_text),
            confirmText = stringResource(R.string.space_unfollow),
            onConfirm = { actions.unfollow(sheet.account, sheet.mids) },
            onDismiss = close,
        )
    }
}

@Composable
private fun PersonMenu(user: RelationUser, actions: FollowActions, onDismiss: () -> Unit) = BvActionMenu(
    title = user.name,
    onDismiss = onDismiss,
    actions = listOf(
        BvAction(stringResource(R.string.following2_open_space), icon = R.drawable.ic_person_outlined_24) {
            actions.openSpace(user.mid)
        },
        BvAction(
            stringResource(R.string.following2_relation),
            icon = R.drawable.ic_group_24,
            description = stringResource(R.string.following2_relation_desc),
        ) { actions.openRelation(user) },
        BvAction(stringResource(R.string.common_multi_select), icon = R.drawable.ic_select_all_24) {
            actions.selection.enter(user.mid)
        },
    ),
)

@Composable
private fun groupActions(group: FollowGroup, actions: FollowActions): List<BvAction> = listOf(
    BvAction(stringResource(R.string.following2_rename), icon = R.drawable.ic_edit_24) {
        actions.ask { FollowSheet.Rename(it, group) }
    },
    BvAction(stringResource(R.string.following2_delete), icon = R.drawable.ic_delete_24, danger = true) {
        actions.ask { FollowSheet.Delete(it, group) }
    },
)

@Composable
private fun ManageMenu(actions: FollowActions, onDismiss: () -> Unit) {
    val own = actions.ownGroups
    BvActionMenu(
        title = stringResource(R.string.following2_title),
        onDismiss = onDismiss,
        actions = buildList {
            add(
                BvAction(stringResource(R.string.common_multi_select), icon = R.drawable.ic_select_all_24) {
                    actions.selection.enter()
                }
            )
            add(
                BvAction(stringResource(R.string.space_group_new), icon = R.drawable.ic_add_24) {
                    actions.ask { FollowSheet.Create(it) }
                }
            )
            if (own.size > 1) add(
                BvAction(stringResource(R.string.following2_sort_groups), icon = R.drawable.ic_sort_24) {
                    actions.ask { FollowSheet.Sort(it, own) }
                }
            )
            add(
                BvAction(
                    stringResource(R.string.following2_blacklist),
                    icon = R.drawable.ic_block_24,
                    onClick = actions::openBlacklist,
                )
            )
            actions.currentGroup?.takeIf { it.isEditable }?.let { addAll(groupActions(it, actions)) }
        },
    )
}

/** 新建或改名。失败时输入的名字还在。[onSubmit] 的第二个参数回报成功与否。 */
@Composable
private fun GroupNameSheet(
    title: String,
    confirm: String,
    onDismiss: () -> Unit,
    initial: String = "",
    onSubmit: (String, (Boolean) -> Unit) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    var sending by remember { mutableStateOf(false) }
    val name = text.trim()
    val valid = name.isNotEmpty() && name.length <= FollowGroup.MAX_NAME_LENGTH && name != initial
    val submit: () -> Unit = {
        if (valid && !sending) {
            sending = true
            onSubmit(name) { ok ->
                sending = false
                if (ok) onDismiss()
            }
        }
    }
    BvOverlay(onDismiss = onDismiss, maxWidth = 420.dp) {
        BvOverlayHeader(title)
        BvTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth(),
            label = stringResource(R.string.space_group_name),
            maxLength = FollowGroup.MAX_NAME_LENGTH,
            imeAction = ImeAction.Done,
            onImeAction = submit,
        )
        BvButton(
            text = confirm,
            onClick = submit,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp),
            enabled = valid && !sending,
        )
    }
}

/** 选了几个人之后放进哪些分组 */
@Composable
private fun MoveSheet(sheet: FollowSheet.Move, actions: FollowActions, onDismiss: () -> Unit) {
    var picked by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var creating by remember { mutableStateOf(false) }
    if (creating) {
        GroupNameSheet(
            title = stringResource(R.string.space_group_new),
            confirm = stringResource(R.string.space_group_create),
            onDismiss = { creating = false },
        ) { name, onDone ->
            actions.createGroup(sheet.account, name) { id ->
                if (id != null) picked = picked + id
                onDone(id != null)
            }
        }
        return
    }
    BvOverlay(onDismiss = onDismiss, maxWidth = 460.dp) {
        BvOverlayHeader(
            title = stringResource(R.string.following2_move_title, sheet.mids.size),
            subtitle = stringResource(R.string.following2_move_hint),
        )
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            actions.ownGroups.forEach { group ->
                val selected = group.id in picked
                BvListItem(
                    title = group.name,
                    subtitle = stringResource(R.string.space_group_count, group.count),
                    icon = painterResource(R.drawable.ic_group_24),
                    onClick = { picked = if (selected) picked - group.id else picked + group.id },
                    trailing = { BvSelectionMark(selected = selected) },
                    focusScale = 1.03f,
                )
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BvButton(
                text = stringResource(R.string.space_group_new),
                onClick = { creating = true },
                style = BvButtonStyle.Tonal,
            )
            BvButton(
                text = stringResource(
                    if (picked.isEmpty()) R.string.following2_move_out else R.string.following2_move_confirm
                ),
                onClick = {
                    onDismiss()
                    actions.move(sheet.account, sheet.mids, picked)
                },
                modifier = Modifier.weight(1f),
                enabled = !actions.working,
            )
        }
    }
}
