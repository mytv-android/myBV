package com.github.mytv.bv.ui.feature.compose

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvMessages
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.feature.comment.DraftPicture
import com.github.mytv.bv.ui.feature.comment.ensureLogin
import com.github.mytv.bv.ui.navigation.LocalWriteGate
import com.github.mytv.bv.ui.navigation.WriteGate
import com.github.mytv.bv.ui.navigation.userMessage
import com.github.mytv.bv.util.AppScope
import com.github.mytv.bv.util.plainText
import com.github.mytv.bv.viewmodel.dynamic.DynamicChange
import com.github.mytv.bv.viewmodel.dynamic.DynamicMarks
import dev.aaa1115910.biliapi.entity.reply.CommentDraft
import dev.aaa1115910.biliapi.entity.reply.UploadedImage
import dev.aaa1115910.biliapi.entity.user.DynamicAdditional
import dev.aaa1115910.biliapi.entity.user.DynamicItem
import dev.aaa1115910.biliapi.entity.user.DynamicPost
import dev.aaa1115910.biliapi.entity.user.DynamicReplyRule
import dev.aaa1115910.biliapi.entity.user.DynamicTextNode
import dev.aaa1115910.biliapi.entity.user.DynamicType
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.http.entity.BiliApiException
import dev.aaa1115910.biliapi.http.entity.BiliErrorKind
import dev.aaa1115910.biliapi.repositories.CommentActionRepository
import dev.aaa1115910.biliapi.repositories.DynamicRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

internal enum class ComposePanel { None, Emote, Mention }

internal enum class ComposeSheet { Topic, Vote, Schedule, Audience, Reply, Discard }

/** 线上的内容和开始修改时不一样了 */
private class EditConflictException(message: String) : Exception(message)

/** 定时发布的时间是不是在允许的范围里，[seconds] 是秒 */
internal fun canScheduleAt(seconds: Long): Boolean =
    seconds - System.currentTimeMillis() / 1000L in DynamicPost.MIN_DELAY..DynamicPost.MAX_DELAY

/**
 * 正在写的一条。发不出去时内容留着，写明原因，不自动重发；
 * 传过的图片、建好的投票都记着，重发时不会再来一遍。发送途中离开页面也会发完，结果用底部提示告诉用户。
 */
