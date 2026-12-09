package com.github.mytv.bv.ui.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import io.github.oshai.kotlinlogging.KotlinLogging
import java.util.concurrent.atomic.AtomicBoolean

private val widgetSupportLogger = KotlinLogging.logger("BvWidgetSupport")

/**
 * 以真实 AppWidget 服务为准，不使用 hasSystemFeature：部分 OEM ROM 会虚报
 * android.software.app_widgets，但 AppWidgetManager.getInstance 仍可能返回 null，
 * 或返回内部 mService 为 null 的管理器。后者查询自身 provider 会得到空列表。
 */
internal object WidgetSupport {
    private val unavailableReported = AtomicBoolean(false)

    fun isAvailable(context: Context): Boolean {
        val available = runCatching {
            val manager = AppWidgetManager.getInstance(context) ?: return@runCatching false
            val providers = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                manager.getInstalledProvidersForPackage(context.packageName, null)
            } else {
                // getInstalledProvidersForPackage 是 API 26，低版本先取全部再按包名过滤。
                manager.installedProviders.filter { it.provider.packageName == context.packageName }
            }
            providers.isNotEmpty()
        }.getOrDefault(false)
        if (!available && unavailableReported.compareAndSet(false, true)) {
            widgetSupportLogger.warn { "AppWidget service unavailable; widget features disabled" }
        }
        return available
    }
}

/** 在 Glance 接触可能为 null 的 AppWidgetManager 前统一降级。 */
abstract class SafeGlanceAppWidgetReceiver : GlanceAppWidgetReceiver() {
    final override fun onReceive(context: Context, intent: Intent) {
        if (!WidgetSupport.isAvailable(context)) return
        super.onReceive(context, intent)
    }
}
