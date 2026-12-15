package com.github.mytv.bv.ui.feature.settings

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.MainActivity
import io.github.oshai.kotlinlogging.KotlinLogging

private const val UPDATE_NOTIFICATION_CHANNEL_ID = "update_install"
private const val UPDATE_CONFIRM_NOTIFICATION_ID = 0x5550
private const val UPDATE_FAILURE_NOTIFICATION_ID = 0x5551

private val installReceiverLogger = KotlinLogging.logger("BvUpdateInstallReceiver")

internal fun cancelUpdateNotifications(context: Context) {
    // 少数 OEM ROM 可能声明了通知能力，但实际没有 notification service。
    // 通知不是更新主流程的依赖：服务缺失时直接跳过，不能阻断下载、安装或升级广播。
    if (context.getSystemService(NotificationManager::class.java) == null) return
    runCatching {
        NotificationManagerCompat.from(context).apply {
            cancel(UPDATE_CONFIRM_NOTIFICATION_ID)
            cancel(UPDATE_FAILURE_NOTIFICATION_ID)
        }
    }.onFailure {
        installReceiverLogger.warn(it) { "Failed to cancel update notifications" }
    }
}

/**
 * 接收 PackageInstaller 会话的安装结果。
 *
 * STATUS_PENDING_USER_ACTION 是正常分支：尝试拉起系统确认页，同时用通知承载确认
 * PendingIntent；后台启动限制可能静默拦截，因此两个入口都保留。
 */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != installStatusAction(context)) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        val sessionId = intent.getIntExtra(EXTRA_UPDATE_SESSION_ID, -1)
        if (!UpdateManager.shouldHandleInstallStatus(sessionId, status)) {
            installReceiverLogger.info { "Ignoring stale PackageInstaller status for session $sessionId" }
            return
        }
        installReceiverLogger.info { "PackageInstaller session=$sessionId status=$status message=$message" }

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                cancelUpdateNotifications(context)
                UpdateManager.onInstallPendingUserAction()
                val confirm = confirmIntent(intent)
                if (confirm == null) {
                    val detail = context.getString(
                        R.string.settings_update_install_failure_no_confirm,
                        message.orEmpty(),
                    )
                    UpdateManager.onInstallFailure(context, status, detail)
                    showFailureNotification(context, detail)
                    return
                }
                UpdateManager.onInstallConfirmationRequired(confirm)
                // Android 10+ 的后台启动限制可能静默拦截，startActivity 不抛异常也照发通知。
                showConfirmationNotification(context, confirm)
                runCatching { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    .onFailure { installReceiverLogger.warn(it) { "Failed to launch install confirmation" } }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                cancelUpdateNotifications(context)
                UpdateManager.onInstallSuccess()
            }

            else -> {
                cancelUpdateNotifications(context)
                val detail = describeInstallStatus(context, status, message)
                // 可兜底的状态会由 UpdateManager 自动改用系统安装器接手，不再发失败通知。
                val autoHandled = UpdateManager.onInstallFailure(context, status, detail)
                if (!autoHandled && status != PackageInstaller.STATUS_FAILURE_ABORTED) {
                    showFailureNotification(context, detail)
                }
            }
        }
    }
}

private fun ensureNotificationChannel(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    val channel = NotificationChannel(
        UPDATE_NOTIFICATION_CHANNEL_ID,
        context.getString(R.string.settings_update_notification_channel_name),
        NotificationManager.IMPORTANCE_HIGH,
    ).apply {
        description = context.getString(R.string.settings_update_notification_channel_description)
    }
    runCatching { manager.createNotificationChannel(channel) }
}

internal fun showConfirmationNotification(context: Context, confirm: Intent) {
    ensureNotificationChannel(context)
    val pendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(confirm).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val notification = NotificationCompat.Builder(context, UPDATE_NOTIFICATION_CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_download_outlined_24)
        .setContentTitle(context.getString(R.string.settings_update_notification_confirm_title))
        .setContentText(context.getString(R.string.settings_update_notification_confirm_body))
        .setContentIntent(pendingIntent)
        .setCategory(NotificationCompat.CATEGORY_EVENT)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setOnlyAlertOnce(true)
        .setAutoCancel(true)
        .build()
    runCatching { NotificationManagerCompat.from(context).notify(UPDATE_CONFIRM_NOTIFICATION_ID, notification) }
        .onFailure { installReceiverLogger.warn(it) { "Failed to show install confirmation notification" } }
}

internal fun showFailureNotification(context: Context, detail: String) {
    ensureNotificationChannel(context)
    val launchIntent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    val pendingIntent = PendingIntent.getActivity(
        context,
        0,
        launchIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val notification = NotificationCompat.Builder(context, UPDATE_NOTIFICATION_CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_download_outlined_24)
        .setContentTitle(context.getString(R.string.settings_update_notification_failure_title))
        .setContentText(detail)
        .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
        .setContentIntent(pendingIntent)
        .setCategory(NotificationCompat.CATEGORY_ERROR)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .setAutoCancel(true)
        .build()
    runCatching { NotificationManagerCompat.from(context).notify(UPDATE_FAILURE_NOTIFICATION_ID, notification) }
        .onFailure { installReceiverLogger.warn(it) { "Failed to show install failure notification" } }
}
