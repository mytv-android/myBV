package dev.aaa1115910.biliapi.entity.reply

/** 一条准备发出去的评论。 */
data class CommentDraft(
    /** 评论区 id */
    val oid: Long,
    /** 评论区类型：1 视频、11 图文动态、17 文字动态 … */
    val type: Long,
    val message: String,
    /** 回复谁；null 表示发主评论 */
    val replyTo: Comment? = null,
    /** 正文里 @ 到的人：名字（不带 @）→ mid */
    val mentions: Map<String, Long> = emptyMap(),
    /** 只有主评论能带图 */
    val pictures: List<UploadedImage> = emptyList(),
    /** 同时转发到动态 */
    val syncToDynamic: Boolean = false,
)

/** 发表结果。[rpid] 为 0 表示服务器收下了，但没给评论编号。 */
data class CommentPublished(
    val rpid: Long,
    /** 服务器返回的完整评论，拿不到时为 null */
    val comment: Comment?,
    val toast: String,
)

data class UploadedImage(
    val url: String,
    val width: Int,
    val height: Int,
    /** KB */
    val size: Float,
)

data class EmotePackage(
    val id: Long,
    val name: String,
    val icon: String,
    val emotes: List<PanelEmote>,
)

data class PanelEmote(
    /** 插进正文的文字，例如 `[doge]`；颜文字就是它本身 */
    val text: String,
    /** 空表示颜文字，没有图 */
    val url: String,
    /** 占两格宽的大表情 */
    val large: Boolean = false,
)

data class MentionUser(
    val mid: Long,
    val name: String,
    val face: String,
    val fans: Long = 0L,
    /** 分组名：最近 @、我的关注、其他 */
    val group: String = "",
)

data class CommentDialogPage(
    val replies: List<Comment>,
    /** 下一页从哪一层开始，null 表示没有更多 */
    val nextFloor: Long?,
)

/** 举报原因。[needDetail] 的必须写说明。 */
enum class CommentReportReason(val code: Int, val label: String, val needDetail: Boolean = false) {
    Illegal(9, "违法违规"),
    Porn(2, "色情"),
    Vulgar(10, "低俗"),
    Gambling(12, "赌博诈骗"),
    IllegalLink(23, "违法信息外链"),
    PoliticalRumor(19, "涉政谣言"),
    FalseInfo(22, "虚假不实信息", needDetail = true),
    SocialRumor(20, "涉社会事件谣言"),
    PersonalAttack(7, "人身攻击"),
    Privacy(15, "侵犯隐私"),
    Spam(1, "垃圾广告"),
    Provoke(4, "引战"),
    Spoiler(5, "剧透"),
    Flood(3, "刷屏"),
    Irrelevant(8, "和视频不相关"),
    IllegalLottery(18, "违规抽奖"),
    HarmfulToTeens(17, "青少年不良信息"),
    Other(0, "其他", needDetail = true),
}
