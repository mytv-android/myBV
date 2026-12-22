package com.github.mytv.bv.ui.feature.harness

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.harness.HARNESS_USER_AGENT
import com.github.mytv.bv.harness.HarnessController
import com.github.mytv.bv.harness.HarnessEndpoint
import com.github.mytv.bv.harness.HarnessKeyPersistence
import com.github.mytv.bv.harness.HarnessProvider
import com.github.mytv.bv.harness.HarnessReasoning
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.component.BvTextField
import com.github.mytv.bv.ui.designsystem.theme.BvType
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HarnessEndpointSettings(controller: HarnessController, onBack: () -> Unit) {
    val config by controller.configStore.configState.collectAsStateWithLifecycle()
    val active by controller.configStore.activeState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<HarnessEndpoint?>(null) }
    var deleting by remember { mutableStateOf<HarnessEndpoint?>(null) }
    var message by remember { mutableStateOf("") }

    editing?.let { endpoint ->
        EndpointEditor(
            initial = endpoint,
            onBack = { editing = null },
            onSave = { updated, key ->
                scope.launch {
                    runCatching { controller.configStore.saveEndpoint(updated, key) }
                        .onSuccess { persistence ->
                            message = if (persistence == HarnessKeyPersistence.MemoryOnly) {
                                "已保存端点；Keystore 当前不可用，API Key 仅在本次进程内有效"
                            } else "端点已保存并设为当前使用"
                            editing = null
                        }.onFailure { message = it.message ?: "保存失败" }
                }
            },
        )
        return
    }

    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BvIconButton(painterResource(R.drawable.ic_arrow_back_24), "返回会话", onClick = onBack)
            Column(Modifier.weight(1f)) {
                Text("LLM 端点", style = BvType.PageTitle)
                Text("本机直连，不经过 myBV 服务器", style = BvType.Meta, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            BvIconButton(painterResource(R.drawable.ic_add_24), "添加端点", onClick = { editing = HarnessEndpoint() })
        }
        if (message.isNotBlank()) {
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(14.dp)) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(message, Modifier.weight(1f), style = BvType.Body)
                    BvIconButton(painterResource(R.drawable.ic_close_24), "关闭提示", onClick = { message = "" })
                }
            }
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(config.endpoints, key = { it.id }) { endpoint ->
                Surface(onClick = { scope.launch { controller.configStore.setActive(endpoint.id) } },
                    shape = RoundedCornerShape(20.dp),
                    color = if (active?.id == endpoint.id) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(endpoint.displayName, style = BvType.PanelTitle)
                        Text("${endpoint.provider.displayName} · ${endpoint.model}", style = BvType.Body)
                        Text(endpoint.baseUrl, style = BvType.Meta, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BvChip(if (active?.id == endpoint.id) "当前使用" else "设为当前", active?.id == endpoint.id,
                                onClick = { scope.launch { controller.configStore.setActive(endpoint.id) } })
                            BvChip("编辑", false, onClick = { editing = endpoint })
                            BvChip("删除", false, onClick = { deleting = endpoint })
                        }
                    }
                }
            }
            item {
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("请求与安全", style = BvType.BodyBold)
                        Text("User-Agent：$HARNESS_USER_AGENT", style = BvType.Meta)
                        Text("API Key 使用独立 Android Keystore 加密。加密不可用时只保留在内存，不写入明文，也不进入备份。", style = BvType.Body)
                        Text("模型只能调用白名单工具；B 站登录凭证、用户锁和签名 URL 不会进入模型上下文。", style = BvType.Body)
                    }
                }
            }
        }
    }

    deleting?.let { endpoint ->
        BvOverlay(onDismiss = { deleting = null }) {
            BvOverlayHeader("删除端点？", subtitle = "将删除“${endpoint.displayName}”及其本地 API Key，不影响其他设置。")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BvButton("取消", onClick = { deleting = null }, style = BvButtonStyle.Outlined)
                BvButton("删除", onClick = {
                    scope.launch { controller.configStore.removeEndpoint(endpoint.id); deleting = null }
                }, containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EndpointEditor(
    initial: HarnessEndpoint,
    onBack: () -> Unit,
    onSave: (HarnessEndpoint, String) -> Unit,
) {
    var name by rememberSaveable(initial.id) { mutableStateOf(initial.name) }
    var provider by remember(initial.id) { mutableStateOf(initial.provider) }
    var baseUrl by rememberSaveable(initial.id) { mutableStateOf(initial.baseUrl) }
    var model by rememberSaveable(initial.id) { mutableStateOf(initial.model) }
    var apiVersion by rememberSaveable(initial.id) { mutableStateOf(initial.apiVersion) }
    var reasoning by remember(initial.id) { mutableStateOf(initial.reasoning) }
    var enabled by remember(initial.id) { mutableStateOf(initial.enabled) }
    var apiKey by rememberSaveable(initial.id) { mutableStateOf("") }
    var showKey by rememberSaveable(initial.id) { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BvIconButton(painterResource(R.drawable.ic_arrow_back_24), "返回端点列表", onClick = onBack)
            Text(if (initial.name.isBlank()) "添加端点" else "编辑端点", style = BvType.PageTitle)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("提供方", style = BvType.Label)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HarnessProvider.entries.forEach { option ->
                    BvChip(option.displayName, provider == option, onClick = {
                        if (baseUrl.isBlank() || baseUrl == provider.defaultBaseUrl) baseUrl = option.defaultBaseUrl
                        provider = option
                    })
                }
            }
            BvTextField(name, { name = it }, label = "显示名称", placeholder = "例如：家里的 Ollama", maxLength = 60)
            BvTextField(baseUrl, { baseUrl = it }, label = "Base URL", placeholder = provider.defaultBaseUrl.ifBlank { "https://…" }, maxLength = 500)
            BvTextField(model, { model = it }, label = if (provider == HarnessProvider.AzureOpenAi) "Deployment / 模型名" else "模型名", placeholder = "例如：gpt-5.5、claude-opus-5-5、qwen3", maxLength = 160)
            if (provider == HarnessProvider.AzureOpenAi) {
                BvTextField(apiVersion, { apiVersion = it }, label = "Azure api-version", singleLine = true)
            }
            if (provider.keyRequired) {
                BvTextField(
                    apiKey, { apiKey = it }, label = "API Key",
                    placeholder = if (initial.id.isNotBlank()) "已保存的 Key 留空保持不变" else "只写入加密存储，不会回显",
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailing = {
                        BvIconButton(
                            painterResource(if (showKey) R.drawable.ic_visibility_off_24 else R.drawable.ic_visibility_24),
                            if (showKey) "隐藏 Key" else "显示 Key", onClick = { showKey = !showKey },
                        )
                    },
                )
            }
            Text("推理级别", style = BvType.Label)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HarnessReasoning.entries.forEach { level ->
                    BvChip(level.displayName, reasoning == level, onClick = { reasoning = level })
                }
            }
            Text("自动不发送推理参数；其他级别按提供方能力映射，不支持时采用安全的较低级别。", style = BvType.Meta, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("启用这个端点", style = BvType.BodyBold)
                    Text("关闭后不会作为自动回退端点", style = BvType.Meta)
                }
                Switch(checked = enabled, onCheckedChange = { enabled = it })
            }
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, style = BvType.Body)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BvButton("取消", onClick = onBack, style = BvButtonStyle.Outlined)
            BvButton("保存并启用", onClick = {
                val endpoint = initial.copy(
                    name = name, provider = provider, baseUrl = baseUrl, model = model,
                    apiVersion = apiVersion, reasoning = reasoning, enabled = enabled,
                )
                error = when {
                    !endpoint.hasRequiredFields() -> "请填写完整的地址和模型名"
                    provider.keyRequired && apiKey.isBlank() && initial.model.isBlank() -> "首次配置需要 API Key"
                    else -> {
                        onSave(endpoint, apiKey); ""
                    }
                }
            }, icon = painterResource(R.drawable.ic_save_24))
        }
    }
}
