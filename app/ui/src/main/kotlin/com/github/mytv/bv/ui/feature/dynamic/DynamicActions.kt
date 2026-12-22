package com.github.mytv.bv.ui.feature.dynamic

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvActionMenu
import com.github.mytv.bv.ui.designsystem.component.BvConfirmDialog
import com.github.mytv.bv.ui.designsystem.component.BvMessages
import com.github.mytv.bv.ui.designsystem.component.BvQrLinkDialog
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.feature.comment.BvLinkOpener
import com.github.mytv.bv.ui.feature.comment.LocalLinkNavigator
import com.github.mytv.bv.ui.feature.comment.rememberBvLinkOpener
import com.github.mytv.bv.ui.feature.compose.ComposeDrafts
import com.github.mytv.bv.ui.feature.library.toViewResultText
import com.github.mytv.bv.ui.feature.message.copyText
import com.github.mytv.bv.ui.feature.space.FollowStates
import com.github.mytv.bv.ui.feature.space.RelationMenu
import com.github.mytv.bv.ui.feature.space.rememberFollowStates
import com.github.mytv.bv.ui.navigation.ComposeDynamicRoute
import com.github.mytv.bv.ui.navigation.DynamicDetailRoute
import com.github.mytv.bv.ui.navigation.LocalWriteGate
import com.github.mytv.bv.ui.navigation.WriteGate
import com.github.mytv.bv.util.AppScope
import com.github.mytv.bv.util.DynamicPrefs
import com.github.mytv.bv.viewmodel.dynamic.DynamicChange
import com.github.mytv.bv.viewmodel.dynamic.DynamicMarks
import com.github.mytv.bv.viewmodel.user.BatchResult
import com.github.mytv.bv.viewmodel.user.WatchLaterAdder
import dev.aaa1115910.biliapi.entity.Picture
import dev.aaa1115910.biliapi.entity.user.DynamicAdditional
import dev.aaa1115910.biliapi.entity.user.DynamicItem
import dev.aaa1115910.biliapi.entity.user.DynamicTextNode
import dev.aaa1115910.biliapi.entity.user.DynamicType
import dev.aaa1115910.biliapi.entity.user.DynamicUp
import dev.aaa1115910.biliapi.http.entity.BiliApiException
import dev.aaa1115910.biliapi.http.entity.BiliErrorKind
import dev.aaa1115910.biliapi.repositories.DynamicRepository
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** 动态菜单里打开的下一层。 */
internal sealed interface DynamicSheet {
    data class Delete(val item: DynamicItem) : DynamicSheet

    /** 「仅自己」改成所有人可见之前再问一次 */
    data class MakePublic(val item: DynamicItem) : DynamicSheet
    data class Report(val item: DynamicItem) : DynamicSheet
    data class Relation(val mid: Long, val name: String) : DynamicSheet

    /** 长按头像栏里的一个人 */
    data class Up(val up: DynamicUp) : DynamicSheet
    data class Vote(val id: Long, val dynamicId: String) : DynamicSheet
    data class Qr(val link: String) : DynamicSheet
}

/**
 * 一条动态能做的事：点赞、转发、评论、投票、预约、菜单。
 * 用 [DynamicActionScope] 包住页面，里面的卡片从 [LocalDynamicActions] 取；没包的页面卡片只能看。
 */
