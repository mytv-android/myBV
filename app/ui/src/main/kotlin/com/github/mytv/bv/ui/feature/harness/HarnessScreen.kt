package com.github.mytv.bv.ui.feature.harness

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.harness.HarnessAgent
import com.github.mytv.bv.harness.HarnessController
import com.github.mytv.bv.harness.HarnessOverlayState
import com.github.mytv.bv.harness.HarnessSession
import com.github.mytv.bv.harness.HarnessSkills
import com.github.mytv.bv.ui.designsystem.adaptive.DeviceLayout
import com.github.mytv.bv.ui.designsystem.adaptive.FoldPanes
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.rememberFoldPanes
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvIconButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvTextField
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.designsystem.theme.SystemBarIcons
import com.github.mytv.bv.ui.navigation.HarnessRoute
import org.koin.compose.koinInject

/** 覆盖在当前页面上方：拦截空白处的触摸，避免穿透到底下的详情页控件。 */
@Composable
internal fun HarnessOverlayHost(nav: NavController) {
    val blocker = remember { MutableInteractionSource() }
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .clickable(interactionSource = blocker, indication = null) {}
    ) {
        HarnessScreen(nav, HarnessRoute(), overlay = true, onBack = { HarnessOverlayState.open.value = false })
    }
}

@Composable
fun HarnessScreen(
    nav: NavController,
    route: HarnessRoute,
    overlay: Boolean = false,
    onBack: () -> Unit = { nav.popBackStack() },
) {
    val controller: HarnessController = koinInject()
    val tools = rememberHarnessTools(nav)
    val current by controller.current.collectAsStateWithLifecycle()
    val sessions by controller.sessions.collectAsStateWithLifecycle()
    val running by controller.running.collectAsStateWithLifecycle()
    val pending by controller.pendingApproval.collectAsStateWithLifecycle()
    val error by controller.error.collectAsStateWithLifecycle()
    val active by controller.configStore.activeState.collectAsStateWithLifecycle()
    val profile = LocalDeviceProfile.current
    val panes = rememberFoldPanes()?.takeIf { it.isUsable(220.dp) }
    var section by rememberSaveable(route.section) { mutableStateOf(route.section) }
    if (!profile.isTv) {
        val light = MaterialTheme.colorScheme.surface.luminance() > 0.5f
        SystemBarIcons(lightStatusBar = light, lightNavigationBar = light)
    }
    if (overlay) {
        BackHandler {
            if (section.isNotBlank()) section = "" else onBack()
        }
    }

    val chat: @Composable () -> Unit = {
        HarnessChat(
            controller = controller, tools = tools, session = current, activeName = active?.displayName.orEmpty(),
            running = running, error = error, pendingApproval = pending,
            onSection = { section = it }, onBack = onBack,
            modifier = Modifier.fillMaxSize(),
        )
    }
    val content: @Composable () -> Unit = {
        when (section) {
            "settings" -> HarnessEndpointSettings(controller, onBack = { section = "" })
            "mcp" -> HarnessMcpScreen(onBack = { section = "" })
            "agents" -> HarnessAgentDirectory(current?.selectedAgent ?: HarnessAgent.Auto, onSelect = {
                controller.setAgent(it); section = ""
            })
            else -> chat()
        }
    }
    if (panes == null && profile.layout == DeviceLayout.Phone) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical))) {
            content()
        }
    } else {
        val sidebar: @Composable () -> Unit = {
            HarnessSidebar(
                sessions = sessions, currentId = current?.id.orEmpty(), onNew = controller::newSession,
                onSelect = { controller.selectSession(it); section = "" },
                onAgents = { section = "agents" }, onSettings = { section = "settings" },
                onMcp = { section = "mcp" },
            )
        }
        if (panes != null) {
            if (panes.vertical) {
                Row(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical))) {
                    Box(Modifier.width(panes.first).fillMaxHeight()) { sidebar() }
                    Spacer(Modifier.width(panes.hinge).fillMaxHeight())
                    Box(Modifier.width(panes.second).fillMaxHeight()) { content() }
                }
            } else {
                Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical))) {
                    Box(Modifier.height(panes.first).fillMaxWidth()) { sidebar() }
                    Spacer(Modifier.height(panes.hinge).fillMaxWidth())
                    Box(Modifier.height(panes.second).fillMaxWidth()) { content() }
                }
            }
        } else {
            Row(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical))
                    .padding(start = if (profile.isTv) 48.dp else 16.dp, top = if (profile.isTv) 27.dp else 12.dp, end = if (profile.isTv) 48.dp else 16.dp, bottom = if (profile.isTv) 27.dp else 0.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Box(Modifier.width(if (profile.isTv) 230.dp else 250.dp).fillMaxHeight()) { sidebar() }
                Surface(Modifier.weight(1f).fillMaxHeight(), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    content()
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HarnessSidebar(
    sessions: List<HarnessSession>, currentId: String, onNew: () -> Unit, onSelect: (String) -> Unit,
    onAgents: () -> Unit, onSettings: () -> Unit, onMcp: () -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("myHarness", style = BvType.PaneTitle, color = MaterialTheme.colorScheme.primary)
        Text("你的模型 · 本机工具 · 明确授权", style = BvType.Meta, color = MaterialTheme.colorScheme.onSurfaceVariant)
        BvButton(text = "新会话", onClick = onNew, icon = painterResource(R.drawable.ic_add_24), modifier = Modifier.fillMaxWidth())
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BvChip(text = "Agent 与 Skill", selected = false, onClick = onAgents)
            BvChip(text = "端点", selected = false, onClick = onSettings)
            BvChip(text = "MCP", selected = false, onClick = onMcp)
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(sessions, key = { it.id }) { session ->
                Surface(
                    onClick = { onSelect(session.id) }, shape = RoundedCornerShape(16.dp),
                    color = if (session.id == currentId) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(session.title, style = BvType.BodyBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(session.routedAgent.displayName, style = BvType.Meta, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HarnessChat(
    controller: HarnessController, tools: HarnessTools, session: HarnessSession?, activeName: String,
    running: Boolean, error: String, pendingApproval: com.github.mytv.bv.harness.HarnessApprovalRequest?,
    onSection: (String) -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier,
) {
    val profile = LocalDeviceProfile.current
    val listState = rememberLazyListState()
    var input by rememberSaveable { mutableStateOf("") }
    val turns = session?.turns.orEmpty()
    LaunchedEffect(turns.size, turns.lastOrNull()?.text?.length) {
        if (turns.isNotEmpty()) listState.scrollToItem(turns.lastIndex)
    }
    Column(modifier.padding(horizontal = if (profile.isTv) 20.dp else 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BvIconButton(painterResource(R.drawable.ic_arrow_back_24), "返回", onClick = onBack)
            Column(Modifier.weight(1f)) {
                Text("myHarness", style = BvType.PageTitle, maxLines = 1)
                Text(activeName.ifBlank { "尚未配置 LLM" }, style = BvType.Meta, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BvIconButton(painterResource(R.drawable.ic_add_24), "新会话", onClick = controller::newSession, style = BvIconButtonStyle.Tonal)
            BvIconButton(painterResource(R.drawable.ic_wifi_24), "MCP 服务", onClick = { onSection("mcp") })
            BvIconButton(painterResource(R.drawable.ic_myharness_24), "Agent 与 Skill", onClick = { onSection("agents") })
            BvIconButton(painterResource(R.drawable.ic_settings_24), "端点设置", onClick = { onSection("settings") })
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(HarnessAgent.entries) { agent ->
                BvChip(agent.displayName, session?.selectedAgent == agent || (session == null && agent == HarnessAgent.Auto),
                    onClick = { if (!running) controller.setAgent(agent) }, enabled = !running)
            }
        }
        LazyColumn(
            state = listState, modifier = Modifier.fillMaxWidth().weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (turns.isEmpty()) {
                item(key = "welcome") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("今天想让 myBV 做什么？", style = BvType.PaneTitle)
                        Text("可以诊断播放、改设置、分析历史、搜索视频。敏感读取和写操作会先征得你的同意。", style = BvType.Body, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("为什么视频一直缓冲？", "把默认清晰度改成 1080P", "分析最近七天观看记录", "找一些 Kotlin 教程").forEach { prompt ->
                                BvChip(prompt, selected = false, onClick = { input = prompt })
                            }
                        }
                        if (activeName.isBlank()) {
                            BvButton("配置 LLM 端点", onClick = { onSection("settings") }, icon = painterResource(R.drawable.ic_key_24))
                        }
                    }
                }
            }
            items(turns, key = { it.id }) { turn ->
                HarnessTurnView(
                    turn,
                    streaming = running && turn.id == turns.lastOrNull()?.id &&
                        turn.role == com.github.mytv.bv.harness.HarnessRole.Assistant,
                )
            }
        }
        pendingApproval?.let {
            HarnessApprovalCard(it) { allow, remember -> controller.respondApproval(allow, remember) }
        }
        if (error.isNotBlank()) {
            Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(14.dp)) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(error, Modifier.weight(1f), style = BvType.Body, color = MaterialTheme.colorScheme.onErrorContainer)
                    BvIconButton(painterResource(R.drawable.ic_close_24), "关闭错误", onClick = controller::clearError)
                }
            }
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BvTextField(
                value = input, onValueChange = { input = it }, modifier = Modifier.weight(1f),
                placeholder = if (activeName.isBlank()) "先配置一个 LLM 端点" else "向 ${session?.selectedAgent?.displayName ?: "自动选择"} 提问",
                singleLine = false, minLines = 1, maxLines = 4, maxLength = 4000, enabled = activeName.isNotBlank(),
                imeAction = ImeAction.Send,
                onImeAction = {
                    if (input.isNotBlank() && input.length <= 4000 && !running && activeName.isNotBlank()) {
                        controller.send(input, tools.definitions, tools.executor); input = ""
                    }
                },
            )
            if (running) {
                BvButton("停止", onClick = controller::stop, style = BvButtonStyle.Outlined, icon = painterResource(R.drawable.ic_close_24))
            } else {
                BvIconButton(
                    painterResource(R.drawable.ic_send_filled_24), "发送", style = BvIconButtonStyle.Filled,
                    enabled = input.isNotBlank() && input.length <= 4000 && activeName.isNotBlank(),
                    onClick = { controller.send(input, tools.definitions, tools.executor); input = "" },
                )
            }
        }
    }
}

@Composable
private fun HarnessAgentDirectory(selected: HarnessAgent, onSelect: (HarnessAgent) -> Unit) {
    LazyColumn(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Agent 与 Skill", style = BvType.PageTitle) }
        item { Text("可固定选择，也可让模型通过 agent.select 自动路由。", style = BvType.Body, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(HarnessAgent.entries) { agent ->
            Surface(onClick = { onSelect(agent) }, shape = RoundedCornerShape(20.dp),
                color = if (selected == agent) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(agent.displayName, style = BvType.PanelTitle)
                    Text(agent.id, style = BvType.Meta, color = MaterialTheme.colorScheme.primary)
                    Text(agent.summary, style = BvType.Body)
                }
            }
        }
        item { Text("内置 Skill", style = BvType.PaneTitle, modifier = Modifier.padding(top = 8.dp)) }
        items(HarnessSkills.all) { skill ->
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(skill.name, style = BvType.BodyBold)
                    Text(skill.id, style = BvType.Meta, color = MaterialTheme.colorScheme.primary)
                    Text(skill.summary, style = BvType.Body)
                }
            }
        }
    }
}
