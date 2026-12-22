package com.github.mytv.bv.ui.feature.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.BvPaneLayout
import com.github.mytv.bv.ui.designsystem.adaptive.BvTwoPane
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.rememberBvPaneLayout
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.FullPageLoading
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.comment.LocalLinkNavigator
import com.github.mytv.bv.ui.feature.comment.rememberBvLinkOpener
import com.github.mytv.bv.ui.feature.library.LibraryLogin
import com.github.mytv.bv.ui.feature.timeline.SubPageLoginPrompt
import com.github.mytv.bv.ui.feature.timeline.SubPageTvTitle
import com.github.mytv.bv.ui.feature.timeline.tryRequestFocus
import com.github.mytv.bv.ui.navigation.ComposeDynamicRoute
import com.github.mytv.bv.ui.navigation.LoginRoute

/**
 * 发动态、转发、修改自己的动态，哪一种见 [ComposeTarget.of]。
 * 手机一栏到底；平板、折叠屏左边写右边设置，桌面半开上面写下面设置；电视只写文字。
 */
@Composable
fun ComposeDynamicScreen(nav: NavController, route: ComposeDynamicRoute) {
    val target = remember(route.repostId) { ComposeTarget.of(route.repostId) }
    val back: () -> Unit = { nav.popBackStack() }
    val title = stringResource(target.kind.title)
    when (val state = rememberComposer(target, onDone = back)) {
        ComposerLoad.LoggedOut -> LibraryLogin(title, nav)
        is ComposerLoad.Ready -> {
            val composer = state.composer
            if (LocalDeviceProfile.current.isTv) {
                TvComposer(composer, title)
            } else when (val layout = rememberBvPaneLayout(tabletFirst = 520.dp)) {
                BvPaneLayout.Single -> Column(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surface)
                        .statusBarsPadding()
                ) {
                    ComposeHeader(composer, title, onClose = back)
                    ScrollPane {
                        ComposeEditor(composer)
                        ComposeOptions(composer)
                    }
                }

                is BvPaneLayout.Split -> BvTwoPane(
                    layout,
                    Modifier.background(MaterialTheme.colorScheme.surface),
                    first = {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .statusBarsPadding()
                        ) {
                            ComposeHeader(composer, title, onClose = back)
                            ScrollPane { ComposeEditor(composer, bodyHeight = if (layout.vertical) 200.dp else 80.dp) }
                        }
                    },
                    second = {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .then(if (layout.vertical) Modifier.statusBarsPadding() else Modifier)
                                .padding(top = 12.dp)
                        ) {
                            ScrollPane { ComposeOptions(composer) }
                        }
                    },
                )
            }
            ComposeSheets(composer)
        }

        else -> Column(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
                .statusBarsPadding()
        ) {
            if (LocalDeviceProfile.current.isTv) SubPageTvTitle(title) else PlainHeader(title, back)
            LoadBody(state, nav)
        }
    }
}

/** 双面屏动态页的右屏：只写新动态，发完换一张空的。 */
@Composable
internal fun ComposePane(nav: NavController) {
    val target = remember { ComposeTarget(ComposeTarget.Kind.New) }
    when (val state = rememberComposer(target, onDone = null)) {
        ComposerLoad.LoggedOut -> SubPageLoginPrompt(onLogin = { nav.navigate(LoginRoute) })
        is ComposerLoad.Ready -> {
            val composer = state.composer
            Column(Modifier.fillMaxSize()) {
                ComposeHeader(composer, stringResource(target.kind.title), onClose = null)
                ScrollPane {
                    ComposeEditor(composer)
                    ComposeOptions(composer)
                }
            }
            ComposeSheets(composer)
        }

        else -> LoadBody(state, nav)
    }
}

private val ComposeTarget.Kind.title: Int
    get() = when (this) {
        ComposeTarget.Kind.New -> R.string.dynamic2_write
        ComposeTarget.Kind.Repost -> R.string.compose2_title_repost
        ComposeTarget.Kind.Edit -> R.string.compose2_title_edit
    }

/** 还没准备好：加载中、失败，或者这一条不能在这里改 */
@Composable
private fun LoadBody(state: ComposerLoad, nav: NavController) {
    when (state) {
        is ComposerLoad.Failed -> PageMessage(state.message, onRetry = state.retry)
        ComposerLoad.NotEditable -> NotEditable(nav)
        else -> FullPageLoading()
    }
}

@Composable
private fun NotEditable(nav: NavController) {
    CompositionLocalProvider(LocalLinkNavigator provides nav) {
        val links = rememberBvLinkOpener()
        Column(
            Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            Text(
                stringResource(R.string.compose2_not_editable),
                style = BvType.Body,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            BvButton(
                text = stringResource(R.string.compose2_open_center),
                onClick = { links.open("https://member.bilibili.com/platform/upload-manager/opus") },
                style = BvButtonStyle.Tonal,
            )
        }
    }
}

@Composable
private fun PlainHeader(title: String, onClose: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BvIconButton(
            icon = painterResource(R.drawable.ic_close_24),
            contentDescription = stringResource(R.string.ds_back),
            onClick = onClose,
        )
        Text(title, style = BvType.PaneTitle, color = MaterialTheme.colorScheme.onSurface)
    }
}

/** 关闭、标题、「草稿已存」、发布。 */
@Composable
private fun ComposeHeader(composer: Composer, title: String, onClose: (() -> Unit)?) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = if (onClose == null) 20.dp else 8.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onClose != null) {
            BvIconButton(
                icon = painterResource(R.drawable.ic_close_24),
                contentDescription = stringResource(R.string.ds_back),
                onClick = onClose,
            )
        }
        Text(title, style = BvType.PaneTitle, color = scheme.onSurface, maxLines = 1, modifier = Modifier.weight(1f))
        // 修改自己的动态不存盘，不能说已经存了
        if (!composer.draft.isEmpty && !composer.isEdit) {
            Text(
                stringResource(R.string.compose2_saved),
                style = BvType.Label,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        SendButton(composer)
    }
}

@Composable
private fun ScrollPane(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) { content() }
}

/** 电视：只写文字、表情和 @，下面是发布。 */
@Composable
private fun TvComposer(composer: Composer, title: String) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(composer) {
        withFrameNanos { }
        focus.tryRequestFocus()
    }
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        SubPageTvTitle(title)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 48.dp, end = 48.dp, top = 16.dp, bottom = 27.dp),
        ) {
            Column(
                Modifier.widthIn(max = 620.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                ComposeEditor(composer, focus = focus)
                if (composer.isRepost) ComposeOptions(composer)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SendButton(composer)
                    Text(
                        stringResource(R.string.compose2_tv_note),
                        style = BvType.Label,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