@Stable
internal class DynamicItemActions(
    private val nav: NavController,
    private val context: Context,
    private val gate: WriteGate,
    private val messages: BvMessages,
    private val repository: DynamicRepository,
    private val watchLater: WatchLaterAdder,
    private val links: BvLinkOpener,
    val follow: FollowStates,
    val isTv: Boolean,
) {
    var menu by mutableStateOf<DynamicItem?>(null)
    var sheet by mutableStateOf<DynamicSheet?>(null)

    internal var pictures: (List<Picture>, Int) -> Unit = { _, _ -> }

    /** 分栏时评论在右边，不用跳页；返回 false 表示这个页面不管，照常进详情 */
    internal var commentHere: (DynamicItem) -> Boolean = { false }

    /** 详情页正开着的那条，它的操作按钮就在页面上，菜单里不再列一遍 */
    internal var openId: String = ""

    val selfMid: Long get() = if (repository.isLoggedIn) repository.selfMid else 0L

    fun isMine(item: DynamicItem): Boolean = item.author.isUser && item.author.mid == selfMid

    fun open(item: DynamicItem) = openDynamic(nav, context, item)

    fun openMenu(item: DynamicItem) {
        menu = item
    }

    fun showPictures(list: List<Picture>, index: Int) = pictures(list, index)

    fun openUser(mid: Long) = links.openUser(mid)

    fun openLink(url: String) {
        if (url.isNotBlank()) links.open(url)
    }

    fun openNode(node: DynamicTextNode, dynamicId: String) {
        when (node.kind) {
            DynamicTextNode.Kind.At -> node.target.toLongOrNull()?.let { openUser(it) }
            DynamicTextNode.Kind.Topic -> links.search(node.text.trim('#', ' '))
            DynamicTextNode.Kind.Vote -> node.target.toLongOrNull()?.let { openVote(it, dynamicId) }
            DynamicTextNode.Kind.Link, DynamicTextNode.Kind.Goods -> openLink(node.target)
            DynamicTextNode.Kind.Text, DynamicTextNode.Kind.Emoji -> Unit
        }
    }

    fun openTopic(name: String) = links.search(name)

    fun openVote(id: Long, dynamicId: String) {
        sheet = DynamicSheet.Vote(id, dynamicId)
    }

    // ---------- 点赞、转发、评论 ----------

    /** 先改界面，失败再改回来。不知道赞过没有时先问服务器，不猜。 */
    fun like(item: DynamicItem) {
        val id = item.id ?: return
        if (DynamicMarks.isSending(id)) return
        gate.withLogin { account ->
            val before = DynamicMarks.likeOf(item)
            val known = before.liked
            DynamicMarks.setSending(id, true)
            if (known != null) DynamicMarks.setLike(id, before.toggled(known))
            var result: DynamicMarks.Like? = null
            gate.run(
                account = account,
                onResult = { error ->
                    DynamicMarks.setSending(id, false)
                    if (error != null) DynamicMarks.setLike(id, before) else result?.let { DynamicMarks.setLike(id, it) }
                },
            ) { current ->
                if (known != null) {
                    repository.setLike(current, id, !known)
                } else {
                    val footer = repository.getDetail(id).footer ?: throw unknownLike()
                    val liked = footer.liked ?: throw unknownLike()
                    repository.setLike(current, id, !liked)
                    result = DynamicMarks.Like(liked, footer.like).toggled(liked)
                }
            }
        }
    }

    private fun unknownLike() =
        BiliApiException(0, context.getString(R.string.dynamic2_like_unknown), BiliErrorKind.Server)

    private fun DynamicMarks.Like.toggled(liked: Boolean) =
        DynamicMarks.Like(!liked, (count + if (liked) -1 else 1).coerceAtLeast(0))

    fun forward(item: DynamicItem) {
        val id = item.id ?: return
        if (item.footer?.canForward == false) {
            messages.show(context.getString(R.string.dynamic2_forward_forbidden))
            return
        }
        gate.withLogin {
            ComposeDrafts.keepSource(item)
            nav.navigate(ComposeDynamicRoute(repostId = id))
        }
    }

    fun comment(item: DynamicItem) {
        val id = item.id ?: return
        if (!commentHere(item)) nav.navigate(DynamicDetailRoute(id))
    }

    fun edit(item: DynamicItem) {
        val id = item.id ?: return
        gate.withLogin { nav.navigate(ComposeDynamicRoute(repostId = ComposeDrafts.EDIT_PREFIX + id)) }
    }

    // ---------- 预约 ----------

    fun reserve(item: DynamicItem, source: DynamicAdditional.Reserve) {
        val now = DynamicMarks.reserveOf(source)
        if (now.url.isNotEmpty()) {
            openLink(now.url)
            return
        }
        val id = item.id ?: return
        if (!now.enabled || now.status == 0) return
        val reserved = now.reserved
        gate.run(
            success = context.getString(if (reserved) R.string.dynamic2_reserve_cancelled else R.string.dynamic2_reserve_done),
        ) { account ->
            val status = repository.toggleReserve(account, id, now) ?: if (reserved) {
                DynamicAdditional.Reserve.STATUS_IDLE
            } else {
                DynamicAdditional.Reserve.STATUS_RESERVED
            }
            DynamicMarks.setReserve(
                now.copy(
                    status = status,
                    button = "",
                    total = (now.total + if (reserved) -1 else 1).coerceAtLeast(0),
                )
            )
        }
    }

    // ---------- 菜单 ----------

    fun addToView(aid: Long) {
        var result: BatchResult? = null
        gate.run(onResult = { result?.let { messages.show(context.toViewResultText(it), durationMs = 4_000L) } }) {
            result = watchLater.add(it, listOf(aid))
        }
    }

    /** 只在这次打开 App 期间不看，不影响关注 */
    fun hideUp(mid: Long, name: String) {
        DynamicMarks.hideUp(mid, name)
        messages.show(
            context.getString(R.string.dynamic2_hidden_up, name),
            action = context.getString(R.string.common_undo),
            durationMs = 6_000L,
        ) { DynamicMarks.showUp(mid) }
    }

    fun muteUp(mid: Long, name: String) {
        AppScope.launch { DynamicPrefs.setUserMuted(mid, name, true) }
        messages.show(
            context.getString(R.string.dynamic2_muted_up, name),
            action = context.getString(R.string.common_undo),
            durationMs = 6_000L,
        ) { AppScope.launch { DynamicPrefs.setUserMuted(mid, name, false) } }
    }

    fun share(item: DynamicItem) {
        val link = "https://t.bilibili.com/${item.id ?: return}"
        if (isTv) {
            sheet = DynamicSheet.Qr(link)
        } else {
            context.copyText(link)
            messages.show(context.getString(R.string.common_copied))
        }
    }

    fun setPinned(item: DynamicItem, pinned: Boolean) {
        val id = item.id ?: return
        gate.run(
            success = context.getString(if (pinned) R.string.dynamic2_pinned else R.string.dynamic2_unpinned),
            onResult = { error ->
                if (error == null) {
                    DynamicMarks.setPinned(id, pinned)
                    DynamicMarks.changed(DynamicChange.Edited(id))
                }
            },
        ) { repository.setPinned(it, id, pinned) }
    }

    fun setOnlySelf(item: DynamicItem, onlySelf: Boolean) {
        val id = item.id ?: return
        gate.run(
            success = context.getString(if (onlySelf) R.string.dynamic2_now_only_self else R.string.dynamic2_now_public),
            onResult = { error -> if (error == null) DynamicMarks.setOnlySelf(id, onlySelf) },
        ) { repository.setOnlySelf(it, id, onlySelf) }
    }

    /** 服务器删掉了才从列表里拿走 */
    fun delete(item: DynamicItem) {
        val id = item.id ?: return
        gate.run(
            success = context.getString(R.string.dynamic2_deleted),
            onResult = { error -> if (error == null) DynamicMarks.changed(DynamicChange.Deleted(id)) },
        ) { repository.delete(it, id) }
    }

    fun askReport(item: DynamicItem) = gate.withLogin { sheet = DynamicSheet.Report(item) }

    fun openCreationCenter() = openLink("https://member.bilibili.com/platform/upload-manager/article")
}

