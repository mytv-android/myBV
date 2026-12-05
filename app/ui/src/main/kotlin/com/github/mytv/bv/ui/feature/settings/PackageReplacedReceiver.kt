package com.github.mytv.bv.ui.feature.settings

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.github.mytv.bv.ui.widget.WidgetScheduler
import java.io.File

/**
 * 自更新完成后系统会替换 APK 并重启进程。Application.onCreate 已恢复 Koin、HttpServer、
 * 黑名单等进程级功能；这里补做不依赖 MainActivity 启动的桌面组件周期任务恢复。
 */
class PackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        cancelUpdateNotifications(context)
        File(context.filesDir, "updates").listFiles()
            ?.filter { it.isFile && it.extension.equals("apk", ignoreCase = true) }
            ?.forEach { it.delete() }
        WidgetScheduler.ensureScheduled(context)
    }
}
