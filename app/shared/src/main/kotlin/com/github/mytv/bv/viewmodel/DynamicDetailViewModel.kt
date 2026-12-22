package com.github.mytv.bv.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.mytv.bv.util.fWarn
import com.github.mytv.bv.viewmodel.dynamic.DynamicChange
import com.github.mytv.bv.viewmodel.dynamic.DynamicMarks
import com.github.mytv.bv.viewmodel.user.PagedList
import com.github.mytv.bv.viewmodel.user.PagedSlice
import dev.aaa1115910.biliapi.entity.ApiType
import dev.aaa1115910.biliapi.entity.user.DynamicBlock
import dev.aaa1115910.biliapi.entity.user.DynamicItem
import dev.aaa1115910.biliapi.entity.user.DynamicReaction
import dev.aaa1115910.biliapi.entity.user.DynamicRepost
import dev.aaa1115910.biliapi.entity.user.DynamicType
import dev.aaa1115910.biliapi.http.entity.BiliApiException
import dev.aaa1115910.biliapi.http.entity.BiliErrorKind
import dev.aaa1115910.biliapi.repositories.DynamicRepository
import dev.aaa1115910.biliapi.repositories.UserRepository
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel

/** 一条动态的全文、转发和赞。评论在 [CommentViewModel]。 */
@KoinViewModel
class DynamicDetailViewModel(
    private val repository: DynamicRepository,
    private val userRepository: UserRepository,
) : ViewModel() {
    private val logger = KotlinLogging.logger { }

    var dynamicId by mutableStateOf("")
        private set
    var dynamicItem by mutableStateOf<DynamicItem?>(null)
        private set
    var error by mutableStateOf<Throwable?>(null)
        private set

    /** 图文和专栏的全文。空的就显示 [dynamicItem] 里的正文 */
    var content by mutableStateOf<List<DynamicBlock>>(emptyList())
        private set
    var contentLoading by mutableStateOf(false)
        private set

    /** 全文没读到，现在显示的可能只有开头 */
    var contentError by mutableStateOf<Throwable?>(null)
        private set

    private var job: Job? = null
    private var contentJob: Job? = null

    val reposts = PagedList<DynamicRepost, String>(viewModelScope, { it.id }) { offset ->
        val page = repository.getReposts(dynamicId, offset.orEmpty())
        PagedSlice(page.items, page.offset.takeIf { page.hasMore && it.isNotEmpty() })
    }
    val reactions = PagedList<DynamicReaction, String>(viewModelScope, { it.mid }) { offset ->
        val page = repository.getReactions(dynamicId, offset.orEmpty())
        PagedSlice(page.items, page.offset.takeIf { page.hasMore && it.isNotEmpty() })
    }

    init {
        viewModelScope.launch {
            DynamicMarks.changes.collect { change ->
                if (change is DynamicChange.Edited && change.id == dynamicId) load(change.id, force = true)
            }
        }
    }

    /** 详情页用：只有编号，内容要读。 */
    fun load(id: String, force: Boolean = false) {
        if (!force && id == dynamicId && (dynamicItem != null || job?.isActive == true)) return
        if (id != dynamicId) reset(id)
        error = null
        job?.cancel()
        job = viewModelScope.launch {
            try {
                val item = withContext(Dispatchers.IO) { fetch(id) }
                DynamicMarks.refreshed(listOf(item))
                dynamicItem = item
                loadContent(item)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.fWarn { "Load dynamic $id failed: ${e.stackTraceToString()}" }
                error = e
            }
        }
    }

    /** 分栏用：列表里已经有内容，只补全文。 */
    fun show(item: DynamicItem) {
        val id = item.id.orEmpty()
        if (id == dynamicId && dynamicItem != null) {
            dynamicItem = item
            return
        }
        job?.cancel()
        reset(id)
        dynamicItem = item
        loadContent(item)
    }

    fun clear() {
        job?.cancel()
        reset("")
    }

    fun retryContent() {
        dynamicItem?.let { loadContent(it) }
    }

    private fun reset(id: String) {
        contentJob?.cancel()
        dynamicId = id
        dynamicItem = null
        error = null
        content = emptyList()
        contentError = null
        contentLoading = false
        reposts.clear()
        reactions.clear()
    }

    /** 网页接口偶尔会被风控拦下：先用 App 接口试，还不行就缓一下再要一次 */
    private suspend fun fetch(id: String): DynamicItem = try {
        repository.getDetail(id)
    } catch (e: BiliApiException) {
        if (e.kind != BiliErrorKind.Captcha) throw e
        try {
            userRepository.getDynamicDetail(id, ApiType.App)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            delay(1_500L)
            repository.getDetail(id)
        }
    }

    private fun loadContent(item: DynamicItem) {
        val id = item.id ?: return
        if (!item.folded && item.type != DynamicType.Article) {
            content = emptyList()
            return
        }
        contentJob?.cancel()
        contentLoading = true
        contentError = null
        contentJob = viewModelScope.launch {
            try {
                content = withContext(Dispatchers.IO) { repository.getContent(id) }
                contentLoading = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.fWarn { "Load dynamic content $id failed: ${e.message}" }
                contentError = e
                contentLoading = false
            }
        }
    }
}