internal val LocalDynamicActions = staticCompositionLocalOf<DynamicItemActions?> { null }

/**
 * 包住有动态卡片的页面：卡片底部的转发、评论、点赞能点，长按有菜单，弹层也都画在这里。
 *
 * @param onPictures 看大图
 * @param commentHere 见 [DynamicItemActions.commentHere]
 * @param openId 见 [DynamicItemActions.openId]
 */
@Composable
internal fun DynamicActionScope(
    nav: NavController,
    onPictures: (List<Picture>, Int) -> Unit,
    commentHere: (DynamicItem) -> Boolean = { false },
    openId: String = "",
    content: @Composable (DynamicItemActions) -> Unit,
) {
    CompositionLocalProvider(LocalLinkNavigator provides nav) {
        val context = LocalContext.current
        val gate = LocalWriteGate.current
        val messages = LocalBvMessages.current
        val repository: DynamicRepository = koinInject()
        val watchLater: WatchLaterAdder = koinInject()
        val links = rememberBvLinkOpener()
        val follow = rememberFollowStates()
        val isTv = LocalDeviceProfile.current.isTv
        val actions = remember(nav, context, gate, messages, links, follow, isTv) {
            DynamicItemActions(nav, context, gate, messages, repository, watchLater, links, follow, isTv)
        }
        SideEffect {
            actions.pictures = onPictures
            actions.commentHere = commentHere
            actions.openId = openId
        }
        CompositionLocalProvider(LocalDynamicActions provides actions) {
            content(actions)
            DynamicSheets(actions)
        }
    }
}

