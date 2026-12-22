package com.github.mytv.bv.ui.feature.search

import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.entity.db.SearchHistoryDB
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvActionMenu
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvConfirmDialog
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.BvSwitch
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.designsystem.component.RankBadge
import com.github.mytv.bv.ui.designsystem.component.SectionHeader
import com.github.mytv.bv.ui.designsystem.focus.bvFocus
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.files.OpenLocalFile
import com.github.mytv.bv.ui.feature.files.SaveLocalFile
import com.github.mytv.bv.ui.feature.me.rememberIncognitoMode
import com.github.mytv.bv.ui.feature.message.copyText
import com.github.mytv.bv.util.IncognitoMode
import com.github.mytv.bv.util.SearchPrefs
import kotlinx.coroutines.launch

/** 热搜条数（2 列） */
private const val HotCount = 8
private const val MaxImportBytes = 8 * 1024 * 1024
private const val HistoryFileName = "search_history.json"

// ---------- 历史的管理 ----------

/** 清空、导出、导入搜索历史用到的弹层。 */
@Stable
internal class SearchHistoryTools {
    var showTransfer by mutableStateOf(false)
    var confirmClear by mutableStateOf(false)
    internal var exporting by mutableStateOf<String?>(null)
    internal var picking by mutableStateOf(false)
    internal var imported by mutableStateOf<List<String>?>(null)
}

@Composable
internal fun rememberSearchHistoryTools(state: SearchUiState): SearchHistoryTools {
    val tools = remember { SearchHistoryTools() }
    val messages = LocalBvMessages.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isTv = LocalDeviceProfile.current.isTv
    val input = state.input
    val receive: (String) -> Unit = { text ->
        val words = input.parseHistory(text)
        if (words.isEmpty()) messages.show(context.getString(R.string.search_import_empty)) else tools.imported = words
    }

    if (tools.showTransfer) {
        val canExport = input.historyCount > 0
        val actions = buildList {
            if (canExport) {
                add(BvAction(stringResource(R.string.search_export_file), R.drawable.ic_file_download_24) {
                    scope.launch { tools.exporting = input.exportHistory() }
                })
                if (!isTv) {
                    add(BvAction(stringResource(R.string.search_export_copy), R.drawable.ic_content_copy_24) {
                        scope.launch {
                            context.copyText(input.exportHistory())
                            messages.show(context.getString(R.string.common_copied))
                        }
                    })
                }
            }
            add(BvAction(stringResource(R.string.search_import_file), R.drawable.ic_file_open_24) { tools.picking = true })
            if (!isTv) {
                add(BvAction(stringResource(R.string.search_import_paste), R.drawable.ic_history_24) {
                    val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip
                    receive(clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty())
                })
            }
        }
        BvActionMenu(
            actions = actions,
            onDismiss = { tools.showTransfer = false },
            title = stringResource(R.string.search_transfer),
            subtitle = stringResource(R.string.search_transfer_hint),
        )
    }
    tools.exporting?.let { content ->
        SaveLocalFile(
            fileName = HistoryFileName,
            content = { content },
            onResult = { messages.show(it) },
            onDismiss = { tools.exporting = null },
        )
    }
    if (tools.picking) {
        OpenLocalFile(
            title = stringResource(R.string.search_import_file),
            extensions = setOf("json", "txt"),
            maxBytes = MaxImportBytes,
            onOpen = { receive(it.bytes.toString(Charsets.UTF_8)) },
            onFail = { messages.show(it) },
            onDismiss = { tools.picking = false },
        )
    }
    tools.imported?.let { words ->
        BvConfirmDialog(
            title = stringResource(R.string.search_import_title),
            text = stringResource(R.string.search_import_text, words.size, input.historyCount),
            confirmText = stringResource(R.string.search_import_confirm, words.size),
            danger = input.historyCount > 0,
            onConfirm = {
                scope.launch {
                    input.replaceHistory(words)
                    messages.show(context.getString(R.string.search_import_done, words.size))
                }
            },
            onDismiss = { tools.imported = null },
        )
    }
    if (tools.confirmClear) {
        BvConfirmDialog(
            title = stringResource(R.string.search_history_clear_title),
            text = stringResource(R.string.search_history_clear_message, input.historyCount),
            confirmText = stringResource(R.string.search_history_clear_confirm, input.historyCount),
            onConfirm = input::deleteAllSearchHistories,
            onDismiss = { tools.confirmClear = false },
        )
    }
    return tools
}

/** 删一条历史，提示里可以撤销。 */
@Composable
internal fun rememberHistoryDeleter(state: SearchUiState): (SearchHistoryDB) -> Unit {
    val messages = LocalBvMessages.current
    val context = LocalContext.current
    return remember(state, messages, context) {
        { history: SearchHistoryDB ->
            state.input.deleteSearchHistory(history)
            messages.show(
                text = context.getString(R.string.search_history_deleted, history.keyword),
                action = context.getString(R.string.common_undo),
                durationMs = 5_000L,
            ) { state.input.restoreSearchHistory(history) }
        }
    }
}

