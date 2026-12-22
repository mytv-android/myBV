package com.github.mytv.bv.ui.feature.comment

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.component.BvTextField
import com.github.mytv.bv.ui.designsystem.component.overlayFocusOnKeys
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.util.AppScope
import com.github.mytv.bv.util.CommentFilter
import com.github.mytv.bv.util.CommentPrefs
import kotlinx.coroutines.launch

/** 评论过滤设置，保存后由 [onSaved] 重新加载列表。 */
@Composable
internal fun CommentFilterOverlay(onDismiss: () -> Unit, onSaved: () -> Unit) {
    var filter by remember { mutableStateOf<CommentFilter?>(null) }
    var words by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        CommentPrefs.filter().let {
            filter = it
            words = it.words.joinToString("\n")
        }
    }
    val current = filter ?: return
    BvOverlay(onDismiss = onDismiss, autoFocus = overlayFocusOnKeys) {
        BvOverlayHeader(stringResource(R.string.comment_filter))
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            BvChip(
                text = stringResource(R.string.comment_filter_goods),
                selected = current.hideGoods,
                onClick = { filter = current.copy(hideGoods = !current.hideGoods) },
                icon = if (current.hideGoods) painterResource(R.drawable.ic_check_24) else null,
            )
            BvTextField(
                value = words,
                onValueChange = { words = it },
                label = stringResource(R.string.comment_filter_words),
                placeholder = stringResource(R.string.comment_filter_words_hint),
                singleLine = false,
                minLines = 3,
            )
            if (current.users.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        stringResource(R.string.comment_filter_users, current.users.size),
                        modifier = Modifier.weight(1f),
                        style = BvType.Body,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    BvButton(
                        stringResource(R.string.comment_filter_users_clear),
                        onClick = { filter = current.copy(users = emptySet()) },
                        style = BvButtonStyle.Outlined,
                    )
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
            BvButton(stringResource(R.string.ds_cancel), onClick = onDismiss, style = BvButtonStyle.Tonal)
            BvButton(
                stringResource(R.string.comment_filter_save),
                onClick = {
                    val saved = current.copy(words = words.lines().map { it.trim() }.filter { it.isNotEmpty() })
                    AppScope.launch {
                        CommentPrefs.save(saved)
                        onSaved()
                    }
                    onDismiss()
                },
            )
        }
    }
}
