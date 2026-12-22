package com.github.mytv.bv.ui.feature.compose

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.github.mytv.bv.ui.feature.comment.CommentDraftState
import com.github.mytv.bv.ui.feature.comment.DraftPicture
import com.github.mytv.bv.ui.feature.comment.PickedImage
import com.github.mytv.bv.ui.feature.comment.readPickedImage
import com.github.mytv.bv.util.DynamicPrefs
import dev.aaa1115910.biliapi.entity.reply.UploadedImage
import dev.aaa1115910.biliapi.entity.user.DynamicItem
import dev.aaa1115910.biliapi.entity.user.DynamicPost
import dev.aaa1115910.biliapi.entity.user.DynamicReplyRule
import dev.aaa1115910.biliapi.entity.user.DynamicTextNode
import dev.aaa1115910.biliapi.entity.user.DynamicTopic
import dev.aaa1115910.biliapi.entity.user.VoteDraft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.util.UUID

/** 单张图片最大 16 MB */
internal const val MAX_PICTURE_BYTES = 16L * 1024 * 1024

/** 写的是哪一种：新动态、转发、改自己的。[id] 是被转发或被修改的那条 */
internal data class ComposeTarget(val kind: Kind, val id: String = "") {
    enum class Kind { New, Repost, Edit }

    companion object {
        /** 路由里只有一个字符串：空的是新动态，[ComposeDrafts.EDIT_PREFIX] 开头是修改，其余是转发 */
        fun of(repostId: String): ComposeTarget = when {
            repostId.isEmpty() -> ComposeTarget(Kind.New)
            repostId.startsWith(ComposeDrafts.EDIT_PREFIX) ->
                ComposeTarget(Kind.Edit, repostId.removePrefix(ComposeDrafts.EDIT_PREFIX))

            else -> ComposeTarget(Kind.Repost, repostId)
        }
    }
}

/** 动态里带的投票。[id] 大于 0 表示已经在服务器上建好，重发时不再建一次。 */
@Stable
internal class ComposeVote(val title: String, val draft: VoteDraft?, id: Long = 0L) {
    var id by mutableStateOf(id)
}

/** 还没发出去的内容。 */
@Stable
internal class ComposeDraft {
    /** 正文、@ 过的人和图片 */
    val body = CommentDraftState()

    /** 从面板里插入过的表情，发布时据此认出来 */
    val emotes = mutableStateListOf<String>()
    var title by mutableStateOf("")
    var topic by mutableStateOf<DynamicTopic?>(null)
    var vote by mutableStateOf<ComposeVote?>(null)
    var onlySelf by mutableStateOf(false)
    var reply by mutableStateOf(DynamicReplyRule.Open)

    /** 定时发布的时间，秒 */
    var publishAt by mutableStateOf<Long?>(null)

    /** 转发的同时发一条评论 */
    var alsoComment by mutableStateOf(false)

    /** 正在发。放在草稿上，转屏后重建的页面也知道，不会再发一次 */
    var sending by mutableStateOf(false)

    /** 已经发出去了，正在显示它的页面该收尾了 */
    var done by mutableStateOf(false)

    /** 发完或丢弃之后不再存盘 */
    var closed = false

    /** 开始修改时线上的那一版，提交前用它比对 */
    var original: DynamicItem? = null

    /** 转发时预先填好的原话，只有它不算写过东西 */
    var preset = ""

    /** 修改之前填进来的内容，和它一样就是没动过 */
    var baseline: SavedDraft? = null

    val isEmpty: Boolean
        get() = (body.field.text.isBlank() || body.field.text == preset) && body.pictures.isEmpty() &&
            title.isBlank() && topic == null && vote == null

    fun setText(text: String, cursor: Int = text.length) {
        body.field = TextFieldValue(text, TextRange(cursor.coerceIn(0, text.length)))
    }

    /** 记下 [nodes] 里 @ 的人和表情，返回拼好的文字。投票另外存，不放进文字里 */
    fun absorb(nodes: List<DynamicTextNode>): String {
        nodes.forEach { node ->
            when (node.kind) {
                DynamicTextNode.Kind.At -> node.target.toLongOrNull()?.let { body.mentions[node.text.trim().removePrefix("@")] = it }
                DynamicTextNode.Kind.Emoji -> if (node.text !in emotes) emotes.add(node.text)
                else -> Unit
            }
        }
        return nodes.filter { it.kind != DynamicTextNode.Kind.Vote }.joinToString("") { it.text }
    }
}

