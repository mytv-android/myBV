package com.github.mytv.bv.ui.feature.message

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import dev.aaa1115910.biliapi.entity.Picture
import dev.aaa1115910.biliapi.entity.message.ChatContent
import dev.aaa1115910.biliapi.entity.message.ChatMessage
import dev.aaa1115910.biliapi.entity.message.ChatSent
import dev.aaa1115910.biliapi.entity.message.ChatSession
import dev.aaa1115910.biliapi.entity.reply.UploadedImage
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.repositories.CommentActionRepository
import dev.aaa1115910.biliapi.repositories.MessageRepository
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.AvatarShape
import com.github.mytv.bv.ui.designsystem.component.BvAvatar
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvConfirmDialog
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvIconButtonStyle
import com.github.mytv.bv.ui.designsystem.component.FullPageLoading
import com.github.mytv.bv.ui.designsystem.component.LoadMoreIndicator
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.designsystem.component.compactCount
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.comment.CommentDraftState
import com.github.mytv.bv.ui.feature.comment.ComposerField
import com.github.mytv.bv.ui.feature.comment.EmotePanel
import com.github.mytv.bv.ui.feature.comment.ensureLogin
import com.github.mytv.bv.ui.feature.comment.readPickedImage
import com.github.mytv.bv.ui.feature.comment.rememberBvLinkOpener
import com.github.mytv.bv.ui.feature.home.LoadMoreEffect
import com.github.mytv.bv.ui.navigation.LocalWriteGate
import com.github.mytv.bv.ui.navigation.userMessage
import com.github.mytv.bv.viewmodel.message.ChatListViewModel
import com.github.mytv.bv.viewmodel.message.ChatViewModel
import kotlinx.coroutines.delay
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import java.util.UUID

/** 开着聊天时多久检查一次新消息 */
private const val SYNC_INTERVAL_MS = 15_000L

/** 两条消息隔这么久才显示一次时间 */
private const val TIME_GAP_SECONDS = 300L

/** 没发出去的话按账号和对方分开放，App 没退出就一直在。 */
private object ChatDrafts {
    private val drafts = HashMap<Pair<Long, Long>, CommentDraftState>()

    fun of(mid: Long, talkerId: Long): CommentDraftState =
        drafts.getOrPut(mid to talkerId) { CommentDraftState() }
}

/** 一条消息，加上列表里要用的编号和是否显示时间。 */
private class ChatItem(val key: String, val message: ChatMessage, val showTime: Boolean)

/** 从新到旧排（列表是倒着的）。服务器偶尔重复下发同一条，编号重复时补上序号。 */
private fun chatItems(messages: List<ChatMessage>): List<ChatItem> {
    val seen = HashSet<Long>()
    return messages.mapIndexed { index, message ->
        val previous = messages.getOrNull(index - 1)
        ChatItem(
            key = if (seen.add(message.key)) "${message.key}" else "${message.key}-$index",
            message = message,
            showTime = previous == null || message.time - previous.time > TIME_GAP_SECONDS,
        )
    }.asReversed()
}

/**
 * 和一个人的聊天。官方会话和粉丝团只能看。
 *
 * @param onRemoved 从右上角菜单删掉了这个会话
 */
