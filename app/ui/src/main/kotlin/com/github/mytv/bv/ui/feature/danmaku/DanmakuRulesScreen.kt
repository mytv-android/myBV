package com.github.mytv.bv.ui.feature.danmaku

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.player.entity.DanmakuType
import com.github.mytv.bv.repository.DanmakuRulesState
import com.github.mytv.bv.ui.PreferenceWrites
import com.github.mytv.bv.ui.designsystem.adaptive.BvPaneLayout
import com.github.mytv.bv.ui.designsystem.adaptive.BvTwoPane
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.rememberBvPaneLayout
import com.github.mytv.bv.ui.feature.tools.ToolPage
import com.github.mytv.bv.util.PlayerPanelPrefs
import com.github.mytv.bv.util.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 弹幕屏蔽规则。手机一列；平板、折叠屏和双面屏左边规则、右边选项；电视左右两列，焦点从加号开始。
 */
@Composable
fun DanmakuRulesScreen(nav: NavController) {
    val controller = rememberDanmakuRulesController()
    val state by controller.store.state.collectAsState()
    val display = rememberDanmakuDisplayOptions()
    val title = stringResource(R.string.dm_rules_title)
    val back: () -> Unit = { nav.popBackStack() }

    if (LocalDeviceProfile.current.isTv) {
        TvRules(title, back, controller, state, display)
    } else when (val layout = rememberBvPaneLayout(tabletFirst = 480.dp)) {
        BvPaneLayout.Single -> ToolPage(title, back, actions = { AddRuleButton(controller) }) { insets ->
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = insets.padding,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                item(key = "types") { RuleTypeChips(controller, state, Modifier.padding(bottom = 8.dp)) }
                ruleItems(controller, state)
                item(key = "divider") { HorizontalDivider(Modifier.padding(vertical = 10.dp)) }
                optionItems(controller, state, display)
            }
        }

        is BvPaneLayout.Split -> BvTwoPane(
            layout,
            Modifier.background(MaterialTheme.colorScheme.surface),
            first = {
                ToolPage(title, back, actions = { AddRuleButton(controller) }) { insets ->
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = insets.padding,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        item(key = "types") { RuleTypeChips(controller, state, Modifier.padding(bottom = 8.dp)) }
                        ruleItems(controller, state)
                    }
                }
            },
            second = {
                LazyColumn(
                    Modifier
                        .fillMaxSize()
                        // 上下分时右栏在下半屏，碰不到状态栏
                        .then(if (layout.vertical) Modifier.statusBarsPadding() else Modifier)
                        .navigationBarsPadding(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    optionItems(controller, state, display)
                }
            },
        )
    }
    DanmakuRulesSheets(controller)
}

@Composable
private fun TvRules(
    title: String,
    onBack: () -> Unit,
    controller: DanmakuRulesController,
    state: DanmakuRulesState,
    display: DanmakuDisplayOptions,
) {
    val addButton = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        withFrameNanos { }
        runCatching { addButton.requestFocus() }
    }
    ToolPage(title, onBack) { insets ->
        Row(
            Modifier
                .fillMaxSize()
                .padding(insets.padding),
            horizontalArrangement = Arrangement.spacedBy(32.dp),
        ) {
            LazyColumn(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .focusRestorer()
                    .focusGroup(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                item(key = "types") {
                    Row(
                        Modifier.padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AddRuleButton(controller, Modifier.focusRequester(addButton))
                        RuleTypeChips(controller, state)
                    }
                }
                ruleItems(controller, state)
            }
            LazyColumn(
                Modifier
                    .width(380.dp)
                    .fillMaxHeight()
                    .focusRestorer()
                    .focusGroup(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                optionItems(controller, state, display)
            }
        }
    }
}

private fun LazyListScope.optionItems(
    controller: DanmakuRulesController,
    state: DanmakuRulesState,
    display: DanmakuDisplayOptions,
) {
    item(key = "merge") {
        SwitchItem(
            title = stringResource(R.string.dm_merge),
            subtitle = stringResource(R.string.dm_merge_desc),
            checked = display.merge,
            onChange = display::updateMerge,
        )
    }
    item(key = "top") {
        SwitchItem(
            title = stringResource(R.string.dm_block_top),
            checked = display.isBlocked(DanmakuType.Top),
            onChange = { display.block(DanmakuType.Top, it) },
        )
    }
    item(key = "bottom") {
        SwitchItem(
            title = stringResource(R.string.dm_block_bottom),
            checked = display.isBlocked(DanmakuType.Bottom),
            onChange = { display.block(DanmakuType.Bottom, it) },
        )
    }
    item(key = "options-divider") { HorizontalDivider(Modifier.padding(vertical = 10.dp)) }
    item(key = "sync") { SyncRow(controller, state) }
    item(key = "transfer") { TransferRow(controller) }
}

/** 规则页里的三个显示开关，和播放器、弹幕设置改的是同一份偏好。 */
@Stable
internal class DanmakuDisplayOptions {
    var merge by mutableStateOf(false)
        private set
    private var types by mutableStateOf(DanmakuType.entries.toList())

    suspend fun load() {
        PreferenceWrites.awaitPending()
        val (savedMerge, savedTypes) = withContext(Dispatchers.IO) {
            PlayerPanelPrefs.panel.danmaku.mergeDuplicates to Prefs.defaultDanmakuTypes
        }
        merge = savedMerge
        types = savedTypes
    }

    fun updateMerge(on: Boolean) {
        merge = on
        PreferenceWrites.enqueue {
            val panel = PlayerPanelPrefs.panel
            PlayerPanelPrefs.panel = panel.copy(danmaku = panel.danmaku.copy(mergeDuplicates = on))
        }
    }

    fun isBlocked(type: DanmakuType): Boolean = DanmakuType.All !in types && type !in types

    fun block(type: DanmakuType, blocked: Boolean) {
        val each = DanmakuType.entries - DanmakuType.All
        val shown = each.filter { if (it == type) !blocked else !isBlocked(it) }
        // 全部都显示时存成带「全部」的完整列表，和弹幕设置里的写法一致
        types = if (shown.size == each.size) DanmakuType.entries.toList() else shown
        val saved = types
        PreferenceWrites.enqueue { Prefs.defaultDanmakuTypes = saved }
    }
}

@Composable
private fun rememberDanmakuDisplayOptions(): DanmakuDisplayOptions {
    val options = remember { DanmakuDisplayOptions() }
    LaunchedEffect(options) { options.load() }
    return options
}
