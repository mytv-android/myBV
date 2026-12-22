package com.github.mytv.bv.ui.feature.favorite

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvMessages
import com.github.mytv.bv.ui.designsystem.component.BvSelectionState
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.designsystem.component.LocalVideoCardActions
import com.github.mytv.bv.ui.designsystem.component.VideoCardActions
import com.github.mytv.bv.ui.designsystem.component.rememberBvSelection
import com.github.mytv.bv.ui.feature.comment.BvLinkOpener
import com.github.mytv.bv.ui.feature.comment.rememberBvLinkOpener
import com.github.mytv.bv.ui.feature.library.MediaUi
import com.github.mytv.bv.ui.feature.library.asClock
import com.github.mytv.bv.ui.feature.library.countText
import com.github.mytv.bv.ui.feature.library.playDirect
import com.github.mytv.bv.ui.feature.library.removeLater
import com.github.mytv.bv.ui.feature.library.toViewResultText
import com.github.mytv.bv.ui.navigation.CollectionRoute
import com.github.mytv.bv.ui.navigation.LocalWriteGate
import com.github.mytv.bv.ui.navigation.SeasonRoute
import com.github.mytv.bv.ui.navigation.WriteGate
import com.github.mytv.bv.ui.navigation.openVideo
import com.github.mytv.bv.ui.puremode.LocalPureMode
import com.github.mytv.bv.viewmodel.user.FavTab
import com.github.mytv.bv.viewmodel.user.FavoriteLibraryViewModel
import com.github.mytv.bv.viewmodel.user.movesBetween
import dev.aaa1115910.biliapi.entity.favorite.FavArticle
import dev.aaa1115910.biliapi.entity.favorite.FavFolder
import dev.aaa1115910.biliapi.entity.favorite.FavNote
import dev.aaa1115910.biliapi.entity.favorite.FavOrder
import dev.aaa1115910.biliapi.entity.favorite.FavResource
import dev.aaa1115910.biliapi.entity.favorite.FavResourceKind
import dev.aaa1115910.biliapi.entity.favorite.FavSubscription
import dev.aaa1115910.biliapi.entity.favorite.FavTopic
import dev.aaa1115910.biliapi.entity.season.FollowingSeason

// ---------- 显示 ----------

internal val FavTab.label: Int
    get() = when (this) {
        FavTab.Folders -> R.string.favorite2_tab_folders
        FavTab.Bangumi -> R.string.favorite2_tab_bangumi
        FavTab.Cinema -> R.string.favorite2_tab_cinema
        FavTab.Articles -> R.string.favorite2_tab_articles
        FavTab.Notes -> R.string.favorite2_tab_notes
        FavTab.Topics -> R.string.favorite2_tab_topics
        FavTab.Subscriptions -> R.string.favorite2_tab_subscriptions
    }

internal val FavTab.icon: Int
    get() = when (this) {
        FavTab.Folders -> R.drawable.ic_folder_24
        FavTab.Bangumi, FavTab.Cinema -> R.drawable.ic_movie_24
        FavTab.Articles -> R.drawable.ic_article_24
        FavTab.Notes -> R.drawable.ic_edit_24
        FavTab.Topics -> R.drawable.ic_topic_24
        FavTab.Subscriptions -> R.drawable.ic_subscriptions_24
    }

/** 纯净模式下没有追番、追剧 */
@Composable
internal fun favoriteTabs(): List<FavTab> {
    val pure = LocalPureMode.current.enabled
    return if (pure) FavTab.entries - setOf(FavTab.Bangumi, FavTab.Cinema) else FavTab.entries
}

internal val FavOrder.label: Int
    get() = when (this) {
        FavOrder.Recent -> R.string.favorite2_order_recent
        FavOrder.Plays -> R.string.favorite2_order_plays
        FavOrder.Published -> R.string.favorite2_order_published
    }

/** 别人的收藏夹写上是谁的 */
internal fun Context.folderSubtitle(folder: FavFolder): String =
    if (folder.owner.isNotBlank()) getString(R.string.favorite2_folder_meta_other, folder.count, folder.owner)
    else folderMeta(folder)

