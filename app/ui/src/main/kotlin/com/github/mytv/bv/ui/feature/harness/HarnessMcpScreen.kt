package com.github.mytv.bv.ui.feature.harness

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.harness.mcp.BvMcpController
import com.github.mytv.bv.harness.mcp.BvMcpPermission
import com.github.mytv.bv.network.LocalNetworkPermission
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.theme.BvType
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HarnessMcpScreen(
    onBack: () -> Unit,
    controller: BvMcpController = koinInject(),
) {
    val status by controller.status.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showToken by rememberSaveable { mutableStateOf(false) }
    var localNetworkGranted by remember { mutableStateOf(LocalNetworkPermission.isGranted(context)) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        localNetworkGranted = granted || LocalNetworkPermission.isGranted(context)
        controller.refreshEndpoints()
    }

    LaunchedEffect(Unit) {
        controller.refreshEndpoints()
    }

    val copyText: (String, String) -> Unit = { label, value ->
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        manager?.setPrimaryClip(ClipData.newPlainText(label, value))
        Toast.makeText(context, "已复制$label", Toast.LENGTH_SHORT).show()
    }

    Column(
        Modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BvIconButton(painterResource(R.drawable.ic_arrow_back_24), "返回会话", onClick = onBack)
            Column(Modifier.weight(1f)) {
                Text("局域网 MCP 服务", style = BvType.PageTitle)
                Text(
                    "让外部 AI Agent 通过标准 MCP 协议控制与诊断 myBV",
                    style = BvType.Meta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            BvIconButton(
                painterResource(R.drawable.ic_refresh_24),
                "刷新地址",
                onClick = controller::refreshEndpoints,
            )
        }

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 主开关卡片
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("启用 MCP 服务", style = BvType.BodyBold)
                            Text(
                                if (status.running) "运行中 · 端口 ${status.port}"
                                else "默认关闭 · 端口 ${status.port}",
                                style = BvType.Meta,
                                color = if (status.running) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = status.enabled,
                            onCheckedChange = { enable ->
                                if (enable && LocalNetworkPermission.isRequired && !localNetworkGranted) {
                                    permissionLauncher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
                                }
                                scope.launch { controller.setEnabled(enable) }
                            },
                        )
                    }
                    if (status.lastError.isNotBlank()) {
                        Text(status.lastError, style = BvType.Body, color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            // Android 17 本地网络权限提醒
            if (LocalNetworkPermission.isRequired && !localNetworkGranted) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("需要本地网络访问权限", style = BvType.BodyBold)
                        Text(
                            "Android 17 起，允许局域网设备连接内置 MCP 服务需要授予 ACCESS_LOCAL_NETWORK 权限。",
                            style = BvType.Body,
                        )
                        BvButton(
                            text = "授予本地网络权限",
                            onClick = { permissionLauncher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK) },
                        )
                    }
                }
            }

            // 连接端点卡片
            if (status.running && status.endpoints.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("连接地址（Streamable HTTP · POST）", style = BvType.BodyBold)
                        status.endpoints.forEach { url ->
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    url,
                                    Modifier.weight(1f),
                                    style = BvType.Meta,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                BvIconButton(
                                    painterResource(R.drawable.ic_content_copy_24),
                                    "复制地址",
                                    onClick = { copyText("端点地址", url) },
                                )
                            }
                        }
                    }
                }
            }

            // 访问令牌卡片
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("访问令牌（Authorization: Bearer）", style = BvType.BodyBold)
                    val displayToken = when {
                        status.token.isBlank() -> "尚未生成"
                        showToken -> status.token
                        else -> "${status.token.take(6)}••••••••••••${status.token.takeLast(4)}"
                    }
                    Text(displayToken, style = BvType.Body, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (!status.tokenPersisted) {
                        Text(
                            "Keystore 当前不可用，令牌仅在本次进程内有效。",
                            style = BvType.Meta,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BvButton(
                            text = if (showToken) "隐藏令牌" else "显示令牌",
                            onClick = { showToken = !showToken },
                            style = BvButtonStyle.Outlined,
                            icon = painterResource(
                                if (showToken) R.drawable.ic_visibility_off_24 else R.drawable.ic_visibility_24
                            ),
                        )
                        if (status.token.isNotBlank()) {
                            BvButton(
                                text = "复制令牌",
                                onClick = { copyText("访问令牌", status.token) },
                                style = BvButtonStyle.Outlined,
                                icon = painterResource(R.drawable.ic_content_copy_24),
                            )
                        }
                        BvButton(
                            text = "重置令牌",
                            onClick = { scope.launch { controller.resetToken() } },
                            style = BvButtonStyle.Outlined,
                            icon = painterResource(R.drawable.ic_refresh_24),
                        )
                    }
                }
            }

            // 权限档位卡片
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("权限档位（即时生效）", style = BvType.BodyBold)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BvMcpPermission.entries.forEach { level ->
                            BvChip(
                                text = level.displayName,
                                selected = status.permission == level,
                                onClick = { scope.launch { controller.setPermission(level) } },
                            )
                        }
                    }
                    Text(
                        status.permission.summary,
                        style = BvType.Body,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // 安全说明卡片
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("安全边界", style = BvType.BodyBold)
                    Text("• 仅放行回环、私网（RFC1918）、链路本地、IPv6 ULA 与 100.64.0.0/10 网段来源。", style = BvType.Body)
                    Text("• 必须携带有效的 Bearer Token；拒绝来自公网页面的浏览器跨站 Origin。", style = BvType.Body)
                    Text("• 令牌使用 Android Keystore 加密存储；始终禁止调用 logcat 抓取，返回结果均经脱敏。", style = BvType.Body)
                }
            }
        }
    }
}
