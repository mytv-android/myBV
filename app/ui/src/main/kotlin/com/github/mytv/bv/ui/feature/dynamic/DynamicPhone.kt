package com.github.mytv.bv.ui.feature.dynamic

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.LoadMoreIndicator
import com.github.mytv.bv.ui.designsystem.component.safeLazyKey
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.home.EmptyOrLoading
import com.github.mytv.bv.ui.feature.home.LoadMoreEffect
import com.github.mytv.bv.ui.navigation.LocalBottomBarPadding

/**
 * 手机动态（原型 dynPhone）：「动态」(top = statusBar + 6, start 20, bottom 10) → UP 主头像行
 * (水平 16 下 12, spacedBy 14) → LazyColumn(水平 12, spacedBy 12) DynamicCard。
 */
@Composable
internal fun DynamicPhone(state: DynamicPageState, actions: DynamicActions) {
    val listState = rememberLazyListState()
    val bottom = LocalBottomBarPadding.current + 12.dp
    listState.LoadMoreEffect { if (state.items.isNotEmpty()) state.loadMore() }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(start = 20.dp, end = 16.dp, top = 6.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(if (state.videoOnly) R.string.nav_home else R.string.dynamic_title),
                style = BvType.PageTitle,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (state.videoOnly) PureHomeTabs(actions.onLive)
        }
        if (!state.isLogin) {
            DynamicLoginPrompt(
                onLogin = actions.onLogin,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(bottom = bottom),
            )
        } else {
            // 外圈 2dp 画在头像外面，上下各留 4dp 不被裁掉（4 + 8 = 原型的下边距 12）
            DynamicUpRow(
                ups = state.ups,
                selected = state.upFilter,
                onSelect = state::selectUp,
                modifier = Modifier.padding(bottom = 8.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
            )
            PullToRefreshBox(
                isRefreshing = state.pulling,
                onRefresh = state::refresh,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                if (state.items.isEmpty()) {
                    EmptyOrLoading(
                        loading = state.loading || state.pulling,
                        modifier = Modifier.fillMaxSize(),
                        // 加载失败显示失败原因，避免把失败误报成「还没有动态」
                        message = state.loadError ?: stringResource(state.emptyMessageRes),
                        onRetry = state::loadMore,
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = bottom),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(
                            state.items,
                            key = { index, item -> safeLazyKey(index, item.id?.takeIf { it.isNotBlank() } ?: item.commentId) },
                            contentType = { _, _ -> "dynamic" },
                        ) { _, item ->
                            DynamicCard(
                                item = item,
                                onClick = { actions.open(item) },
                                onOpenOrig = actions.open,
                                onPictures = actions.onPictures,
                            )
                        }
                        if (state.loading) {
                            item(key = "loading", contentType = "loading") { LoadMoreIndicator() }
                        }
                    }
                }
            }
        }
    }
}