internal fun Context.folderUi(folder: FavFolder) = MediaUi(
    title = folder.title,
    meta = folderSubtitle(folder),
    cover = folder.cover,
    icon = if (folder.isPrivate) R.drawable.ic_lock_24 else R.drawable.ic_folder_24,
)

internal fun Context.favoriteUi(item: FavResource): MediaUi {
    val invalid = getString(R.string.library_invalid)
    return MediaUi(
        title = item.title.ifBlank { invalid },
        meta = if (item.invalid) invalid else buildList {
            if (item.author.isNotBlank()) add(item.author)
            if (item.plays > 0) add(getString(R.string.favorite2_plays, countText(item.plays)))
            if (item.pages > 1) add(getString(R.string.favorite2_pages, item.pages))
        }.joinToString(" · "),
        cover = item.cover,
        badge = item.duration.takeIf { it > 0 }?.asClock(),
        tag = when (item.kind) {
            FavResourceKind.Video -> null
            FavResourceKind.Audio -> getString(R.string.favorite2_kind_audio)
            FavResourceKind.Collection -> getString(R.string.favorite2_kind_collection)
            FavResourceKind.Episode -> getString(R.string.library_pgc)
        },
        invalid = item.invalid,
        icon = R.drawable.ic_play_arrow_24,
    )
}

// ---------- 弹层 ----------

internal sealed interface FavSheet {
    data object NewFolder : FavSheet
    data object SortFolders : FavSheet
    data class FolderMenu(val folder: FavFolder) : FavSheet
    data class EditFolder(val folder: FavFolder) : FavSheet
    data class DeleteFolder(val folder: FavFolder) : FavSheet
    data class CleanInvalid(val folder: FavFolder) : FavSheet
    data class SortItems(val folder: FavFolder) : FavSheet
    data class ItemMenu(val item: FavResource) : FavSheet
    data class Transfer(val move: Boolean, val from: FavFolder, val keys: List<String>) : FavSheet
    data class PickFolders(val aid: Long) : FavSheet
    data class SeasonMenu(val tab: FavTab, val season: FollowingSeason) : FavSheet
    data class ArticleMenu(val article: FavArticle) : FavSheet
    data class NoteMenu(val note: FavNote) : FavSheet
    data class DeleteNote(val note: FavNote) : FavSheet
    data class TopicMenu(val topic: FavTopic) : FavSheet
    data class SubscriptionMenu(val item: FavSubscription) : FavSheet
}

// ---------- 操作 ----------

