package com.github.mytv.bv.ui.feature.dynamic

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.BvPaneLayout
import com.github.mytv.bv.ui.designsystem.adaptive.BvTwoPane
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.feature.compose.ComposePane
import com.github.mytv.bv.ui.navigation.LocalBottomBarPadding

/**
 * 两栏的动态。平板、折叠屏书本半开：左列表右详情；桌面半开：上列表下详情；
 * 双面屏：右屏先是写动态，点开左边的卡片才换成那一条。
 */
@Composable
internal fun DynamicTablet(
    page: DynamicPage,
    actions: DynamicItemActions,
    nav: NavController,
    layout: BvPaneLayout.Split,
) {
    val dual = layout.fold && layout.vertical && layout.gap > 0.dp && !page.videoOnly
    val items = page.items
    // 还没有选中的，或者选中的已经不在列表里（删了、换了筛选）
    val lost = items.isNotEmpty() && items.none { page.isSelected(it) }
    LaunchedEffect(lost, dual) {
        if (!lost) return@LaunchedEffect
        if (dual) page.writing = true else page.select(items.first())
    }
    BvTwoPane(
        layout,
        first = {
            DynamicListPane(
                page = page,
                actions = actions,
                nav = nav,
                onOpen = page::select,
                split = true,
                canWrite = !dual,
                short = !layout.vertical,
            )
        },
        second = { SidePane(page, actions, nav, dual, belowStatusBar = layout.vertical) },
    )
}

@Composable
private fun SidePane(
    page: DynamicPage,
    actions: DynamicItemActions,
    nav: NavController,
    dual: Boolean,
    belowStatusBar: Boolean,
) {
    val barBottom = LocalBottomBarPadding.current
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .then(if (belowStatusBar) Modifier.statusBarsPadding() else Modifier)
            // 底栏的高度已经算上了系统导航栏
            .then(
                if (barBottom > 0.dp) Modifier
                    .padding(bottom = barBottom)
                    .consumeWindowInsets(WindowInsets.navigationBars)
                else Modifier
            )
    ) {
        if (!page.vm.loggedIn) return@Box
        val selected = page.selected
        when {
            dual && page.writing -> ComposePane(nav)
            selected != null -> Column(Modifier.fillMaxSize()) {
                if (dual) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, top = 8.dp)
                    ) {
                        BvButton(
                            text = stringResource(R.string.dynamic2_write),
                            onClick = { page.writing = true },
                            style = BvButtonStyle.Tonal,
                            icon = painterResource(R.drawable.ic_edit_24),
                            height = 36.dp,
                        )
                    }
                }
                DynamicDetailPane(
                    item = selected,
                    vm = page.detailVm,
                    commentVm = page.commentVm,
                    actions = actions,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(20.dp),
                )
            }
        }
    }
}
