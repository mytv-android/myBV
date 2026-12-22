package dev.aaa1115910.biliapi.entity.user

import dev.aaa1115910.biliapi.entity.Picture
import dev.aaa1115910.biliapi.entity.user.DynamicItem.DynamicArticleModule
import dev.aaa1115910.biliapi.entity.user.DynamicItem.DynamicAuthorModule
import dev.aaa1115910.biliapi.entity.user.DynamicItem.DynamicDrawModule
import dev.aaa1115910.biliapi.entity.user.DynamicItem.DynamicFooterModule
import dev.aaa1115910.biliapi.entity.user.DynamicItem.DynamicLiveRcmdModule
import dev.aaa1115910.biliapi.entity.user.DynamicItem.DynamicNoneModule
import dev.aaa1115910.biliapi.entity.user.DynamicItem.DynamicPgcModule
import dev.aaa1115910.biliapi.entity.user.DynamicItem.DynamicVideoModule
import dev.aaa1115910.biliapi.entity.user.DynamicItem.DynamicWordModule
import dev.aaa1115910.biliapi.util.child
import dev.aaa1115910.biliapi.util.flag
import dev.aaa1115910.biliapi.util.imageUrl
import dev.aaa1115910.biliapi.util.int
import dev.aaa1115910.biliapi.util.items
import dev.aaa1115910.biliapi.util.long
import dev.aaa1115910.biliapi.util.text
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.UUID

/**
 * 网页版动态的 JSON → [DynamicItem]。
 *
 * 数字时常写成字符串，字段说没就没，所以不用实体类，逐个字段宽松地读：
 * 缺了什么就少显示什么，实在没有可显示的才返回 null，由调用方跳过这一条。
 */
internal object DynamicParser {

    /** 要图文、专栏都按 opus 返回，正文里有表情和链接的位置 */
    const val LIST_FEATURES =
        "itemOpusStyle,listOnlyfans,opusBigCover,onlyfansVote,forwardListHidden,decorationCard," +
            "commentsNewVersion,onlyfansAssetsV2,ugcDelete,onlyfansQaCard"
    const val DETAIL_FEATURES =
        "itemOpusStyle,opusBigCover,onlyfansVote,endFooterHidden,decorationCard,onlyfansAssetsV2," +
            "ugcDelete,onlyfansQaCard,editable,opusPrivateVisible"

    private const val PARA_QUOTE = 4
    private const val HEADING_SIZE = 20

    private val json = Json { isLenient = true }

    /** 番剧、合集发的动态：作者位置写的是剧名、合集名，编号也不是用户的 */
    private val notUserTypes = setOf("AUTHOR_TYPE_PGC", "AUTHOR_TYPE_UGC_SEASON")

    /** 广告、小程序、通栏 */
    private val skippedTypes = setOf("DYNAMIC_TYPE_AD", "DYNAMIC_TYPE_APPLET", "DYNAMIC_TYPE_BANNER")