/** 收藏页的操作和弹层状态 */
@Stable
internal class FavoriteActions(
    val vm: FavoriteLibraryViewModel,
    val selection: BvSelectionState<String>,
    val gate: WriteGate,
    private val context: Context,
    private val nav: NavController,
    private val messages: BvMessages,
    private val opener: BvLinkOpener,
    private val cards: VideoCardActions?,
) {
    var sheet by mutableStateOf<FavSheet?>(null)

    // ---------- 打开 ----------

    fun openFolder(folder: FavFolder) {
        selection.exit()
        vm.open(folder)
    }

    fun closeFolder() {
        selection.exit()
        vm.closeFolder()
    }

    fun selectTab(tab: FavTab) {
        selection.exit()
        vm.select(tab)
    }

    /** 搜全部收藏夹；清空输入框就回到收藏夹列表 */
    fun searchAll(word: String) {
        if (word.isNotBlank()) vm.searchEverywhere(word) else if (vm.everywhere) closeFolder()
    }

    fun open(item: FavResource) {
        when {
            item.invalid -> messages.show(context.getString(R.string.library_invalid))
            item.kind == FavResourceKind.Video -> nav.openVideo(item.id)
            item.kind == FavResourceKind.Episode -> nav.navigate(SeasonRoute(epId = item.id.toInt()))
            item.kind == FavResourceKind.Collection ->
                nav.navigate(CollectionRoute(mid = item.authorMid, seasonId = item.id, title = item.title))

            item.link.isNotBlank() -> opener.open(item.link)
            else -> messages.show(context.getString(R.string.favorite2_cannot_open))
        }
    }

    fun openSeason(seasonId: Int) = nav.navigate(SeasonRoute(seasonId = seasonId))

    fun openArticle(article: FavArticle) = opener.open("https://www.bilibili.com/opus/${article.opusId}")

    fun openNote(note: FavNote) {
        if (note.url.isNotBlank()) opener.open(note.url)
        else messages.show(context.getString(R.string.favorite2_cannot_open))
    }

    fun openTopic(topic: FavTopic) = opener.open("https://www.bilibili.com/v/topic/detail?topic_id=${topic.id}")

    fun openSubscription(item: FavSubscription) {
        when {
            item.invalid -> messages.show(context.getString(R.string.library_invalid))
            item.isSeason -> nav.navigate(CollectionRoute(mid = item.ownerMid, seasonId = item.id, title = item.title))
            else -> openFolder(
                FavFolder(
                    id = item.id,
                    mid = item.ownerMid,
                    title = item.title,
                    cover = item.cover,
                    count = item.count,
                    owner = item.owner,
                )
            )
        }
    }

    fun openUp(mid: Long) {
        cards?.openUp(mid)
    }

    fun canPlay(item: FavResource) = item.kind == FavResourceKind.Video && !item.invalid && item.cid > 0L

    /** 从 [item] 开始连着播；为空时从第一个开始 */
    fun play(item: FavResource?) {
        val first = vm.preparePlayAll(item)
        if (first == null) {
            messages.show(context.getString(R.string.library_nothing_to_play))
            return
        }
        nav.playDirect(
            aid = first.id,
            cid = first.cid,
            title = if (vm.everywhere) context.getString(R.string.favorite2_title) else vm.current?.title.orEmpty(),
            part = first.title,
            cover = first.cover,
            author = first.author,
            startMs = 0L,
        )
    }

    // ---------- 收藏夹 ----------

    fun deleteFolder(folder: FavFolder) {
        gate.run(success = context.getString(R.string.favorite2_folder_deleted, folder.title)) {
            vm.deleteFolder(it, folder)
        }
    }

    fun saveFolderOrder(folders: List<FavFolder>) {
        gate.run(success = context.getString(R.string.favorite2_order_saved)) { account ->
            vm.sortFolders(account, folders.map { it.id })
        }
    }

    fun cleanInvalid(folder: FavFolder) {
        gate.run(success = context.getString(R.string.favorite2_cleaned)) { vm.cleanInvalid(it, folder) }
    }

    /** 能不能手动排序：只有自己的夹、按收藏时间排、没在搜索，并且没超过服务器的上限 */
    fun canSortItems(folder: FavFolder) = vm.isMine(folder) && vm.current?.id == folder.id && !vm.everywhere &&
        vm.keyword.isEmpty() && vm.order == FavOrder.Recent && folder.count <= FavFolder.MAX_SORTABLE &&
        vm.resources.items.size > 1

    fun saveItemOrder(folder: FavFolder, before: List<FavResource>, after: List<FavResource>) {
        val moves = movesBetween(before.map { it.key }, after.map { it.key })
        gate.run(success = context.getString(R.string.favorite2_order_saved)) { vm.sortResources(it, folder, moves) }
    }

    // ---------- 夹里的内容 ----------

    /** 先从列表里拿掉，提示消失才真的取消收藏 */
    fun remove(folder: FavFolder, keys: Collection<String>) {
        if (keys.isEmpty()) return
        gate.withLogin { account ->
            messages.removeLater(
                text = context.getString(R.string.favorite2_unfavorited, folder.title, keys.size),
                undoLabel = context.getString(R.string.common_undo),
                list = vm.resources,
                keys = keys,
            ) { vm.removeResources(account, folder, keys) }
            selection.exit()
        }
    }

    fun transfer(request: FavSheet.Transfer, to: FavFolder) {
        val done = if (request.move) R.string.favorite2_moved else R.string.favorite2_copied
        gate.run(
            success = context.getString(done, request.keys.size, to.title),
            onResult = { error -> if (error == null) selection.exit() },
        ) { vm.transfer(it, request.move, request.from, to, request.keys) }
    }

    fun addToView(items: List<FavResource>) {
        gate.withLogin { account ->
            if (items.size > 1) messages.show(context.getString(R.string.library_toview_adding), durationMs = 30_000L)
            var text = ""
            gate.run(
                account = account,
                onResult = { error -> if (error == null) messages.show(text) },
            ) { text = context.toViewResultText(vm.addToView(it, items)) }
        }
        selection.exit()
    }

    /** 在「收藏到」里改过之后，列表和数量都可能变 */
    fun onFoldersPicked() {
        vm.loadFolders()
        if (vm.current != null) vm.resources.reload(keepItems = true)
    }

    // ---------- 其他几类 ----------

    fun unfollow(tab: FavTab, season: FollowingSeason) = gate.withLogin {
        messages.removeLater(
            text = context.getString(R.string.favorite2_unfollowed, season.title),
            undoLabel = context.getString(R.string.common_undo),
            list = if (tab == FavTab.Cinema) vm.cinema else vm.bangumi,
            keys = listOf(season.seasonId),
        ) { vm.unfollow(tab, season.seasonId) }
    }

    fun removeArticle(article: FavArticle) = gate.withLogin { account ->
        messages.removeLater(
            text = context.getString(R.string.favorite2_article_removed),
            undoLabel = context.getString(R.string.common_undo),
            list = vm.articles,
            keys = listOf(article.opusId),
        ) { vm.removeArticle(account, article.opusId) }
    }

    fun deleteNote(note: FavNote) {
        gate.run(success = context.getString(R.string.favorite2_note_deleted)) { vm.deleteNote(it, note) }
    }

    fun removeTopic(topic: FavTopic) = gate.withLogin { account ->
        messages.removeLater(
            text = context.getString(R.string.favorite2_topic_removed),
            undoLabel = context.getString(R.string.common_undo),
            list = vm.topics,
            keys = listOf(topic.id),
        ) { vm.removeTopic(account, topic.id) }
    }

    fun unsubscribe(item: FavSubscription) = gate.withLogin { account ->
        messages.removeLater(
            text = context.getString(R.string.favorite2_unsubscribed, item.title),
            undoLabel = context.getString(R.string.common_undo),
            list = vm.subscriptions,
            keys = listOf(item.key),
        ) { vm.unsubscribe(account, item) }
    }
}

