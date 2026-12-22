package com.github.mytv.bv.offline

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.github.mytv.bv.BVApp
import org.koin.core.annotation.Single
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * 界面第一次显示时恢复上次没下完的缓存。
 *
 * 不在 Application.onCreate 里直接开始：进程可能是被小组件、推送唤起的，那时既不该联网下载，
 * 系统也不允许启动前台服务。
 */
@Single(createdAtStart = true)
class OfflineStarter : KoinComponent {
    private val manager: OfflineManager by inject()

    init {
        val application = BVApp.context as? Application
        application?.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                application.unregisterActivityLifecycleCallbacks(this)
                manager.start()
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }
}
