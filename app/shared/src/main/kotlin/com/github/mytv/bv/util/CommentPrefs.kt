package com.github.mytv.bv.util

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.github.mytv.bv.BVApp
import de.schnettler.datastore.manager.PreferenceRequest
import dev.aaa1115910.biliapi.entity.reply.Comment
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

/** 评论过滤，默认全关。 */
data class CommentFilter(
    /** 不看带货评论 */
    val hideGoods: Boolean = false,
    /** 含有任意一个词就不显示，不区分大小写 */
    val words: List<String> = emptyList(),
    /** 不看这些人的评论 */
    val users: Set<Long> = emptySet(),
    val myMid: Long = 0L,
) {
    val isActive: Boolean get() = hideGoods || words.isNotEmpty() || users.isNotEmpty()

    /** 自己发的、置顶的始终显示 */
    fun hides(comment: Comment): Boolean = when {
        !isActive || comment.isPinned || comment.mid == myMid -> false
        comment.mid in users -> true
        hideGoods && comment.links.any { it.isGoods } -> true
        words.isEmpty() -> false
        else -> comment.text.let { text -> words.any { text.contains(it, ignoreCase = true) } }
    }
}

object CommentPrefs {
    private val goods = PreferenceRequest(booleanPreferencesKey("comment_filter_goods"), false)
    private val words = PreferenceRequest(stringPreferencesKey("comment_filter_words"), "")
    private val users = PreferenceRequest(stringPreferencesKey("comment_filter_users"), "")

    val filterFlow: Flow<CommentFilter> = with(BVApp.dataStoreManager) {
        combine(
            getPreferenceFlow(goods),
            getPreferenceFlow(words),
            getPreferenceFlow(users),
            getPreferenceFlow(PrefKeys.prefUidRequest),
        ) { hideGoods, wordText, userText, uid ->
            CommentFilter(
                hideGoods = hideGoods,
                words = wordText.lines().map { it.trim() }.filter { it.isNotEmpty() },
                users = userText.split(',').mapNotNullTo(HashSet()) { it.toLongOrNull() },
                myMid = uid,
            )
        }
    }

    suspend fun filter(): CommentFilter = filterFlow.first()

    suspend fun save(filter: CommentFilter) {
        with(BVApp.dataStoreManager) {
            editPreference(goods.key, filter.hideGoods)
            editPreference(words.key, filter.words.joinToString("\n"))
            editPreference(users.key, filter.users.joinToString(","))
        }
    }
}
