package com.github.mytv.bv.viewmodel.pgc

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.mytv.bv.viewmodel.user.PagedList
import com.github.mytv.bv.viewmodel.user.PagedSlice
import dev.aaa1115910.biliapi.entity.pgc.SeasonReview
import dev.aaa1115910.biliapi.entity.pgc.SeasonReviewHead
import dev.aaa1115910.biliapi.entity.pgc.SeasonReviewPage
import dev.aaa1115910.biliapi.entity.pgc.SeasonReviewSort
import dev.aaa1115910.biliapi.http.BiliSessionApi
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.repositories.PgcReviewRepository
import dev.aaa1115910.biliapi.repositories.PgcSeasonRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel

/** 提交时发现线上的短评和打开时不一样 */
class ReviewChangedException(message: String) : Exception(message)

/**
 * 正在写的短评，关掉编辑框也留着，发出去才清掉。
 *
 * @param target 要改的那一条，新写时为空
 * @param carried 线上那条变了，但手里还有没发出去的：内容接着用，[conflict] 提醒对照线上的
 */
class ReviewDraft(val target: SeasonReview?, carried: ReviewDraft? = null) {
    var stars: Int by mutableIntStateOf(carried?.stars ?: target?.stars ?: 0)
    var text: String by mutableStateOf(carried?.text ?: target?.content.orEmpty())
    var share by mutableStateOf(false)

    val conflict: Boolean = carried != null && target != null
    val edited: Boolean get() = text != target?.content.orEmpty() || stars != (target?.stars ?: 0)
}