/** 三行设置：无痕搜索、导出与导入、清空。电视放在弹层里。 */
@Composable
internal fun SearchHistorySettings(state: SearchUiState, tools: SearchHistoryTools, modifier: Modifier = Modifier) {
    val messages = LocalBvMessages.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val incognito = rememberIncognitoMode() != IncognitoMode.Off
    val record by SearchPrefs.recordHistoryFlow.collectAsStateWithLifecycle(true)
    val container = MaterialTheme.colorScheme.surfaceContainerHighest
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        BvListItem(
            title = stringResource(R.string.search_no_record),
            subtitle = stringResource(if (incognito) R.string.search_no_record_incognito else R.string.search_no_record_desc),
            icon = painterResource(R.drawable.ic_visibility_off_24),
            iconContainerColor = container,
            onClick = {
                // 无痕模式管着全 App，不在这里关
                if (incognito) messages.show(context.getString(R.string.search_no_record_locked))
                else scope.launch { SearchPrefs.setRecordHistory(!record) }
            },
            trailing = { BvSwitch(checked = incognito || !record, onCheckedChange = null) },
            focusScale = 1.03f,
        )
        BvListItem(
            title = stringResource(R.string.search_transfer),
            subtitle = stringResource(R.string.search_transfer_desc),
            icon = painterResource(R.drawable.ic_swap_vert_24),
            iconContainerColor = container,
            onClick = { tools.showTransfer = true },
            focusScale = 1.03f,
        )
        if (state.input.historyCount > 0) {
            BvListItem(
                title = stringResource(R.string.search_history_clear_title),
                icon = painterResource(R.drawable.ic_delete_sweep_24),
                iconContainerColor = container,
                onClick = { tools.confirmClear = true },
                focusScale = 1.03f,
            )
        }
    }
}

// ---------- 没输入时 ----------

/** 「搜过的」：标题 + 历史词。点「管理」后点一个删一个；平时长按也能删。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SearchHistorySection(state: SearchUiState, onPick: (String) -> Unit, modifier: Modifier = Modifier) {
    val histories = state.input.searchHistories
    if (histories.isEmpty()) return
    val delete = rememberHistoryDeleter(state)
    var managing by remember { mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(
            title = stringResource(R.string.search_history),
            action = stringResource(if (managing) R.string.common_done else R.string.search_history_manage),
            onAction = { managing = !managing },
        )
        FlowRow(
            Modifier
                .focusRestorer()
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            histories.forEach { history ->
                BvChip(
                    text = history.keyword,
                    selected = false,
                    onClick = { if (managing) delete(history) else onPick(history.keyword) },
                    onLongClick = { delete(history) },
                    trailing = if (managing) {
                        {
                            Icon(
                                painterResource(R.drawable.ic_close_24),
                                contentDescription = stringResource(R.string.search_history_delete),
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    } else null,
                )
            }
        }
    }
}

/** 搜索首页：搜过的、无痕与导入导出、热搜。 */
@Composable
internal fun SearchHome(
    state: SearchUiState,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
) {
    val tools = rememberSearchHistoryTools(state)
    val hot = state.input.hotwords
    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(contentPadding),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        SearchHistorySection(state, onPick)
        SearchHistorySettings(
            state,
            tools,
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(20.dp))
                .padding(vertical = 4.dp),
        )
        if (hot.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                SectionHeader(title = stringResource(R.string.search_hot))
                hot.take(HotCount).chunked(2).forEachIndexed { row, pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        pair.forEachIndexed { column, word ->
                            HotwordItem(
                                rank = row * 2 + column + 1,
                                text = word.showName.ifBlank { word.keyword },
                                onClick = { onPick(word.keyword) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/** 热搜行：名次 + 热搜词。 */
@Composable
internal fun HotwordItem(rank: Int, text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .bvFocus(scale = 1.05f, corner = 8.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RankBadge(rank)
        Text(
            text,
            modifier = Modifier.weight(1f),
            style = BvType.Small,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ---------- 有输入时 ----------

/** 把和输入相同的部分加粗。 */
private fun highlight(text: String, keyword: String): AnnotatedString = buildAnnotatedString {
    val word = keyword.trim()
    val start = if (word.isEmpty()) -1 else text.indexOf(word, ignoreCase = true)
    if (start < 0) {
        append(text)
    } else {
        append(text.substring(0, start))
        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(text.substring(start, start + word.length)) }
        append(text.substring(start + word.length))
    }
}

@Composable
private fun SuggestionRow(text: AnnotatedString, icon: Painter, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .bvFocus(corner = 16.dp),
        shape = RoundedCornerShape(16.dp),
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                text,
                modifier = Modifier.weight(1f),
                style = BvType.Body,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 联想列表：能直接打开的排最前，然后是搜过的、接口联想的。 */
@Composable
internal fun SuggestionList(
    state: SearchUiState,
    onPick: (String) -> Unit,
    onTarget: (SearchTarget) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 4.dp),
) {
    val keyword = state.input.keyword
    val targets = remember(keyword) { searchTargets(keyword) }
    val histories = state.input.matchedSearchHistories.map { it.keyword }.distinct()
    val suggests = state.input.suggests.filter { it !in histories }.distinct()
    LazyColumn(modifier = modifier, contentPadding = contentPadding) {
        items(targets, key = { "t$it" }, contentType = { "target" }) { target ->
            SuggestionRow(AnnotatedString(target.label()), painterResource(target.icon)) { onTarget(target) }
        }
        items(histories, key = { "h$it" }, contentType = { "history" }) { text ->
            SuggestionRow(highlight(text, keyword), painterResource(R.drawable.ic_history_24)) { onPick(text) }
        }
        items(suggests, key = { "s$it" }, contentType = { "suggest" }) { text ->
            SuggestionRow(highlight(text, keyword), painterResource(R.drawable.ic_search_24)) { onPick(text) }
        }
    }
}
