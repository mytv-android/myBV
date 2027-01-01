package com.github.mytv.bv.ui

import android.Manifest
import android.content.Intent
import android.content.IntentSender
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import androidx.navigation.compose.rememberNavController
import com.github.mytv.bv.BVApp
import com.github.mytv.bv.R as SharedR
import com.github.mytv.bv.entity.LayoutMode
import com.github.mytv.bv.entity.ThemePrefs
import com.github.mytv.bv.network.LocalNetworkPermission
import com.github.mytv.bv.puremode.FollowedUpRepository
import com.github.mytv.bv.tv.TvLauncherPublisher
import com.github.mytv.bv.ui.designsystem.theme.BvRoot
import com.github.mytv.bv.ui.feature.accounts.UserLockGate
import com.github.mytv.bv.ui.feature.login.DeepLinkEffect
import com.github.mytv.bv.ui.feature.migration.LegacyMigrationPrompts
import com.github.mytv.bv.ui.feature.player.PictureInPicture
import com.github.mytv.bv.ui.feature.settings.LaunchUpdatePrompt
import com.github.mytv.bv.ui.feature.settings.UpdatePromptHost
import com.github.mytv.bv.ui.navigation.AppShell
import com.github.mytv.bv.ui.widget.WidgetAuthObserver
import com.github.mytv.bv.ui.widget.WidgetRefresher
import com.github.mytv.bv.ui.widget.WidgetScheduler
import com.github.mytv.bv.util.CacheManager
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.util.WidgetSignals
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 唯一启动入口：同时声明 LAUNCHER 与 LEANBACK_LAUNCHER。 */
class MainActivity : ComponentActivity() {
    /** 深链 Intent 用 State 承载，singleTop 热启动时 onNewIntent 也能触发重组。 */
    private var deepLinkIntent by mutableStateOf<Intent?>(null)

