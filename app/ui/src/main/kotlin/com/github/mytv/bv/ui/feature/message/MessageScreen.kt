package com.github.mytv.bv.ui.feature.message

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavController
import dev.aaa1115910.biliapi.entity.Picture
import dev.aaa1115910.biliapi.entity.message.ChatSession
import dev.aaa1115910.biliapi.entity.message.NoticeType
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.BvPaneLayout
import com.github.mytv.bv.ui.designsystem.adaptive.BvTwoPane
import com.github.mytv.bv.ui.designsystem.adaptive.rememberBvPaneLayout
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.feature.comment.LocalLinkNavigator
import com.github.mytv.bv.ui.feature.video.CommentPicturePreviewerHost
import com.github.mytv.bv.ui.feature.video.rememberCommentPictures
import com.github.mytv.bv.ui.feature.video.show
import com.github.mytv.bv.ui.navigation.ChatRoute
import com.github.mytv.bv.ui.navigation.LoginRoute
import com.github.mytv.bv.ui.navigation.NoticeRoute
import com.github.mytv.bv.viewmodel.message.ChatListViewModel
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

/** 从消息列表点进去的内容：一类通知，或一个会话。 */
internal sealed interface MessageDetail {
    /** 在列表里对应哪一项 */
    val key: String

    data class Notices(val type: NoticeType) : MessageDetail {
        override val key: String get() = "notice-${type.key}"
    }

    data class Chat(
        val talkerId: Long,
        val type: Int,
        val name: String,
        val avatar: String = "",
        /** 官方会话不能回复 */
        val isSystem: Boolean = false,
    ) : MessageDetail {
        override val key: String get() = "$type-$talkerId"
    }

    companion object {
        val Saver = listSaver<MessageDetail?, Any>(
            save = { detail ->
                when (detail) {
                    null -> emptyList()
                    is Notices -> listOf(detail.type.key)
                    is Chat -> listOf(detail.talkerId, detail.type, detail.name, detail.avatar, detail.isSystem)
                }
            },
            restore = { saved ->
                if (saved.size == 1) Notices(NoticeType.of(saved[0] as String))
                else Chat(saved[0] as Long, saved[1] as Int, saved[2] as String, saved[3] as String, saved[4] as Boolean)
            },
        )
    }
}

/** 消息页：四类通知和私信。手机、电视一次看一层，平板、折叠屏、双屏左边列表右边内容。 */
@Composable
fun MessagesScreen(nav: NavController) = MessageHost(nav, start = null)

/** 直接打开一类通知。放得下两栏时旁边仍然有列表。 */
@Composable
fun NoticeScreen(nav: NavController, route: NoticeRoute) =
    MessageHost(nav, start = MessageDetail.Notices(NoticeType.of(route.type)))

/** 直接打开和某个人的聊天，例如从 TA 的主页点「发私信」。 */
@Composable
fun ChatScreen(nav: NavController, route: ChatRoute) =
    MessageHost(nav, start = MessageDetail.Chat(route.mid, ChatSession.TYPE_USER, route.name))

/** @param start 直接打开的内容；单栏时从它返回就离开整个页面 */
@Composable
private fun MessageHost(nav: NavController, start: MessageDetail?) {
    val listVm: ChatListViewModel = koinViewModel()
    var detail by rememberSaveable(stateSaver = MessageDetail.Saver) { mutableStateOf(start) }
    // 返回列表时焦点回到刚才点开的那一项
    var lastOpened by rememberSaveable { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val pictures = rememberCommentPictures()
    val showPictures: (List<Picture>, Int) -> Unit = remember(pictures, scope) {
        { list, index -> scope.launch { pictures.show(list, index) } }
    }
    val panes = rememberBvPaneLayout(tabletFirst = 420.dp)
    val listVisible = panes is BvPaneLayout.Split || detail == null

    // 从聊天回到列表也刷新一次，最后一条消息和排序会变
    LifecycleResumeEffect(listVm, listVisible) {
        if (listVisible) listVm.refresh() else listVm.checkLogin()
        onPauseOrDispose { }
    }

    val onLogin: () -> Unit = { nav.navigate(LoginRoute) { launchSingleTop = true } }
    val home: @Composable () -> Unit = {
        MessageHome(
            vm = listVm,
            listState = listState,
            selected = detail?.key.takeIf { panes is BvPaneLayout.Split },
            focusKey = lastOpened,
            onOpen = { target ->
                lastOpened = target.key
                detail = target
                // 打开就算看过，聊天页会向服务器上报
                if (target is MessageDetail.Chat) listVm.onRead(target.key)
            },
            onBack = { nav.popBackStack() },
            onLogin = onLogin,
        )
    }
    val content: @Composable (MessageDetail, (() -> Unit)?) -> Unit = { target, onBack ->
        key(target.key) {
            if (!listVm.loggedIn) {
                Column(Modifier.fillMaxSize()) {
                    MessagePaneHeader(
                        title = when (target) {
                            is MessageDetail.Notices -> target.type.label()
                            is MessageDetail.Chat -> target.name
                        },
                        onBack = onBack,
                    )
                    LoginHint(onLogin)
                }
            } else {
                when (target) {
                    is MessageDetail.Notices -> NoticePane(target.type, onBack, showPictures)
                    is MessageDetail.Chat -> ChatPane(
                        chat = target,
                        listVm = listVm,
                        onBack = onBack,
                        onShowPictures = showPictures,
                        onRemoved = {
                            if (onBack != null) {
                                onBack()
                            } else {
                                detail = null
                            }
                        },
                    )
                }
            }
        }
    }

    CompositionLocalProvider(LocalLinkNavigator provides nav) {
        CommentPicturePreviewerHost(
            state = pictures,
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface),
        ) {
            val current = detail
            if (panes is BvPaneLayout.Split) {
                BvTwoPane(
                    layout = panes,
                    first = home,
                    second = {
                        CompositionLocalProvider(LocalPaneTouchesTop provides panes.vertical) {
                            Box(Modifier.fillMaxSize()) {
                                if (current != null) {
                                    content(current, null)
                                } else if (listVm.loggedIn) {
                                    PageMessage(
                                        stringResource(
                                            if (panes.vertical) R.string.message_pick else R.string.message_pick_top
                                        )
                                    )
                                }
                            }
                        }
                    },
                )
            } else if (current == null) {
                home()
            } else {
                val close: () -> Unit = {
                    if (start != null) {
                        nav.popBackStack()
                    } else {
                        detail = null
                    }
                }
                // 直接打开的那种交给系统返回，保留预测性返回动画
                BackHandler(enabled = start == null, onBack = close)
                content(current, close)
            }
        }
    }
}
