package com.github.mytv.bv.ui.feature.space

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.puremode.FollowedUpRepository
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.component.BvSelectionMark
import com.github.mytv.bv.ui.designsystem.component.BvTextField
import com.github.mytv.bv.ui.designsystem.component.FullPageLoading
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.navigation.LocalWriteGate
import com.github.mytv.bv.ui.navigation.userMessage
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.repositories.FollowGroup
import dev.aaa1115910.biliapi.repositories.RelationRepository
import dev.aaa1115910.biliapi.repositories.UserRelation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/**
 * 「把某人放进」哪些关注分组。空间页、关注分组页、动态页共用，五种设备都用 `BvOverlay` 摆位置。
 *
 * - 自己读分组和当前关系，不用调用方传；没登录时显示登录提示。
 * - 可以多选，「特别关注」也在里面；一个都不选 = 放回默认分组。
 * - 还没关注的人，保存时会先关注，再放进分组；几步分别告诉用户结果。
 * - 保存后 [RelationRepository.changes] 会发出这个人的 mid，列表页据此刷新。
 *
 * @param name 显示在标题里的名字
 * @param onDismiss 取消、保存成功后都会调用
 */
@Composable
fun RelationSheet(mid: Long, name: String, onDismiss: () -> Unit) {
    val repository: RelationRepository = koinInject()
    val followedUps: FollowedUpRepository = koinInject()
    val gate = LocalWriteGate.current
    val messages = LocalBvMessages.current
    val context = LocalContext.current

    var attempt by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var relation by remember { mutableStateOf<UserRelation?>(null) }
    var groups by remember { mutableStateOf<List<FollowGroup>>(emptyList()) }
    var picked by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var account by remember { mutableStateOf<WriteAccount?>(null) }
    var creating by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(mid, attempt) {
        error = null
        if (!repository.isLoggedIn) {
            onDismiss()
            gate.withLogin { }
            return@LaunchedEffect
        }
        gate.withLogin { account = it }
        try {
            val (loadedGroups, loadedRelation) = withContext(Dispatchers.IO) {
                coroutineScope {
                    val first = async { repository.getGroups() }
                    val second = async { repository.getRelation(mid) }
                    first.await() to second.await()
                }
            }
            groups = loadedGroups.filterNot { it.isDefault }
            relation = loadedRelation
            picked = buildSet {
                addAll(loadedRelation.groupIds)
                if (loadedRelation.special) add(FollowGroup.SPECIAL_ID)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.userMessage()
        }
    }

    if (creating) {
        NewGroupSheet(
            onDismiss = { creating = false },
            onCreate = { groupName, onDone ->
                var created = 0L
                gate.run(
                    account = account,
                    onResult = { failure ->
                        if (failure == null) {
                            groups = groups + FollowGroup(created, groupName)
                            picked = picked + created
                        }
                        onDone(failure == null)
                    },
                ) { created = repository.createGroup(it, groupName) }
            },
        )
        return
    }

    val before = relation
    val save: () -> Unit = save@{
        if (before == null || saving) return@save
        saving = true
        val target = picked
        // 每一步的结果分开记，前面成功的不会因为后面失败就说成全部失败
        val failures = mutableListOf<String>()
        var followedNow = before.followed
        gate.run(
            account = account,
            showError = false,
            onResult = { failure ->
                saving = false
                if (followedNow != before.followed) followedUps.onFollowChanged(mid, followedNow)
                val text = when {
                    failure != null -> failure.userMessage()
                    failures.isNotEmpty() -> failures.joinToString("\n")
                    else -> context.getString(R.string.space_groups_saved)
                }
                messages.show(text, durationMs = if (failure != null || failures.isNotEmpty()) 5_000L else 3_000L)
                if (failure == null && failures.isEmpty()) onDismiss()
            },
        ) { current ->
            if (!before.followed) {
                repository.follow(current, mid)
                followedNow = true
            }
            suspend fun step(label: Int, block: suspend () -> Unit) {
                try {
                    block()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failures += context.getString(R.string.space_step_failed, context.getString(label), e.userMessage())
                }
            }

            val special = FollowGroup.SPECIAL_ID in target
            val ids = target - FollowGroup.SPECIAL_ID
            if (ids != before.groupIds) {
                step(R.string.space_set_groups) { repository.setGroups(current, listOf(mid), ids) }
            }
            if (special != before.special) {
                step(R.string.space_special) { repository.setSpecial(current, mid, special) }
            }
        }
    }

    BvOverlay(onDismiss = onDismiss, maxWidth = 460.dp) {
        BvOverlayHeader(
            title = stringResource(R.string.space_groups_title, name),
            subtitle = stringResource(
                if (before != null && !before.followed) R.string.space_groups_will_follow else R.string.space_groups_hint
            ),
        )
        when {
            error != null -> PageMessage(
                message = error.orEmpty(),
                modifier = Modifier
                    .weight(1f, fill = false)
                    .height(180.dp),
                onRetry = { attempt++ },
            )

            before == null -> FullPageLoading(
                Modifier
                    .weight(1f, fill = false)
                    .height(180.dp)
            )

            else -> Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                groups.forEach { group ->
                    val selected = group.id in picked
                    BvListItem(
                        title = group.name,
                        subtitle = stringResource(R.string.space_group_count, group.count),
                        icon = painterResource(if (group.isSpecial) R.drawable.ic_star_24 else R.drawable.ic_group_24),
                        onClick = { picked = if (selected) picked - group.id else picked + group.id },
                        trailing = { BvSelectionMark(selected = selected) },
                        focusScale = 1.03f,
                    )
                }
            }
        }
        if (error == null && before != null) {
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
                    enabled = !saving,
                )
                BvButton(
                    text = stringResource(R.string.common_save),
                    onClick = save,
                    modifier = Modifier.weight(1f),
                    enabled = !saving,
                )
            }
        }
    }
}

/** 新建分组。失败时输入的名字还在。[onCreate] 的第二个参数回报成功与否。 */
@Composable
private fun NewGroupSheet(onDismiss: () -> Unit, onCreate: (String, (Boolean) -> Unit) -> Unit) {
    var text by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    val valid = text.isNotBlank() && text.trim().length <= FollowGroup.MAX_NAME_LENGTH
    val submit: () -> Unit = {
        val name = text.trim()
        if (valid && !sending) {
            sending = true
            onCreate(name) { ok ->
                sending = false
                if (ok) onDismiss()
            }
        }
    }
    BvOverlay(onDismiss = onDismiss, maxWidth = 420.dp) {
        BvOverlayHeader(stringResource(R.string.space_group_new))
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
            text = stringResource(R.string.space_group_create),
            onClick = submit,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp),
            enabled = valid && !sending,
        )
    }
}
