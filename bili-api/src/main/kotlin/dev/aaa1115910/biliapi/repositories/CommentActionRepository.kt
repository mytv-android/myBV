package dev.aaa1115910.biliapi.repositories

import dev.aaa1115910.biliapi.entity.reply.Comment
import dev.aaa1115910.biliapi.entity.reply.CommentDialogPage
import dev.aaa1115910.biliapi.entity.reply.CommentDraft
import dev.aaa1115910.biliapi.entity.reply.CommentPublished
import dev.aaa1115910.biliapi.entity.reply.CommentReportReason
import dev.aaa1115910.biliapi.entity.reply.EmotePackage
import dev.aaa1115910.biliapi.entity.reply.MentionUser
import dev.aaa1115910.biliapi.entity.reply.PanelEmote
import dev.aaa1115910.biliapi.entity.reply.UploadedImage
import dev.aaa1115910.biliapi.http.BiliSessionApi
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.http.entity.reply.CommentData
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.put
import org.koin.core.annotation.Single

/** 评论的写操作，以及写评论要用到的表情、@、传图。读评论在 [CommentRepository]。 */
@Single
class CommentActionRepository(private val session: BiliSessionApi) {
    companion object {
        const val MAX_PICTURES = 9
        const val MAX_LENGTH = 1000
    }

    private var emoteCache: Pair<Long, List<EmotePackage>>? = null

    suspend fun like(account: WriteAccount, comment: Comment, like: Boolean) =
        act("/x/v2/reply/action", account, comment, like)

    suspend fun dislike(account: WriteAccount, comment: Comment, dislike: Boolean) =
        act("/x/v2/reply/hate", account, comment, dislike)

    /** 只有自己稿件 / 动态下的主评论能置顶。 */
    suspend fun pin(account: WriteAccount, comment: Comment, pinned: Boolean) =
        act("/x/v2/reply/top", account, comment, pinned)

    suspend fun delete(account: WriteAccount, comment: Comment) {
        session.postForm("/x/v2/reply/del", target(comment), account = account)
    }

    suspend fun report(
        account: WriteAccount,
        comment: Comment,
        reason: CommentReportReason,
        detail: String,
        block: Boolean,
    ) {
        session.postForm(
            "/x/v2/reply/report",
            target(comment) + mapOf(
                "reason" to reason.code,
                "content" to detail.takeIf { it.isNotBlank() },
                "add_blacklist" to block,
            ),
            account = account,
        )
    }

    suspend fun publish(account: WriteAccount, draft: CommentDraft): CommentPublished {
        val replyTo = draft.replyTo
        // 根评论的 root 是 0，回复它时 root 和 parent 都填它自己
        val root = replyTo?.let { if (it.root > 0L) it.root else it.rpid }
        val data = session.postForm(
            "/x/v2/reply/add",
            mapOf(
                "oid" to draft.oid,
                "type" to draft.type,
                "message" to draft.message,
                "root" to root,
                "parent" to replyTo?.rpid,
                "at_name_to_mid" to draft.mentions.takeIf { it.isNotEmpty() }?.let { mentions ->
                    buildJsonObject { mentions.forEach { (name, mid) -> put(name, mid) } }
                },
                "pictures" to draft.pictures.takeIf { it.isNotEmpty() && replyTo == null }?.let { pictures ->
                    buildJsonArray {
                        pictures.forEach { picture ->
                            add(buildJsonObject {
                                put("img_src", picture.url)
                                put("img_width", picture.width)
                                put("img_height", picture.height)
                                put("img_size", picture.size)
                            })
                        }
                    }
                },
                "sync_to_dynamic" to 1.takeIf { draft.syncToDynamic },
                "plat" to 1,
            ),
            account = account,
        )
        val response = BiliSessionApi.json.decodeFromJsonElement<AddResponse>(data)
        val comment = response.reply?.takeUnless { it is JsonNull }?.let { reply ->
            runCatching {
                Comment.fromReply(BiliSessionApi.json.decodeFromJsonElement<CommentData.Reply>(reply))
            }.getOrNull()
        }
        return CommentPublished(
            rpid = response.rpid.takeIf { it > 0L } ?: comment?.rpid ?: 0L,
            comment = comment?.takeIf { it.rpid > 0L },
            toast = response.toast,
        )
    }

    /** 传一张图，评论用 [business] = new_dyn。 */
    suspend fun uploadImage(
        account: WriteAccount,
        fileName: String,
        bytes: ByteArray,
        mimeType: String,
        business: String = "new_dyn",
    ): UploadedImage {
        val data = session.upload(
            path = "/x/dynamic/feed/draw/upload_bfs",
            fileField = "file_up",
            fileName = fileName,
            bytes = bytes,
            mimeType = mimeType,
            form = mapOf("category" to "daily", "biz" to business),
            account = account,
        )
        val response = BiliSessionApi.json.decodeFromJsonElement<UploadResponse>(data)
        return UploadedImage(
            url = response.url.replaceFirst("http://", "https://"),
            width = response.width,
            height = response.height,
            size = response.size.takeIf { it > 0f } ?: (bytes.size / 1024f),
        )
    }

