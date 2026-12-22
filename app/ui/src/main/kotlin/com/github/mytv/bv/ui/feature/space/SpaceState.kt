package com.github.mytv.bv.ui.feature.space

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.entity.carddata.VideoCardData
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvMessages
import com.github.mytv.bv.ui.designsystem.component.BvQrLinkDialog
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.feature.comment.BvLinkOpener
import com.github.mytv.bv.ui.feature.comment.rememberBvLinkOpener
import com.github.mytv.bv.ui.feature.dynamic.openDynamic
import com.github.mytv.bv.ui.feature.library.playDirect
import com.github.mytv.bv.ui.feature.message.copyText
import com.github.mytv.bv.ui.navigation.ChatRoute
import com.github.mytv.bv.ui.navigation.CollectionRoute
import com.github.mytv.bv.ui.navigation.DynamicDetailRoute
import com.github.mytv.bv.ui.navigation.LivePlayerRoute
import com.github.mytv.bv.ui.navigation.LocalWriteGate
import com.github.mytv.bv.ui.navigation.SeasonRoute
import com.github.mytv.bv.ui.navigation.SpaceRoute
import com.github.mytv.bv.ui.navigation.WriteGate
import com.github.mytv.bv.ui.navigation.openVideo
import com.github.mytv.bv.ui.navigation.userMessage
import com.github.mytv.bv.ui.puremode.LocalPureMode
import com.github.mytv.bv.ui.puremode.PureModeState
import com.github.mytv.bv.viewmodel.user.CollectionViewModel
import com.github.mytv.bv.viewmodel.user.PagedList
import com.github.mytv.bv.viewmodel.user.UserSpaceViewModel
import dev.aaa1115910.biliapi.entity.user.DynamicItem
import dev.aaa1115910.biliapi.entity.user.SpaceArchive
import dev.aaa1115910.biliapi.entity.user.SpaceAudio
import dev.aaa1115910.biliapi.entity.user.SpaceCollection
import dev.aaa1115910.biliapi.entity.user.SpaceFolder
import dev.aaa1115910.biliapi.entity.user.SpaceOpus
import dev.aaa1115910.biliapi.entity.user.SpacePlaylistItem
import dev.aaa1115910.biliapi.entity.user.SpaceSeason
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal enum class SpaceTab(@StringRes val label: Int) {
    Videos(R.string.space_tab_videos),
    Collections(R.string.space_tab_collections),
    Dynamics(R.string.space_tab_dynamics),
    Favorites(R.string.space_tab_favorites),
    Seasons(R.string.space_tab_seasons),
}

/** 「动态」标签里再分的几类。 */
internal enum class SpaceFeed(@StringRes val label: Int, val icon: Int) {
    Dynamics(R.string.space_tab_dynamics, R.drawable.ic_topic_24),
    Opus(R.string.space_feed_opus, R.drawable.ic_image_24),
    Articles(R.string.space_feed_article, R.drawable.ic_article_24),
    Audios(R.string.space_feed_audio, R.drawable.ic_audiotrack_24),
}

internal enum class SpaceOverlay { Menu, Search, Common, Guards, Chargers, Report, Block, RemoveFan }

// ---------- 播放 ----------

