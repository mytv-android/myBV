package com.github.mytv.bv.ui.feature.dynamic

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavController
import com.github.mytv.bv.ui.designsystem.adaptive.BvPaneLayout
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.rememberBvPaneLayout
import com.github.mytv.bv.ui.feature.video.CommentPicturePreviewerHost
import com.github.mytv.bv.ui.feature.video.rememberCommentPictures
import com.github.mytv.bv.ui.feature.video.show
import com.github.mytv.bv.ui.navigation.OnTopLevelRefresh
import com.github.mytv.bv.ui.navigation.TopLevel
import com.github.mytv.bv.ui.puremode.LocalPureMode
import com.github.mytv.bv.ui.puremode.PureModeState
import com.github.mytv.bv.util.DynamicMute
import com.github.mytv.bv.viewmodel.CommentViewModel
import com.github.mytv.bv.viewmodel.DynamicDetailViewModel
import com.github.mytv.bv.viewmodel.dynamic.DynamicMarks
import com.github.mytv.bv.viewmodel.home.DynamicFeedViewModel
import com.github.mytv.bv.viewmodel.home.DynamicKind
import dev.aaa1115910.biliapi.entity.Picture
import dev.aaa1115910.biliapi.entity.user.DynamicItem
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

/** 列表开着的时候，隔这么久看一次有没有新动态 */
private const val CHECK_NEW_MS = 90_000L

/** 动态页各种布局共用的状态。 */
@Stable
internal class DynamicPage(
    val vm: DynamicFeedViewModel,
    val detailVm: DynamicDetailViewModel,
    val commentVm: CommentViewModel,
    /** 纯净模式的首页：只看视频投稿，不显示类型标签 */
    val videoOnly: Boolean,
    private val pureMode: State<PureModeState>,
    private val muteState: State<DynamicMute>,
) {
    val mute: DynamicMute get() = muteState.value

    /** 关注名单刷新、刚屏蔽了谁，都要马上反映到列表里 */
    val items: List<DynamicItem> by derivedStateOf {
        val pure = pureMode.value
        val muted = muteState.value
        vm.feed.items.filter { pure.allowsDynamic(it) && !muted.hides(it) && !DynamicMarks.isHidden(it) }
    }

    val kinds: List<DynamicKind>
        get() = when {
            videoOnly -> emptyList()
            pureMode.value.enabled -> DynamicKind.entries - DynamicKind.Pgc
            else -> DynamicKind.entries
        }

    /** 全部读完了，一条能看的都没有 */
    val nothingLeft: Boolean
        get() = vm.feed.let { it.loaded && !it.loading && !it.hasMore && it.error == null } && items.isEmpty()

    /** 「不想看的」设置开着 */
    var muting by mutableStateOf(false)

    /** 双面屏：右屏是写动态；false = 右屏看 [selected] */
    var writing by mutableStateOf(true)

    /** 分栏时右边的那条 */
    val selected: DynamicItem? get() = detailVm.dynamicItem

    private var commentJob: Job? = null

    fun isSelected(item: DynamicItem): Boolean {
        val current = selected ?: return false
        return current === item || (current.id != null && current.id == item.id)
    }

    fun select(item: DynamicItem) {
        writing = false
        if (isSelected(item)) return
        detailVm.show(item)
        commentJob?.cancel()
        commentJob = commentVm.showCommentsOf(item)
    }
}

/**
 * 动态。手机：标题、头像栏、类型标签和卡片；平板、折叠屏：左边列表右边详情；
 * 双面屏：左屏列表，右屏写动态；电视：一屏三列。
 * 纯净模式下作为首页时传 [videoOnly]，只看视频投稿。
 */
@Composable
fun DynamicScreen(nav: NavController, videoOnly: Boolean = false) {
    val vm: DynamicFeedViewModel = koinViewModel()
    val detailVm: DynamicDetailViewModel = koinViewModel()
    val commentVm: CommentViewModel = koinViewModel()
    val pureMode = rememberUpdatedState(LocalPureMode.current)
    val mute = vm.mute.collectAsStateWithLifecycle()
    val page = remember(vm, detailVm, commentVm, videoOnly) {
        DynamicPage(vm, detailVm, commentVm, videoOnly, pureMode, mute)
    }
    val scope = rememberCoroutineScope()
    val pictures = rememberCommentPictures()
    val isTv = LocalDeviceProfile.current.isTv
    val layout = rememberBvPaneLayout(tabletFirst = 440.dp)
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    LifecycleResumeEffect(vm, videoOnly) {
        if (videoOnly) vm.select(DynamicKind.Video)
        vm.resume()
        onPauseOrDispose { }
    }
    // 长按一级入口刷新：纯净模式下动态是首页
    OnTopLevelRefresh(if (videoOnly) TopLevel.Home else TopLevel.Dynamic) { vm.refresh() }
    LaunchedEffect(vm, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(CHECK_NEW_MS)
                vm.checkNew()
            }
        }
    }
    // 刚打开纯净模式时，停在番剧标签上的要换掉
    val kinds = page.kinds
    LaunchedEffect(kinds) {
        if (kinds.isNotEmpty() && vm.filter.kind !in kinds) vm.select(DynamicKind.All)
    }

    val onPictures: (List<Picture>, Int) -> Unit = { list, index -> scope.launch { pictures.show(list, index) } }
    DynamicActionScope(
        nav = nav,
        onPictures = onPictures,
        commentHere = { item ->
            val split = !isTv && layout is BvPaneLayout.Split
            if (split) page.select(item)
            split
        },
    ) { actions ->
        CommentPicturePreviewerHost(
            state = pictures,
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface),
        ) {
            when {
                isTv -> DynamicTv(page, actions, nav)
                layout is BvPaneLayout.Split -> DynamicTablet(page, actions, nav, layout)
                else -> DynamicListPane(page, actions, nav, onOpen = actions::open)
            }
        }
        if (page.muting) {
            DynamicMuteSheet(
                mute = page.mute,
                onLoosened = vm::reloadAll,
                onDismiss = { page.muting = false },
            )
        }
    }
}
