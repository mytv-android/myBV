package com.github.mytv.bv.ui.feature.search

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvFilterBar
import com.github.mytv.bv.ui.designsystem.component.BvFilterGroup
import com.github.mytv.bv.ui.designsystem.component.BvFilterOption
import com.github.mytv.bv.ui.designsystem.component.BvFilterSelection
import com.github.mytv.bv.ui.designsystem.component.BvFilterSheet
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.component.SectionHeader
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.util.PartitionUtil
import com.github.mytv.bv.viewmodel.search.SearchFilters
import com.github.mytv.bv.viewmodel.search.SearchPeriod
import dev.aaa1115910.biliapi.entity.ApiType
import dev.aaa1115910.biliapi.repositories.SearchArticleCategories
import dev.aaa1115910.biliapi.repositories.SearchArticleSort
import dev.aaa1115910.biliapi.repositories.SearchDuration
import dev.aaa1115910.biliapi.repositories.SearchType
import dev.aaa1115910.biliapi.repositories.SearchUserSort
import dev.aaa1115910.biliapi.repositories.SearchUserType
import dev.aaa1115910.biliapi.repositories.SearchVideoSort
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private const val SORT = "sort"
private const val DURATION = "duration"
private const val PERIOD = "period"
private const val PARTITION = "partition"
private const val CHILD = "child"
private const val USER_TYPE = "userType"
private const val CATEGORY = "category"

/** 筛选条、筛选面板、平板和折叠屏上常驻的筛选卡共用的一份状态。 */
@Stable
internal class SearchFilterUi(
    val groups: List<BvFilterGroup>,
    val selection: BvFilterSelection,
    val onChange: (BvFilterSelection) -> Unit,
    val open: () -> Unit,
)

/** 正在看的这一类能怎么筛。没有可筛的条件时返回 null。面板和选日期的弹层也由它显示。 */
@Composable
internal fun rememberSearchFilterUi(state: SearchUiState): SearchFilterUi? {
    var showSheet by remember { mutableStateOf(false) }
    var pickingDate by remember { mutableStateOf(false) }
    val type = state.type
    val groups = filterGroups(type, state.result.filters, state.result.apiType)
    if (groups.isEmpty()) return null
    val selection = state.result.filters.toSelection(type)
    val onChange: (BvFilterSelection) -> Unit = { next ->
        val current = state.result.filters
        val wantsDate = next[PERIOD] == SearchPeriod.Custom.name
        if (wantsDate && (current.period != SearchPeriod.Custom || next == selection)) {
            pickingDate = true
        } else {
            state.result.applyFilters(type, current.with(type, next))
        }
    }
    if (showSheet) {
        val section = state.section
        BvFilterSheet(
            groups = groups,
            selection = selection,
            onSelectionChange = onChange,
            onDismiss = { showSheet = false },
            resultCount = section.total.takeIf { !section.loading },
            title = stringResource(
                when (type) {
                    SearchType.User -> R.string.search_filter_user
                    SearchType.Article -> R.string.search_filter_article
                    else -> R.string.search_filter_video
                }
            ),
        )
    }
    if (pickingDate) {
        val filters = state.result.filters
        SearchDateOverlay(
            from = filters.customFrom,
            to = filters.customTo,
            onDismiss = { pickingDate = false },
            onPick = { from, to ->
                pickingDate = false
                state.result.applyFilters(
                    type,
                    state.result.filters.copy(period = SearchPeriod.Custom, customFrom = from, customTo = to),
                )
            },
        )
    }
    return SearchFilterUi(groups, selection, onChange, open = { showSheet = true })
}

// ---------- 条件和选项的对应 ----------

