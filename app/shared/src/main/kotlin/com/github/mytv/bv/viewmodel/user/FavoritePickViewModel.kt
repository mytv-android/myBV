package com.github.mytv.bv.viewmodel.user

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.aaa1115910.biliapi.entity.favorite.FavFolder
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.repositories.FavoriteLibraryRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel

/** 「收藏到」弹层：先在本地勾选，点按钮时一次提交。 */
@KoinViewModel
class FavoritePickViewModel(
    private val repository: FavoriteLibraryRepository,
) : ViewModel() {
    var folders by mutableStateOf<List<FavFolder>>(emptyList())
        private set
    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<Throwable?>(null)
        private set
    var picked by mutableStateOf<Set<Long>>(emptySet())
        private set
    private var before by mutableStateOf<Set<Long>>(emptySet())
    private var aid = 0L
    private var job: Job? = null

    val changed: Boolean get() = picked != before

    /** 每次打开弹层都重新读，勾选状态以服务器为准 */
    fun load(aid: Long) {
        this.aid = aid
        job?.cancel()
        loading = true
        error = null
        folders = emptyList()
        picked = emptySet()
        before = emptySet()
        job = viewModelScope.launch {
            try {
                val fresh = withContext(Dispatchers.IO) { repository.getFoldersFor(aid) }
                folders = fresh
                before = fresh.filter { it.favored }.mapTo(HashSet()) { it.id }
                picked = before
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e
            }
            loading = false
        }
    }

    fun retry() = load(aid)

    /** 满了的夹不能再加，已经在里面的可以拿掉 */
    fun canToggle(folder: FavFolder): Boolean = !folder.isFull || folder.id in before

    fun toggle(folder: FavFolder) {
        if (!canToggle(folder)) return
        picked = if (folder.id in picked) picked - folder.id else picked + folder.id
    }

    /** 新建的夹直接勾上，还没提交 */
    suspend fun create(account: WriteAccount, title: String, intro: String, private: Boolean) {
        val created = repository.createFolder(title, intro, private, account)
        withContext(Dispatchers.Main) {
            if (created.id == 0L) {
                load(aid)
            } else {
                folders = folders.take(1) + created + folders.drop(1)
                picked = picked + created.id
            }
        }
    }

    /** 只提交改过的部分。返回之后视频还在不在收藏里 */
    suspend fun submit(account: WriteAccount): Boolean {
        val target = picked
        val old = before
        repository.setVideoFolders(aid, add = target - old, remove = old - target, account = account)
        withContext(Dispatchers.Main) { before = target }
        return target.isNotEmpty()
    }
}