/** 点评页：短评和长评，写、改、删自己的短评，赞和踩。 */
@KoinViewModel
class SeasonReviewViewModel(
    private val repository: PgcReviewRepository,
    private val seasonRepository: PgcSeasonRepository,
    private val session: BiliSessionApi,
) : ViewModel() {
    private var mediaId = 0L

    /** 现在页面上的内容是给哪个账号读的 */
    private var viewer = 0L

    var head by mutableStateOf<SeasonReviewHead?>(null)
        private set
    var headError by mutableStateOf<Throwable?>(null)
        private set

    /** 能不能写点评，还没读到时为 null */
    var canWrite by mutableStateOf<Boolean?>(null)
        private set

    var showLong by mutableStateOf(false)
        private set
    var sort by mutableStateOf(SeasonReviewSort.Default)
        private set
    var shortTotal by mutableIntStateOf(0)
        private set
    var longTotal by mutableIntStateOf(0)
        private set

    val short = PagedList<SeasonReview, String>(viewModelScope, SeasonReview::id) { cursor ->
        slice(repository.getShort(mediaId, sort, cursor)) { shortTotal = it }
    }
    val long = PagedList<SeasonReview, String>(viewModelScope, SeasonReview::id) { cursor ->
        slice(repository.getLong(mediaId, sort, cursor)) { longTotal = it }
    }
    val list: PagedList<SeasonReview, String> get() = if (showLong) long else short

    /** 赞、踩之后的样子，按 id 盖在列表上 */
    private val touched = mutableStateMapOf<Long, SeasonReview>()

    var draft by mutableStateOf<ReviewDraft?>(null)
        private set

    /** 自己写过的短评 */
    val mine: SeasonReview? get() = head?.mine ?: short.items.firstOrNull { isMine(it) }

    /** 进页面和登录回来时都调用：换了账号，自己写的那条和赞踩要重读 */
    fun open(mediaId: Long) {
        val mid = if (session.isLoggedIn) session.mid else 0L
        if (this.mediaId == mediaId && viewer == mid) return
        this.mediaId = mediaId
        viewer = mid
        head = null
        draft = null
        touched.clear()
        loadHead()
        short.reload()
        long.reload()
    }

    fun loadHead() {
        headError = null
        viewModelScope.launch {
            try {
                val data = withContext(Dispatchers.IO) { repository.getHead(mediaId) }
                head = data
                if (canWrite == null && data != null) loadPermission(data.media.seasonId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                headError = e
            }
        }
    }

    private suspend fun loadPermission(seasonId: Int) {
        canWrite = try {
            withContext(Dispatchers.IO) { seasonRepository.getExtra(seasonId) }?.allowReview
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    fun switchTo(long: Boolean) {
        showLong = long
    }

    fun sortBy(value: SeasonReviewSort) {
        if (sort == value) return
        sort = value
        touched.clear()
        short.reload()
        long.reload()
    }

    fun isMine(review: SeasonReview): Boolean = session.isLoggedIn && review.mid == session.mid

    fun shown(review: SeasonReview): SeasonReview = touched[review.id] ?: review

    private suspend fun slice(page: SeasonReviewPage, onTotal: (Int) -> Unit): PagedSlice<SeasonReview, String> {
        withContext(Dispatchers.Main) { onTotal(page.total) }
        return PagedSlice(page.items, page.next)
    }

    // ---------- 写操作：由界面的 WriteGate 调用 ----------

    /** 打开编辑框前先读一遍线上的：写过就改那一条，没写过就新写。同一条没写完的草稿接着写 */
    suspend fun prepareDraft() {
        val latest = repository.getHead(mediaId)
        withContext(Dispatchers.Main) {
            if (latest != null) head = latest
            val target = mine
            val old = draft
            val same = if (target == null) old != null && old.target == null else target.sameAs(old?.target)
            if (!same) draft = ReviewDraft(target, carried = old?.takeIf { it.edited })
        }
    }

    suspend fun submit(account: WriteAccount, draft: ReviewDraft) {
        val text = draft.text.trim()
        ensureUnchanged(draft.target)
        val target = draft.target
        if (target == null) repository.post(mediaId, draft.stars, text, draft.share, account)
        else repository.modify(mediaId, target.id, draft.stars, text, account)
        withContext(Dispatchers.Main) {
            this@SeasonReviewViewModel.draft = null
            reloadMine()
        }
    }

    suspend fun delete(account: WriteAccount, review: SeasonReview) {
        ensureUnchanged(review)
        repository.delete(mediaId, review.id, account)
        withContext(Dispatchers.Main) {
            draft = null
            short.remove(listOf(review.id))
            reloadMine()
        }
    }

    /** 服务器给了自己的那条才能比；没给就交给服务器判断 */
    private suspend fun ensureUnchanged(target: SeasonReview?) {
        val latest = repository.getHead(mediaId) ?: return
        val online = latest.mine ?: return
        if (online.sameAs(target)) return
        withContext(Dispatchers.Main) { head = latest }
        throw ReviewChangedException(
            if (target == null) "你已经写过短评了，关掉后重新打开就能改那一条" else "这条短评在别处改过了，关掉后重新打开再改"
        )
    }

    private fun SeasonReview.sameAs(other: SeasonReview?): Boolean =
        other != null && id == other.id && stars == other.stars && content == other.content

    private fun reloadMine() {
        head = head?.let { SeasonReviewHead(it.media, null) }
        loadHead()
        short.reload(keepItems = true)
    }

    suspend fun toggleLike(account: WriteAccount, review: SeasonReview) {
        repository.toggleLike(mediaId, review.id, account)
        val liked = !review.liked
        touch(review.copy(liked = liked, disliked = false, likes = (review.likes + if (liked) 1 else -1).coerceAtLeast(0)))
    }

    suspend fun toggleDislike(account: WriteAccount, review: SeasonReview) {
        repository.toggleDislike(mediaId, review.id, account)
        val likes = if (review.liked) (review.likes - 1).coerceAtLeast(0) else review.likes
        touch(review.copy(liked = false, disliked = !review.disliked, likes = likes))
    }

    private suspend fun touch(review: SeasonReview) = withContext(Dispatchers.Main) { touched[review.id] = review }
}
