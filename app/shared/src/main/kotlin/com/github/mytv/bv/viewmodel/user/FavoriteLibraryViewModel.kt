package com.github.mytv.bv.viewmodel.user

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.mytv.bv.player.entity.VideoListUgcEpisode
import com.github.mytv.bv.puremode.PureModeRepository
import com.github.mytv.bv.repository.SeasonFollowStore
import com.github.mytv.bv.repository.VideoInfoRepository
import com.github.mytv.bv.util.Prefs
import dev.aaa1115910.biliapi.entity.favorite.FavArticle
import dev.aaa1115910.biliapi.entity.favorite.FavFolder
import dev.aaa1115910.biliapi.entity.favorite.FavNote
import dev.aaa1115910.biliapi.entity.favorite.FavOrder
import dev.aaa1115910.biliapi.entity.favorite.FavPage
import dev.aaa1115910.biliapi.entity.favorite.FavResource
import dev.aaa1115910.biliapi.entity.favorite.FavResourceKind
import dev.aaa1115910.biliapi.entity.favorite.FavSubscription
import dev.aaa1115910.biliapi.entity.favorite.FavTopic
import dev.aaa1115910.biliapi.entity.season.FollowingSeason
import dev.aaa1115910.biliapi.entity.season.FollowingSeasonType
import dev.aaa1115910.biliapi.entity.season.SeasonFollowState
import dev.aaa1115910.biliapi.http.BiliSessionApi
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.repositories.FavoriteLibraryRepository
import dev.aaa1115910.biliapi.repositories.SeasonRepository
import dev.aaa1115910.biliapi.repositories.UserRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel

/** 收藏页的几类内容。[Folders] 是视频收藏夹 */
enum class FavTab { Folders, Bangumi, Cinema, Articles, Notes, Topics, Subscriptions }

/** 保存前发现线上版本已经变了，[online] 是最新的样子；为空表示整个列表变了 */
class FavoriteChangedException(val online: FavFolder?, message: String) : RuntimeException(message)

