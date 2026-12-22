@file:OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class,
    ExperimentalComposeUiApi::class,
)

package com.github.mytv.bv.player.ui.tv

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.player.entity.VideoListItem
import com.github.mytv.bv.player.entity.VideoListItemData
import com.github.mytv.bv.player.entity.VideoListUgcEpisode
import com.github.mytv.bv.player.entity.VideoListUgcEpisodeTitle
import com.github.mytv.bv.player.ui.PlayerMenuState
import com.github.mytv.bv.player.ui.R
import com.github.mytv.bv.player.ui.displayTitle
import com.github.mytv.bv.player.ui.indexOfCid
import com.github.mytv.bv.player.ui.lazyContentType
import com.github.mytv.bv.util.requestFocus

/**
 * 选集面板（↑ 键或控制栏「选集」按钮打开），由旧 VideoListController 改写，外壳与菜单面板相同。
 * 打开时焦点落在当前播放的那一项。
 */
@Composable
internal fun TvVideoListPanel(
    menuState: PlayerMenuState,
    onPlayNewVideo: (VideoListItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val list = menuState.videoList
    val inUgcSeason = list.any { it is VideoListUgcEpisode }
    val listState = rememberLazyListState()
    val currentFocusRequester = remember { FocusRequester() }
    val currentIndex = list.indexOfCid(menuState.currentVideoCid)

    LaunchedEffect(Unit) {
        // 第 0 项是标题
        if (currentIndex >= 0) listState.scrollToItem(currentIndex + 1)
        currentFocusRequester.requestFocus(scope)
    }

    TvPanelShell(modifier = modifier) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .focusRestorer(currentFocusRequester)
                .focusGroup(),
            state = listState,
            contentPadding = PaddingValues(vertical = 16.dp, horizontal = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item(key = "title", contentType = "heading") { Eyebrow(stringResource(R.string.player_ui_episodes), 0.dp) }
            itemsIndexed(list, key = { _, item -> item.lazyKey }, contentType = { _, item -> item.lazyContentType() }) { index, item ->
                if (item is VideoListUgcEpisodeTitle) {
                    Eyebrow(item.displayTitle(context, inUgcSeason), 10.dp)
                } else {
                    val selected = item is VideoListItemData && item.cid == menuState.currentVideoCid
                    val requesterModifier = if (index == currentIndex || (currentIndex < 0 && index == 0)) {
                        Modifier.focusRequester(currentFocusRequester)
                    } else {
                        Modifier
                    }
                    OptionItem(
                        modifier = requesterModifier,
                        text = item.displayTitle(context, inUgcSeason),
                        selected = selected,
                        onClick = { if (!selected) onPlayNewVideo(item) },
                    )
                }
            }
        }
    }
}
