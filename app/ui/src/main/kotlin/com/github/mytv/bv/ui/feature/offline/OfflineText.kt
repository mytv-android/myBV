package com.github.mytv.bv.ui.feature.offline

import android.content.Context
import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.offline.OfflineError
import com.github.mytv.bv.offline.OfflineExportError
import com.github.mytv.bv.offline.OfflineGroupKind
import com.github.mytv.bv.offline.OfflineItem
import com.github.mytv.bv.offline.OfflineLive
import com.github.mytv.bv.offline.OfflinePhase
import com.github.mytv.bv.offline.OfflineState
import com.github.mytv.bv.offline.OfflineVolume
import com.github.mytv.bv.util.formatHourMinSec
import com.github.mytv.bv.viewmodel.offline.OfflineWork

/*
 * 离线缓存各处共用的文案：大小、状态、失败原因、观看进度。
 * 通知栏和提示条不在组合里，所以都给 Context 版本。
 */

/** 「2.9 GB」「638 MB」 */
internal fun Context.offlineSize(bytes: Long): String = Formatter.formatShortFileSize(this, bytes.coerceAtLeast(0L))

@Composable
@ReadOnlyComposable
internal fun offlineSizeText(bytes: Long): String = LocalContext.current.offlineSize(bytes)

/** 「第 7 话 标题」「P1 出发」 */
internal val OfflineItem.fullTitle: String
    get() = when {
        label.isBlank() || label == title -> title
        title.isBlank() -> label
        else -> "$label $title"
    }

/** 还能不能点「重试」：试看、地区限制、加密的重试也没用 */
internal val OfflineItem.retryable: Boolean
    get() = state == OfflineState.Failed &&
        error != OfflineError.Preview && error != OfflineError.Region && error != OfflineError.Encrypted

internal val OfflineItem.canPause: Boolean get() = state == OfflineState.Queued || state == OfflineState.Downloading
internal val OfflineItem.canResume: Boolean get() = state == OfflineState.Paused || retryable

/** 下载到几成，0..1 */
internal fun OfflineItem.progressOf(live: OfflineLive?): Float = when {
    live != null && live.phase != OfflinePhase.WaitNetwork && live.phase != OfflinePhase.WaitWifi &&
        live.phase != OfflinePhase.WaitStorage && live.total > 0L -> live.progress
    totalSize > 0L -> (doneSize.toFloat() / totalSize).coerceIn(0f, 1f)
    else -> 0f
}

private fun percent(value: Float): String = "${(value * 100).toInt()}%"

/** 没下完的条目的状态：「62%，还要 2 分钟」「排队中」「空间不足，差 210 MB」 */
internal fun Context.offlineStateText(item: OfflineItem, live: OfflineLive?): String {
    val done = percent(item.progressOf(live))
    return when (live?.phase) {
        OfflinePhase.Resolving -> getString(R.string.offline_state_resolving)
        OfflinePhase.Downloading -> live.remainingSeconds
            ?.let { getString(R.string.offline_state_downloading, done, offlineRemaining(it)) }
            ?: done
        OfflinePhase.Extras -> getString(R.string.offline_state_extras)
        OfflinePhase.Moving -> getString(R.string.offline_state_moving, done)
        OfflinePhase.Exporting -> getString(R.string.offline_state_exporting, done)
        OfflinePhase.WaitNetwork -> getString(R.string.offline_state_wait_network)
        OfflinePhase.WaitWifi -> getString(R.string.offline_state_wait_wifi)
        OfflinePhase.WaitStorage -> getString(R.string.offline_state_wait_storage)
        null -> when (item.state) {
            OfflineState.Queued -> getString(R.string.offline_state_queued)
            OfflineState.Downloading -> getString(R.string.offline_state_resolving)
            OfflineState.Paused ->
                if (item.doneSize > 0L) getString(R.string.offline_state_paused_at, done)
                else getString(R.string.offline_state_paused)
            OfflineState.Failed -> offlineErrorText(item.error, item.errorDetail)
            OfflineState.Completed -> offlineWatchedText(item)
        }
    }
}

private fun Context.offlineRemaining(seconds: Long): String {
    val minutes = (seconds + 30) / 60
    return when {
        minutes < 1 -> getString(R.string.offline_remaining_soon)
        minutes < 60 -> getString(R.string.offline_remaining_minutes, minutes.toInt())
        else -> getString(R.string.offline_remaining_hours, (minutes / 60).toInt(), (minutes % 60).toInt())
    }
}

