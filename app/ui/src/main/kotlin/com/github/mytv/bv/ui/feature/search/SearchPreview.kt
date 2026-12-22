package com.github.mytv.bv.ui.feature.search

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvAvatar
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.LocalVideoCardActions
import com.github.mytv.bv.ui.designsystem.component.SectionHeader
import com.github.mytv.bv.ui.designsystem.component.VideoRow
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.dynamic.formatCount
import com.github.mytv.bv.ui.feature.space.FollowButton
import com.github.mytv.bv.ui.feature.space.toCard
import com.github.mytv.bv.util.ImageSize
import com.github.mytv.bv.util.resizedImageUrl
import dev.aaa1115910.biliapi.entity.search.SearchItem
import dev.aaa1115910.biliapi.entity.user.SpaceArchive
import dev.aaa1115910.biliapi.entity.user.SpaceVideoSort
import dev.aaa1115910.biliapi.repositories.SpaceRepository
import dev.aaa1115910.biliapi.repositories.VideoDetailRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

@Composable
internal fun PreviewHint(@StringRes text: Int) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            stringResource(text),
            modifier = Modifier.padding(32.dp),
            style = BvType.Body,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** 双面屏右屏：选中那条结果的预览。视频和人会接着列出 TA 的其他视频。 */
@Composable
internal fun SearchPreview(item: SearchItem, state: SearchUiState, actions: SearchActions) {
    key(item.key) {
        val videoRepository: VideoDetailRepository = koinInject()
        val space: SpaceRepository = koinInject()
        val cards = LocalVideoCardActions.current
        val person = item.person
        var description by remember { mutableStateOf(item.summaryText) }
        var others by remember { mutableStateOf<List<SpaceArchive>>(emptyList()) }
        // 简介和其他视频是附带的，读不到就不显示
        LaunchedEffect(Unit) {
            if (item is SearchItem.Video) launch {
                val detail = withContext(Dispatchers.IO) {
                    runCatching { videoRepository.getVideoDetail(item.aid, state.result.apiType) }.getOrNull()
                }
                if (detail != null) description = detail.description
            }
            if (person != null) launch {
                others = withContext(Dispatchers.IO) {
                    runCatching { space.getArchives(person.mid, SpaceVideoSort.Latest).videos }.getOrDefault(emptyList())
                }.filter { it.aid != (item as? SearchItem.Video)?.aid }.take(10)
            }
        }
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp + bottom),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "head") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (item.coverUrl.isNotEmpty()) PreviewCover(item) { actions.open(item) }
                    Text(item.displayTitle, style = BvType.Title, color = MaterialTheme.colorScheme.onSurface)
                    item.statsText()?.let {
                        Text(it, style = BvType.Label, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (person != null) {
                item(key = "person") {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { actions.openSpace(person.mid) },
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BvAvatar(url = item.avatarUrl, size = 40.dp, fallbackText = person.name)
                            Text(
                                person.name,
                                style = BvType.BodyBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        FollowButton(person.mid, person.name, actions.follow)
                    }
                }
            }
            item(key = "actions") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BvButton(
                        text = stringResource(if (item is SearchItem.User) R.string.search_enter_space else R.string.search_open),
                        onClick = { actions.open(item) },
                    )
                    if (item is SearchItem.Video && cards != null) {
                        BvButton(
                            text = stringResource(R.string.ds_card_menu_toview),
                            onClick = { cards.addToView(item.aid) },
                            style = BvButtonStyle.Tonal,
                        )
                    }
                    BvButton(
                        text = stringResource(R.string.search_copy_link),
                        onClick = { actions.share(item) },
                        style = BvButtonStyle.Tonal,
                    )
                }
            }
            if (description.isNotBlank()) {
                item(key = "description") {
                    Text(description, style = BvType.Small, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (others.isNotEmpty()) {
                item(key = "othersTitle") { SectionHeader(title = stringResource(R.string.search_preview_others)) }
                items(others, key = { "av${it.aid}" }) { video ->
                    VideoRow(data = video.toCard(), onClick = { actions.openVideo(video.aid) })
                }
            }
        }
    }
}

/** 封面，中间一个大播放钮。 */
@Composable
private fun PreviewCover(item: SearchItem, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = item.coverUrl.resizedImageUrl(ImageSize.SmallVideoCardCover),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        if (item !is SearchItem.Article) {
            Icon(
                painterResource(R.drawable.ic_play_arrow_24),
                contentDescription = stringResource(R.string.search_open),
                modifier = Modifier
                    .size(72.dp)
                    .background(Color.Black.copy(alpha = .5f), CircleShape)
                    .padding(14.dp),
                tint = Color.White,
            )
        }
    }
}

private val SearchItem.coverUrl: String
    get() = when (this) {
        is SearchItem.Video -> cover
        is SearchItem.Pgc -> cover
        is SearchItem.LiveRoom -> cover
        is SearchItem.Article -> cover
        is SearchItem.User, is SearchItem.Anchor -> ""
    }

private val SearchItem.avatarUrl: String?
    get() = when (this) {
        is SearchItem.User -> avatar
        is SearchItem.Anchor -> avatar
        is SearchItem.LiveRoom -> avatar
        else -> null
    }

private val SearchItem.summaryText: String
    get() = when (this) {
        is SearchItem.Video -> ""
        is SearchItem.Pgc -> listOf(typeName, area, styles, progress).filter { it.isNotBlank() }.joinToString(" · ")
        is SearchItem.User -> listOf(verified, sign).filter { it.isNotBlank() }.joinToString("\n")
        is SearchItem.LiveRoom -> area
        is SearchItem.Anchor -> area
        is SearchItem.Article -> summary
    }

@Composable
private fun SearchItem.statsText(): String? = when (this) {
    is SearchItem.Video -> listOfNotNull(
        play?.let { stringResource(R.string.ds_play_count, formatCount(it)) },
        toCard().pubTimeString.takeIf { it.isNotEmpty() },
    ).joinToString(" · ")

    is SearchItem.Pgc -> score.takeIf { it > 0f }?.let { stringResource(R.string.search_score, it.toString()) }
    is SearchItem.User -> userMeta(this)
    is SearchItem.LiveRoom -> stringResource(R.string.search_live_online, formatCount(online))
    is SearchItem.Anchor -> stringResource(R.string.search_user_fans, formatCount(fans))
    is SearchItem.Article -> stringResource(R.string.search_article_view, formatCount(view))
}