@Serializable
internal data class SavedDraft(
    val text: String,
    val title: String = "",
    val mentions: Map<String, Long> = emptyMap(),
    val emotes: List<String> = emptyList(),
    val pictures: List<SavedPicture> = emptyList(),
    val topicId: Long = 0L,
    val topicName: String = "",
    val vote: SavedVote? = null,
    val onlySelf: Boolean = false,
    val reply: String = DynamicReplyRule.Open.name,
    val publishAt: Long? = null,
    val alsoComment: Boolean = false,
)

@Serializable
internal data class SavedPicture(
    val uri: String,
    /** 已经传上去的结果，空的还没传 */
    val url: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val size: Float = 0f,
)

@Serializable
internal data class SavedVote(
    val id: Long,
    val title: String,
    val desc: String = "",
    val options: List<String> = emptyList(),
    val maxChoices: Int = 1,
    val durationSeconds: Long = 0L,
)

/**
 * 没发出去的动态，按账号和目标（新动态、转发哪条）分开放，退出 App 也在。
 * 修改自己动态的内容只留在内存里：过几天再打开，线上多半已经不是那一版了。
 */
internal object ComposeDrafts {
    const val EDIT_PREFIX = "edit:"
    private const val MAX_SAVED = 20
    private const val PICTURE_DIR = "dynamic_drafts"

    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()
    private val drafts = HashMap<String, ComposeDraft>()
    private var saved: LinkedHashMap<String, SavedDraft>? = null

    /** 从卡片点「转发」时带过来的原动态，省得再读一次 */
    private var source: DynamicItem? = null

    fun keepSource(item: DynamicItem) {
        source = item
    }

    fun source(id: String): DynamicItem? = source?.takeIf { it.id == id }

    private fun keyOf(mid: Long, target: ComposeTarget) = "$mid/${target.kind.name}/${target.id}"

    suspend fun of(mid: Long, target: ComposeTarget): ComposeDraft {
        val key = keyOf(mid, target)
        drafts[key]?.let { return it }
        val stored = if (target.kind == ComposeTarget.Kind.Edit) null else stored()[key]
        return drafts.getOrPut(key) { stored?.restore() ?: ComposeDraft() }
    }

    /** 存到磁盘。空的草稿不留。 */
    suspend fun save(mid: Long, target: ComposeTarget, draft: ComposeDraft) {
        if (target.kind == ComposeTarget.Kind.Edit) return
        val key = keyOf(mid, target)
        val snapshot = if (draft.isEmpty) null else draft.snapshot()
        update { all ->
            // 重新放到最后，超过上限时先丢最久没动的
            all.remove(key)
            if (snapshot != null) all[key] = snapshot
            while (all.size > MAX_SAVED) all.remove(all.keys.first())
        }
    }

    suspend fun discard(context: Context, mid: Long, target: ComposeTarget) {
        val key = keyOf(mid, target)
        drafts.remove(key)
        update { it.remove(key) }
        val used = stored().values.flatMap { saved -> saved.pictures.map { it.uri } }.toSet() +
            drafts.values.flatMap { draft -> draft.body.pictures.map { it.uri.toString() } }
        withContext(Dispatchers.IO) { sweep(context, used) }
    }

    private suspend fun stored(): Map<String, SavedDraft> = lock.withLock { load().toMap() }

    private suspend fun update(change: (LinkedHashMap<String, SavedDraft>) -> Unit) = lock.withLock {
        val all = load()
        val before = all.toMap()
        change(all)
        if (all != before) DynamicPrefs.saveDrafts(json.encodeToString<Map<String, SavedDraft>>(all))
    }

    private suspend fun load(): LinkedHashMap<String, SavedDraft> = saved ?: run {
        val text = DynamicPrefs.drafts()
        val all = runCatching { json.decodeFromString<Map<String, SavedDraft>>(text) }.getOrNull().orEmpty()
        LinkedHashMap(all).also { saved = it }
    }

    // ---------- 图片 ----------

    /** 相册给的读取权限重启就没了，所以先复制一份。太大、读不出来时抛异常。 */
    suspend fun copyPicture(context: Context, uri: Uri): DraftPicture = withContext(Dispatchers.IO) {
        val image = context.readPickedImage(uri, MAX_PICTURE_BYTES)
        val dir = File(context.filesDir, PICTURE_DIR).apply { mkdirs() }
        val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(image.mimeType) ?: "jpg"
        val file = File(dir, "${UUID.randomUUID()}.$extension")
        file.writeBytes(image.bytes)
        DraftPicture(Uri.fromFile(file))
    }