@Stable
internal class Composer(
    val target: ComposeTarget,
    val account: WriteAccount,
    val draft: ComposeDraft,
    /** 被转发的那条 */
    val source: DynamicItem?,
    restored: Boolean,
    private val context: Context,
    private val gate: WriteGate,
    private val messages: BvMessages,
    private val repository: DynamicRepository,
    private val comments: CommentActionRepository,
    private val scope: CoroutineScope,
) {
    val isEdit: Boolean get() = target.kind == ComposeTarget.Kind.Edit
    val isRepost: Boolean
        get() = target.kind == ComposeTarget.Kind.Repost || draft.original?.type == DynamicType.Forward

    val sending: Boolean get() = draft.sending

    /** 正在传第几张 */
    var uploading by mutableIntStateOf(0)
        private set

    /** 刚选的图还在复制 */
    var copying by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)

    /** 别处改过，要重新载入才能接着改 */
    var conflict by mutableStateOf(false)
        private set

    /** 打开时就有上次没发的内容 */
    var restored by mutableStateOf(restored)
    var panel by mutableStateOf(ComposePanel.None)
    var sheet by mutableStateOf<ComposeSheet?>(null)

    internal var shown = true

    /** 丢掉之后重新开始写 */
    internal var restart: () -> Unit = {}

    val canSend: Boolean
        get() {
            if (sending || copying || conflict || draft.title.trim().length > DynamicPost.MAX_TITLE) return false
            return isRepost || draft.body.field.text.isNotBlank() || draft.body.pictures.isNotEmpty() || draft.vote != null
        }

    suspend fun save() {
        if (!draft.closed) ComposeDrafts.save(account.mid, target, draft)
    }

    fun addPictures(uris: List<Uri>) {
        val room = DynamicPost.MAX_PICTURES - draft.body.pictures.size
        if (uris.isEmpty() || room <= 0) return
        copying = true
        error = null
        scope.launch {
            try {
                uris.take(room).forEach { draft.body.pictures.add(ComposeDrafts.copyPicture(context, it)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.userMessage()
            } finally {
                copying = false
            }
        }
    }

    fun movePicture(picture: DraftPicture, by: Int) {
        val list = draft.body.pictures
        val from = list.indexOf(picture)
        val to = from + by
        if (from < 0 || to !in list.indices) return
        list.removeAt(from)
        list.add(to, picture)
    }

    /** 「仅自己可见」的不能定时 */
    fun setOnlySelf(onlySelf: Boolean) {
        draft.onlySelf = onlySelf
        if (onlySelf) draft.publishAt = null
    }

    /** 丢掉写的内容，从头来 */
    fun discard() {
        draft.closed = true
        AppScope.launch {
            ComposeDrafts.discard(context, account.mid, target)
            restart()
        }
    }

    fun send() {
        if (!canSend || !gate.ensureLogin()) return
        val publishAt = draft.publishAt
        if (publishAt != null && !canScheduleAt(publishAt)) {
            error = context.getString(R.string.compose2_schedule_expired)
            return
        }
        draft.sending = true
        error = null
        var submitted = false
        var commentError: Throwable? = null
        gate.run(
            account = account,
            showError = false,
            onResult = { failure ->
                draft.sending = false
                uploading = 0
                if (failure == null) succeed(commentError) else fail(failure, submitted)
            },
        ) { current ->
            val pictures = uploadPictures(current)
            val vote = draft.vote
            if (vote != null && vote.id == 0L) {
                vote.draft?.let { vote.id = repository.createVote(current, it) }
            }
            save()
            val post = buildPost(pictures)
            if (isEdit) {
                checkOnline()
                submitted = true
                repository.edit(current, target.id, post)
            } else {
                submitted = true
                repository.publish(current, post)
            }
            if (target.kind == ComposeTarget.Kind.Repost && draft.alsoComment) {
                try {
                    comment(current)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // 转发已经成功了，不能当成整件事失败
                    commentError = e
                }
            }
        }
    }

    private suspend fun uploadPictures(account: WriteAccount): List<UploadedImage> {
        val uploaded = draft.body.pictures.toList().mapIndexed { index, picture ->
            picture.uploaded ?: run {
                uploading = index + 1
                val image = ComposeDrafts.readPicture(picture.uri)
                comments.uploadImage(account, image.name, image.bytes, image.mimeType).also { picture.uploaded = it }
            }
        }
        uploading = 0
        return uploaded
    }

    private fun buildPost(pictures: List<UploadedImage>): DynamicPost {
        val text = draft.body.field.text.trim()
        val nodes = ArrayList(composeNodes(text, draft.body.mentions.toMap(), draft.emotes.toList()))
        if (nodes.isEmpty() && target.kind == ComposeTarget.Kind.Repost) {
            nodes.add(DynamicTextNode(DynamicTextNode.Kind.Text, context.getString(R.string.compose2_repost_default)))
        }
        draft.vote?.let { nodes.add(DynamicTextNode(DynamicTextNode.Kind.Vote, it.title, target = it.id.toString())) }
        val original = draft.original
        return DynamicPost(
            nodes = nodes,
            title = draft.title,
            pictures = pictures,
            topic = draft.topic,
            onlySelf = if (original != null) DynamicMarks.isOnlySelf(original) else draft.onlySelf,
            reply = if (original != null) DynamicReplyRule.Open else draft.reply,
            publishAt = if (original != null) null else draft.publishAt,
            repostId = if (original != null) original.orig?.id else target.id.takeIf { target.kind == ComposeTarget.Kind.Repost },
        )
    }

    /** 提交修改之前再读一次，线上变过就不覆盖 */
    private suspend fun checkOnline() {
        val now = repository.getDetail(target.id)
        if (now.fingerprint() != draft.original?.fingerprint()) {
            throw EditConflictException(context.getString(R.string.compose2_edit_conflict))
        }
    }

    private suspend fun comment(account: WriteAccount) {
        val item = source ?: return
        val text = draft.body.field.text.substringBefore("//@").trim()
            .ifEmpty { context.getString(R.string.compose2_repost_default) }
        comments.publish(
            account,
            CommentDraft(
                oid = item.commentId,
                type = item.commentType,
                message = text,
                mentions = draft.body.mentions.filterKeys { "@$it" in text },
            ),
        )
    }

    private fun succeed(commentError: Throwable?) {
        draft.closed = true
        val scheduled = !isEdit && draft.publishAt != null
        messages.show(
            when {
                commentError != null ->
                    context.getString(R.string.compose2_reposted_comment_failed, commentError.userMessage())

                isEdit -> context.getString(R.string.compose2_edited)
                scheduled -> context.getString(R.string.compose2_scheduled)
                target.kind == ComposeTarget.Kind.Repost -> context.getString(R.string.compose2_reposted)
                else -> context.getString(R.string.compose2_published)
            },
            durationMs = if (commentError == null) 3_000L else 6_000L,
        )
        if (!scheduled) DynamicMarks.changed(if (isEdit) DynamicChange.Edited(target.id) else DynamicChange.Published)
        AppScope.launch {
            ComposeDrafts.discard(context, account.mid, target)
            draft.done = true
        }
    }

    private fun fail(failure: Throwable, submitted: Boolean) {
        conflict = failure is EditConflictException
        val kind = (failure as? BiliApiException)?.kind
        // 请求发出去了却没等到结果，可能已经成功
        val unsure = submitted && (kind == null || kind == BiliErrorKind.Network || kind == BiliErrorKind.Server)
        val reason = failure.userMessage()
        error = if (unsure) context.getString(R.string.compose2_failed_unsure, reason) else reason
        if (!shown) {
            messages.show(context.getString(R.string.compose2_failed_keep_draft, reason), durationMs = 6_000L)
        }
    }
}

/** 用来判断线上有没有变过：文字、图片、话题、投票。 */
private fun DynamicItem.fingerprint(): List<Any?> = listOf(
    plainText(),
    draw?.images.orEmpty().map { it.url.substringAfterLast('/') },
    topic?.id,
    (additional as? DynamicAdditional.Vote)?.id,
    orig?.id,
)

/** 能原样读回来再写回去的才在这里改，其余的会丢东西，到创作中心改。 */
private fun DynamicItem.canEditHere(): Boolean {
    val plainType = type == DynamicType.Word || type == DynamicType.Draw || type == DynamicType.Forward
    val plainCard = additional == null || additional is DynamicAdditional.Vote
    return editable && !folded && plainType && plainCard &&
        nodes.none { it.kind == DynamicTextNode.Kind.Link || it.kind == DynamicTextNode.Kind.Goods }
}

/** 把线上的内容填进来改 */
private fun ComposeDraft.fill(item: DynamicItem) {
    original = item
    body.mentions.clear()
    body.pictures.clear()
    emotes.clear()
    setText(absorb(item.nodes).ifEmpty { if (item.nodes.isEmpty()) item.word?.text ?: item.draw?.text.orEmpty() else "" })
    title = item.draw?.title.orEmpty()
    topic = item.topic
    val voteNode = item.nodes.firstOrNull { it.kind == DynamicTextNode.Kind.Vote }
    val attached = item.additional as? DynamicAdditional.Vote
    val voteId = voteNode?.target?.toLongOrNull() ?: attached?.id ?: 0L
    vote = if (voteId > 0L) ComposeVote(attached?.title ?: voteNode?.text.orEmpty(), draft = null, id = voteId) else null
    item.draw?.images.orEmpty().forEach { picture ->
        body.pictures.add(
            DraftPicture(Uri.parse(picture.url)).apply {
                uploaded = UploadedImage(picture.url, picture.width, picture.height, 0f)
            }
        )
    }
    baseline = snapshot()
}

/** 转发一条转发：先把那个人说的话接上，光标放在最前面 */
private fun ComposeDraft.quote(item: DynamicItem) {
    val author = item.author
    if (item.type != DynamicType.Forward || author.author.isBlank()) return
    val words = if (item.nodes.isEmpty()) item.word?.text.orEmpty() else absorb(item.nodes)
    body.mentions[author.author] = author.mid
    preset = "//@${author.author}:${words.trim()}"
    setText(preset, cursor = 0)
}

internal sealed interface ComposerLoad {
    data object LoggedOut : ComposerLoad
    data object Loading : ComposerLoad

    /** 这一条只能到创作中心改 */
    data object NotEditable : ComposerLoad
    data class Failed(val message: String, val retry: () -> Unit) : ComposerLoad
    data class Ready(val composer: Composer) : ComposerLoad
}

/**
 * 读出草稿和要转发、要修改的那条，准备好了返回 [ComposerLoad.Ready]。
 *
 * @param onDone 发出去之后离开这一页；为 null 时留在原处，换一张空的
 */
@Composable
internal fun rememberComposer(target: ComposeTarget, onDone: (() -> Unit)?): ComposerLoad {
    val context = LocalContext.current
    val gate = LocalWriteGate.current
    val messages = LocalBvMessages.current
    val repository: DynamicRepository = koinInject()
    val comments: CommentActionRepository = koinInject()
    val scope = rememberCoroutineScope()
    var account by remember { mutableStateOf<WriteAccount?>(null) }
    var generation by remember { mutableIntStateOf(0) }
    var state by remember(target) { mutableStateOf<ComposerLoad>(ComposerLoad.Loading) }

    LifecycleResumeEffect(gate) {
        if (gate.isLoggedIn) gate.withLogin { account = it } else account = null
        onPauseOrDispose { }
    }
    LaunchedEffect(target, account, generation) {
        val by = account
        if (by == null) {
            state = if (gate.isLoggedIn) ComposerLoad.Loading else ComposerLoad.LoggedOut
            return@LaunchedEffect
        }
        state = ComposerLoad.Loading
        state = try {
            val draft = ComposeDrafts.of(by.mid, target)
            var source: DynamicItem? = null
            var restored = !draft.isEmpty
            when (target.kind) {
                ComposeTarget.Kind.New -> Unit
                ComposeTarget.Kind.Repost -> {
                    val item = ComposeDrafts.source(target.id)
                        ?: withContext(Dispatchers.IO) { repository.getDetail(target.id) }
                    if (!restored) draft.quote(item)
                    source = item
                }

                ComposeTarget.Kind.Edit -> {
                    val item = withContext(Dispatchers.IO) { repository.getDetail(target.id) }
                    if (!item.canEditHere()) {
                        state = ComposerLoad.NotEditable
                        return@LaunchedEffect
                    }
                    restored = draft.original != null && draft.snapshot() != draft.baseline
                    if (!restored) draft.fill(item)
                    source = item.orig
                }
            }
            ComposerLoad.Ready(
                Composer(target, by, draft, source, restored, context, gate, messages, repository, comments, scope)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ComposerLoad.Failed(e.userMessage()) { generation++ }
        }
    }

    val composer = (state as? ComposerLoad.Ready)?.composer
    if (composer != null) {
        val latestOnDone by rememberUpdatedState(onDone)
        SideEffect { composer.restart = { generation++ } }
        LaunchedEffect(composer.draft.done) {
            if (!composer.draft.done) return@LaunchedEffect
            val leave = latestOnDone
            if (leave != null) leave() else generation++
        }
        LaunchedEffect(composer) {
            snapshotFlow { composer.draft.snapshot() }.drop(1).collectLatest {
                delay(800)
                composer.save()
            }
        }
        DisposableEffect(composer) {
            onDispose {
                composer.shown = false
                AppScope.launch { composer.save() }
            }
        }
    }
    return state
}
