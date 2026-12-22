package com.github.mytv.bv.ui.feature.space

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvActionMenu
import com.github.mytv.bv.ui.designsystem.component.BvAvatar
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvConfirmDialog
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.component.BvSearchField
import com.github.mytv.bv.ui.designsystem.component.BvSelectionMark
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.library.PageFooter
import com.github.mytv.bv.ui.feature.library.PagedBody
import com.github.mytv.bv.ui.navigation.LocalWriteGate
import com.github.mytv.bv.viewmodel.user.PagedList
import dev.aaa1115910.biliapi.entity.user.SpaceReportReason
import dev.aaa1115910.biliapi.entity.user.SpaceReportTarget
import dev.aaa1115910.biliapi.entity.user.SpaceSupporter
import dev.aaa1115910.biliapi.http.WriteAccount

/** 空间页的菜单、名单、确认框和举报。 */
@Composable
internal fun SpaceOverlays(state: SpaceState) {
    val vm = state.vm
    val name = vm.profile?.name.orEmpty()
    val close = { state.overlay = null }
    when (state.overlay) {
        null -> Unit
        SpaceOverlay.Menu -> SpaceMenu(state, close)
        SpaceOverlay.Search -> SpaceSearchOverlay(state, close)
        SpaceOverlay.Common -> PeopleOverlay(
            title = stringResource(R.string.space_common),
            list = vm.common,
            empty = stringResource(R.string.space_common_empty),
            onDismiss = close,
        ) { user ->
            PersonItem(user.name, user.avatar, user.verified.ifEmpty { user.sign }) {
                close()
                state.openSpace(user.mid)
            }
        }

        SpaceOverlay.Guards -> SupportersOverlay(
            state,
            title = stringResource(R.string.space_guards),
            list = vm.guards,
            empty = stringResource(R.string.space_guards_empty),
            onDismiss = close,
        ) { guard ->
            val rank = when (guard.guardLevel) {
                1 -> stringResource(R.string.space_guard_governor)
                2 -> stringResource(R.string.space_guard_admiral)
                3 -> stringResource(R.string.space_guard_captain)
                else -> ""
            }
            if (rank.isNotEmpty() && guard.days > 0) stringResource(R.string.space_guard_days, rank, guard.days) else rank
        }

        SpaceOverlay.Chargers -> SupportersOverlay(
            state,
            title = stringResource(R.string.space_chargers),
            list = vm.chargers,
            empty = stringResource(R.string.space_chargers_empty),
            onDismiss = close,
        ) { charger ->
            if (charger.days > 0) stringResource(R.string.space_charger_days, charger.days) else ""
        }

        SpaceOverlay.Report -> SpaceReportSheet(state, name, close)
        SpaceOverlay.Block -> BvConfirmDialog(
            title = stringResource(R.string.space_block_title, name),
            text = stringResource(R.string.space_block_text),
            confirmText = stringResource(R.string.space_block),
            onConfirm = { state.follow.setBlocked(vm.mid, true) },
            onDismiss = close,
        )

        SpaceOverlay.RemoveFan -> BvConfirmDialog(
            title = stringResource(R.string.space_remove_fan_title, name),
            text = stringResource(R.string.space_remove_fan_text),
            confirmText = stringResource(R.string.space_remove_fan),
            onConfirm = { state.follow.removeFan(vm.mid) },
            onDismiss = close,
        )
    }
}

@Composable
private fun SpaceMenu(state: SpaceState, onDismiss: () -> Unit) {
    val vm = state.vm
    val follow = state.follow
    val player = state.player
    val gate = LocalWriteGate.current
    val blocked = follow.of(vm.mid)?.blocked == true
    LaunchedEffect(vm.mid) { follow.ensure(vm.mid) }
    val actions = buildList {
        if (!vm.isSelf && gate.isLoggedIn) {
            add(BvAction(stringResource(R.string.space_common), R.drawable.ic_group_24) { state.overlay = SpaceOverlay.Common })
        }
        if (vm.roomId > 0L) {
            add(BvAction(stringResource(R.string.space_guards), R.drawable.ic_military_tech_24) { state.overlay = SpaceOverlay.Guards })
        }
        add(BvAction(stringResource(R.string.space_chargers), R.drawable.ic_favorite_24) { state.overlay = SpaceOverlay.Chargers })
        add(
            BvAction(
                stringResource(if (player.isTv) R.string.search_show_qr else R.string.search_copy_link),
                if (player.isTv) R.drawable.ic_qr_code_24 else R.drawable.ic_link_24,
            ) { player.share(state.link) }
        )
        add(
            BvAction(
                stringResource(R.string.search_copy_uid),
                R.drawable.ic_content_copy_24,
                description = vm.mid.toString(),
            ) { player.copy(vm.mid.toString()) }
        )
        if (!vm.isSelf) {
            add(
                BvAction(stringResource(R.string.space_report), R.drawable.ic_flag_24) {
                    gate.withLogin { state.overlay = SpaceOverlay.Report }
                }
            )
            add(
                BvAction(stringResource(R.string.space_remove_fan), R.drawable.ic_person_remove_24, danger = true) {
                    gate.withLogin { state.overlay = SpaceOverlay.RemoveFan }
                }
            )
            add(
                BvAction(
                    stringResource(if (blocked) R.string.space_unblock else R.string.space_block),
                    R.drawable.ic_block_24,
                    danger = !blocked,
                ) {
                    if (blocked) follow.setBlocked(vm.mid, false)
                    else gate.withLogin { state.overlay = SpaceOverlay.Block }
                }
            )
        }
    }
    BvActionMenu(actions = actions, onDismiss = onDismiss, title = vm.profile?.name)
}

