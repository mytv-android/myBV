package com.github.mytv.bv.ui.feature.comment

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.AvatarShape
import com.github.mytv.bv.ui.designsystem.component.BvAvatar
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.BvTextField
import com.github.mytv.bv.ui.designsystem.component.FullPageLoading
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.designsystem.component.compactCount
import com.github.mytv.bv.ui.designsystem.focus.bvFocus
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.navigation.userMessage
import com.github.mytv.bv.util.bvClickable
import dev.aaa1115910.biliapi.entity.reply.EmotePackage
import dev.aaa1115910.biliapi.entity.reply.MentionUser
import dev.aaa1115910.biliapi.entity.reply.PanelEmote
import dev.aaa1115910.biliapi.repositories.CommentActionRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.koin.compose.koinInject

private val PanelHeight = 248.dp

/** 表情面板：上面一排表情包，下面网格。评论和私信共用。 */
@Composable
internal fun EmotePanel(onPick: (PanelEmote) -> Unit, modifier: Modifier = Modifier) {
    val repository: CommentActionRepository = koinInject()
    var packages by remember { mutableStateOf<List<EmotePackage>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var selected by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        error = null
        try {
            packages = repository.getEmotePackages()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.userMessage()
        }
    }
    val list = packages
    Column(
        modifier
            .fillMaxWidth()
            .height(PanelHeight),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when {
            list == null && error != null -> PageMessage(error.orEmpty(), onRetry = { attempt++ })
            list == null -> FullPageLoading()
            list.isEmpty() -> PageMessage(stringResource(R.string.comment_emote_empty))
            else -> {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(2.dp)) {
                    itemsIndexed(list, key = { _, pack -> pack.id }) { index, pack ->
                        BvChip(text = pack.name, selected = index == selected, onClick = { selected = index })
                    }
                }
                val pack = list[selected.coerceIn(list.indices)]
                // 颜文字比较宽
                val textOnly = pack.emotes.all { it.url.isEmpty() }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(if (textOnly) 96.dp else 44.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(pack.emotes, key = { index, _ -> "${pack.id}-$index" }) { _, emote ->
                        Box(
                            Modifier
                                .bvFocus(scale = 1.15f, corner = 12.dp)
                                .bvClickable(onClickLabel = emote.text) { onPick(emote) }
                                .then(if (textOnly) Modifier.height(40.dp) else Modifier.aspectRatio(1f))
                                .padding(4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (emote.url.isEmpty()) {
                                Text(emote.text, style = BvType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            } else {
                                AsyncImage(
                                    model = emote.url,
                                    contentDescription = emote.text,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 选要 @ 的人。没输入时是最近 @ 过的和关注的人。 */
@Composable
internal fun MentionPanel(onPick: (MentionUser) -> Unit, modifier: Modifier = Modifier) {
    val repository: CommentActionRepository = koinInject()
    var keyword by remember { mutableStateOf("") }
    var users by remember { mutableStateOf<List<MentionUser>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(keyword, attempt) {
        if (keyword.isNotEmpty()) delay(300)
        error = null
        try {
            users = repository.searchMentions(keyword.trim())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            users = null
            error = e.userMessage()
        }
    }
    val list = users
    Column(
        modifier
            .fillMaxWidth()
            .height(PanelHeight),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BvTextField(
            value = keyword,
            onValueChange = { keyword = it },
            placeholder = stringResource(R.string.comment_mention_hint),
        )
        when {
            list == null && error != null -> PageMessage(error.orEmpty(), onRetry = { attempt++ })
            list == null -> FullPageLoading()
            list.isEmpty() -> PageMessage(stringResource(R.string.comment_mention_empty))
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(list, key = { it.mid }) { user ->
                    BvListItem(
                        title = user.name,
                        subtitle = stringResource(R.string.comment_fans, compactCount(user.fans)),
                        leading = {
                            BvAvatar(user.face, size = 36.dp, fallbackText = user.name, shape = AvatarShape.Sunny)
                        },
                        onClick = { onPick(user) },
                        focusScale = 1.02f,
                    )
                }
            }
        }
    }
}
