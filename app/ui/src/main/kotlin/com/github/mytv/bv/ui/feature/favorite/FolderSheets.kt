package com.github.mytv.bv.ui.feature.favorite

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.component.BvSwitch
import com.github.mytv.bv.ui.designsystem.component.BvTextField
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.navigation.LocalWriteGate
import com.github.mytv.bv.ui.navigation.userMessage
import com.github.mytv.bv.viewmodel.user.FavoriteChangedException
import dev.aaa1115910.biliapi.entity.favorite.FavFolder
import dev.aaa1115910.biliapi.http.WriteAccount

/** 「86 个 · 公开」；满了写「1000 个 · 已满」 */
internal fun Context.folderMeta(folder: FavFolder): String {
    val state = when {
        folder.isFull -> R.string.favorite2_full
        folder.isPrivate -> R.string.favorite2_private
        else -> R.string.favorite2_public
    }
    return getString(R.string.favorite2_folder_meta, folder.count, getString(state))
}

/** 收藏夹编辑框里填好的内容 */
internal class FolderDraft(val title: String, val intro: String, val isPrivate: Boolean)

/**
 * 新建或修改收藏夹。没保存成功时内容都留着，并写明原因。
 *
 * @param folder 为空表示新建；默认收藏夹不能改名
 * @param save 第二个参数是打开时（或上次核对时）的样子，用来判断别处有没有改过
 */
@Composable
internal fun FolderEditSheet(
    folder: FavFolder?,
    onDismiss: () -> Unit,
    save: suspend (WriteAccount, FavFolder?, FolderDraft) -> Unit,
) {
    val gate = LocalWriteGate.current
    val context = LocalContext.current
    var before by remember { mutableStateOf(folder) }
    var title by rememberSaveable { mutableStateOf(folder?.title.orEmpty()) }
    var intro by rememberSaveable { mutableStateOf(folder?.intro.orEmpty()) }
    var isPrivate by rememberSaveable { mutableStateOf(folder?.isPrivate ?: false) }
    var saving by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }

    val name = title.trim()
    val note = intro.trim()
    val old = before
    val changed = old == null || name != old.title || note != old.intro || isPrivate != old.isPrivate
    val valid = name.isNotEmpty() && name.length <= FavFolder.MAX_TITLE && note.length <= FavFolder.MAX_INTRO

    val submit: () -> Unit = {
        gate.withLogin { account ->
            saving = true
            problem = null
            gate.run(
                account = account,
                showError = false,
                onResult = { error ->
                    saving = false
                    val online = (error as? FavoriteChangedException)?.online
                    when {
                        error == null -> onDismiss()
                        online != null -> {
                            before = online
                            problem = context.getString(
                                R.string.favorite2_changed_online,
                                online.title,
                                context.getString(if (online.isPrivate) R.string.favorite2_private else R.string.favorite2_public),
                            )
                        }

                        else -> problem = error.userMessage()
                    }
                },
            ) { save(it, old, FolderDraft(name, note, isPrivate)) }
        }
    }

    BvOverlay(onDismiss = onDismiss, dismissOnOutside = false) {
        BvOverlayHeader(stringResource(if (folder == null) R.string.favorite2_new else R.string.favorite2_edit))
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            BvTextField(
                value = title,
                onValueChange = { title = it },
                label = stringResource(R.string.favorite2_name),
                maxLength = FavFolder.MAX_TITLE,
                enabled = folder?.isDefault != true,
            )
            BvTextField(
                value = intro,
                onValueChange = { intro = it },
                label = stringResource(R.string.favorite2_intro),
                singleLine = false,
                minLines = 2,
                maxLines = 5,
                maxLength = FavFolder.MAX_INTRO,
            )
            BvListItem(
                title = stringResource(R.string.favorite2_public_switch),
                subtitle = stringResource(if (isPrivate) R.string.favorite2_private else R.string.favorite2_public_hint),
                onClick = { isPrivate = !isPrivate },
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                trailing = { BvSwitch(checked = !isPrivate, onCheckedChange = null) },
                focusScale = 1.03f,
            )
            problem?.let { Text(it, style = BvType.Small, color = MaterialTheme.colorScheme.error) }
        }
        Spacer(Modifier.height(16.dp))
        BvButton(
            text = stringResource(
                when {
                    saving -> R.string.favorite2_saving
                    folder == null -> R.string.favorite2_create
                    else -> R.string.common_save
                }
            ),
            onClick = submit,
            enabled = valid && changed && !saving,
            large = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * 选要复制到、移动到哪个收藏夹。放不下的变灰。
 *
 * @param count 要放进去几个
 * @param folders 不含当前这个夹
 */
@Composable
internal fun FolderTargetSheet(
    title: String,
    count: Int,
    folders: List<FavFolder>,
    onCreate: () -> Unit,
    onPick: (FavFolder) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    BvOverlay(onDismiss = onDismiss) {
        BvOverlayHeader(
            title,
            trailing = {
                BvButton(
                    text = stringResource(R.string.favorite2_new),
                    icon = painterResource(R.drawable.ic_add_24),
                    onClick = onCreate,
                    style = BvButtonStyle.Tonal,
                    height = 36.dp,
                    horizontalPadding = 14.dp,
                )
            },
        )
        LazyColumn(
            Modifier.weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(folders, key = { it.id }) { folder ->
                val fits = folder.count + count <= folder.capacity
                FolderChoiceRow(
                    folder = folder,
                    meta = if (fits) context.folderMeta(folder)
                    else stringResource(R.string.favorite2_no_room, folder.count),
                    enabled = fits,
                    onClick = {
                        onDismiss()
                        onPick(folder)
                    },
                )
            }
            if (folders.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.favorite2_no_other_folder),
                        style = BvType.Body,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** 弹层里的一个收藏夹。[picked] 非空时右边是勾选圈 */
@Composable
internal fun FolderChoiceRow(
    folder: FavFolder,
    meta: String,
    enabled: Boolean,
    onClick: () -> Unit,
    picked: Boolean? = null,
) {
    BvListItem(
        title = folder.title,
        subtitle = meta,
        icon = painterResource(if (folder.isPrivate) R.drawable.ic_lock_24 else R.drawable.ic_folder_24),
        // 变灰的也留在焦点路径上，电视才看得到原因
        onClick = { if (enabled) onClick() },
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
        trailing = if (picked != null) {
            {
                Icon(
                    painterResource(if (picked) R.drawable.ic_check_circle_filled_24 else R.drawable.ic_radio_button_unchecked_24),
                    contentDescription = if (picked) stringResource(R.string.common_selected) else null,
                    tint = LocalContentColor.current,
                    modifier = Modifier.size(24.dp),
                )
            }
        } else null,
        focusScale = 1.03f,
        modifier = Modifier.alpha(if (enabled) 1f else .5f),
    )
}