    fun parse(item: JsonObject): DynamicItem? {
        val webType = item.text("type")
        if (webType in skippedTypes) return null
        val basic = item.child("basic")
        val modules = item.child("modules")
        val dynamic = modules?.child("module_dynamic")
        val major = dynamic?.child("major")
        val opus = major?.child("opus")
        // 转发的话在 desc，图文的正文在 opus.summary
        val body = dynamic?.child("desc") ?: opus?.child("summary")
        val nodes = body?.let { parseNodes(it) }.orEmpty()
        val author = modules?.child("module_author")
        val badge = author?.child("icon_badge")?.text("text").orEmpty()

        fun build(type: DynamicType) = DynamicItem(
            id = item.text("id_str").takeIf { it.isNotEmpty() && it != "0" },
            commentId = basic?.long("comment_id_str") ?: 0L,
            commentType = basic?.long("comment_type") ?: 0L,
            type = type,
            author = DynamicAuthorModule(
                author = author?.text("name").orEmpty(),
                avatar = imageUrl(author?.text("face").orEmpty()),
                mid = author?.long("mid") ?: -1L,
                pubTime = author?.text("pub_time").orEmpty(),
                pubAction = author?.text("pub_action").orEmpty(),
                isUser = author?.text("type").orEmpty() !in notUserTypes,
            ),
            footer = modules?.child("module_stat")?.let { parseFooter(it) },
            rid = basic?.text("rid_str").orEmpty(),
            pubTs = author?.long("pub_ts") ?: 0L,
            pinned = author?.flag("is_top") == true || modules?.child("module_tag")?.text("text") == "置顶",
            badge = badge,
            nodes = nodes,
            folded = opus?.child("summary")?.flag("has_more") == true,
            topic = dynamic?.child("topic")?.let { parseTopic(it) },
            additional = dynamic?.child("additional")?.let { parseAdditional(it) },
            editable = basic?.flag("editable") == true,
        )

        if (webType == DynamicType.Forward.webValue) {
            return build(DynamicType.Forward).apply {
                word = DynamicWordModule(body?.text("text").orEmpty())
                // 源动态删了的，orig 可能是空的，也可能是 DYNAMIC_TYPE_NONE
                orig = item.child("orig")?.let { parse(it) }
            }
        }
        if (webType == DynamicType.None.webValue) {
            return build(DynamicType.None).apply {
                none = DynamicNoneModule(major?.child("none")?.text("tips").orEmpty())
            }
        }

        val text = body?.text("text").orEmpty()
        if (major != null) when (major.text("type")) {
            "MAJOR_TYPE_ARCHIVE" -> major.child("archive")?.let { archive ->
                return build(DynamicType.Av).apply { video = parseVideo(archive, text) }
            }

            "MAJOR_TYPE_UGC_SEASON" -> major.child("ugc_season")?.let { archive ->
                return build(DynamicType.UgcSeason).apply { video = parseVideo(archive, text) }
            }

            "MAJOR_TYPE_PGC" -> major.child("pgc")?.let { pgc ->
                return build(DynamicType.Pgc).apply {
                    this.pgc = DynamicPgcModule(
                        title = pgc.text("title"),
                        epid = pgc.int("epid"),
                        seasonId = pgc.int("season_id"),
                        cover = imageUrl(pgc.text("cover")),
                        aid = 0,
                        cid = 0,
                    )
                }
            }

            "MAJOR_TYPE_LIVE_RCMD" -> parseLiveRcmd(major.child("live_rcmd"))?.let { live ->
                return build(DynamicType.LiveRcmd).apply { liveRcmd = live }
            }

            "MAJOR_TYPE_SUBSCRIPTION_NEW" ->
                parseLiveRcmd(major.child("subscription_new")?.child("live_rcmd"))?.let { live ->
                    return build(DynamicType.LiveRcmd).apply { liveRcmd = live }
                }

            // 转发别人的直播间
            "MAJOR_TYPE_LIVE" -> major.child("live")?.let { live ->
                return build(DynamicType.LiveRcmd).apply {
                    liveRcmd = DynamicLiveRcmdModule(
                        title = live.text("title"),
                        cover = imageUrl(live.text("cover")),
                        roomId = live.long("id"),
                        living = live.int("live_state") == 1,
                        area = live.text("desc_first"),
                    )
                }
            }

            "MAJOR_TYPE_ARTICLE" -> major.child("article")?.let { article ->
                return build(DynamicType.Article).apply {
                    this.article = DynamicArticleModule(
                        title = article.text("title"),
                        text = article.text("desc"),
                        url = linkUrl(article.text("jump_url")),
                        label = article.text("label"),
                        id = article.int("id"),
                        covers = article["covers"].strings().map(::imageUrl),
                    )
                }
            }

            "MAJOR_TYPE_DRAW" -> major.child("draw")?.let { draw ->
                return build(DynamicType.Draw).apply {
                    this.draw = DynamicDrawModule(
                        title = null,
                        text = text,
                        images = draw.items("items").map { parsePicture(it, urlKey = "src") }.distinctBy { it.url },
                    )
                }
            }

            "MAJOR_TYPE_OPUS" -> if (opus != null) {
                val title = opus.text("title")
                val images = opus.items("pics").map { parsePicture(it, urlKey = "url") }.distinctBy { it.url }
                return when {
                    webType == DynamicType.Article.webValue -> build(DynamicType.Article).apply {
                        article = DynamicArticleModule(
                            title = title,
                            text = text,
                            url = linkUrl(opus.text("jump_url")),
                            label = "",
                            id = basic?.int("rid_str") ?: 0,
                            covers = images.map { it.url },
                        )
                    }

                    images.isEmpty() && title.isEmpty() -> build(DynamicType.Word).apply { word = DynamicWordModule(text) }
                    else -> build(DynamicType.Draw).apply {
                        draw = DynamicDrawModule(title.takeIf { it.isNotEmpty() }, text, images)
                    }
                }
            }

            "MAJOR_TYPE_NONE" -> return build(DynamicType.None).apply {
                none = DynamicNoneModule(major.child("none")?.text("tips").orEmpty())
            }

            // 充电专属等看不了的内容
            "MAJOR_TYPE_BLOCKED" -> major.child("blocked")?.let { blocked ->
                return build(DynamicType.None).apply {
                    none = DynamicNoneModule(
                        listOf(blocked.text("title"), blocked.text("hint_message"))
                            .filter { it.isNotBlank() }
                            .joinToString("\n")
                    )
                }
            }
        }

        parseMajorCard(major)?.let { card ->
            return build(DynamicType.Common).apply {
                this.card = card
                word = DynamicWordModule(text)
            }
        }
        if (text.isNotBlank()) return build(DynamicType.Word).apply { word = DynamicWordModule(text) }
        return null
    }