    /** 我的表情包（含已购买的）。同一账号只拉一次。 */
    suspend fun getEmotePackages(): List<EmotePackage> {
        val mid = session.mid
        emoteCache?.takeIf { it.first == mid }?.let { return it.second }
        val panel = session.fetch<EmotePanel>(
            "/x/emote/user/panel/web", mapOf("business" to "reply"), login = true
        )
        val packages = panel.packages.orEmpty().map { pack ->
            EmotePackage(
                id = pack.id,
                name = pack.text,
                icon = pack.url,
                emotes = pack.emote.orEmpty().map {
                    PanelEmote(
                        text = it.text,
                        url = it.url.takeIf { url -> url.startsWith("http") || url.startsWith("//") }.orEmpty(),
                        large = it.meta.size == 2,
                    )
                },
            )
        }.filter { it.emotes.isNotEmpty() }
        // 空的不缓存，多半是登录状态刚变
        if (packages.isNotEmpty()) emoteCache = mid to packages
        return packages
    }

    /** 搜可以 @ 的人；[keyword] 为空时返回最近 @ 过的和关注的人。 */
    suspend fun searchMentions(keyword: String): List<MentionUser> =
        session.fetch<MentionResult>(
            "/x/polymer/web-dynamic/v1/mention/search", mapOf("keyword" to keyword), login = true
        ).groups.orEmpty().flatMap { group ->
            group.items.orEmpty().mapNotNull { item ->
                val mid = item.uid.content.toLongOrNull() ?: return@mapNotNull null
                MentionUser(mid, item.name, item.face, item.fans, group.name)
            }
        }.distinctBy { it.mid }

    /** 两个人之间的对话，按时间正序。 */
    suspend fun getDialog(comment: Comment, minFloor: Long? = null): CommentDialogPage {
        val page = session.fetch<DialogResponse>(
            "/x/v2/reply/dialog/cursor",
            mapOf(
                "oid" to comment.oid,
                "type" to comment.type,
                "root" to comment.root,
                "dialog" to comment.dialog,
                "size" to 20,
                "min_floor" to minFloor,
            ),
        )
        val replies = page.replies.orEmpty().map { Comment.fromReply(it) }
        val reached = page.cursor.maxFloor
        return CommentDialogPage(
            replies = replies,
            nextFloor = (reached + 1).takeIf { replies.isNotEmpty() && reached < page.dialog.maxFloor },
        )
    }

    private suspend fun act(path: String, account: WriteAccount, comment: Comment, on: Boolean) {
        session.postForm(path, target(comment) + ("action" to if (on) 1 else 0), account = account)
    }

    private fun target(comment: Comment): Map<String, Any?> = mapOf(
        "oid" to comment.oid,
        "type" to comment.type,
        "rpid" to comment.rpid,
        "plat" to 1,
    )

    @Serializable
    private data class AddResponse(
        val rpid: Long = 0L,
        @SerialName("success_toast")
        val toast: String = "",
        val reply: JsonElement? = null,
    )

    @Serializable
    private data class UploadResponse(
        @SerialName("image_url")
        val url: String,
        @SerialName("image_width")
        val width: Int = 0,
        @SerialName("image_height")
        val height: Int = 0,
        @SerialName("img_size")
        val size: Float = 0f,
    )

    @Serializable
    private data class EmotePanel(val packages: List<Pack>? = null) {
        @Serializable
        data class Pack(
            val id: Long = 0L,
            val text: String = "",
            val url: String = "",
            val emote: List<Item>? = null,
        )

        @Serializable
        data class Item(val text: String = "", val url: String = "", val meta: Meta = Meta())

        @Serializable
        data class Meta(val size: Int = 1)
    }

    @Serializable
    private data class MentionResult(val groups: List<Group>? = null) {
        @Serializable
        data class Group(
            @SerialName("group_name")
            val name: String = "",
            val items: List<Item>? = null,
        )

        /** uid 有的接口给字符串，有的给数字 */
        @Serializable
        data class Item(
            val uid: JsonPrimitive = JsonNull,
            val name: String = "",
            val face: String = "",
            val fans: Long = 0L,
        )
    }

    @Serializable
    private data class DialogResponse(
        val cursor: Floor = Floor(),
        val dialog: Floor = Floor(),
        val replies: List<CommentData.Reply>? = null,
    ) {
        @Serializable
        data class Floor(
            @SerialName("max_floor")
            val maxFloor: Long = 0L,
        )
    }
}
