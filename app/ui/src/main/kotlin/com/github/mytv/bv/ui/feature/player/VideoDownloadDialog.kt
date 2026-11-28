package com.github.mytv.bv.ui.feature.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.player.entity.Resolution
import com.github.mytv.bv.ui.designsystem.component.BvListItem

/**
 * 播放器「更多 → 下载」的清晰度选择弹窗。
 *
 * B 站是 DASH 音视频分离，下载会得到视频与音频两个文件，弹窗里必须说明（见 [R.string.video_detail_download_note]）。
 */
@Composable
internal fun VideoDownloadDialog(
    qualities: List<Resolution>,
    currentQuality: Resolution,
    onConfirm: (Resolution) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    // 默认档不直接取「当前清晰度」：移动网络下它可能被封顶到 720P，而列表里还有 1080P，
    // 照当前值选不到就该退回不高于它的最高档，而不是默默跳到最高档去烧流量
    val defaultQuality = remember(qualities, currentQuality) {
        qualities.firstOrNull { it == currentQuality }
            ?: qualities.filter { it.code <= currentQuality.code }.maxByOrNull { it.code }
            ?: qualities.firstOrNull()
            ?: currentQuality
    }
    var selected by remember(qualities, currentQuality) { mutableStateOf(defaultQuality) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.video_detail_download_title)) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 280.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(items = qualities, key = { it.code }) { quality ->
                        BvListItem(
                            title = quality.getDisplayName(context),
                            selected = quality == selected,
                            onClick = { selected = quality },
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.video_detail_download_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(selected) },
                enabled = qualities.isNotEmpty(),
            ) {
                Text(stringResource(R.string.video_detail_download))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.ds_cancel))
            }
        },
    )
}
