package com.github.mytv.bv.viewmodel.user

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.mytv.bv.player.entity.VideoListUgcEpisode
import com.github.mytv.bv.puremode.PureModeRepository
import com.github.mytv.bv.repository.VideoInfoRepository
import com.github.mytv.bv.util.Prefs
import dev.aaa1115910.biliapi.entity.ApiType
import dev.aaa1115910.biliapi.entity.user.DynamicItem
import dev.aaa1115910.biliapi.entity.user.SpaceArchive
import dev.aaa1115910.biliapi.entity.user.SpaceArchiveCursor
import dev.aaa1115910.biliapi.entity.user.SpaceAudio
import dev.aaa1115910.biliapi.entity.user.SpaceCollection
import dev.aaa1115910.biliapi.entity.user.SpaceFolder
import dev.aaa1115910.biliapi.entity.user.SpaceOpus
import dev.aaa1115910.biliapi.entity.user.SpacePartition
import dev.aaa1115910.biliapi.entity.user.SpacePlaylistItem
import dev.aaa1115910.biliapi.entity.user.SpacePrivacy
import dev.aaa1115910.biliapi.entity.user.SpaceProfile
import dev.aaa1115910.biliapi.entity.user.SpaceReportReason
import dev.aaa1115910.biliapi.entity.user.SpaceReportTarget
import dev.aaa1115910.biliapi.entity.user.SpaceSeason
import dev.aaa1115910.biliapi.entity.user.SpaceSupporter
import dev.aaa1115910.biliapi.entity.user.SpaceVideoSort
import dev.aaa1115910.biliapi.http.BiliLiveHttpApi
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.http.entity.live.FollowLiveRoom
import dev.aaa1115910.biliapi.repositories.DynamicRepository
import dev.aaa1115910.biliapi.repositories.RelationRepository
import dev.aaa1115910.biliapi.repositories.RelationUser
import dev.aaa1115910.biliapi.repositories.SpaceRepository
import dev.aaa1115910.biliapi.repositories.UserRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel

/** 按页码加 offset 翻页的位置（动态、图文）。 */
data class FeedCursor(val page: Int = 1, val offset: String = "")