    /** 读回 [copyPicture] 存下的图。在 IO 线程调用。 */
    fun readPicture(uri: Uri): PickedImage {
        val file = File(uri.path.orEmpty())
        if (!file.isFile) throw IOException("图片找不到了，请重新选一张")
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension) ?: "image/jpeg"
        return PickedImage(file.readBytes(), mime, file.name)
    }

    /** 清掉没有草稿在用的图。刚复制好、还没放进草稿的不算 */
    private fun sweep(context: Context, used: Set<String>) {
        val before = System.currentTimeMillis() - 60_000L
        File(context.filesDir, PICTURE_DIR).listFiles().orEmpty()
            .filter { Uri.fromFile(it).toString() !in used && it.lastModified() < before }
            .forEach { it.delete() }
    }

    private fun SavedDraft.restore() = ComposeDraft().also { draft ->
        draft.setText(text)
        draft.title = title
        draft.body.mentions.putAll(mentions)
        draft.emotes.addAll(emotes)
        pictures.forEach { picture ->
            val restored = DraftPicture(Uri.parse(picture.uri))
            if (picture.url.isNotEmpty()) {
                restored.uploaded = UploadedImage(picture.url, picture.width, picture.height, picture.size)
            }
            draft.body.pictures.add(restored)
        }
        if (topicId > 0L) draft.topic = DynamicTopic(topicId, topicName)
        draft.vote = vote?.let { vote ->
            ComposeVote(
                title = vote.title,
                draft = VoteDraft(vote.title, vote.desc, vote.options, vote.maxChoices, vote.durationSeconds)
                    .takeIf { vote.options.isNotEmpty() },
                id = vote.id,
            )
        }
        draft.onlySelf = onlySelf
        draft.reply = DynamicReplyRule.entries.firstOrNull { it.name == reply } ?: DynamicReplyRule.Open
        // 隔了很久再打开，定的时间可能已经过了
        draft.publishAt = publishAt?.takeIf { it >= System.currentTimeMillis() / 1000L + DynamicPost.MIN_DELAY }
        draft.alsoComment = alsoComment
    }
}

internal fun ComposeDraft.snapshot() = SavedDraft(
    text = body.field.text,
    title = title,
    mentions = body.mentions.toMap(),
    emotes = emotes.toList(),
    pictures = body.pictures.map { picture ->
        val done = picture.uploaded
        SavedPicture(
            uri = picture.uri.toString(),
            url = done?.url.orEmpty(),
            width = done?.width ?: 0,
            height = done?.height ?: 0,
            size = done?.size ?: 0f,
        )
    },
    topicId = topic?.id ?: 0L,
    topicName = topic?.name.orEmpty(),
    vote = vote?.let { vote ->
        SavedVote(
            id = vote.id,
            title = vote.title,
            desc = vote.draft?.desc.orEmpty(),
            options = vote.draft?.options.orEmpty(),
            maxChoices = vote.draft?.maxChoices ?: 1,
            durationSeconds = vote.draft?.durationSeconds ?: 0L,
        )
    },
    onlySelf = onlySelf,
    reply = reply.name,
    publishAt = publishAt,
    alsoComment = alsoComment,
)

/** 把输入框里的文字拆成服务器要的一段段：@ 到的人、表情，其余是普通文字。 */
internal fun composeNodes(text: String, mentions: Map<String, Long>, emotes: List<String>): List<DynamicTextNode> {
    val tokens = mentions.keys.map { "@$it" } + emotes
    if (tokens.isEmpty() || text.isEmpty()) {
        return if (text.isEmpty()) emptyList() else listOf(DynamicTextNode(DynamicTextNode.Kind.Text, text))
    }
    // 名字可能互相包含，先认长的
    val pattern = tokens.distinct().sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }.toRegex()
    val nodes = ArrayList<DynamicTextNode>()
    var from = 0
    fun plain(until: Int) {
        if (until > from) nodes.add(DynamicTextNode(DynamicTextNode.Kind.Text, text.substring(from, until)))
    }
    pattern.findAll(text).forEach { match ->
        plain(match.range.first)
        val mid = if (match.value.startsWith('@')) mentions[match.value.drop(1)] else null
        nodes.add(
            if (mid != null) DynamicTextNode(DynamicTextNode.Kind.At, match.value, target = mid.toString())
            else DynamicTextNode(DynamicTextNode.Kind.Emoji, match.value)
        )
        from = match.range.last + 1
    }
    plain(text.length)
    return nodes
}
