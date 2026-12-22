package com.github.mytv.bv.ui.feature.space

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.BvPaneLayout
import com.github.mytv.bv.ui.designsystem.adaptive.BvTwoPane
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.rememberBvPaneLayout
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvTvHints
import com.github.mytv.bv.ui.designsystem.component.TvBackdrop
import com.github.mytv.bv.ui.designsystem.focus.rememberTvFocusMemory
import com.github.mytv.bv.ui.feature.offline.PaneHeader
import com.github.mytv.bv.ui.navigation.CollectionRoute
import com.github.mytv.bv.ui.navigation.SpaceRoute
import com.github.mytv.bv.ui.puremode.LocalPureMode
import com.github.mytv.bv.ui.puremode.PureModeBlockedPage
import com.github.mytv.bv.viewmodel.user.CollectionViewModel
import dev.aaa1115910.biliapi.entity.user.SpaceCollection
import org.koin.androidx.compose.koinViewModel

/** 合集或列表的单独一页。平板、折叠屏和双面屏左边是介绍，右边是视频。 */
@Composable
fun CollectionScreen(nav: NavController, route: CollectionRoute) {
    val pureMode = LocalPureMode.current
    if (pureMode.enabled && !pureMode.allows(route.mid)) {
        PureModeBlockedPage(onBack = { nav.popBackStack() })
        return
    }
    val vm: CollectionViewModel = koinViewModel()
    val player = rememberSpacePlayer(nav)
    LaunchedEffect(vm, route) {
        vm.open(
            SpaceCollection(
                id = if (route.seasonId > 0L) route.seasonId else route.seriesId,
                isSeason = route.seasonId > 0L,
                mid = route.mid,
                title = route.title,
                cover = "",
                total = 0,
            )
        )
    }
    if (LocalDeviceProfile.current.isTv) {
        CollectionTv(vm, player)
        return
    }
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val header: @Composable (String) -> Unit = { title ->
        PaneHeader(title, onBack = { nav.popBackStack() }) {
            BvIconButton(
                icon = painterResource(R.drawable.ic_person_outlined_24),
                contentDescription = stringResource(R.string.ds_card_menu_up),
                onClick = { nav.navigate(SpaceRoute(route.mid)) },
            )
            BvIconButton(
                icon = painterResource(R.drawable.ic_link_24),
                contentDescription = stringResource(R.string.search_copy_link),
                onClick = { vm.collection?.let { player.share(it.link) } },
            )
        }
    }
    when (val layout = rememberBvPaneLayout(tabletFirst = 360.dp)) {
        BvPaneLayout.Single -> Column(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
                .statusBarsPadding()
        ) {
            header(vm.collection?.title.orEmpty())
            CollectionGrid(
                vm = vm,
                player = player,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = bottom + 16.dp),
                modifier = Modifier.weight(1f),
                head = CollectionHead.Buttons,
                spacing = 12.dp,
            )
        }

        is BvPaneLayout.Split -> BvTwoPane(
            layout = layout,
            modifier = Modifier.background(MaterialTheme.colorScheme.surface),
            first = {
                Column(
                    Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                ) {
                    header("")
                    CollectionInfo(
                        vm = vm,
                        player = player,
                        showCover = true,
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = bottom + 16.dp),
                    )
                }
            },
            second = {
                val top = if (layout.vertical) WindowInsets.statusBars.asPaddingValues().calculateTopPadding() else 0.dp
                CollectionGrid(
                    vm = vm,
                    player = player,
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = top + 16.dp, bottom = bottom + 24.dp),
                    head = CollectionHead.None,
                )
            },
        )
    }
}

@Composable
private fun CollectionTv(vm: CollectionViewModel, player: SpacePlayer) {
    val focus = rememberTvFocusMemory()
    val grid = rememberLazyGridState()
    // 资料区滚出去了，下面的卡片开始压到头图上
    val headGone by remember { derivedStateOf { grid.firstVisibleItemIndex > 0 } }
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        TvBackdrop(cover = vm.collection?.cover, scrolled = headGone)
        // 「接着看」要等合集信息出来才有
        LaunchedEffect(vm.collection != null) { if (vm.collection != null) focus.start() }
        CollectionGrid(
            vm = vm,
            player = player,
            contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 27.dp, bottom = 27.dp),
            spacing = 18.dp,
            focus = focus,
            grid = grid,
        )
        if (vm.videos.items.isNotEmpty()) BvTvHints(stringResource(R.string.library_hint_menu))
    }
}