@Composable
internal fun rememberFavoriteActions(vm: FavoriteLibraryViewModel, nav: NavController): FavoriteActions {
    val context = LocalContext.current
    val gate = LocalWriteGate.current
    val messages = LocalBvMessages.current
    val cards = LocalVideoCardActions.current
    val opener = rememberBvLinkOpener()
    val selection = rememberBvSelection<String>()
    return remember(vm, nav, context, gate, messages, cards, opener, selection) {
        FavoriteActions(vm, selection, gate, context, nav, messages, opener, cards)
    }
}

/** 多选时底部的动作；别人的收藏夹、全部收藏夹的搜索结果里不能移动和取消收藏 */
@Composable
internal fun favoriteSelectionActions(actions: FavoriteActions): List<BvAction> {
    val vm = actions.vm
    val picked = vm.resources.items.filter { it.key in actions.selection }
    val keys = picked.map { it.key }
    val videos = picked.filter { it.kind == FavResourceKind.Video && !it.invalid }
    val folder = vm.current?.takeIf { vm.isMine(it) && !vm.everywhere }
    return buildList {
        add(
            BvAction(
                label = stringResource(R.string.library_toview),
                icon = R.drawable.ic_watch_later_24,
                enabled = videos.isNotEmpty(),
                onClick = { actions.addToView(videos) },
            )
        )
        if (folder != null) {
            add(
                BvAction(
                    label = stringResource(R.string.favorite2_copy),
                    icon = R.drawable.ic_content_copy_24,
                    enabled = keys.isNotEmpty(),
                    onClick = { actions.sheet = FavSheet.Transfer(false, folder, keys) },
                )
            )
            add(
                BvAction(
                    label = stringResource(R.string.favorite2_move),
                    icon = R.drawable.ic_move_item_24,
                    enabled = keys.isNotEmpty(),
                    onClick = { actions.sheet = FavSheet.Transfer(true, folder, keys) },
                )
            )
            add(
                BvAction(
                    label = stringResource(R.string.favorite2_unfavorite_count, keys.size),
                    icon = R.drawable.ic_delete_24,
                    danger = true,
                    enabled = keys.isNotEmpty(),
                    onClick = { actions.remove(folder, keys) },
                )
            )
        }
    }
}
