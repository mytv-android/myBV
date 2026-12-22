package com.github.mytv.bv.viewmodel.user

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.mytv.bv.repository.VideoInfoRepository
import dev.aaa1115910.biliapi.entity.user.SpaceArchive
import dev.aaa1115910.biliapi.entity.user.SpaceCollection
import dev.aaa1115910.biliapi.entity.user.SpacePlaylistItem
import dev.aaa1115910.biliapi.repositories.SpaceRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel

/** 一个合集或列表里的视频：正倒序、从某一集开始连着播。 */
@KoinViewModel
class CollectionViewModel(
    private val space: SpaceRepository,
    private val videoInfoRepository: VideoInfoRepository,
) : ViewModel() {
    var collection by mutableStateOf<SpaceCollection?>(null)
        private set
    var reversed by mutableStateOf(false)
        private set

    val videos = PagedList<SpaceArchive, Int>(viewModelScope, SpaceArchive::aid) { cursor ->
        val page = cursor ?: 1
        val current = collection
        if (current == null) {
            PagedSlice(emptyList(), null)
        } else {
            val (info, data) = space.getCollectionVideos(current, reversed, page)
            // 从链接进来时标题和封面是空的，第一页回来才有
            withContext(Dispatchers.Main) { collection = info }
            PagedSlice(data.videos, if (data.next != null) page + 1 else null)
        }
    }

    /** 接着看哪一集：看到最后的那一集，看完了就是它的下一集。没登录、没看过时为 null */
    val resume: SpaceArchive?
        get() {
            val ordered = if (reversed) videos.items.asReversed() else videos.items
            val last = ordered.indexOfLast { it.position != 0 }
            return when {
                last < 0 -> null
                ordered[last].position > 0 -> ordered[last]
                else -> ordered.getOrNull(last + 1)
            }
        }

    fun open(target: SpaceCollection) {
        val current = collection
        if (current != null && current.key == target.key && current.mid == target.mid) return
        collection = target
        reversed = false
        videos.reload()
    }

    fun showReversed(value: Boolean) {
        if (reversed == value) return
        reversed = value
        videos.reload()
    }

    /** 从 [startAid] 开始连着播，0 = 从第一集。没有能播的返回 null，读取失败会抛出 */
    suspend fun preparePlay(startAid: Long = 0L): SpacePlaylistItem? {
        val current = collection ?: return null
        return videoInfoRepository.queue(
            withContext(Dispatchers.IO) { space.getCollectionPlaylist(current, reversed, startAid) }
        )
    }
}