internal fun Context.offlineErrorText(error: OfflineError, detail: String = ""): String = when (error) {
    OfflineError.Preview -> getString(R.string.offline_error_preview)
    OfflineError.Region -> getString(R.string.offline_error_region)
    OfflineError.Encrypted -> getString(R.string.offline_error_encrypted)
    OfflineError.NoSpace -> detail.toLongOrNull()?.takeIf { it > 0L }
        ?.let { getString(R.string.offline_error_no_space, offlineSize(it)) }
        ?: getString(R.string.offline_error_full)
    OfflineError.Address -> getString(R.string.offline_error_address)
    OfflineError.Network -> getString(R.string.offline_error_network)
    OfflineError.Storage -> getString(R.string.offline_error_storage)
    OfflineError.Missing -> getString(R.string.offline_error_missing)
    OfflineError.None, OfflineError.Unknown -> getString(R.string.offline_error_unknown)
}

internal fun Context.offlineExportErrorText(error: OfflineExportError): String = getString(
    when (error) {
        OfflineExportError.Missing -> R.string.offline_error_missing
        OfflineExportError.NoSpace -> R.string.offline_export_no_space
        OfflineExportError.Unsupported -> R.string.offline_export_unsupported
        OfflineExportError.Storage -> R.string.offline_error_storage
    }
)

/** 「看到 04:12」「已看完」「没看过」 */
internal fun Context.offlineWatchedText(item: OfflineItem): String = when {
    item.finished -> getString(R.string.offline_watched_done)
    item.positionMs > 0L -> getString(R.string.offline_watched_at, item.positionMs.formatHourMinSec())
    else -> getString(R.string.offline_watched_none)
}

/** 看到几成，0..1；没看过是 null */
internal val OfflineItem.watchedProgress: Float?
    get() = when {
        finished -> 1f
        positionMs > 0L && durationMs > 0L -> (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
        else -> null
    }

/** 「7 话」「5 个视频」 */
internal fun Context.offlineCountText(work: OfflineWork): String = getString(
    if (work.group.kind == OfflineGroupKind.Pgc) R.string.offline_count_episodes else R.string.offline_count_videos,
    work.items.size,
)

/** 列表里一个作品的说明：「7 话 · 2.9 GB · 看到第 6 话」「5 个视频 · 正在下载 3」 */
internal fun Context.offlineWorkText(work: OfflineWork, live: Map<Long, OfflineLive>, withSize: Boolean = true): String {
    work.single?.let { item ->
        if (!item.completed || live[item.id] != null) return offlineStateText(item, live[item.id])
        return listOfNotNull(offlineSize(item.totalSize).takeIf { withSize }, offlineWatchedText(item)).joinToString(" · ")
    }
    val parts = mutableListOf(offlineCountText(work))
    val last = work.lastPlayed
    when {
        work.pending.isNotEmpty() -> parts += offlinePendingText(work.pending)
        else -> {
            if (withSize) parts += offlineSize(work.bytes)
            if (last != null) {
                // 「看到第 6 话」「看到 P3」
                val label = last.label.ifBlank { last.title }
                parts += getString(R.string.offline_watched_to, if (label.startsWith("第")) label else " $label")
            }
        }
    }
    return parts.joinToString(" · ")
}

private fun Context.offlinePendingText(pending: List<OfflineItem>): String {
    val active = pending.count { it.canPause }
    val failed = pending.count { it.state == OfflineState.Failed }
    return when {
        active > 0 -> getString(R.string.offline_pending_active, active)
        failed > 0 -> getString(R.string.offline_pending_failed, failed)
        else -> getString(R.string.offline_pending_paused, pending.size)
    }
}

/** 存储的名字；没插上的不知道叫什么 */
@Composable
@ReadOnlyComposable
internal fun OfflineVolume.label(): String = when {
    internal -> stringResource(R.string.offline_volume_internal)
    name.isNotBlank() -> name
    else -> stringResource(R.string.offline_volume_removable)
}

@Composable
@ReadOnlyComposable
internal fun OfflineVolume.stateText(): String =
    if (available) stringResource(R.string.offline_volume_free, offlineSizeText(freeBytes))
    else stringResource(R.string.offline_volume_unplugged)
