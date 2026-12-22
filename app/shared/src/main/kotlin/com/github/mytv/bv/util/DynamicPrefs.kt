package com.github.mytv.bv.util

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.github.mytv.bv.BVApp
import de.schnettler.datastore.manager.PreferenceRequest
import dev.aaa1115910.biliapi.entity.user.DynamicAdditional
import dev.aaa1115910.biliapi.entity.user.DynamicItem
import dev.aaa1115910.biliapi.entity.user.DynamicTextNode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first

/** 不想看的动态，只管这台设备，默认全关。 */
data class DynamicMute(
    /** 不看带货的 */
    val hideGoods: Boolean = false,
    /** 含有任意一个词就不显示；两边加 / 的按正则匹配。都不区分大小写 */
    val words: List<String> = emptyList(),
    /** 不看这些人的，值是名字 */
    val users: Map<Long, String> = emptyMap(),
    val myMid: Long = 0L,
) {
    private val rules = words.mapNotNull { ruleOf(it) }

    val isActive: Boolean get() = hideGoods || rules.isNotEmpty() || users.isNotEmpty()

    /** 转发的，原来那条不想看也不显示。自己发的始终显示 */
    fun hides(item: DynamicItem): Boolean {
        if (!isActive || item.author.mid == myMid) return false
        val parts = listOfNotNull(item, item.orig)
        return parts.any { part ->
            part.author.mid in users ||
                (hideGoods && part.isGoods()) ||
                (rules.isNotEmpty() && part.plainText().let { text -> rules.any { it.containsMatchIn(text) } })
        }
    }

    companion object {
        /** 正则写错了时返回 null */
        fun ruleOf(word: String): Regex? {
            val text = word.trim()
            if (text.isEmpty()) return null
            if (!isPattern(text)) return Regex(Regex.escape(text), RegexOption.IGNORE_CASE)
            return runCatching { Regex(text.substring(1, text.length - 1), RegexOption.IGNORE_CASE) }.getOrNull()
        }

        private fun isPattern(text: String) = text.length > 2 && text.startsWith('/') && text.endsWith('/')
    }
}

private fun DynamicItem.isGoods(): Boolean =
    additional is DynamicAdditional.Goods || nodes.any { it.kind == DynamicTextNode.Kind.Goods }

/** 一条动态里所有的文字，不含被转发的那条。 */
fun DynamicItem.plainText(): String = listOfNotNull(
    word?.text,
    draw?.title,
    draw?.text,
    video?.title,
    video?.text,
    article?.title,
    article?.text,
    pgc?.title,
    liveRcmd?.title,
    card?.title,
    card?.text,
    topic?.name,
    (additional as? DynamicAdditional.Reserve)?.title,
).joinToString("\n")

object DynamicPrefs {
    private val goods = PreferenceRequest(booleanPreferencesKey("dynamic_mute_goods"), false)
    private val words = PreferenceRequest(stringPreferencesKey("dynamic_mute_words"), "")
    private val users = PreferenceRequest(stringPreferencesKey("dynamic_mute_users"), "")
    private val drafts = PreferenceRequest(stringPreferencesKey("dynamic_drafts"), "")

    val muteFlow: Flow<DynamicMute> = with(BVApp.dataStoreManager) {
        combine(
            getPreferenceFlow(goods),
            getPreferenceFlow(words),
            getPreferenceFlow(users),
            getPreferenceFlow(PrefKeys.prefUidRequest),
        ) { hideGoods, wordText, userText, uid ->
            DynamicMute(
                hideGoods = hideGoods,
                words = wordText.lines().map { it.trim() }.filter { it.isNotEmpty() },
                // 一行一个人：编号、空格、名字
                users = userText.lines().mapNotNull { line ->
                    line.substringBefore(' ').toLongOrNull()?.let { it to line.substringAfter(' ', "") }
                }.toMap(),
                myMid = uid,
            )
        }.distinctUntilChanged()
    }

    suspend fun mute(): DynamicMute = muteFlow.first()

    suspend fun save(mute: DynamicMute) {
        with(BVApp.dataStoreManager) {
            editPreference(goods.key, mute.hideGoods)
            editPreference(words.key, mute.words.joinToString("\n"))
            editPreference(
                users.key,
                mute.users.entries.joinToString("\n") { (mid, name) -> "$mid ${name.replace('\n', ' ')}" },
            )
        }
    }

    suspend fun setUserMuted(mid: Long, name: String, muted: Boolean) {
        val current = mute()
        save(current.copy(users = if (muted) current.users + (mid to name) else current.users - mid))
    }

    /** 没发出去的动态，一段 JSON，由写动态的页面自己解释 */
    suspend fun drafts(): String = BVApp.dataStoreManager.getPreferenceFlow(drafts).first()

    suspend fun saveDrafts(value: String) {
        BVApp.dataStoreManager.editPreference(drafts.key, value)
    }
}