    /** 音频、课程、收藏夹、活动等，都只有标题、说明、封面和链接 */
    private fun parseMajorCard(major: JsonObject?): DynamicCardModule? {
        if (major == null) return null
        val card = sequenceOf("common", "upower_common", "music", "courses", "medialist")
            .firstNotNullOfOrNull { major.child(it) }
            ?: return null
        return card.toCard()
    }

    private fun JsonObject.toCard(): DynamicCardModule? {
        val title = text("title")
        val cover = imageUrl(text("cover"))
        if (title.isBlank() && cover.isBlank()) return null
        return DynamicCardModule(
            title = title,
            text = sequenceOf("desc", "sub_title", "label", "desc1", "desc_second").map { text(it) }
                .firstOrNull { it.isNotBlank() }
                .orEmpty(),
            cover = cover,
            url = linkUrl(text("jump_url")),
            label = child("badge")?.text("text").orEmpty(),
        )
    }

    private fun parseVideo(archive: JsonObject, text: String): DynamicVideoModule {
        val stat = archive.child("stat")
        return DynamicVideoModule(
            aid = archive.long("aid"),
            bvid = archive.text("bvid"),
            cid = 0,
            title = archive.text("title").removePrefix("动态视频｜"),
            text = text,
            cover = imageUrl(archive.text("cover")),
            duration = archive.text("duration_text"),
            play = stat?.text("play").orEmpty(),
            danmaku = stat?.text("danmaku").orEmpty(),
        )
    }

    /** [JsonObject] 里的 content 又是一段 JSON 文字 */
    private fun parseLiveRcmd(rcmd: JsonObject?): DynamicLiveRcmdModule? {
        val content = rcmd?.text("content").orEmpty()
        val info = runCatching { json.parseToJsonElement(content) as? JsonObject }.getOrNull()
            ?.child("live_play_info")
            ?: return null
        return DynamicLiveRcmdModule(
            title = info.text("title"),
            cover = imageUrl(info.text("cover")),
            roomId = info.long("room_id"),
            living = info.int("live_status") == 1,
            area = info.text("area_name"),
            watched = info.child("watched_show")?.text("text_large").orEmpty(),
        )
    }

    private fun parsePicture(picture: JsonObject, urlKey: String) = Picture(
        url = imageUrl(picture.text(urlKey)),
        width = picture.int("width"),
        height = picture.int("height"),
        key = UUID.randomUUID().toString(),
    )

    private fun parseFooter(stat: JsonObject): DynamicFooterModule {
        val like = stat.child("like")
        val comment = stat.child("comment")
        val forward = stat.child("forward")
        return DynamicFooterModule(
            like = like?.int("count") ?: 0,
            comment = comment?.int("count") ?: 0,
            share = forward?.int("count") ?: 0,
            liked = like?.takeIf { "status" in it }?.flag("status"),
            canForward = forward?.flag("forbidden") != true,
            canComment = comment?.flag("forbidden") != true,
        )
    }