/** UP 主空间。每个标签的内容由界面在第一次显示时调 [PagedList.ensure] 加载。 */
@KoinViewModel
class UserSpaceViewModel(
    private val space: SpaceRepository,
    private val users: UserRepository,
    private val dynamicRepository: DynamicRepository,
    private val relations: RelationRepository,
    private val pureModeRepository: PureModeRepository,
    private val videoInfoRepository: VideoInfoRepository,
) : ViewModel() {
    var mid by mutableLongStateOf(0L)
        private set
    val isSelf: Boolean get() = relations.isLoggedIn && relations.selfMid == mid

    // ---------- 资料 ----------

    var profile by mutableStateOf<SpaceProfile?>(null)
        private set
    var profileError by mutableStateOf<Throwable?>(null)
        private set
    var notice by mutableStateOf("")
        private set
    private var privacy by mutableStateOf<SpacePrivacy?>(null)

    /** 对方公开了没有。没读到设置时先当公开，由服务器决定给不给 */
    val showsFavorites: Boolean get() = isSelf || privacy?.favorites != false
    val showsSeasons: Boolean get() = isSelf || privacy?.bangumi != false

    /** 正在直播或轮播时才有 */
    var live by mutableStateOf<FollowLiveRoom?>(null)
        private set

    /** 直播间号，没开通或没读到时为 0 */
    var roomId by mutableLongStateOf(0L)
        private set
    private var liveLoading = false

    init {
        viewModelScope.launch {
            relations.changes.collect { changed ->
                if (changed == mid) {
                    // 粉丝数过一会儿才变
                    delay(1_500L)
                    loadProfile()
                }
            }
        }
    }

    fun open(target: Long) {
        if (mid == target) return
        mid = target
        loadProfile()
        viewModelScope.launch { quietly { space.getNotice(target) }?.let { notice = it } }
        viewModelScope.launch { privacy = quietly { space.getPrivacy(target) } }
    }

    fun loadProfile() {
        viewModelScope.launch {
            try {
                profile = withContext(Dispatchers.IO) { space.getProfile(mid) }
                profileError = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (profile == null) profileError = e
            }
        }
    }

    /** 进页面和从直播间回来时各查一次。查不到就保留上一次的结果，直播卡不会闪没。 */
    fun refreshLive() {
        if (liveLoading) return
        liveLoading = true
        viewModelScope.launch {
            val rooms = quietly { BiliLiveHttpApi.getLiveStatusByUids(listOf(mid)).getResponseData() }
            if (rooms != null) {
                val room = rooms[mid.toString()]
                roomId = room?.roomId ?: 0L
                live = room?.takeIf { it.liveStatus > 0 }
            }
            liveLoading = false
        }
    }

    // ---------- 投稿 ----------

    var sort by mutableStateOf(SpaceVideoSort.Latest)
        private set
    var tid by mutableIntStateOf(0)
        private set
    var keyword by mutableStateOf("")
        private set
    var total by mutableIntStateOf(0)
        private set

    /** 全部投稿涉及的分区，搜索时不跟着变 */
    val partitions = mutableStateListOf<SpacePartition>()

    val videos = PagedList<SpaceArchive, SpaceArchiveCursor>(viewModelScope, SpaceArchive::aid) { cursor ->
        val word = keyword
        val page = space.getArchives(mid, sort, tid, word, cursor ?: SpaceArchiveCursor())
        withContext(Dispatchers.Main) {
            total = page.total
            if (partitions.isEmpty() && word.isEmpty() && tid == 0) partitions.addAll(page.partitions)
        }
        PagedSlice(page.videos, page.next)
    }

    fun filterVideos(sort: SpaceVideoSort, tid: Int) {
        if (sort == this.sort && tid == this.tid) return
        this.sort = sort
        this.tid = tid
        videos.reload()
    }

    /** 在 TA 的投稿里搜，空 = 不搜。 */
    fun search(word: String) {
        val next = word.trim()
        if (next == keyword) return
        keyword = next
        // 在全部投稿里搜
        if (next.isNotEmpty()) tid = 0
        videos.reload()
    }

    // ---------- 合集与列表 ----------

    val collections = PagedList<SpaceCollection, Int>(viewModelScope, SpaceCollection::key) { cursor ->
        val page = cursor ?: 1
        val data = space.getCollections(mid, page)
        PagedSlice(data.items, if (data.hasMore) page + 1 else null)
    }

    /** 电视上每个合集一行，这里是各行的头一页；读不到是空的，下次滚到时再读 */
    val previews = mutableStateMapOf<String, List<SpaceArchive>>()

    suspend fun loadPreview(collection: SpaceCollection) {
        if (!previews[collection.key].isNullOrEmpty()) return
        previews[collection.key] = quietly {
            space.getCollectionVideos(collection, reversed = false, page = 1).second.videos
        }.orEmpty()
    }

    // ---------- 动态、图文、专栏、音频 ----------

    val dynamics = PagedList<DynamicItem, FeedCursor>(
        viewModelScope,
        { item -> item.id?.takeIf { it.isNotBlank() } ?: item.commentId },
    ) { cursor ->
        val from = cursor ?: FeedCursor()
        val data = if (Prefs.apiType == ApiType.App) {
            users.getSpaceDynamics(mid, from.page, from.offset, ApiType.App)
        } else {
            dynamicRepository.getUserFeed(mid, followed = false, from.page, from.offset)
        }
        PagedSlice(data.dynamics, if (data.hasMore) FeedCursor(from.page + 1, data.historyOffset) else null)
    }

    val opus = opusList(articleOnly = false)
    val articles = opusList(articleOnly = true)

    private fun opusList(articleOnly: Boolean) =
        PagedList<SpaceOpus, FeedCursor>(viewModelScope, SpaceOpus::id) { cursor ->
            val from = cursor ?: FeedCursor()
            val data = space.getOpus(mid, articleOnly, from.page, from.offset)
            PagedSlice(data.items, if (data.hasMore) FeedCursor(from.page + 1, data.offset) else null)
        }

    val audios = PagedList<SpaceAudio, Int>(viewModelScope, SpaceAudio::id) { cursor ->
        val page = cursor ?: 1
        val data = space.getAudios(mid, page)
        PagedSlice(data.items, if (data.hasMore) page + 1 else null)
    }

    // ---------- 收藏夹 ----------

    val folders = PagedList<SpaceFolder, Int>(viewModelScope, SpaceFolder::id) {
        PagedSlice(space.getFolders(mid), next = null)
    }

    /** 打开着的收藏夹 */
    var folder by mutableStateOf<SpaceFolder?>(null)
        private set

    val folderVideos = PagedList<SpaceArchive, Int>(viewModelScope, SpaceArchive::aid) { cursor ->
        val page = cursor ?: 1
        val data = space.getFolderVideos(folder?.id ?: 0L, page)
        PagedSlice(
            // 纯净模式：只留已关注 UP 主的视频
            items = data.videos.filter { pureModeRepository.allowsVideo(it.authorMid) },
            next = if (data.hasMore) page + 1 else null,
        )
    }

    fun openFolder(target: SpaceFolder) {
        if (folder?.id == target.id) return
        folder = target
        folderVideos.reload()
    }

    fun closeFolder() {
        folder = null
        folderVideos.clear()
    }

    // ---------- 追番 ----------

    val bangumi = seasonList(cinema = false)
    val cinema = seasonList(cinema = true)

    private fun seasonList(cinema: Boolean) =
        PagedList<SpaceSeason, Int>(viewModelScope, SpaceSeason::seasonId) { cursor ->
            val page = cursor ?: 1
            val data = space.getSeasons(mid, cinema, page)
            PagedSlice(data.items, if (data.hasMore) page + 1 else null)
        }

    // ---------- 名单 ----------

    val guards = PagedList<SpaceSupporter, Int>(viewModelScope, ::supporterKey) { cursor ->
        val page = cursor ?: 1
        val data = space.getGuards(mid, roomId, page)
        PagedSlice(data.items, if (data.hasMore) page + 1 else null)
    }

    val chargers = PagedList<SpaceSupporter, Int>(viewModelScope, ::supporterKey) { cursor ->
        val page = cursor ?: 1
        val data = space.getChargers(mid, page)
        PagedSlice(data.items, if (data.hasMore) page + 1 else null)
    }

    /** 我和 TA 都关注了的人，要登录 */
    val common = PagedList<RelationUser, Int>(viewModelScope, RelationUser::mid) { cursor ->
        val page = cursor ?: 1
        val data = relations.getCommonFollowings(mid, page)
        PagedSlice(data.users, if (data.hasMore) page + 1 else null)
    }

    // ---------- 连续播放 ----------

    /**
     * 按现在的排序和分区连着播放投稿，从 [startAid] 开始，0 = 第一个。
     * 写好播放列表后返回要播的第一个，没有能播的返回 null；读取失败会抛出。
     */
    suspend fun preparePlay(startAid: Long = 0L): SpacePlaylistItem? =
        videoInfoRepository.queue(withContext(Dispatchers.IO) { space.getSpacePlaylist(mid, sort, tid, startAid) })

    suspend fun preparePlay(collection: SpaceCollection, startAid: Long = 0L): SpacePlaylistItem? =
        videoInfoRepository.queue(
            withContext(Dispatchers.IO) { space.getCollectionPlaylist(collection, reversed = false, startAid) }
        )

    // ---------- 举报 ----------

    suspend fun report(account: WriteAccount, targets: Set<SpaceReportTarget>, reason: SpaceReportReason?) =
        space.report(account, mid, targets, reason)

    /** 附带的内容，读不到就不显示。 */
    private suspend fun <T : Any> quietly(block: suspend () -> T): T? = try {
        withContext(Dispatchers.IO) { block() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

/** 匿名的人 mid 是 0，按名次区分 */
private fun supporterKey(item: SpaceSupporter): Any = if (item.mid > 0L) item.mid else "rank-${item.rank}"

/** 把 [items] 写成播放列表，返回第一个。 */
internal fun VideoInfoRepository.queue(items: List<SpacePlaylistItem>): SpacePlaylistItem? {
    val first = items.firstOrNull() ?: return null
    clearInteractivePlaybackContext()
    replaceVideoList(
        items.mapIndexed { index, item ->
            VideoListUgcEpisode(aid = item.aid, cid = item.cid, title = item.title, index = index)
        }
    )
    return first
}