/** App 接口筛不了的条件直接不列出来，不置灰。 */
@Composable
private fun filterGroups(type: SearchType, filters: SearchFilters, apiType: ApiType): List<BvFilterGroup> = when (type) {
    SearchType.Video -> buildList {
        add(
            group(SORT, R.string.search_filter_order, SearchVideoSort.entries.filter { it.supports(apiType) }.map {
                it.name to stringResource(it.labelRes())
            })
        )
        if (apiType == ApiType.Web) {
            add(group(DURATION, R.string.search_filter_duration, SearchDuration.entries.map {
                it.name to stringResource(it.labelRes())
            }))
            add(group(PERIOD, R.string.search_filter_period, SearchPeriod.entries.map {
                it.name to if (it == SearchPeriod.Custom && filters.period == SearchPeriod.Custom) {
                    stringResource(
                        R.string.search_period_range,
                        formatDate(filters.customFrom),
                        formatDate(filters.customTo),
                    )
                } else {
                    stringResource(it.labelRes())
                }
            }))
            add(
                group(
                    PARTITION,
                    R.string.search_filter_partition,
                    listOf("0" to stringResource(R.string.search_partition_all)) +
                        PartitionUtil.partitions.map { it.tid.toString() to it.strRes },
                )
            )
            val partition = filters.partition
            val children = partition?.children.orEmpty()
            if (partition != null && children.isNotEmpty()) {
                add(
                    group(
                        CHILD,
                        R.string.search_filter_child_partition,
                        listOf("0" to stringResource(R.string.search_child_all, partition.strRes)) +
                            children.map { it.tid.toString() to it.strRes },
                    )
                )
            }
        }
    }

    SearchType.User -> listOf(
        group(SORT, R.string.search_filter_order, SearchUserSort.entries.map { it.name to stringResource(it.labelRes()) }),
        group(USER_TYPE, R.string.search_filter_user_type, SearchUserType.entries.map { it.name to stringResource(it.labelRes()) }),
    )

    SearchType.Article -> listOf(
        group(SORT, R.string.search_filter_order, SearchArticleSort.entries.map { it.name to stringResource(it.labelRes()) }),
        group(
            CATEGORY,
            R.string.search_filter_category,
            listOf("0" to stringResource(R.string.search_filter_any)) +
                SearchArticleCategories.map { (id, name) -> id.toString() to name },
        ),
    )

    else -> emptyList()
}

@Composable
private fun group(id: String, @StringRes title: Int, options: List<Pair<String, String>>) =
    BvFilterGroup(id, stringResource(title), options.map { (key, label) -> BvFilterOption(key, label) })

/** 只放改过的条件，没改的不出现。 */
private fun SearchFilters.toSelection(type: SearchType): BvFilterSelection = buildMap {
    when (type) {
        SearchType.Video -> {
            if (videoSort != SearchVideoSort.Default) put(SORT, videoSort.name)
            if (duration != SearchDuration.All) put(DURATION, duration.name)
            if (period != SearchPeriod.Any) put(PERIOD, period.name)
            partition?.let { put(PARTITION, it.tid.toString()) }
            childPartition?.let { put(CHILD, it.tid.toString()) }
        }

        SearchType.User -> {
            if (userSort != SearchUserSort.Default) put(SORT, userSort.name)
            if (userType != SearchUserType.All) put(USER_TYPE, userType.name)
        }

        SearchType.Article -> {
            if (articleSort != SearchArticleSort.Default) put(SORT, articleSort.name)
            if (articleCategory != 0) put(CATEGORY, articleCategory.toString())
        }

        else -> Unit
    }
}

private fun SearchFilters.with(type: SearchType, selection: BvFilterSelection): SearchFilters = when (type) {
    SearchType.Video -> {
        val nextPartition = selection[PARTITION]?.let { id -> PartitionUtil.partitions.firstOrNull { it.tid.toString() == id } }
        copy(
            videoSort = selection.pick(SORT, SearchVideoSort.entries),
            duration = selection.pick(DURATION, SearchDuration.entries),
            period = selection.pick(PERIOD, SearchPeriod.entries),
            partition = nextPartition,
            // 换了大分区，原来的子分区就不算数了
            childPartition = nextPartition?.children?.firstOrNull { it.tid.toString() == selection[CHILD] },
        )
    }

    SearchType.User -> copy(
        userSort = selection.pick(SORT, SearchUserSort.entries),
        userType = selection.pick(USER_TYPE, SearchUserType.entries),
    )

    SearchType.Article -> copy(
        articleSort = selection.pick(SORT, SearchArticleSort.entries),
        articleCategory = selection[CATEGORY]?.toIntOrNull() ?: 0,
    )

    else -> this
}