@Composable
internal fun ChatPane(
    chat: MessageDetail.Chat,
    listVm: ChatListViewModel,
    onBack: (() -> Unit)?,
    onShowPictures: (List<Picture>, Int) -> Unit,
    onRemoved: () -> Unit,
) {
    val vm: ChatViewModel = koinViewModel()
    val links = rememberBvLinkOpener()
    val isTv = LocalDeviceProfile.current.isTv
    val scheme = MaterialTheme.colorScheme
    val listState = rememberLazyListState()
    val latest = remember { FocusRequester() }
    val composer = remember { FocusRequester() }
    val sessionMenu = remember { ChatMenuState() }
    val messageMenu = remember { MessageMenuState() }

    LaunchedEffect(chat.key) { vm.open(chat.talkerId, chat.type) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(vm, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                vm.sync()
                delay(SYNC_INTERVAL_MS)
            }
        }
    }

    // 刚换过来的第一帧里还是上一个人的消息
    val ready = vm.talkerId == chat.talkerId && vm.type == chat.type
    val rows by remember(vm) { derivedStateOf { chatItems(vm.messages) } }
    val hasMessages = ready && rows.isNotEmpty()
    val settled = ready && !vm.loading && vm.error == null
    val isGroup = chat.type == ChatSession.TYPE_GROUP
    val readOnly = chat.isSystem || isGroup
    if (isTv) {
        // 先落在最新一条消息上，不一进来就弹键盘
        LaunchedEffect(settled) {
            if (settled && (rows.isEmpty() || !latest.focusSoon())) composer.focusSoon()
        }
    }
    LaunchedEffect(rows.firstOrNull()?.key) {
        // 自己发的，或者本来就停在最新处：跟到最新一条
        val newest = rows.firstOrNull()?.message ?: return@LaunchedEffect
        if (newest.senderMid == vm.myMid || listState.firstVisibleItemIndex <= 1) listState.animateScrollToItem(0)
    }
    listState.LoadMoreEffect { if (!vm.olderFailed) vm.loadOlder() }

    Column(
        Modifier
            .fillMaxSize()
            .background(scheme.surface)
    ) {
        val peer = vm.peer.takeIf { ready }
        val name = peer?.name.orEmpty().ifBlank { chat.name }.ifBlank { chat.talkerId.toString() }
        MessagePaneHeader(
            title = name,
            onBack = onBack,
            leading = {
                BvAvatar(
                    peer?.face.orEmpty().ifBlank { chat.avatar },
                    size = 40.dp,
                    fallbackText = name,
                    shape = AvatarShape.Sunny,
                )
            },
            subtitle = when {
                chat.isSystem -> stringResource(R.string.message_system_chat)
                isGroup -> stringResource(R.string.message_group_chat)
                peer != null -> stringResource(R.string.message_fans, compactCount(peer.fans))
                else -> null
            },
        ) {
            val session = listVm.sessions.firstOrNull { it.key == chat.key }
            if (session != null) {
                BvIconButton(
                    icon = painterResource(R.drawable.ic_more_vert_24),
                    contentDescription = stringResource(R.string.ds_more),
                    onClick = { sessionMenu.open = session },
                )
            } else if (!readOnly) {
                // 直接打开的聊天没有会话信息，不知道是否置顶、免打扰，只给主页入口
                BvIconButton(
                    icon = painterResource(R.drawable.ic_person_outlined_24),
                    contentDescription = stringResource(R.string.message_open_space),
                    onClick = { links.openUser(chat.talkerId) },
                )
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            when {
                ready && vm.error != null && !hasMessages ->
                    PageMessage(vm.error?.userMessage().orEmpty(), onRetry = { vm.load() })

                !hasMessages && !settled -> FullPageLoading()
                !hasMessages -> PageMessage(stringResource(R.string.message_empty))
                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    reverseLayout = true,
                    contentPadding = PaddingValues(horizontal = if (isTv) 48.dp else 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    itemsIndexed(
                        items = rows,
                        key = { _, row -> row.key },
                        contentType = { _, row -> row.message.content::class.simpleName },
                    ) { index, row ->
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (row.showTime) CenterNote(fullTime(row.message.time))
                            ChatMessageItem(
                                message = row.message,
                                mine = row.message.senderMid == vm.myMid,
                                emotes = vm.emotes,
                                links = links,
                                onShowPicture = { image ->
                                    onShowPictures(
                                        listOf(
                                            Picture(image.url, image.width, image.height, UUID.randomUUID().toString())
                                        ),
                                        0,
                                    )
                                },
                                onMenu = { messageMenu.open = row.message },
                                modifier = if (index == 0) Modifier.focusRequester(latest) else Modifier,
                            )
                        }
                    }
                    if (vm.loadingOlder) {
                        item(key = "loadingOlder") { LoadMoreIndicator() }
                    } else if (vm.olderFailed) {
                        item(key = "olderFailed") {
                            Column(
                                Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CenterNote(stringResource(R.string.message_older_failed))
                                BvButton(stringResource(R.string.ds_retry), onClick = { vm.loadOlder() })
                            }
                        }
                    }
                }
            }
        }
        if (readOnly) {
            Box(
                Modifier
                    .navigationBarsPadding()
                    .padding(vertical = 12.dp)
            ) { CenterNote(stringResource(R.string.message_read_only)) }
        } else if (ready) {
            ChatInputBar(vm = vm, talkerId = chat.talkerId, name = name, focus = composer)
        }
    }

    ChatMenuHost(sessionMenu, listVm, onRemoved = { onRemoved() })
    MessageMenuHost(messageMenu, vm, links, onShowPictures)
}

/** 居中的灰字：时间、撤回提示、系统提示。 */
@Composable
internal fun CenterNote(text: String) {
    if (text.isBlank()) return
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 24.dp),
            style = BvType.Label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * 底部输入栏。发送失败时文字留在输入框里、写明原因，不自动重发；
 * 发送途中离开聊天也会发完，结果用底部提示告诉用户。
 */