@Composable
private fun DynamicSheets(actions: DynamicItemActions) {
    actions.menu?.let { item ->
        BvActionMenu(
            actions = dynamicMenu(item, actions),
            onDismiss = { actions.menu = null },
            title = item.author.author,
            subtitle = item.titleText()?.replace('\n', ' '),
        )
    }
    val close: () -> Unit = { actions.sheet = null }
    when (val sheet = actions.sheet) {
        null -> Unit
        is DynamicSheet.Delete -> BvConfirmDialog(
            title = stringResource(R.string.dynamic2_delete_title),
            text = stringResource(R.string.dynamic2_delete_text),
            confirmText = stringResource(R.string.ds_delete),
            onConfirm = { actions.delete(sheet.item) },
            onDismiss = close,
        )

        is DynamicSheet.MakePublic -> BvConfirmDialog(
            title = stringResource(R.string.dynamic2_public_title),
            text = stringResource(R.string.dynamic2_public_text),
            confirmText = stringResource(R.string.dynamic2_make_public),
            onConfirm = { actions.setOnlySelf(sheet.item, false) },
            onDismiss = close,
            danger = false,
        )

        is DynamicSheet.Report -> DynamicReportSheet(sheet.item, close)
        is DynamicSheet.Up -> UpMenu(sheet.up, actions, close)
        is DynamicSheet.Relation -> RelationMenu(sheet.mid, sheet.name, actions.follow, close)
        is DynamicSheet.Vote -> VoteSheet(sheet.id, sheet.dynamicId, close)
        is DynamicSheet.Qr -> BvQrLinkDialog(
            title = stringResource(R.string.dynamic2_qr_title),
            link = sheet.link,
            onDismiss = close,
        )
    }
}

@Composable
private fun UpMenu(up: DynamicUp, actions: DynamicItemActions, onDismiss: () -> Unit) {
    LaunchedEffect(up.mid) { actions.follow.ensure(up.mid) }
    BvActionMenu(
        title = up.name,
        onDismiss = onDismiss,
        actions = buildList {
            if (up.liveRoom > 0L) add(
                BvAction(stringResource(R.string.dynamic2_open_live), R.drawable.ic_live_tv_24) {
                    actions.openLink("https://live.bilibili.com/${up.liveRoom}")
                }
            )
            add(BvAction(stringResource(R.string.dynamic2_open_space), R.drawable.ic_person_24) { actions.openUser(up.mid) })
            add(
                BvAction(
                    stringResource(R.string.dynamic2_relation),
                    R.drawable.ic_star_outlined_24,
                    description = stringResource(R.string.dynamic2_relation_desc),
                ) { actions.sheet = DynamicSheet.Relation(up.mid, up.name) }
            )
            add(
                BvAction(
                    stringResource(R.string.dynamic2_hide_up),
                    R.drawable.ic_visibility_off_24,
                    description = stringResource(R.string.dynamic2_hide_up_desc),
                ) { actions.hideUp(up.mid, up.name) }
            )
            add(
                BvAction(
                    stringResource(R.string.dynamic2_mute_up),
                    R.drawable.ic_block_24,
                    description = stringResource(R.string.dynamic2_mute_up_desc),
                ) { actions.muteUp(up.mid, up.name) }
            )
        },
    )
}