private fun <T : Enum<T>> BvFilterSelection.pick(group: String, entries: List<T>): T =
    entries.firstOrNull { it.name == this[group] } ?: entries.first()

@StringRes
private fun SearchVideoSort.labelRes(): Int = when (this) {
    SearchVideoSort.Default -> R.string.search_order_default
    SearchVideoSort.MostPlayed -> R.string.search_order_click
    SearchVideoSort.Latest -> R.string.search_order_pubdate
    SearchVideoSort.MostDanmaku -> R.string.search_order_danmaku
    SearchVideoSort.MostFavorite -> R.string.search_order_favorite
    SearchVideoSort.MostComment -> R.string.search_order_comment
    SearchVideoSort.MostLiked -> R.string.search_order_like
}

@StringRes
private fun SearchDuration.labelRes(): Int = when (this) {
    SearchDuration.All -> R.string.search_filter_unlimited
    SearchDuration.Under10 -> R.string.search_duration_lt10
    SearchDuration.From10To30 -> R.string.search_duration_10_30
    SearchDuration.From30To60 -> R.string.search_duration_30_60
    SearchDuration.Over60 -> R.string.search_duration_gt60
}

@StringRes
private fun SearchPeriod.labelRes(): Int = when (this) {
    SearchPeriod.Any -> R.string.search_filter_unlimited
    SearchPeriod.Day -> R.string.search_period_day
    SearchPeriod.Week -> R.string.search_period_week
    SearchPeriod.HalfYear -> R.string.search_period_half_year
    SearchPeriod.Custom -> R.string.search_period_custom
}

@StringRes
private fun SearchUserSort.labelRes(): Int = when (this) {
    SearchUserSort.Default -> R.string.search_order_default
    SearchUserSort.FansDescending -> R.string.search_user_fans_desc
    SearchUserSort.FansAscending -> R.string.search_user_fans_asc
    SearchUserSort.LevelDescending -> R.string.search_user_level_desc
    SearchUserSort.LevelAscending -> R.string.search_user_level_asc
}

@StringRes
private fun SearchUserType.labelRes(): Int = when (this) {
    SearchUserType.All -> R.string.search_filter_any
    SearchUserType.Uploader -> R.string.search_user_type_up
    SearchUserType.Normal -> R.string.search_user_type_normal
    SearchUserType.Verified -> R.string.search_user_type_verified
}

@StringRes
private fun SearchArticleSort.labelRes(): Int = when (this) {
    SearchArticleSort.Default -> R.string.search_order_default
    SearchArticleSort.Latest -> R.string.search_order_pubdate
    SearchArticleSort.MostViewed -> R.string.search_order_view
    SearchArticleSort.MostLiked -> R.string.search_order_like
    SearchArticleSort.MostComment -> R.string.search_order_comment
}

// ---------- 摆法 ----------

/** 结果上方的筛选条：「筛选」和已选条件，点已选的取消。 */
@Composable
internal fun SearchFilterBar(ui: SearchFilterUi, modifier: Modifier = Modifier) {
    BvFilterBar(
        groups = ui.groups,
        selection = ui.selection,
        onSelectionChange = ui.onChange,
        onOpen = ui.open,
        modifier = modifier,
    )
}