/** 收藏页：收藏夹管理、夹内搜索排序和批量整理，以及追番追剧、专栏、笔记、话题、订阅。 */
@KoinViewModel
class FavoriteLibraryViewModel(
    private val repository: FavoriteLibraryRepository,
    private val seasonRepository: SeasonRepository,
    private val userRepository: UserRepository,
    private val watchLater: WatchLaterAdder,
    private val followStore: SeasonFollowStore,
    private val session: BiliSessionApi,
    private val pureModeRepository: PureModeRepository,
    private val videoInfoRepository: VideoInfoRepository,
) : ViewModel() {
    var loggedIn by mutableStateOf(session.isLoggedIn)
        private set
    private var owner = 0L

    var tab by mutableStateOf(FavTab.Folders)
        private set

    /** 换一类内容；正在看别人的收藏夹、或者在搜全部收藏夹时先退出来 */
    fun select(tab: FavTab) {
        if (everywhere || current?.let { isMine(it) } == false) closeFolder()
        this.tab = tab
    }

    /** 各类的总数，读到过才有 */
    private val totals = mutableStateMapOf<FavTab, Int>()

    fun total(tab: FavTab): Int? = totals[tab]

    /** 进页面、从别的页面回来时调用 */
    fun refresh() {
        loggedIn = session.isLoggedIn
        val mid = if (loggedIn) session.mid else 0L
        if (mid != owner) {
            owner = mid
            folders = emptyList()
            foldersLoaded = false
            current = null
            totals.clear()
            listOf(resources, bangumi, cinema, articles, notes, topics, subscriptions).forEach { it.clear() }
        }
        if (mid == 0L) return
        loadFolders()
        if (current != null && !everywhere && keyword.isEmpty() && order == FavOrder.Recent) resources.refreshHead()
    }

    // ---------- 收藏夹 ----------

    var folders by mutableStateOf<List<FavFolder>>(emptyList())
        private set
    var foldersLoaded by mutableStateOf(false)
        private set
    var foldersLoading by mutableStateOf(false)
        private set
    var foldersError by mutableStateOf<Throwable?>(null)
        private set
    private var foldersJob: Job? = null

    fun loadFolders() {
        val mid = owner
        foldersJob?.cancel()
        foldersLoading = true
        foldersError = null
        foldersJob = viewModelScope.launch {
            try {
                val fresh = withContext(Dispatchers.IO) { repository.getFolders() }
                if (session.mid == mid) showFolders(fresh)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                foldersError = e
            }
            foldersLoading = false
        }
    }

    private fun showFolders(fresh: List<FavFolder>) {
        folders = fresh
        foldersLoaded = true
        totals[FavTab.Folders] = fresh.size
        // 打开着的夹跟着更新；已经在别处删掉的就关掉
        val open = current ?: return
        if (isMine(open)) current = fresh.firstOrNull { it.id == open.id }
    }

    private fun updateFolder(id: Long, change: (FavFolder) -> FavFolder) {
        folders = folders.map { if (it.id == id) change(it) else it }
        current = current?.let { if (it.id == id) change(it) else it }
    }

    fun isMine(folder: FavFolder): Boolean = folder.mid == session.mid

    suspend fun createFolder(account: WriteAccount, title: String, intro: String, private: Boolean) {
        val created = repository.createFolder(title, intro, private, account)
        withContext(Dispatchers.Main) {
            // 接口没给全时重新读一遍
            if (created.id == 0L) loadFolders()
            else showFolders(folders.take(1) + created.copy(mid = account.mid) + folders.drop(1))
        }
    }

    /** 保存前重读一次：别处改过就不覆盖，抛 [FavoriteChangedException] */
    suspend fun editFolder(account: WriteAccount, before: FavFolder, title: String, intro: String, private: Boolean) {
        val online = repository.getFolder(before.id)
        if (online.title != before.title || online.intro != before.intro || online.isPrivate != before.isPrivate) {
            withContext(Dispatchers.Main) {
                updateFolder(online.id) { it.copy(title = online.title, intro = online.intro, isPrivate = online.isPrivate) }
            }
            throw FavoriteChangedException(online, "这个收藏夹刚在别处改过，没有保存")
        }
        repository.editFolder(online.copy(title = title, intro = intro, isPrivate = private), account)
        withContext(Dispatchers.Main) {
            updateFolder(before.id) { it.copy(title = title, intro = intro, isPrivate = private) }
        }
    }

    suspend fun deleteFolder(account: WriteAccount, folder: FavFolder) {
        repository.deleteFolder(folder.id, account)
        withContext(Dispatchers.Main) {
            if (current?.id == folder.id) current = null
            showFolders(folders.filterNot { it.id == folder.id })
        }
    }

    /** [ids] 是新顺序。收藏夹在别处增减过时不提交 */
    suspend fun sortFolders(account: WriteAccount, ids: List<Long>) {
        val online = repository.getFolders()
        if (online.map { it.id }.toSet() != ids.toSet()) {
            withContext(Dispatchers.Main) { showFolders(online) }
            throw FavoriteChangedException(null, "收藏夹刚在别处改过，顺序没有保存，请重新排")
        }
        repository.sortFolders(ids, account)
        val byId = online.associateBy { it.id }
        withContext(Dispatchers.Main) { showFolders(ids.mapNotNull { byId[it] }) }
    }

    // ---------- 夹里的内容 ----------

    /** 打开着的收藏夹；搜全部收藏夹时是任意一个自己的夹，看 [everywhere] */
    var current by mutableStateOf<FavFolder?>(null)
        private set
    var everywhere by mutableStateOf(false)
        private set
    var keyword by mutableStateOf("")
        private set
    var order by mutableStateOf(FavOrder.Recent)
        private set

    /** 夹里不认识、没显示的条数 */
    var skipped by mutableIntStateOf(0)
        private set

    val resources = PagedList<FavResource, Int>(viewModelScope, FavResource::key) { from ->
        val folder = current ?: return@PagedList PagedSlice(emptyList(), null)
        val page = from ?: 1
        val data = repository.getResources(folder.id, page, keyword, order, everywhere)
        withContext(Dispatchers.Main) { skipped = if (page == 1) data.skipped else skipped + data.skipped }
        PagedSlice(
            // 纯净模式：只留已关注 UP 主的内容，番剧一并去掉
            items = data.items.filter { item ->
                pureModeRepository.allowsVideo(item.authorMid.takeUnless { item.kind == FavResourceKind.Episode })
            },
            next = if (data.hasMore) page + 1 else null,
        )
    }

    fun open(folder: FavFolder) {
        if (current?.id == folder.id && !everywhere) return
        current = folder
        everywhere = false
        keyword = ""
        resources.reload()
    }

    fun closeFolder() {
        current = null
        everywhere = false
        keyword = ""
        resources.clear()
    }

    /** 在全部收藏夹里搜 */
    fun searchEverywhere(word: String) {
        val next = word.trim()
        if (next.isEmpty() || (everywhere && next == keyword)) return
        current = folders.firstOrNull() ?: return
        everywhere = true
        keyword = next
        resources.reload()
    }

    fun search(word: String) {
        val next = word.trim()
        if (next == keyword) return
        keyword = next
        resources.reload()
    }

    fun sortBy(value: FavOrder) {
        if (order == value) return
        order = value
        resources.reload()
    }

    /** 从 [first] 开始把已经加载出来的视频连着播。没有能播的返回 null */
    fun preparePlayAll(first: FavResource? = null): FavResource? {
        val playable = resources.items.filter { !it.invalid && it.kind == FavResourceKind.Video && it.cid > 0L }
        val start = first ?: playable.firstOrNull() ?: return null
        videoInfoRepository.clearInteractivePlaybackContext()
        videoInfoRepository.replaceVideoList(
            playable.mapIndexed { index, item ->
                VideoListUgcEpisode(aid = item.id, cid = item.cid, title = item.title, index = index)
            }
        )
        return start
    }

    suspend fun removeResources(account: WriteAccount, folder: FavFolder, keys: Collection<String>) {
        repository.removeFrom(folder.id, keys, account) { done ->
            withContext(Dispatchers.Main) { onRemoved(folder.id, done) }
        }
    }

    suspend fun transfer(account: WriteAccount, move: Boolean, from: FavFolder, to: FavFolder, keys: Collection<String>) {
        repository.transfer(move, from.id, to.id, keys, account) { done ->
            withContext(Dispatchers.Main) {
                updateFolder(to.id) { it.copy(count = it.count + done.size) }
                if (move) onRemoved(from.id, done)
            }
        }
    }

    private fun onRemoved(folderId: Long, keys: List<String>) {
        updateFolder(folderId) { it.copy(count = (it.count - keys.size).coerceAtLeast(0)) }
        if (current?.id == folderId) resources.remove(keys)
    }

    suspend fun cleanInvalid(account: WriteAccount, folder: FavFolder) {
        repository.cleanInvalid(folder.id, account)
        withContext(Dispatchers.Main) {
            loadFolders()
            if (current?.id == folder.id) resources.reload(keepItems = true)
        }
    }

    suspend fun sortResources(account: WriteAccount, folder: FavFolder, moves: List<Pair<String, String?>>) {
        repository.sortResources(folder.id, moves, account)
        withContext(Dispatchers.Main) { if (current?.id == folder.id) resources.reload(keepItems = true) }
    }

    suspend fun addToView(account: WriteAccount, items: List<FavResource>): BatchResult =
        watchLater.add(account, items.filter { it.kind == FavResourceKind.Video && !it.invalid }.map { it.id })

    // ---------- 追番、专栏、笔记、话题、订阅 ----------

    val bangumi = seasons(FavTab.Bangumi, FollowingSeasonType.Bangumi)
    val cinema = seasons(FavTab.Cinema, FollowingSeasonType.Cinema)
    val articles = paged(FavTab.Articles, FavArticle::opusId) { repository.getArticles(it) }
    val topics = paged(FavTab.Topics, FavTopic::id) { repository.getTopics(it) }
    val subscriptions = paged(FavTab.Subscriptions, FavSubscription::key) { repository.getSubscriptions(it) }

    /** 笔记分公开和没公开两种，一次看一种 */
    var publicNotes by mutableStateOf(false)
        private set
    val notes = paged(FavTab.Notes, FavNote::id) { repository.getNotes(publicNotes, it) }

    fun showPublicNotes(value: Boolean) {
        if (publicNotes == value) return
        publicNotes = value
        totals.remove(FavTab.Notes)
        notes.reload()
    }

    fun pagesOf(tab: FavTab): PagedList<*, *>? = when (tab) {
        FavTab.Folders -> null
        FavTab.Bangumi -> bangumi
        FavTab.Cinema -> cinema
        FavTab.Articles -> articles
        FavTab.Notes -> notes
        FavTab.Topics -> topics
        FavTab.Subscriptions -> subscriptions
    }

    private fun <T : Any> paged(tab: FavTab, keyOf: (T) -> Any, fetch: suspend (Int) -> FavPage<T>) =
        PagedList<T, Int>(viewModelScope, keyOf) { from ->
            val page = from ?: 1
            val data = fetch(page)
            data.total?.let { withContext(Dispatchers.Main) { totals[tab] = it } }
            PagedSlice(data.items, if (data.hasMore) page + 1 else null)
        }

    private fun seasons(tab: FavTab, type: FollowingSeasonType) = paged(tab, FollowingSeason::seasonId) { page ->
        val data = seasonRepository.getFollowingSeasons(
            type = type,
            pageNumber = page,
            pageSize = SEASON_PAGE_SIZE,
            preferApiType = Prefs.apiType,
        )
        FavPage(data.list, data.list.isNotEmpty() && page * SEASON_PAGE_SIZE < data.total, data.total)
    }

    private fun reduce(tab: FavTab, count: Int) {
        totals[tab]?.let { totals[tab] = (it - count).coerceAtLeast(0) }
    }

    suspend fun unfollow(tab: FavTab, seasonId: Int) {
        userRepository.delSeasonFollow(seasonId, Prefs.apiType)
        withContext(Dispatchers.Main) {
            (if (tab == FavTab.Cinema) cinema else bangumi).remove(listOf(seasonId))
            reduce(tab, 1)
            // 影视页和作品页共用这份追番状态
            followStore.put(seasonId, SeasonFollowState(followed = false))
        }
    }

    suspend fun removeArticle(account: WriteAccount, opusId: String) {
        repository.removeArticle(opusId, account)
        withContext(Dispatchers.Main) { articles.remove(listOf(opusId)) }
    }

    suspend fun deleteNote(account: WriteAccount, note: FavNote) {
        repository.deleteNotes(note.isPublic, listOf(note.id), account)
        withContext(Dispatchers.Main) {
            notes.remove(listOf(note.id))
            reduce(FavTab.Notes, 1)
        }
    }

    suspend fun removeTopic(account: WriteAccount, id: Long) {
        repository.removeTopic(id, account)
        withContext(Dispatchers.Main) {
            topics.remove(listOf(id))
            reduce(FavTab.Topics, 1)
        }
    }

    suspend fun unsubscribe(account: WriteAccount, item: FavSubscription) {
        repository.setSubscribed(item, false, account)
        withContext(Dispatchers.Main) {
            subscriptions.remove(listOf(item.key))
            reduce(FavTab.Subscriptions, 1)
        }
    }

    private companion object {
        const val SEASON_PAGE_SIZE = 30
    }
}
