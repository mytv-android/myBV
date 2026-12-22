package com.github.mytv.bv.ui.feature.offline

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.offline.OfflineItem
import com.github.mytv.bv.offline.OfflineLive
import com.github.mytv.bv.offline.OfflineManager
import com.github.mytv.bv.offline.OfflinePhase
import com.github.mytv.bv.ui.MainActivity
import com.github.mytv.bv.util.AppScope
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/**
 * 缓存下载时的前台服务。下载在 [OfflineManager] 里跑，这里只负责让进程活着、显示通知；
 * 没有正在下的就自己停掉。
 */
class OfflineDownloadService : Service() {
    private companion object {
        const val CHANNEL_ID = "bv_offline"
        const val NOTIFICATION_ID = 0xBA02
        const val ACTION_PAUSE_ALL = ".action.OFFLINE_PAUSE_ALL"
        const val REFRESH_INTERVAL_MS = 1_000L

        /** 两条之间会有短暂的空档，连着这么多次没有在下的才停 */
        const val IDLE_LIMIT = 3
        const val WAKE_LOCK_TIMEOUT_MS = 6 * 60 * 60 * 1000L
        val logger = KotlinLogging.logger("OfflineDownloadService")
    }

    private val manager: OfflineManager by inject()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var wakeLock: PowerManager.WakeLock? = null
    private var refreshing = false
    private var timedOut = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 系统要求几秒内显示通知，先发一条，后面再补进度
        val shown = runCatching {
            ensureChannel()
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
            ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(emptyList(), 1), type)
        }.onFailure { logger.warn(it) { "Start foreground failed" } }.isSuccess
        if (!shown) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == packageName + ACTION_PAUSE_ALL) {
            AppScope.launch { manager.pause(manager.items.first().filter { it.canPause }.map { it.id }) }
        }
        if (!refreshing) {
            refreshing = true
            manager.onServiceStarted()
            holdWakeLock()
            scope.launch { refresh() }
        }
        return START_NOT_STICKY
    }

    private suspend fun refresh() {
        val notifications = getSystemService(NotificationManager::class.java)
        var idle = 0
        while (idle < IDLE_LIMIT) {
            val count = manager.activeCount.value
            if (count == 0) idle++ else {
                idle = 0
                val live = manager.live.value
                val active = runCatching { manager.items.first() }.getOrDefault(emptyList())
                    .mapNotNull { item -> live[item.id]?.takeIf { it.phase in ActivePhases }?.let { item to it } }
                runCatching { notifications?.notify(NOTIFICATION_ID, buildNotification(active, count)) }
            }
            delay(REFRESH_INTERVAL_MS)
        }
        stopSelf()
    }

    /** Android 15 起这类服务一天最多跑 6 小时，到点必须停；下载记录都在，打开 App 会接着下。 */
    override fun onTimeout(startId: Int, fgsType: Int) {
        timedOut = true
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        wakeLock?.let { lock -> runCatching { if (lock.isHeld) lock.release() } }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        if (refreshing) manager.onServiceStopped(restart = !timedOut)
        super.onDestroy()
    }

    private fun holdWakeLock() {
        wakeLock = getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:offline")
            ?.apply {
                setReferenceCounted(false)
                runCatching { acquire(WAKE_LOCK_TIMEOUT_MS) }
            }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val notifications = getSystemService(NotificationManager::class.java) ?: return
        if (notifications.getNotificationChannel(CHANNEL_ID) != null) return
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.offline_channel), NotificationManager.IMPORTANCE_LOW)
                .apply { setShowBadge(false) }
        )
    }

    private fun buildNotification(active: List<Pair<OfflineItem, OfflineLive>>, count: Int): Notification {
        val first = active.firstOrNull()
        val title = when {
            count > 1 -> getString(R.string.offline_notify_count, count)
            first != null -> first.first.fullTitle
            else -> getString(R.string.offline_notify_preparing)
        }
        val text = first?.let { (item, live) ->
            if (count > 1) item.fullTitle else offlineStateText(item, live)
        }
        val total = active.sumOf { it.second.total }
        val done = active.sumOf { it.second.done }
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_file_download_24)
            .setContentTitle(title)
            .setContentIntent(contentIntent())
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(true)
            .addAction(R.drawable.ic_pause_24, getString(R.string.offline_pause_all), pauseIntent())
        if (text != null) builder.setContentText(text)
        if (total > 0L) builder.setProgress(100, (done * 100 / total).toInt().coerceIn(0, 100), false)
        else builder.setProgress(0, 0, true)
        return builder.build()
    }

    private fun contentIntent(): PendingIntent = PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun pauseIntent(): PendingIntent = PendingIntent.getService(
        this,
        0,
        Intent(this, OfflineDownloadService::class.java).setAction(packageName + ACTION_PAUSE_ALL),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

private val ActivePhases = setOf(OfflinePhase.Resolving, OfflinePhase.Downloading, OfflinePhase.Extras)