/** 电视上搜 TA 的视频，触屏在顶栏里搜。 */
@Composable
private fun SpaceSearchOverlay(state: SpaceState, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(state.vm.keyword) }
    val search: (String) -> Unit = {
        state.search(it)
        onDismiss()
    }
    BvOverlay(onDismiss = onDismiss) {
        BvOverlayHeader(stringResource(R.string.space_search))
        BvSearchField(
            value = text,
            placeholder = stringResource(R.string.space_search),
            onValueChange = { text = it },
            onSearch = search,
            autoFocus = true,
            modifier = Modifier.fillMaxWidth(),
        )
        BvButton(
            text = stringResource(R.string.ds_search),
            onClick = { search(text) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp),
            enabled = text.isNotBlank(),
        )
    }
}

// ---------- 名单 ----------

@Composable
private fun <T : Any> PeopleOverlay(
    title: String,
    list: PagedList<T, Int>,
    empty: String,
    onDismiss: () -> Unit,
    row: @Composable (T) -> Unit,
) {
    LaunchedEffect(list) { list.ensure() }
    BvOverlay(onDismiss = onDismiss, maxWidth = 460.dp) {
        BvOverlayHeader(title)
        if (list.items.isEmpty()) {
            PagedBody(list, empty, Modifier.height(220.dp)) {}
        } else {
            LazyColumn(
                Modifier.weight(1f, fill = false),
                contentPadding = PaddingValues(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(list.items) { row(it) }
                item(key = "footer") { PageFooter(list) }
            }
        }
    }
}

/** 大航海、充电名单。[describe] 是名字下面那一行。 */
@Composable
private fun SupportersOverlay(
    state: SpaceState,
    title: String,
    list: PagedList<SpaceSupporter, Int>,
    empty: String,
    onDismiss: () -> Unit,
    describe: @Composable (SpaceSupporter) -> String,
) = PeopleOverlay(title, list, empty, onDismiss) { person ->
    PersonItem(person.name, person.avatar, describe(person), rank = person.rank) {
        onDismiss()
        state.openSpace(person.mid)
    }
}

@Composable
private fun PersonItem(name: String, avatar: String, description: String, rank: Int = 0, onClick: () -> Unit) {
    BvListItem(
        title = name,
        subtitle = description.ifEmpty { null },
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
        focusScale = 1.03f,
        leading = { BvAvatar(url = avatar.ifEmpty { null }, size = 40.dp, fallbackText = name) },
        trailing = if (rank > 0) {
            { Text(rank.toString(), style = BvType.Label) }
        } else null,
    )
}

// ---------- 举报 ----------

/** 选哪里有问题、什么原因。没交成功时选的还在。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpaceReportSheet(state: SpaceState, name: String, onDismiss: () -> Unit) {
    val gate = LocalWriteGate.current
    // 记住打开时的账号，中途换号就不提交
    var account by remember { mutableStateOf<WriteAccount?>(null) }
    LaunchedEffect(Unit) { gate.withLogin { account = it } }
    var targets by remember { mutableStateOf<Set<SpaceReportTarget>>(emptySet()) }
    var reason by remember { mutableStateOf<SpaceReportReason?>(null) }
    var sending by remember { mutableStateOf(false) }
    val done = stringResource(R.string.space_report_done)
    BvOverlay(onDismiss = onDismiss, maxWidth = 460.dp) {
        BvOverlayHeader(
            title = stringResource(R.string.space_report_title, name),
            subtitle = stringResource(R.string.space_report_hint),
        )
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            SpaceReportTarget.entries.forEach { target ->
                val selected = target in targets
                BvListItem(
                    title = stringResource(
                        when (target) {
                            SpaceReportTarget.Avatar -> R.string.space_report_avatar
                            SpaceReportTarget.Name -> R.string.space_report_name
                            SpaceReportTarget.Sign -> R.string.space_report_sign
                        }
                    ),
                    onClick = { targets = if (selected) targets - target else targets + target },
                    trailing = { BvSelectionMark(selected = selected) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    focusScale = 1.03f,
                )
            }
            Text(
                stringResource(R.string.space_report_reason),
                modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 8.dp),
                style = BvType.Label,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                Modifier
                    .padding(horizontal = 8.dp)
                    .focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SpaceReportReason.entries.forEach { option ->
                    BvChip(
                        text = stringResource(
                            when (option) {
                                SpaceReportReason.Vulgar -> R.string.space_report_vulgar
                                SpaceReportReason.FalseInfo -> R.string.space_report_false
                                SpaceReportReason.Illegal -> R.string.space_report_illegal
                                SpaceReportReason.Attack -> R.string.space_report_attack
                                SpaceReportReason.Gambling -> R.string.space_report_gambling
                                SpaceReportReason.Diversion -> R.string.space_report_diversion
                            }
                        ),
                        selected = reason == option,
                        onClick = { reason = option.takeUnless { it == reason } },
                    )
                }
            }
        }
        BvButton(
            text = stringResource(R.string.space_report_submit),
            onClick = {
                val picked = targets
                val why = reason
                sending = true
                gate.run(
                    account = account,
                    success = done,
                    onResult = { error ->
                        sending = false
                        if (error == null) onDismiss()
                    },
                ) { state.vm.report(it, picked, why) }
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp),
            enabled = targets.isNotEmpty() && !sending,
        )
    }
}