    private fun parseTopic(topic: JsonObject): DynamicTopic? =
        DynamicTopic(topic.long("id"), topic.text("name")).takeIf { it.name.isNotBlank() }

    private fun parseAdditional(additional: JsonObject): DynamicAdditional? {
        additional.child("vote")?.let { vote ->
            return DynamicAdditional.Vote(
                id = vote.long("vote_id"),
                title = vote.text("title").ifBlank { vote.text("desc") },
                joined = vote.long("join_num"),
                endTime = vote.long("end_time"),
            ).takeIf { it.id > 0L }
        }
        additional.child("reserve")?.let { return parseReserve(it) }
        additional.child("goods")?.let { goods ->
            val items = goods.items("items").mapNotNull { item ->
                DynamicCardModule(
                    title = item.text("name"),
                    text = item.text("brief"),
                    cover = imageUrl(item.text("cover")),
                    url = linkUrl(item.text("jump_url")),
                    price = item.text("price"),
                ).takeIf { it.title.isNotBlank() }
            }
            return DynamicAdditional.Goods(items).takeIf { items.isNotEmpty() }
        }
        additional.child("match")?.let { match ->
            val info = match.child("match_info") ?: return null
            val teams = listOfNotNull(info.child("left_team"), info.child("right_team")).map { it.text("name") }
            return DynamicAdditional.Card(
                DynamicCardModule(
                    title = info.text("title"),
                    text = (teams.filter { it.isNotBlank() }.joinToString(" : ") + " " + info.text("center_bottom")).trim(),
                    cover = imageUrl(info.child("left_team")?.text("pic").orEmpty()),
                    url = linkUrl(match.text("jump_url")),
                )
            )
        }
        return sequenceOf("ugc", "common", "upower_lottery", "lottery")
            .firstNotNullOfOrNull { additional.child(it) }
            ?.let { card ->
                val base = card.toCard() ?: return null
                DynamicAdditional.Card(base.copy(label = card.text("head_text")))
            }
    }

    private fun parseReserve(reserve: JsonObject): DynamicAdditional.Reserve? {
        val button = reserve.child("button")
        val status = button?.int("status") ?: 0
        val face = when {
            button == null -> null
            button.child("jump_style") != null -> button.child("jump_style")
            status == DynamicAdditional.Reserve.STATUS_RESERVED -> button.child("check")
            else -> button.child("uncheck")
        }
        return DynamicAdditional.Reserve(
            id = reserve.long("rid"),
            title = reserve.text("title"),
            lines = listOfNotNull(reserve.child("desc1"), reserve.child("desc2"))
                .filter { it.flag("visible") || "visible" !in it }
                .map { it.text("text") }
                .filter { it.isNotBlank() },
            prize = reserve.child("desc3")?.text("text").orEmpty(),
            total = reserve.long("reserve_total"),
            button = face?.text("text").orEmpty(),
            status = status,
            enabled = face != null && face.int("disable") == 0,
            url = if (button?.child("jump_style") != null) linkUrl(button.text("jump_url")) else "",
        ).takeIf { it.title.isNotBlank() }
    }

    fun parseNodes(body: JsonObject): List<DynamicTextNode> =
        body.items("rich_text_nodes").mapNotNull { parseNode(it) }