/** 长按卡片出来的菜单。电视上焦点进不了卡片里面，卡片里能点的东西也都列在这里。 */
@Composable
private fun dynamicMenu(item: DynamicItem, actions: DynamicItemActions): List<BvAction> {
    val mine = actions.isMine(item)
    val author = item.author
    val mid = author.mid
    LaunchedEffect(mid) { if (author.isUser && !mine) actions.follow.ensure(mid) }
    val relation = if (author.isUser && !mine) actions.follow.of(mid) else null
    val effective = item.effective()

    return buildList {
        if (actions.isTv) addAll(cardActions(item, actions))
        effective.video?.aid?.takeIf { it > 0L }?.let { aid ->
            add(BvAction(stringResource(R.string.dynamic2_to_view), R.drawable.ic_watch_later_outlined_24) { actions.addToView(aid) })
        }
        if (mine) {
            addAll(ownActions(item, actions))
        } else if (author.isUser) {
            add(BvAction(stringResource(R.string.dynamic2_open_space), R.drawable.ic_person_24) { actions.openUser(mid) })
            when {
                relation == null -> Unit
                relation.followed -> add(
                    BvAction(
                        stringResource(R.string.dynamic2_relation),
                        R.drawable.ic_star_outlined_24,
                        description = stringResource(R.string.dynamic2_relation_desc),
                    ) { actions.sheet = DynamicSheet.Relation(mid, author.author) }
                )

                else -> add(
                    BvAction(stringResource(R.string.dynamic2_follow), R.drawable.ic_person_add_24) { actions.follow.follow(mid) }
                )
            }
        }
        if (item.id != null) {
            add(
                BvAction(
                    stringResource(if (actions.isTv) R.string.dynamic2_show_qr else R.string.dynamic2_copy_link),
                    if (actions.isTv) R.drawable.ic_qr_code_24 else R.drawable.ic_link_24,
                ) { actions.share(item) }
            )
        }
        if (!mine && author.isUser) {
            add(
                BvAction(
                    stringResource(R.string.dynamic2_hide_up),
                    R.drawable.ic_visibility_off_24,
                    description = stringResource(R.string.dynamic2_hide_up_desc),
                ) { actions.hideUp(mid, author.author) }
            )
            add(
                BvAction(
                    stringResource(R.string.dynamic2_mute_up),
                    R.drawable.ic_block_24,
                    description = stringResource(R.string.dynamic2_mute_up_desc),
                ) { actions.muteUp(mid, author.author) }
            )
            if (item.id != null) {
                add(
                    BvAction(stringResource(R.string.dynamic2_report), R.drawable.ic_flag_24, danger = true) {
                        actions.askReport(item)
                    }
                )
            }
        }
    }
}

