package com.github.mytv.bv.ui.feature.live

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.AvatarShape
import com.github.mytv.bv.ui.designsystem.component.BvAvatar
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.designsystem.focus.TvColumnPivot
import com.github.mytv.bv.ui.designsystem.focus.bvFocus
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.util.LiveSuperChatMode
import dev.aaa1115910.biliapi.entity.live.LiveSuperChat

/** 置顶的那条：最新的一条没到期的；选了“一直显示”时到期也留着。 */
@Composable
internal fun LivePinnedSuperChat(ui: LiveRoomUi, modifier: Modifier = Modifier) {
    val latest = ui.vm.superChats.firstOrNull() ?: return
    val always = ui.superChatMode == LiveSuperChatMode.Always
    val now by rememberNowSeconds(1)
    val shown = ui.vm.superChats.firstOrNull { it.endTime > now } ?: latest.takeIf { always } ?: return
    LiveSuperChatCard(shown, now, onClick = { ui.open(LiveSheet.SuperChatMenu(shown)) }, modifier = modifier)
}

/** 进房后收到的全部醒目留言，到期的也留着 */
@Composable
internal fun LiveSuperChatList(ui: LiveRoomUi, modifier: Modifier = Modifier) {
    val list = ui.vm.superChats
    if (list.isEmpty()) {
        PageMessage(stringResource(R.string.live_super_chat_empty), modifier)
        return
    }
    val now by rememberNowSeconds(1)
    TvColumnPivot {
        LazyColumn(
            modifier.fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(list, key = { it.id }) { item ->
                LiveSuperChatCard(
                    item, now,
                    onClick = { ui.open(LiveSheet.SuperChatMenu(item)) },
                    maxLines = Int.MAX_VALUE,
                )
            }
        }
    }
}

@Composable
internal fun LiveSuperChatCard(
    item: LiveSuperChat,
    now: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    maxLines: Int = 3,
) {
    val scheme = MaterialTheme.colorScheme
    val left = item.endTime - now
    val remain = when {
        left <= 0L -> stringResource(R.string.live_super_chat_ended)
        left >= 60L -> stringResource(R.string.live_super_chat_left_minutes, (left / 60L).toInt())
        else -> stringResource(R.string.live_super_chat_left_seconds, left.toInt())
    }
    val price = stringResource(R.string.live_super_chat_price, item.price)
    Column(
        modifier
            .fillMaxWidth()
            .bvFocus(scale = 1f, corner = 16.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.tertiaryContainer)
            .combinedClickable(onLongClick = onClick, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BvAvatar(item.face, size = 24.dp, fallbackText = item.name, shape = AvatarShape.Circle)
            Text(
                item.name,
                modifier = Modifier.weight(1f),
                style = BvType.Label,
                color = scheme.onTertiaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text("$price · $remain", style = BvType.Label, color = scheme.onTertiaryContainer, maxLines = 1)
        }
        Text(
            item.message,
            style = BvType.Body,
            color = scheme.onTertiaryContainer,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
