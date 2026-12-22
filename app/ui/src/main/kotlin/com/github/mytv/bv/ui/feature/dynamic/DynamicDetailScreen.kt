package com.github.mytv.bv.ui.feature.dynamic

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.BvPaneLayout
import com.github.mytv.bv.ui.designsystem.adaptive.BvTwoPane
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.rememberBvPaneLayout
import com.github.mytv.bv.ui.designsystem.component.FullPageLoading
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.feature.offline.PaneHeader
import com.github.mytv.bv.ui.feature.timeline.SubPageTvTitle
import com.github.mytv.bv.ui.feature.timeline.tryRequestFocus
import com.github.mytv.bv.ui.feature.video.CommentPicturePreviewerHost
import com.github.mytv.bv.ui.feature.video.rememberCommentPictures
import com.github.mytv.bv.ui.feature.video.show
import com.github.mytv.bv.ui.navigation.DynamicDetailRoute
import com.github.mytv.bv.ui.navigation.userMessage
import com.github.mytv.bv.viewmodel.CommentViewModel
import com.github.mytv.bv.viewmodel.DynamicDetailViewModel
import com.github.mytv.bv.viewmodel.dynamic.DynamicChange
import com.github.mytv.bv.viewmodel.dynamic.DynamicMarks
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

/** 动态详情。手机、电视一栏到底；平板、折叠屏、双面屏左边内容右边评论，桌面半开上内容下评论。 */
@Composable
fun DynamicDetailScreen(nav: NavController, route: DynamicDetailRoute) {
    val vm: DynamicDetailViewModel = koinViewModel()
    val commentVm: CommentViewModel = koinViewModel()
    val scope = rememberCoroutineScope()
    val pictures = rememberCommentPictures()
    val isTv = LocalDeviceProfile.current.isTv
    val layout = rememberBvPaneLayout(tabletFirst = 480.dp)
    val back: () -> Unit = { nav.popBackStack() }
    val item = vm.dynamicItem

    LaunchedEffect(route.id) { vm.load(route.id) }
    // 改完动态会重新读，评论区没换就不动它
    val commentId = item?.commentId
    LaunchedEffect(commentId) {
        if (item != null && (commentVm.commentId != item.commentId || commentVm.commentType != item.commentType)) {
            commentVm.showCommentsOf(item)
        }
    }
    LaunchedEffect(route.id) {
        DynamicMarks.changes.collect { if (it is DynamicChange.Deleted && it.id == route.id) nav.popBackStack() }
    }

    DynamicActionScope(
        nav = nav,
        onPictures = { list, index -> scope.launch { pictures.show(list, index) } },
        openId = route.id,
    ) { actions ->
        val body: @Composable (DetailPart, PaddingValues, FocusRequester?) -> Unit = { part, padding, focus ->
            val error = vm.error
            when {
                item != null -> DynamicDetailPane(
                    item = item,
                    vm = vm,
                    commentVm = commentVm,
                    actions = actions,
                    part = part,
                    contentPadding = padding,
                    initialFocus = focus,
                )

                part == DetailPart.Discussion -> Unit
                error != null -> PageMessage(
                    error.userMessage(),
                    onRetry = { vm.load(route.id, force = true) },
                    actionModifier = if (focus != null) Modifier.focusRequester(focus) else Modifier,
                )
                else -> FullPageLoading()
            }
        }
        val title = stringResource(R.string.dynamic_detail_title)
        CommentPicturePreviewerHost(
            state = pictures,
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface),
        ) {
            if (isTv) {
                val focus = remember { FocusRequester() }
                LaunchedEffect(item != null, vm.error != null) {
                    if (item == null && vm.error == null) return@LaunchedEffect
                    withFrameNanos { }
                    focus.tryRequestFocus()
                }
                Column(Modifier.fillMaxSize()) {
                    SubPageTvTitle(title)
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        body(
                            DetailPart.All,
                            PaddingValues(start = 48.dp, end = 48.dp, top = 16.dp, bottom = 27.dp),
                            focus,
                        )
                    }
                }
            } else when (layout) {
                BvPaneLayout.Single -> ContentPane(title, back) {
                    body(DetailPart.All, PaddingValues(horizontal = 16.dp, vertical = 8.dp), null)
                }

                is BvPaneLayout.Split -> BvTwoPane(
                    layout,
                    first = {
                        ContentPane(title, back) {
                            body(DetailPart.Content, PaddingValues(horizontal = 20.dp, vertical = 8.dp), null)
                        }
                    },
                    second = {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .then(if (layout.vertical) Modifier.statusBarsPadding() else Modifier)
                        ) {
                            body(DetailPart.Discussion, PaddingValues(horizontal = 20.dp, vertical = 12.dp), null)
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun ContentPane(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        PaneHeader(title, onBack)
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
        ) { content() }
    }
}
