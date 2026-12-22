package com.github.mytv.bv.ui.feature.search

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.navigation.SearchRoute
import com.github.mytv.bv.ui.puremode.LocalPureMode
import com.github.mytv.bv.viewmodel.search.SearchInputViewModel
import com.github.mytv.bv.viewmodel.search.SearchResultViewModel
import com.github.mytv.bv.viewmodel.search.SearchSection
import dev.aaa1115910.biliapi.repositories.SearchType
import kotlinx.coroutines.delay
import org.koin.androidx.compose.koinViewModel

/** 结果分类。「直播」下面再分直播间和主播。 */
internal enum class SearchCategory(@StringRes val label: Int) {
    All(R.string.search_category_all),
    Video(R.string.search_category_video),
    Bangumi(R.string.search_category_bangumi),
    Ft(R.string.search_category_ft),
    Live(R.string.search_category_live),
    User(R.string.search_category_user),
    Article(R.string.search_category_article),
}

/**
 * 五种布局共享的搜索状态。两个 ViewModel 跟随返回栈保留，从详情页返回时结果仍在；
 * 选中的分类等用 rememberSaveable 保存。
 */
@Stable
internal class SearchUiState(
    val input: SearchInputViewModel,
    val result: SearchResultViewModel,
    /** 纯净模式只搜 UP 主：要能找到并关注新的博主，别的结果都不请求 */
    val pureMode: Boolean,
    editingState: MutableState<Boolean>,
    categoryState: MutableState<SearchCategory>,
    anchorsState: MutableState<Boolean>,
) {
    /** true 时显示联想（有输入）或历史和热搜（没输入），false 时显示结果 */
    var editing by editingState

    var category by categoryState

    /** 「直播」里看的是主播，否则是直播间 */
    var showAnchors by anchorsState

    val categories: List<SearchCategory> =
        if (pureMode) listOf(SearchCategory.User) else SearchCategory.entries

    /** 当前结果对应的关键词，空 = 还没搜过 */
    val submitted: String get() = result.keyword

    /** 正在看的这一类；「综合」里能筛选和翻页的是视频 */
    val type: SearchType
        get() = when (category) {
            SearchCategory.All, SearchCategory.Video -> SearchType.Video
            SearchCategory.Bangumi -> SearchType.Bangumi
            SearchCategory.Ft -> SearchType.Cinema
            SearchCategory.Live -> if (showAnchors) SearchType.Anchor else SearchType.LiveRoom
            SearchCategory.User -> SearchType.User
            SearchCategory.Article -> SearchType.Article
        }

    val section: SearchSection get() = result.section(type)

    /** 分类标签上的数量，还不知道时为 null */
    fun countOf(category: SearchCategory): Int? = when (category) {
        SearchCategory.All -> null
        SearchCategory.Video -> result.countOf(SearchType.Video)
        SearchCategory.Bangumi -> result.countOf(SearchType.Bangumi)
        SearchCategory.Ft -> result.countOf(SearchType.Cinema)
        SearchCategory.Live -> {
            val rooms = result.countOf(SearchType.LiveRoom)
            val anchors = result.countOf(SearchType.Anchor)
            if (rooms == null && anchors == null) null else (rooms ?: 0) + (anchors ?: 0)
        }

        SearchCategory.User -> result.countOf(SearchType.User)
        SearchCategory.Article -> result.countOf(SearchType.Article)
    }

    fun onInput(text: String) {
        input.keyword = text
        editing = true
    }

    /** 提交搜索。同一个词已经有结果时不再请求：重复搜索会被当成风控。 */
    fun search(keyword: String, addHistory: Boolean = true) {
        val word = keyword.trim()
        if (word.isEmpty()) return
        input.keyword = word
        if (addHistory) input.addSearchHistory(word)
        editing = false
        if (word != submitted) result.open(word, userOnly = pureMode)
        show()
    }

    /** 边输入边出结果（电视），不算提交：不写历史，也不离开输入页。 */
    fun preview(keyword: String) {
        val word = keyword.trim()
        if (word.isNotEmpty() && word != submitted) result.open(word, userOnly = pureMode)
    }

    /** 正在看的这一类没取过就去取。 */
    fun show() {
        if (submitted.isEmpty()) return
        if (category == SearchCategory.All) result.ensureAll() else result.ensure(type)
    }

    /** 不改了，回到刚才的结果。 */
    fun cancelEditing() {
        input.keyword = submitted
        editing = false
    }

    fun loadMore() = result.loadMore(type)

    fun retry() = result.retry(type)

    /** 打开结果时把关键词记下来（电视的结果不经过「提交」）。 */
    fun recordSubmitted() {
        if (submitted.isNotEmpty()) input.addSearchHistory(submitted)
    }
}

@Composable
internal fun rememberSearchUiState(route: SearchRoute): SearchUiState {
    val input: SearchInputViewModel = koinViewModel()
    val result: SearchResultViewModel = koinViewModel()
    val pureMode = LocalPureMode.current.enabled
    val editing = rememberSaveable { mutableStateOf(route.query.isBlank()) }
    val category = rememberSaveable { mutableStateOf(if (pureMode) SearchCategory.User else SearchCategory.All) }
    val anchors = rememberSaveable { mutableStateOf(false) }
    val state = remember(input, result, pureMode) {
        SearchUiState(input, result, pureMode, editing, category, anchors)
    }
    LaunchedEffect(pureMode) {
        if (pureMode) state.category = SearchCategory.User
    }
    // 带关键词进入：直接打开结果（只在第一次进入时；从详情返回时 ViewModel 里已有结果）
    LaunchedEffect(Unit) {
        if (route.query.isNotBlank() && result.keyword.isEmpty()) state.search(route.query)
    }
    LaunchedEffect(state, state.submitted, state.category, state.showAnchors, state.editing) {
        if (!state.editing) state.show()
    }
    return state
}

/** 输入变化时刷新联想，停下 200ms 才发请求。 */
@Composable
internal fun SuggestEffect(state: SearchUiState) {
    val keyword = state.input.keyword
    LaunchedEffect(keyword) {
        if (keyword.isBlank() || directTarget(keyword) != null) {
            state.input.suggests.clear()
            state.input.matchedSearchHistories.clear()
            return@LaunchedEffect
        }
        delay(200)
        state.input.updateSuggests()
    }
}

/** 收起键盘并提交；填的是链接或编号时直接打开，不当成关键词。 */
@Composable
internal fun rememberSearchSubmit(state: SearchUiState, actions: SearchActions): (String) -> Unit {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    return remember(state, actions, focusManager, keyboard) {
        { text: String ->
            if (text.isNotBlank()) {
                focusManager.clearFocus()
                keyboard?.hide()
                val target = directTarget(text)
                if (target != null) actions.openTarget(target) else state.search(text)
            }
        }
    }
}

/** 已经有结果时又去改搜索词：返回键先回到结果。 */
@Composable
internal fun rememberCancelEditing(state: SearchUiState): () -> Unit {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val cancel: () -> Unit = {
        focusManager.clearFocus()
        keyboard?.hide()
        state.cancelEditing()
    }
    BackHandler(enabled = state.editing && state.submitted.isNotEmpty(), onBack = cancel)
    return cancel
}