/** 空间和合集里点视频、连着播、分享。读播放列表要一点时间，这时再点不会打开两次。 */
@Stable
internal class SpacePlayer(
    private val nav: NavController,
    private val messages: BvMessages,
    private val context: Context,
    private val scope: CoroutineScope,
    val isTv: Boolean,
) {
    var preparing by mutableStateOf(false)
        private set
    internal var qrLink by mutableStateOf<String?>(null)

    fun open(video: SpaceArchive) {
        if (video.isInvalid) messages.show(context.getString(R.string.library_invalid)) else nav.openVideo(video.aid)
    }

    /** @param request 写好播放列表，返回要播的第一个 */
    fun playList(request: suspend () -> SpacePlaylistItem?) {
        if (preparing) return
        preparing = true
        scope.launch {
            try {
                val first = request()
                if (first == null) {
                    messages.show(context.getString(R.string.library_nothing_to_play))
                } else {
                    nav.playDirect(
                        aid = first.aid,
                        cid = first.cid,
                        title = first.title,
                        part = "",
                        cover = first.cover,
                        author = first.author,
                        startMs = 0L,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messages.show(e.userMessage(), durationMs = 5_000L)
            } finally {
                preparing = false
            }
        }
    }

    /** 触屏复制链接，电视显示二维码。 */
    fun share(link: String) {
        if (isTv) qrLink = link else copy(link)
    }

    fun copy(text: String) {
        context.copyText(text)
        messages.show(context.getString(R.string.common_copied))
    }
}

@Composable
internal fun rememberSpacePlayer(nav: NavController): SpacePlayer {
    val messages = LocalBvMessages.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isTv = LocalDeviceProfile.current.isTv
    val player = remember(nav, messages, context, scope, isTv) { SpacePlayer(nav, messages, context, scope, isTv) }
    player.qrLink?.let { link ->
        BvQrLinkDialog(
            title = stringResource(R.string.comment_link_qr),
            link = link,
            onDismiss = { player.qrLink = null },
        )
    }
    return player
}

/** 视频卡长按菜单里接在通用项后面的几项。[onPlayFrom] 为空时没有「从这一集开始连播」。 */
@Composable
internal fun rememberVideoMenu(
    video: SpaceArchive,
    player: SpacePlayer,
    onPlayFrom: (() -> Unit)?,
): () -> List<BvAction> {
    val playLabel = stringResource(R.string.space_play_from_here)
    val shareLabel = stringResource(if (player.isTv) R.string.search_show_qr else R.string.search_copy_link)
    return {
        buildList {
            if (onPlayFrom != null) add(BvAction(playLabel, R.drawable.ic_play_arrow_24, onClick = onPlayFrom))
            add(
                BvAction(shareLabel, if (player.isTv) R.drawable.ic_qr_code_24 else R.drawable.ic_link_24) {
                    player.share("https://www.bilibili.com/video/av${video.aid}")
                }
            )
        }
    }
}

/**
 * 空间里的视频都是同一个人的，卡片上那一行写发布日期。
 *
 * @param showAuthor 收藏夹里是别人的视频，写作者
 */
internal fun SpaceArchive.toCard(showAuthor: Boolean = false): VideoCardData {
    val card = VideoCardData(
        avid = aid,
        title = title,
        cover = cover,
        upName = author,
        play = play,
        danmaku = danmaku,
        time = duration * 1000L,
        pubTime = pubTime.toInt(),
        upMid = authorMid.takeIf { showAuthor && it > 0L },
    )
    return if (showAuthor) card else card.copy(upName = card.pubTimeString)
}

internal fun SpaceCollection.toRoute() = CollectionRoute(
    mid = mid,
    seasonId = if (isSeason) id else 0L,
    seriesId = if (isSeason) 0L else id,
    title = title,
)

// ---------- 页面状态 ----------

/**
 * 空间页的状态和跳转。
 *
 * @param split 分成两栏：合集和收藏夹在右栏打开；单栏时合集另开一页，收藏夹在原地展开
 */
@Stable
internal class SpaceState(
    val vm: UserSpaceViewModel,
    val detail: CollectionViewModel,
    val player: SpacePlayer,
    val follow: FollowStates,
    val split: Boolean,
    private val nav: NavController,
    private val context: Context,
    private val links: BvLinkOpener,
    private val gate: WriteGate,
    pureMode: State<PureModeState>,
    tab: MutableState<SpaceTab>,
    feed: MutableState<SpaceFeed>,
    cinema: MutableState<Boolean>,
    searching: MutableState<Boolean>,
) {
    private var selectedTab by tab

    var feed by feed
    var cinema by cinema

    /** 顶栏换成了搜索框 */
    var searching by searching
    var overlay by mutableStateOf<SpaceOverlay?>(null)

    val pureMode by pureMode

    /** 纯净模式下没关注的人只显示资料和关注按钮，不加载 TA 的内容 */
    val blocked: Boolean get() = pureMode.enabled && !pureMode.allows(vm.mid)

    /** 纯净模式不开放番剧影视 */
    val tabs: List<SpaceTab>
        get() = if (pureMode.enabled) SpaceTab.entries - SpaceTab.Seasons else SpaceTab.entries

    /** 停在追番时打开了纯净模式，就回到投稿 */
    val tab: SpaceTab get() = selectedTab.takeIf { it in tabs } ?: SpaceTab.Videos

    val link: String get() = "https://space.bilibili.com/${vm.mid}"

    fun selectTab(value: SpaceTab) {
        selectedTab = value
    }

    fun search(word: String) {
        // 从别的页面回来时搜索框会把原来的词再交一次，这时不切标签
        if (word.isNotBlank() && word.trim() != vm.keyword) selectedTab = SpaceTab.Videos
        vm.search(word)
    }

    fun closeSearch() {
        searching = false
        vm.search("")
    }

    /** 正在看的内容，第一次看到时才加载 */
    fun ensureLoaded() {
        if (blocked || vm.mid == 0L) return
        when (tab) {
            SpaceTab.Videos -> vm.videos.ensure()
            SpaceTab.Collections -> vm.collections.ensure()
            SpaceTab.Dynamics -> feedList.ensure()
            SpaceTab.Favorites -> if (vm.showsFavorites) vm.folders.ensure()
            SpaceTab.Seasons -> if (vm.showsSeasons) seasonList.ensure()
        }
    }

    val feedList: PagedList<*, *>
        get() = when (feed) {
            SpaceFeed.Dynamics -> vm.dynamics
            SpaceFeed.Opus -> vm.opus
            SpaceFeed.Articles -> vm.articles
            SpaceFeed.Audios -> vm.audios
        }

    val seasonList: PagedList<SpaceSeason, Int> get() = if (cinema) vm.cinema else vm.bangumi

    // ---------- 打开 ----------

    fun back() {
        nav.popBackStack()
    }

    fun openCollection(collection: SpaceCollection) {
        if (split) detail.open(collection) else nav.navigate(collection.toRoute())
    }

    fun openFolder(folder: SpaceFolder) = vm.openFolder(folder)

    fun openSeason(season: SpaceSeason) = nav.navigate(SeasonRoute(seasonId = season.seasonId))

    fun openFeedItem(item: DynamicItem) {
        openDynamic(nav, context, item)
    }

    fun openOpus(opus: SpaceOpus) = nav.navigate(DynamicDetailRoute(opus.id))

    /** 音频没有对应的页面，用网页听 */
    fun openAudio(audio: SpaceAudio) = links.open("https://www.bilibili.com/audio/au${audio.id}")

    fun openLive(roomId: Long) = nav.navigate(LivePlayerRoute(roomId.toInt()))

    fun openSpace(mid: Long) {
        if (mid > 0L && mid != vm.mid) nav.navigate(SpaceRoute(mid))
    }

    fun openChat() = gate.withLogin { nav.navigate(ChatRoute(vm.mid, vm.profile?.name.orEmpty())) }

    // ---------- 连着播 ----------

    /** 播放列表接口不支持搜索词，搜索时没有「播放全部」 */
    val canPlayAll: Boolean get() = vm.keyword.isEmpty()

    fun playVideos(from: SpaceArchive? = null) = player.playList { vm.preparePlay(from?.aid ?: 0L) }

    fun playCollection(collection: SpaceCollection, from: SpaceArchive? = null) =
        player.playList { vm.preparePlay(collection, from?.aid ?: 0L) }
}

@Composable
internal fun rememberSpaceState(
    vm: UserSpaceViewModel,
    detail: CollectionViewModel,
    nav: NavController,
    split: Boolean,
): SpaceState {
    val player = rememberSpacePlayer(nav)
    val follow = rememberFollowStates()
    val context = LocalContext.current
    val links = rememberBvLinkOpener()
    val gate = LocalWriteGate.current
    val pureMode = rememberUpdatedState(LocalPureMode.current)
    val tab = rememberSaveable { mutableStateOf(SpaceTab.Videos) }
    val feed = rememberSaveable { mutableStateOf(SpaceFeed.Dynamics) }
    val cinema = rememberSaveable { mutableStateOf(false) }
    val searching = rememberSaveable { mutableStateOf(false) }
    val state = remember(vm, detail, nav, split, player, follow, context, links, gate) {
        SpaceState(vm, detail, player, follow, split, nav, context, links, gate, pureMode, tab, feed, cinema, searching)
    }
    LaunchedEffect(state, vm.mid, state.tab, state.feed, state.cinema, state.blocked, vm.showsFavorites, vm.showsSeasons) {
        state.ensureLoaded()
    }
    return state
}