    private val localNetworkPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            // 权限按 UID 生效，BVApp 里常驻的 HttpServer 无需重启即可恢复局域网可达
            Log.i(TAG, "ACCESS_LOCAL_NETWORK granted=$granted")
        }

    private val tvPublisher: TvLauncherPublisher? by lazy {
        runCatching { BVApp.koinApplication.koin.get<TvLauncherPublisher>() }.getOrNull()
    }

    private val followedUps: FollowedUpRepository? by lazy {
        runCatching { BVApp.koinApplication.koin.get<FollowedUpRepository>() }.getOrNull()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        var preferencesReady = false
        installSplashScreen().setKeepOnScreenCondition { !preferencesReady }
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // 启动窗口固定使用品牌深色，避免用户浅主题在首帧前把窗口刷白。
        window.setBackgroundDrawable(ColorDrawable(getColor(SharedR.color.splash_surface)))
        // 画中画状态以系统为准：Activity 可能是在小窗里被重建的（这时系统不会再回调 onPictureInPictureModeChanged）
        PictureInPicture.syncMode(this)
        deepLinkIntent = intent
        WidgetScheduler.ensureScheduled(applicationContext)
        observeWidgetSignals()
        observeThemeChanges()
        // 启动时后台检查缓存阈值（默认「不限制」，只有用户设置上限后才会清理）
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching { CacheManager(applicationContext).checkCache() }
        }
        lifecycleScope.launch {
            try {
                val startupPrefs = try {
                    PreferenceWrites.awaitPending()
                    withContext(Dispatchers.IO) {
                        StartupPrefs(
                            theme = Prefs.themePrefsFlow.first(),
                            showFps = Prefs.showFps,
                            hapticFeedbackEnabled = Prefs.hapticFeedbackEnabled,
                            layoutMode = Prefs.layoutModeFlow.first(),
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to read startup preferences; using defaults", e)
                    StartupPrefs()
                }

                setContent {
                    BvRoot(
                        initialPrefs = startupPrefs.theme,
                        initialShowFps = startupPrefs.showFps,
                        initialHapticFeedbackEnabled = startupPrefs.hapticFeedbackEnabled,
                        initialLayoutMode = startupPrefs.layoutMode,
                    ) {
                        WidgetAuthObserver()
                        UserLockGate {
                            val nav = rememberNavController()
                            AppShell(nav)
                            DeepLinkEffect(deepLinkIntent, nav)
                            LegacyMigrationPrompts()
                            LaunchUpdatePrompt()
                            UpdatePromptHost()
                        }
                    }
                }
            } finally {
                // 偏好读取或首帧准备失败时也必须放行，不能把用户卡在系统启动屏。
                preferencesReady = true
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // 电视桌面频道：推荐每次启动尝试同步（内部 30 分钟节流），
        // 稍后再看只在用户加过频道且已登录时同步。
        tvPublisher?.let { publisher ->
            lifecycleScope.launch {
                // 推荐先建：应用的第一个频道会自动上桌面；稍后再看作为第二个频道需要用户批准。
                runCatching { publisher.syncRecommend() }
                runCatching { publisher.syncToView() }
            }
        }
        // 纯净模式下关注名单平时只在启动 / 登录 / 换号时拉取，回到前台补一次（内部有 10 分钟节流），
        // 在别的设备上关注、取关之后这里能跟上；未开启时是空操作
        followedUps?.ensureLoaded()
        requestLocalNetworkPermissionOnce()
    }

    /**
     * Android 17 的本地网络保护：BVApp 启动即常驻日志下载服务，但同局域网设备扫二维码
     * 时会被拦在本地网络之外（表现是超时，服务端毫无异常）。进首页、界面已经可见时申请一次，
     * 拒绝后不再反复弹窗，由日志页的入口提供再次申请 / 去系统设置的路径。
     */
    private fun requestLocalNetworkPermissionOnce() {
        if (localNetworkPermissionRequested) return
        if (!LocalNetworkPermission.isRequired) return
        if (LocalNetworkPermission.isGranted(this)) return
        localNetworkPermissionRequested = true
        localNetworkPermissionLauncher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
    }

    override fun onStop() {
        super.onStop()
        // 回到桌面时让小组件拿到刚才在 App 里的改动（稍后再看、历史记录等）
        WidgetRefresher.refreshNow(applicationContext)
    }

    override fun onPause() {
        super.onPause()
        PictureInPicture.onActivityPaused()
    }

    override fun onResume() {
        super.onResume()
        // 回到前台说明没有进小窗：清掉可能残留的「即将进入画中画」与上次的窗口状态
        PictureInPicture.syncMode(this)
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        PictureInPicture.dispatchModeChanged(isInPictureInPictureMode)
    }

    /**
     * Android 11 起：Activity 要被别的界面盖住之前系统来问一声（用户回桌面，也包括 App 自己打开的界面）。
     * 返回 true 表示 App 自己进小窗，false 交给系统照常处理。
     */
    override fun onPictureInPictureRequested(): Boolean =
        PictureInPicture.onPictureInPictureRequested(this)

    /**
     * Android 10 及以下没有上面的询问：用户按 Home 离开时由这里问播放页要不要自己发起进小窗。
     * Android 12+ 交给系统，这里是空操作。
     */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        PictureInPicture.onUserLeaveHint(this)
    }

    /**
     * App 自己发起的跳转（分享面板、外部链接、权限申请、文件选择器）都会经过这两个入口：先登记一笔，
     * 紧跟着的 onPictureInPictureRequested / onUserLeaveHint 才不会把它当成用户回桌面而进小窗。
     */
    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        PictureInPicture.noteAppActivityLaunch()
        super.startActivityForResult(intent, requestCode, options)
    }

    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    @Throws(IntentSender.SendIntentException::class)
    override fun startIntentSenderForResult(
        intent: IntentSender,
        requestCode: Int,
        fillInIntent: Intent?,
        flagsMask: Int,
        flagsValues: Int,
        extraFlags: Int,
        options: Bundle?,
    ) {
        PictureInPicture.noteAppActivityLaunch()
        super.startIntentSenderForResult(
            intent,
            requestCode,
            fillInIntent,
            flagsMask,
            flagsValues,
            extraFlags,
            options,
        )
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        deepLinkIntent = intent
    }

    /** 播放进度 / 稍后再看变化：最多一分钟刷新一次继续观看。 */
    private fun observeWidgetSignals() {
        lifecycleScope.launch {
            var last = 0L
            WidgetSignals.changes.collect {
                val now = SystemClock.elapsedRealtime()
                if (now - last >= 60_000L) {
                    last = now
                    WidgetRefresher.requestUserDataChanged(applicationContext)
                }
            }
        }
    }

    /** 主题 / 跟随内容的种子色变了，桌面组件重新取色。 */
    private fun observeThemeChanges() {
        lifecycleScope.launch {
            Prefs.themePrefsFlow
                .drop(1)
                .distinctUntilChanged()
                .debounce(500)
                .collect { WidgetRefresher.updateWidgetsSoon(applicationContext) }
        }
    }

    private data class StartupPrefs(
        val theme: ThemePrefs = ThemePrefs(),
        val showFps: Boolean = false,
        val hapticFeedbackEnabled: Boolean = true,
        val layoutMode: LayoutMode = LayoutMode.Auto,
    )

    private companion object {
        const val TAG = "BvMainActivity"

        /** 每个进程只主动申请一次：用户拒绝后反复弹窗只会招致「永久拒绝」。 */
        var localNetworkPermissionRequested = false
    }
}
