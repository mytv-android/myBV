package com.github.mytv.bv.ui.feature.pgc

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import dev.aaa1115910.biliapi.entity.pgc.PgcType
import dev.aaa1115910.biliapi.repositories.VideoDetailRepository
import com.github.mytv.bv.ui.designsystem.adaptive.BvPaneLayout
import com.github.mytv.bv.ui.designsystem.adaptive.BvTwoPane
import com.github.mytv.bv.ui.designsystem.adaptive.DeviceLayout
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.rememberBvPaneLayout
import com.github.mytv.bv.ui.navigation.LocalBottomBarPadding
import com.github.mytv.bv.ui.navigation.OnTopLevelRefresh
import com.github.mytv.bv.ui.navigation.TopLevel
import com.github.mytv.bv.viewmodel.pgc.PgcScheduleViewModel
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

/** 影视页各种布局共享的状态：当前标签、该分类的数据、精选补充信息、有更新和时间表、追番操作。 */
internal class PgcUiState(
    val tab: Int,
    val type: PgcType,
    val feed: PgcFeed,
    val model: PgcPageModel,
    val schedule: PgcScheduleViewModel,
    val follow: SeasonFollowController,
    val onTab: (Int) -> Unit,
)

/**
 * 影视。“有更新”排最前，番剧和国创下面接着时间表，再往下是精选、板块、热门和榜单。
 * 手机一列；平板左边内容右边时间表；折叠屏、双面屏时间表单独占一屏；电视横滑行。
 */
@Composable
fun PgcScreen(
    nav: NavController,
    embedded: Boolean = false,
    compact: Boolean = false,
    tvEntryPending: Boolean? = null,
    onTvEntryDone: () -> Unit = {},
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val type = PgcTabs[tab]
    val vm = pgcViewModel(type)
    val feed = rememberPgcFeed(vm)
    val follow = rememberSeasonFollowController()
    val videoDetailRepository: VideoDetailRepository = koinInject()
    val model: PgcPageModel = viewModel { PgcPageModel(videoDetailRepository, follow.store) }
    val schedule: PgcScheduleViewModel = koinViewModel()
    LifecycleResumeEffect(schedule) {
        schedule.refresh()
        onPauseOrDispose { }
    }
    // 作为首页标签嵌入时，长按「首页」刷新当前分类和时间表
    if (embedded) OnTopLevelRefresh(TopLevel.Home) {
        vm.reloadAll()
        schedule.reload()
    }

    val state = PgcUiState(
        tab = tab,
        type = type,
        feed = feed,
        model = model,
        schedule = schedule,
        follow = follow,
        onTab = { tab = it },
    )
    val layout = LocalDeviceProfile.current.layout
    val panes = rememberBvPaneLayout()

    when {
        compact -> PgcPhone(nav, state, embedded = embedded)
        !embedded && panes is BvPaneLayout.Split -> BvTwoPane(
            panes,
            Modifier.background(MaterialTheme.colorScheme.surface),
            first = { PgcPhone(nav, state, withTimeline = false) },
            second = {
                TimelinePane(
                    schedule,
                    follow,
                    nav,
                    bottomPadding = LocalBottomBarPadding.current + 24.dp,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .then(if (panes.vertical) Modifier.statusBarsPadding() else Modifier)
                        .padding(top = 14.dp),
                )
            },
        )

        layout == DeviceLayout.Phone -> PgcPhone(nav, state, embedded = embedded)
        layout == DeviceLayout.Tablet -> PgcTablet(nav, state, embedded = embedded)
        else -> PgcTv(nav, state, embedded, tvEntryPending, onTvEntryDone)
    }
    SeasonFollowDialogs(follow)
}
