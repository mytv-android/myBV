package com.github.mytv.bv.ui.feature.harness

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.harness.HarnessAccess
import com.github.mytv.bv.harness.HarnessApprovalRequest
import com.github.mytv.bv.harness.HarnessRedactor
import com.github.mytv.bv.harness.HarnessRole
import com.github.mytv.bv.harness.HarnessToolCall
import com.github.mytv.bv.harness.HarnessToolStatus
import com.github.mytv.bv.harness.HarnessTurn
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.theme.BvType

@Composable
internal fun HarnessTurnView(turn: HarnessTurn, streaming: Boolean = false) {
    if (turn.role == HarnessRole.Tool) return
    val user = turn.role == HarnessRole.User
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (user) Arrangement.End else Arrangement.Start) {
        Surface(
            modifier = if (user) Modifier.widthIn(max = 560.dp) else Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(if (user) 20.dp else 22.dp),
            color = when {
                turn.error -> MaterialTheme.colorScheme.errorContainer
                user -> MaterialTheme.colorScheme.primaryContainer
                else -> MaterialTheme.colorScheme.surfaceContainerLow
            },
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (turn.reasoning.isNotBlank()) ReasoningView(turn.reasoning)
                if (turn.text.isNotBlank()) {
                    if (user) Text(turn.text, style = BvType.Body) else HarnessMarkdown(turn.text)
                }
                turn.toolCalls.forEach { HarnessToolCallView(it) }
                if (turn.text.isBlank() && turn.toolCalls.isEmpty()) {
                    if (streaming) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text("正在等待模型响应…", style = BvType.Meta, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        Text(
                            if (turn.reasoning.isNotBlank()) "模型只返回了思考过程，没有输出正文。" else "模型没有返回正文。",
                            style = BvType.Meta, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReasoningView(text: String) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        BvChip(text = if (expanded) "收起思考过程" else "查看思考过程", selected = false, onClick = { expanded = !expanded })
        if (expanded) Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(12.dp)) {
            HarnessMarkdown(text, Modifier.padding(12.dp))
        }
    }
}

@Composable
private fun HarnessToolCallView(call: HarnessToolCall) {
    var expanded by remember { mutableStateOf(false) }
    val status = when (call.status) {
        HarnessToolStatus.Running -> "执行中"
        HarnessToolStatus.WaitingApproval -> "等待确认"
        HarnessToolStatus.Done -> "完成"
        HarnessToolStatus.Denied -> "已拒绝"
        HarnessToolStatus.Failed -> "失败"
    }
    Surface(
        onClick = { expanded = !expanded },
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (call.status == HarnessToolStatus.Running) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                Text(call.name, style = BvType.BodyBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(status, style = BvType.Label, color = if (call.status == HarnessToolStatus.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                HarnessRedactor.clean(call.arguments.ifBlank { "{}" }, 2_000).text,
                style = BvType.Meta, fontFamily = FontFamily.Monospace, maxLines = if (expanded) 20 else 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (expanded && call.result.isNotBlank()) {
                Text("工具结果（已脱敏）", style = BvType.Label, color = MaterialTheme.colorScheme.primary)
                Text(
                    HarnessRedactor.clean(call.result, 8_000).text,
                    style = BvType.Meta, fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HarnessApprovalCard(
    request: HarnessApprovalRequest,
    onResponse: (allow: Boolean, remember: Boolean) -> Unit,
) {
    val deny = remember { FocusRequester() }
    val tv = LocalDeviceProfile.current.isTv
    LaunchedEffect(request.id, tv) { if (tv) runCatching { deny.requestFocus() } }
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("需要你的确认", style = BvType.PanelTitle)
            Text(request.tool.name, style = BvType.BodyBold, color = MaterialTheme.colorScheme.primary)
            Text(request.tool.description, style = BvType.Body)
            Text(
                HarnessRedactor.clean(request.arguments.toString(), 4_000).text,
                style = BvType.Meta, fontFamily = FontFamily.Monospace, maxLines = 8, overflow = TextOverflow.Ellipsis,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BvButton(
                    text = "拒绝", onClick = { onResponse(false, false) },
                    modifier = Modifier.focusRequester(deny), style = BvButtonStyle.Outlined,
                    icon = painterResource(R.drawable.ic_close_24),
                )
                BvButton(text = "允许一次", onClick = { onResponse(true, false) }, icon = painterResource(R.drawable.ic_check_24))
                if (request.tool.access == HarnessAccess.SensitiveRead || request.tool.access == HarnessAccess.ActiveProbe || request.tool.name == "player.control") {
                    BvButton(text = "本会话允许", onClick = { onResponse(true, true) }, style = BvButtonStyle.Tonal)
                }
            }
        }
    }
}