    private fun parseNode(node: JsonObject): DynamicTextNode? {
        val text = node.text("text").ifEmpty { node.text("orig_text") }
        if (text.isEmpty()) return null
        val rid = node.text("rid")
        val url = linkUrl(node.text("jump_url"))
        return when (node.text("type").removePrefix("RICH_TEXT_NODE_TYPE_")) {
            "TEXT" -> DynamicTextNode(DynamicTextNode.Kind.Text, text)
            "AT" -> DynamicTextNode(DynamicTextNode.Kind.At, text, rid)
            "EMOJI" -> node.child("emoji").let { emoji ->
                DynamicTextNode(
                    DynamicTextNode.Kind.Emoji,
                    text,
                    // 1 = 小表情，2 = 大表情
                    target = emoji?.text("size").orEmpty(),
                    icon = imageUrl(emoji?.text("icon_url").orEmpty()),
                )
            }

            "TOPIC" -> DynamicTextNode(DynamicTextNode.Kind.Topic, text, url)
            "VOTE" -> DynamicTextNode(DynamicTextNode.Kind.Vote, text, rid)
            "GOODS" -> DynamicTextNode(DynamicTextNode.Kind.Goods, text, url)
            // BV 号只给编号，不一定给链接
            "BV", "AV" -> DynamicTextNode(
                DynamicTextNode.Kind.Link,
                text,
                url.ifEmpty { "https://www.bilibili.com/video/$rid" },
            )

            else -> if (url.isEmpty()) DynamicTextNode(DynamicTextNode.Kind.Text, text)
            else DynamicTextNode(DynamicTextNode.Kind.Link, text, url)
        }
    }

    /** 图文、专栏的全文。[item] 是 opus/detail 返回的那一条 */
    fun parseBlocks(item: JsonObject): List<DynamicBlock> = item.items("modules")
        .mapNotNull { it.child("module_content") }
        .flatMap { it.items("paragraphs") }
        .flatMap { parseParagraph(it, quote = false) }

    private fun parseParagraph(paragraph: JsonObject, quote: Boolean): List<DynamicBlock> {
        paragraph.child("text")?.let { text ->
            return textBlock(text.items("nodes"), heading = false, quote = quote || paragraph.int("para_type") == PARA_QUOTE)
        }
        paragraph.child("pic")?.let { pic ->
            val pictures = pic.items("pics").map { parsePicture(it, urlKey = "url") }.filter { it.url.isNotEmpty() }
            return if (pictures.isEmpty()) emptyList() else listOf(DynamicBlock.Pictures(pictures))
        }
        paragraph.child("heading")?.let { return textBlock(it.items("nodes"), heading = true, quote = quote) }
        paragraph.child("blockquote")?.let { block ->
            return block.items("children").flatMap { parseParagraph(it, quote = true) }
        }
        paragraph.child("list")?.let { list ->
            return list.items("items").flatMap { textBlock(it.items("nodes"), heading = false, quote = quote, prefix = "· ") }
        }
        paragraph.child("link_card")?.child("card")?.let { card ->
            val parsed = sequenceOf("ugc", "common", "opus", "live", "music")
                .firstNotNullOfOrNull { card.child(it) }
                ?.toCard()
            return listOfNotNull(parsed?.let { DynamicBlock.Card(it) })
        }
        paragraph.child("code")?.text("content")?.takeIf { it.isNotBlank() }?.let { code ->
            return listOf(DynamicBlock.Text(listOf(DynamicTextNode(DynamicTextNode.Kind.Text, code)), quote = true))
        }
        return if (paragraph.child("line") != null) listOf(DynamicBlock.Line) else emptyList()
    }

    private fun textBlock(
        source: List<JsonObject>,
        heading: Boolean,
        quote: Boolean,
        prefix: String = "",
    ): List<DynamicBlock> {
        val nodes = source.mapNotNull { node ->
            node.child("rich")?.let { parseNode(it) }
                ?: node.child("word")?.text("words")?.takeIf { it.isNotEmpty() }
                    ?.let { DynamicTextNode(DynamicTextNode.Kind.Text, it) }
        }
        if (nodes.all { it.text.isBlank() }) return emptyList()
        // 正文是 17 号字，明显更大的是小标题
        val size = source.firstNotNullOfOrNull { it.child("word") }?.int("font_size") ?: 0
        val shown = if (prefix.isEmpty()) nodes else listOf(DynamicTextNode(DynamicTextNode.Kind.Text, prefix)) + nodes
        return listOf(DynamicBlock.Text(shown, heading || size >= HEADING_SIZE, quote))
    }

    fun linkUrl(url: String): String = if (url.startsWith("//")) "https:$url" else url

    private fun JsonElement?.strings(): List<String> =
        (this as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonPrimitive)?.takeIf { value -> value.isString }?.content }
}
