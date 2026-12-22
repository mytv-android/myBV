package com.github.mytv.bv.viewmodel.search

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.github.mytv.bv.BVApp
import com.github.mytv.bv.dao.AppDatabase
import com.github.mytv.bv.entity.db.SearchHistoryDB
import com.github.mytv.bv.util.Incognito
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.util.SearchPrefs
import com.github.mytv.bv.util.fInfo
import com.github.mytv.bv.util.fWarn
import com.github.mytv.bv.util.swapListWithMainContext
import dev.aaa1115910.biliapi.entity.search.Hotword
import dev.aaa1115910.biliapi.repositories.SearchRepository
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import org.koin.android.annotation.KoinViewModel
import java.util.Date

/** 搜索输入：热搜、联想、搜索历史。 */
@KoinViewModel
class SearchInputViewModel(
    private val searchRepository: SearchRepository,
    private val db: AppDatabase = BVApp.getAppDatabase()
) : ViewModel() {
    private val logger = KotlinLogging.logger { }
    private val historyDao get() = db.searchHistoryDao()

    var keyword by mutableStateOf("")
    val hotwords = mutableStateListOf<Hotword>()
    val suggests = mutableStateListOf<String>()

    /** 最近搜过的，最多 [HISTORY_SHOWN] 条 */
    val searchHistories = mutableStateListOf<SearchHistoryDB>()

    /** 全部历史的条数，可能比 [searchHistories] 多 */
    var historyCount by mutableIntStateOf(0)
        private set
    val matchedSearchHistories = mutableStateListOf<SearchHistoryDB>()
    private var suggestJob: Job? = null

    init {
        updateHotwords()
        loadSearchHistories()
    }

    private fun updateHotwords() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val data = searchRepository.getSearchHotwords(limit = 50, preferApiType = Prefs.apiType)
                hotwords.swapListWithMainContext(data)
            }.onFailure {
                // 热搜拿不到不影响搜索，页面上不显示这一块就行
                logger.fWarn { "Load hotwords failed: ${it.message}" }
            }
        }
    }

    fun updateSuggests() {
        val word = keyword.trim()
        suggestJob?.cancel()
        suggestJob = viewModelScope.launch {
            launch { updateMatchedSearchHistories(word) }
            try {
                val words = withContext(Dispatchers.IO) {
                    searchRepository.getSearchSuggest(keyword = word, preferApiType = Prefs.apiType)
                }
                suggests.clear()
                suggests.addAll(words)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.fWarn { "Load suggests failed: ${e.message}" }
            }
        }
    }

    private fun loadSearchHistories() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val count = historyDao.count()
                searchHistories.swapListWithMainContext(historyDao.getHistories(HISTORY_SHOWN))
                withContext(Dispatchers.Main) { historyCount = count }
            }
        }
    }

    private suspend fun updateMatchedSearchHistories(word: String) {
        val matched = withContext(Dispatchers.IO) {
            if (word.isEmpty()) emptyList()
            else runCatching { historyDao.findHistories(word, HISTORY_SHOWN) }.getOrDefault(emptyList())
        }
        matchedSearchHistories.clear()
        matchedSearchHistories.addAll(matched)
    }

    /** 无痕模式开着、或关掉了「记录搜索历史」时什么都不做。 */
    fun addSearchHistory(keyword: String) {
        viewModelScope.launch(Dispatchers.IO) {
            if (Incognito.enabled || !SearchPrefs.recordHistory()) return@launch
            historyDao.findHistory(keyword)?.let { history ->
                history.searchDate = Date()
                historyDao.update(history)
            } ?: historyDao.insert(SearchHistoryDB(keyword = keyword))
            loadSearchHistories()
        }
    }

    fun deleteSearchHistory(history: SearchHistoryDB) {
        viewModelScope.launch(Dispatchers.IO) {
            historyDao.delete(history)
            loadSearchHistories()
        }
    }

    /** 撤销 [deleteSearchHistory]。 */
    fun restoreSearchHistory(history: SearchHistoryDB) {
        viewModelScope.launch(Dispatchers.IO) {
            if (historyDao.findHistory(history.keyword) == null) historyDao.insert(history.copy(id = null))
            loadSearchHistories()
        }
    }

    fun deleteAllSearchHistories() {
        logger.fInfo { "Delete all search histories" }
        viewModelScope.launch(Dispatchers.IO) {
            historyDao.deleteAll()
            loadSearchHistories()
        }
    }

    // ---------- 导出与导入 ----------

    /** 全部历史，JSON 字符串数组，最近搜的在前。 */
    suspend fun exportHistory(): String = withContext(Dispatchers.IO) {
        val words = historyDao.getAll().sortedByDescending { it.searchDate }.map { JsonPrimitive(it.keyword) }
        JsonArray(words).toString()
    }

    /** 读出导入文件里的词，去掉重复的；不是这种文件时返回空列表。 */
    fun parseHistory(text: String): List<String> = runCatching {
        (Json.parseToJsonElement(text.trim().removePrefix("\uFEFF")) as JsonArray)
            .mapNotNull { (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content?.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }.getOrDefault(emptyList())

    /** 用 [words] 换掉现有的历史，排在前面的算最近搜的。 */
    suspend fun replaceHistory(words: List<String>) {
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            db.withTransaction {
                historyDao.deleteAll()
                words.chunked(500).forEachIndexed { chunk, part ->
                    historyDao.insert(
                        *part.mapIndexed { index, word ->
                            SearchHistoryDB(keyword = word, searchDate = Date(now - chunk * 500L - index))
                        }.toTypedArray()
                    )
                }
            }
        }
        loadSearchHistories()
    }

    private companion object {
        const val HISTORY_SHOWN = 20
    }
}
