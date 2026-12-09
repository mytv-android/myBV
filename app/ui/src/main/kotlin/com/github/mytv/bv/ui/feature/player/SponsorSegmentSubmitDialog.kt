package com.github.mytv.bv.ui.feature.player

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.player.entity.SponsorSegmentCategory
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.util.formatHourMinSec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 提交一段空降标注。时间使用遥控器友好的 5 秒步进，不强制唤起系统键盘；
 * 提交失败保留输入，成功由调用方提示并关闭对话框。
 */
@Composable
internal fun SponsorSegmentSubmitDialog(
    initialPositionMs: Long,
    durationMs: Long,
    currentPositionMs: () -> Long,
    onSubmit: suspend (start: Double, end: Double, category: SponsorSegmentCategory, duration: Double) -> String?,
    onDismiss: () -> Unit,
) {
    val safeDurationMs = durationMs.coerceAtLeast(0L)
    var startMs by remember(initialPositionMs, safeDurationMs) {
        mutableLongStateOf(initialPositionMs.coerceIn(0L, safeDurationMs))
    }
    var endMs by remember(initialPositionMs, safeDurationMs) {
        mutableLongStateOf(minOf(initialPositionMs + 30_000L, safeDurationMs))
    }
    var category by remember { mutableStateOf(SponsorSegmentCategory.SelfPromo) }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val firstRequester = remember { FocusRequester() }
    val genericError = stringResource(R.string.sponsor_block_submit_failed)
    val invalidRangeError = stringResource(R.string.sponsor_block_submit_invalid_range)

    LaunchedEffect(Unit) {
        delay(120)
        runCatching { firstRequester.requestFocus() }
    }

    Dialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.widthIn(min = 360.dp, max = 560.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(
                modifier = Modifier
                    .heightIn(max = 620.dp)
                    .verticalScroll(rememberScrollState())
                    .focusRestorer(firstRequester)
                    .focusGroup()
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = stringResource(R.string.sponsor_block_submit_title),
                    style = BvType.PanelTitle,
                )
                Text(
                    text = stringResource(R.string.sponsor_block_submit_note),
                    style = BvType.Small,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                TimeStepper(
                    label = stringResource(R.string.sponsor_block_submit_start),
                    valueMs = startMs,
                    maxMs = safeDurationMs,
                    enabled = !submitting,
                    firstButtonModifier = Modifier.focusRequester(firstRequester),
                    onValueChange = {
                        startMs = it
                        error = null
                    },
                    onUseCurrent = {
                        startMs = currentPositionMs().coerceIn(0L, safeDurationMs)
                        error = null
                    },
                )
                TimeStepper(
                    label = stringResource(R.string.sponsor_block_submit_end),
                    valueMs = endMs,
                    maxMs = safeDurationMs,
                    enabled = !submitting,
                    onValueChange = {
                        endMs = it
                        error = null
                    },
                    onUseCurrent = {
                        endMs = currentPositionMs().coerceIn(0L, safeDurationMs)
                        error = null
                    },
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.sponsor_block_submit_category),
                        style = BvType.Small,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SponsorSegmentCategory.entries.forEach { item ->
                            BvChip(
                                text = stringResource(item.labelRes()),
                                selected = category == item,
                                onClick = { category = item },
                                enabled = !submitting,
                            )
                        }
                    }
                }

                error?.let { message ->
                    Text(
                        text = message,
                        style = BvType.Small,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    BvButton(
                        text = stringResource(R.string.ds_cancel),
                        onClick = { if (!submitting) onDismiss() },
                        style = BvButtonStyle.Outlined,
                        enabled = !submitting,
                    )
                    BvButton(
                        text = stringResource(
                            if (submitting) R.string.sponsor_block_submit_submitting
                            else R.string.sponsor_block_submit_submit
                        ),
                        enabled = !submitting && safeDurationMs > 0L && startMs < endMs,
                        onClick = {
                            if (submitting || safeDurationMs <= 0L || startMs >= endMs) {
                                error = invalidRangeError
                                return@BvButton
                            }
                            submitting = true
                            error = null
                            scope.launch {
                                val message = try {
                                    onSubmit(
                                        startMs / 1000.0,
                                        endMs / 1000.0,
                                        category,
                                        safeDurationMs / 1000.0,
                                    )
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    e.message ?: genericError
                                }
                                submitting = false
                                if (message == null) {
                                    onDismiss()
                                } else {
                                    error = message
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun TimeStepper(
    label: String,
    valueMs: Long,
    maxMs: Long,
    enabled: Boolean,
    onValueChange: (Long) -> Unit,
    onUseCurrent: () -> Unit,
    firstButtonModifier: Modifier = Modifier,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = label,
            style = BvType.Small,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BvChip(
                modifier = firstButtonModifier,
                text = stringResource(R.string.sponsor_block_submit_minus_5_seconds),
                selected = false,
                onClick = { onValueChange((valueMs - 5_000L).coerceAtLeast(0L)) },
                enabled = enabled,
            )
            Text(
                modifier = Modifier.width(72.dp),
                text = valueMs.formatHourMinSec(),
                style = BvType.BodyBold,
                maxLines = 1,
            )
            BvChip(
                text = stringResource(R.string.sponsor_block_submit_plus_5_seconds),
                selected = false,
                onClick = { onValueChange((valueMs + 5_000L).coerceAtMost(maxMs)) },
                enabled = enabled,
            )
            BvChip(
                text = stringResource(R.string.sponsor_block_submit_use_current),
                selected = false,
                onClick = onUseCurrent,
                enabled = enabled,
            )
        }
    }
}

private fun SponsorSegmentCategory.labelRes(): Int = when (this) {
    SponsorSegmentCategory.Sponsor -> R.string.sponsor_block_submit_category_sponsor
    SponsorSegmentCategory.SelfPromo -> R.string.sponsor_block_submit_category_selfpromo
}