/** 电视：卡片上能点的。 */
@Composable
private fun cardActions(item: DynamicItem, actions: DynamicItemActions): List<BvAction> {
    val like = DynamicMarks.likeOf(item)
    val source = item.orig
    val effective = item.effective()
    val pictures = effective.draw?.images.orEmpty()
    return buildList {
        if (item.id != null && item.id != actions.openId) {
            add(
                BvAction(
                    stringResource(if (like.liked == true) R.string.dynamic2_unlike else R.string.dynamic2_like),
                    if (like.liked == true) R.drawable.ic_thumb_up_24 else R.drawable.ic_thumb_up_outlined_24,
                ) { actions.like(item) }
            )
            add(BvAction(stringResource(R.string.dynamic_forward), R.drawable.ic_share_outlined_24) { actions.forward(item) })
            add(BvAction(stringResource(R.string.dynamic2_comments), R.drawable.ic_comment_outlined_24) { actions.comment(item) })
        }
        if (source != null && source.type != DynamicType.None) {
            add(BvAction(stringResource(R.string.dynamic2_open_source), R.drawable.ic_open_in_new_24) { actions.open(source) })
        }
        if (pictures.isNotEmpty()) {
            add(
                BvAction(stringResource(R.string.dynamic2_view_pictures, pictures.size), R.drawable.ic_image_24) {
                    actions.showPictures(pictures, 0)
                }
            )
        }
        when (val additional = effective.additional) {
            is DynamicAdditional.Vote -> add(
                BvAction(stringResource(R.string.dynamic2_vote_open), R.drawable.ic_how_to_vote_24, description = additional.title) {
                    actions.openVote(additional.id, effective.id.orEmpty())
                }
            )

            is DynamicAdditional.Reserve -> {
                val reserve = DynamicMarks.reserveOf(additional)
                if (reserve.enabled) add(
                    BvAction(reserve.buttonText(), R.drawable.ic_notifications_24, description = reserve.title) {
                        actions.reserve(effective, additional)
                    }
                )
            }

            is DynamicAdditional.Card -> if (additional.card.url.isNotEmpty()) add(
                BvAction(additional.card.title, R.drawable.ic_link_24) { actions.openLink(additional.card.url) }
            )

            is DynamicAdditional.Goods, null -> Unit
        }
        // 正文里的链接最多列五条
        (item.nodes + source?.nodes.orEmpty())
            .filter { it.kind != DynamicTextNode.Kind.Text && it.kind != DynamicTextNode.Kind.Emoji && it.target.isNotEmpty() }
            .distinctBy { it.target }
            .take(5)
            .forEach { node ->
                add(
                    BvAction(
                        node.text.trim(),
                        when (node.kind) {
                            DynamicTextNode.Kind.At -> R.drawable.ic_alternate_email_24
                            DynamicTextNode.Kind.Topic -> R.drawable.ic_topic_24
                            DynamicTextNode.Kind.Vote -> R.drawable.ic_how_to_vote_24
                            else -> R.drawable.ic_link_24
                        },
                    ) { actions.openNode(node, item.id.orEmpty()) }
                )
            }
    }
}

/** 自己的动态才有的。 */
@Composable
private fun ownActions(item: DynamicItem, actions: DynamicItemActions): List<BvAction> {
    if (item.id == null) return emptyList()
    val pinned = DynamicMarks.isPinned(item)
    val onlySelf = DynamicMarks.isOnlySelf(item)
    return buildList {
        when (item.type) {
            DynamicType.Word, DynamicType.Draw, DynamicType.Forward -> if (!actions.isTv) {
                add(BvAction(stringResource(R.string.dynamic2_edit), R.drawable.ic_edit_24) { actions.edit(item) })
            }

            DynamicType.Av, DynamicType.Article -> add(
                BvAction(
                    stringResource(R.string.dynamic2_edit_elsewhere),
                    R.drawable.ic_edit_24,
                    description = stringResource(R.string.dynamic2_edit_elsewhere_desc),
                ) { actions.openCreationCenter() }
            )

            else -> Unit
        }
        add(
            BvAction(
                stringResource(if (pinned) R.string.dynamic2_unpin else R.string.dynamic2_pin),
                if (pinned) R.drawable.ic_push_pin_filled_24 else R.drawable.ic_push_pin_24,
            ) { actions.setPinned(item, !pinned) }
        )
        add(
            BvAction(
                stringResource(if (onlySelf) R.string.dynamic2_make_public else R.string.dynamic2_make_only_self),
                if (onlySelf) R.drawable.ic_visibility_24 else R.drawable.ic_lock_24,
            ) {
                if (onlySelf) actions.sheet = DynamicSheet.MakePublic(item) else actions.setOnlySelf(item, true)
            }
        )
        add(
            BvAction(stringResource(R.string.ds_delete), R.drawable.ic_delete_24, danger = true) {
                actions.sheet = DynamicSheet.Delete(item)
            }
        )
    }
}

@Composable
internal fun DynamicAdditional.Reserve.buttonText(): String = button.ifBlank {
    stringResource(if (reserved) R.string.dynamic2_reserved else R.string.dynamic2_reserve)
}