/** 平板左侧、折叠屏左栏里一直摊开的筛选条件，选中即生效。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SearchFilterInline(ui: SearchFilterUi, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SectionHeader(
            title = stringResource(R.string.common_filter),
            action = if (ui.selection.isEmpty()) null else stringResource(R.string.common_reset),
            onAction = { ui.onChange(emptyMap()) },
        )
        ui.groups.forEach { group ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(group.title, style = BvType.Label, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(
                    Modifier.focusGroup(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val picked = ui.selection[group.id] ?: group.options.first().id
                    group.options.forEachIndexed { index, option ->
                        BvChip(
                            text = option.label,
                            selected = option.id == picked,
                            onClick = {
                                ui.onChange(
                                    if (index == 0) ui.selection - group.id
                                    else ui.selection + (group.id to option.id)
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

// ---------- 自选日期 ----------

private fun formatDate(millis: Long): String = SimpleDateFormat("yyyy/M/d", Locale.getDefault()).format(Date(millis))

private fun startOfDay(millis: Long): Long = Calendar.getInstance().apply {
    timeInMillis = millis
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis

/** B 站上线的日子，再早没有稿件 */
private val firstDay: Long
    get() = Calendar.getInstance().apply {
        clear()
        set(2009, Calendar.JUNE, 26)
    }.timeInMillis

/** 选起止日期。年、月、日各一组上下按钮，遥控器也能用；[from] 为 0 时默认最近一个月。 */
@Composable
private fun SearchDateOverlay(from: Long, to: Long, onDismiss: () -> Unit, onPick: (Long, Long) -> Unit) {
    val today = remember { startOfDay(System.currentTimeMillis()) }
    var end by remember { mutableLongStateOf(if (to > 0L) to else today) }
    var start by remember {
        mutableLongStateOf(
            if (from > 0L) from else Calendar.getInstance().apply {
                timeInMillis = today
                add(Calendar.MONTH, -1)
            }.timeInMillis
        )
    }
    BvOverlay(onDismiss = onDismiss, maxWidth = 420.dp) {
        BvOverlayHeader(stringResource(R.string.search_period_custom))
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DateRow(stringResource(R.string.search_date_from), start, today) {
                start = it
                if (end < it) end = it
            }
            DateRow(stringResource(R.string.search_date_to), end, today) {
                end = it
                if (start > it) start = it
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BvButton(
                text = stringResource(R.string.search_cancel),
                onClick = onDismiss,
                style = BvButtonStyle.Tonal,
            )
            BvButton(
                text = stringResource(R.string.search_date_confirm, formatDate(start), formatDate(end)),
                onClick = { onPick(start, end) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun DateRow(label: String, value: Long, latest: Long, onChange: (Long) -> Unit) {
    val calendar = remember(value) { Calendar.getInstance().apply { timeInMillis = value } }
    fun shift(field: Int, amount: Int) {
        val next = Calendar.getInstance().apply {
            timeInMillis = value
            add(field, amount)
        }.timeInMillis
        onChange(next.coerceIn(firstDay, latest))
    }
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(20.dp))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = BvType.BodyBold, color = MaterialTheme.colorScheme.onSurface)
        DateStepper(
            stringResource(R.string.search_date_year, calendar.get(Calendar.YEAR)),
            onUp = { shift(Calendar.YEAR, 1) },
            onDown = { shift(Calendar.YEAR, -1) },
        )
        DateStepper(
            stringResource(R.string.search_date_month, calendar.get(Calendar.MONTH) + 1),
            onUp = { shift(Calendar.MONTH, 1) },
            onDown = { shift(Calendar.MONTH, -1) },
        )
        DateStepper(
            stringResource(R.string.search_date_day, calendar.get(Calendar.DAY_OF_MONTH)),
            onUp = { shift(Calendar.DAY_OF_MONTH, 1) },
            onDown = { shift(Calendar.DAY_OF_MONTH, -1) },
        )
    }
}

@Composable
private fun DateStepper(text: String, onUp: () -> Unit, onDown: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        BvIconButton(
            icon = painterResource(R.drawable.ic_keyboard_arrow_up_24),
            contentDescription = stringResource(R.string.search_date_later),
            onClick = onUp,
        )
        Text(
            text,
            style = BvType.BodyBold.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
        BvIconButton(
            icon = painterResource(R.drawable.ic_keyboard_arrow_down_24),
            contentDescription = stringResource(R.string.search_date_earlier),
            onClick = onDown,
        )
    }
}