@Composable
private fun ChatInputBar(vm: ChatViewModel, talkerId: Long, name: String, focus: FocusRequester) {
    val context = LocalContext.current
    val gate = LocalWriteGate.current
    val messages = LocalBvMessages.current
    val keyboard = LocalSoftwareKeyboardController.current
    val repository: MessageRepository = koinInject()
    val uploader: CommentActionRepository = koinInject()
    val isTv = LocalDeviceProfile.current.isTv
    val scheme = MaterialTheme.colorScheme
    // 打开聊天时的账号，中途换号就不发
    val account = remember { WriteAccount(vm.myMid) }
    val draft = remember { ChatDrafts.of(account.mid, talkerId) }
    var emoting by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf<Uri?>(null) }
    // 没发出去的图，点重试再选一次就能发
    var failedImage by remember { mutableStateOf<Uri?>(null) }
    val shown = remember { booleanArrayOf(true) }
    DisposableEffect(Unit) { onDispose { shown[0] = false } }
    val keptDraft = stringResource(R.string.message_failed_keep_draft)
    val imageFailed = stringResource(R.string.message_image_failed)

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) picked = uri
    }
    BackHandler(enabled = emoting) { emoting = false }

    fun showToast(sent: ChatSent?) {
        sent?.toast?.takeIf { it.isNotBlank() }?.let { messages.show(it, durationMs = 5_000L) }
    }

    fun sendText() {
        val text = draft.field.text
        if (sending || text.isBlank()) return
        if (!gate.ensureLogin()) return
        sending = true
        error = null
        failedImage = null
        var sent: ChatSent? = null
        gate.run(
            account = account,
            showError = false,
            onResult = { failure ->
                sending = false
                if (failure == null) {
                    // 发送途中可能接着写了下一句，只去掉发出去的那段
                    val rest = draft.field.text.removePrefix(text)
                    draft.field = TextFieldValue(rest, TextRange(rest.length))
                    vm.onSent(talkerId, sent?.key ?: 0L, ChatContent.Text(text))
                    showToast(sent)
                } else {
                    error = failure.userMessage()
                    if (!shown[0]) messages.show(keptDraft + failure.userMessage(), durationMs = 6_000L)
                }
            },
        ) { current -> sent = repository.sendText(current, talkerId, text) }
    }

    fun sendImage(uri: Uri) {
        if (sending) return
        if (!gate.ensureLogin()) return
        sending = true
        error = null
        failedImage = null
        var sent: ChatSent? = null
        var uploaded: UploadedImage? = null
        gate.run(
            account = account,
            showError = false,
            onResult = { failure ->
                sending = false
                if (failure == null) {
                    uploaded?.let {
                        vm.onSent(talkerId, sent?.key ?: 0L, ChatContent.Image(it.url, it.width, it.height))
                    }
                    showToast(sent)
                } else {
                    error = imageFailed + failure.userMessage()
                    failedImage = uri
                    if (!shown[0]) messages.show(imageFailed + failure.userMessage(), durationMs = 6_000L)
                }
            },
        ) { current ->
            val image = context.readPickedImage(uri, MessageRepository.MAX_IMAGE_BYTES)
            val result = uploader.uploadImage(current, image.name, image.bytes, image.mimeType, "im")
            uploaded = result
            sent = repository.sendImage(current, talkerId, result, image.format)
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .background(scheme.surfaceContainer)
            .navigationBarsPadding()
            .imePadding()
            .padding(
                if (isTv) PaddingValues(start = 48.dp, top = 8.dp, end = 48.dp, bottom = 27.dp)
                else PaddingValues(8.dp)
            )
    ) {
        val status = error ?: if (sending) stringResource(R.string.message_sending) else null
        if (status != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    status,
                    modifier = Modifier.weight(1f),
                    style = BvType.Label,
                    color = if (error != null) scheme.error else scheme.onSurfaceVariant,
                )
                failedImage?.let { uri ->
                    BvButton(
                        stringResource(R.string.ds_retry),
                        onClick = { picked = uri },
                        style = BvButtonStyle.Tonal,
                    )
                }
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            // 电视上没有相册
            if (!isTv) {
                BvIconButton(
                    icon = painterResource(R.drawable.ic_image_24),
                    contentDescription = stringResource(R.string.message_pick_image),
                    onClick = {
                        pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    size = 44.dp,
                    enabled = !sending,
                )
            }
            BvIconButton(
                icon = painterResource(R.drawable.ic_mood_24),
                contentDescription = stringResource(R.string.message_emote),
                onClick = {
                    emoting = !emoting
                    if (emoting) keyboard?.hide()
                },
                modifier = Modifier.focusRequester(focus),
                style = if (emoting) BvIconButtonStyle.SecondaryTonal else BvIconButtonStyle.Standard,
                size = 44.dp,
            )
            ComposerField(
                draft = draft,
                hint = stringResource(R.string.message_hint),
                enabled = true,
                onPress = { emoting = false },
                modifier = Modifier.weight(1f),
                minHeight = 20.dp,
                maxLines = 5,
            )
            BvIconButton(
                icon = painterResource(R.drawable.ic_send_filled_24),
                contentDescription = stringResource(R.string.common_send),
                onClick = ::sendText,
                style = BvIconButtonStyle.Filled,
                size = 44.dp,
                enabled = !sending && draft.field.text.isNotBlank(),
            )
        }
        if (emoting) {
            EmotePanel(onPick = { draft.insert(it.text) }, modifier = Modifier.padding(top = 8.dp))
        }
    }

    picked?.let { uri ->
        BvConfirmDialog(
            title = stringResource(R.string.message_send_image_title),
            text = stringResource(R.string.message_send_to, name),
            confirmText = stringResource(R.string.common_send),
            danger = false,
            onConfirm = { sendImage(uri) },
            onDismiss = { picked = null },
            extra = {
                AsyncImage(
                    model = uri,
                    contentDescription = stringResource(R.string.message_picture),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .clip(RoundedCornerShape(16.dp)),
                )
            },
        )
    }
}
