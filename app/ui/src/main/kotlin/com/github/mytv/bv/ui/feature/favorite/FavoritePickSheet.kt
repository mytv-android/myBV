package com.github.mytv.bv.ui.feature.favorite

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.component.FullPageLoading
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.navigation.LocalWriteGate
import com.github.mytv.bv.ui.navigation.userMessage
import com.github.mytv.bv.viewmodel.user.FavoritePickViewModel
import org.koin.androidx.compose.koinViewModel

/**
 * 「收藏到」：勾选几个收藏夹，点底部按钮一起提交；没提交成功时勾选都留着。
 * 视频详情、刷刷、收藏页共用。
 *
 * @param onChanged 提交成功后调用，参数是视频还在不在任何一个收藏夹里
 */
@Composable
fun FavoritePickSheet(
    aid: Long,
    onDismiss: () -> Unit,
    onChanged: (favorited: Boolean) -> Unit,
) {
    val gate = LocalWriteGate.current
    if (!gate.isLoggedIn) {
        LaunchedEffect(Unit) {
            gate.withLogin { }
            onDismiss()
        }
        return
    }
    val vm: FavoritePickViewModel = koinViewModel(key = "fav_pick_$aid")
    val messages = LocalBvMessages.current
    val context = LocalContext.current
    var submitting by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    LaunchedEffect(aid) { vm.load(aid) }

    val submit: () -> Unit = {
        gate.withLogin { account ->
            submitting = true
            val count = vm.picked.size
            var favorited = false
            gate.run(
                account = account,
                onResult = { error ->
                    submitting = false
                    if (error == null) {
                        messages.show(
                            if (count == 0) context.getString(R.string.favorite2_pick_removed)
                            else context.getString(R.string.favorite2_pick_done, count)
                        )
                        onChanged(favorited)
                        onDismiss()
                    }
                },
            ) { favorited = vm.submit(it) }
        }
    }

    BvOverlay(onDismiss = onDismiss) {
        BvOverlayHeader(
            stringResource(R.string.favorite2_pick_title),
            trailing = {
                BvButton(
                    text = stringResource(R.string.favorite2_new),
                    icon = painterResource(R.drawable.ic_add_24),
                    onClick = { creating = true },
                    style = BvButtonStyle.Tonal,
                    height = 36.dp,
                    horizontalPadding = 14.dp,
                    enabled = !submitting,
                )
            },
        )
        val error = vm.error
        when {
            vm.loading -> Box(Modifier.fillMaxWidth().height(200.dp)) { FullPageLoading() }
            error != null -> Box(Modifier.fillMaxWidth().height(200.dp)) {
                PageMessage(error.userMessage(), onRetry = vm::retry)
            }

            else -> {
                LazyColumn(
                    Modifier.weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(vm.folders, key = { it.id }) { folder ->
                        FolderChoiceRow(
                            folder = folder,
                            meta = context.folderMeta(folder),
                            enabled = !submitting && vm.canToggle(folder),
                            picked = folder.id in vm.picked,
                            onClick = { vm.toggle(folder) },
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                BvButton(
                    text = when {
                        submitting -> stringResource(R.string.favorite2_saving)
                        vm.picked.isEmpty() && vm.changed -> stringResource(R.string.favorite2_unfavorite)
                        vm.picked.isEmpty() -> stringResource(R.string.favorite2_pick_none)
                        else -> stringResource(R.string.favorite2_pick_submit, vm.picked.size)
                    },
                    onClick = submit,
                    enabled = vm.changed && !submitting,
                    large = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    if (creating) {
        FolderEditSheet(
            folder = null,
            onDismiss = { creating = false },
            save = { account, _, draft -> vm.create(account, draft.title, draft.intro, draft.isPrivate) },
        )
    }
}
