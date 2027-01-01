package com.github.mytv.bv.ui.feature.player

import android.app.Activity
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.os.SystemClock
import android.util.Rational
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.mytv.bv.player.ui.R as PlayerUiR
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlin.math.roundToInt

private val logger = KotlinLogging.logger("PictureInPicture")

/** 画中画小窗里「播放 / 暂停」按钮的广播动作（与 AndroidManifest 中的 receiver 对应）。 */
private const val ACTION_TOGGLE_PLAYBACK = ".action.PIP_TOGGLE_PLAYBACK"

/** 系统允许的画中画窗口比例范围（1/2.39 ~ 2.39）。 */
private const val MIN_ASPECT_RATIO = 0.42f
private const val MAX_ASPECT_RATIO = 2.39f

/** 「马上要进小窗」的标记保留多久：小窗动画再慢也该在这个时间内到，超时按没进成处理。 */
private const val ENTER_REQUEST_VALIDITY_MS = 5_000L

/** App 自己发起跳转之后多久以内，把「要离开前台」算作这次跳转而不是用户回桌面。 */
private const val APP_LAUNCH_WINDOW_MS = 3_000L

/**
 * 画中画（Picture-in-Picture）状态与参数。
 *
 * Activity 侧由 MainActivity 转发：`onPictureInPictureModeChanged` 更新 [isInPictureInPictureMode]，
 * [onPictureInPictureRequested] / [onUserLeaveHint] 在系统没有自己进小窗时来问播放页要不要由 App 发起，
 * [noteAppActivityLaunch] 登记 App 自己发起的跳转（那不是回桌面，不能进小窗）。
 *
 * 播放页（BvPlayerHost，全屏播放页和详情页内嵌播放器都是它）用 [attach] 登记回调，
 * 在播放状态 / 视频尺寸变化时调用 [syncParams]，把画面比例、播放/暂停动作写进小窗，
 * 并打开 Android 12+ 的「按 Home 直接进入画中画」。更早的系统没有这个开关，见 [onUserLeaveHint]。
 *
 * 进小窗前系统会先给 Activity 发 `onPause`（Android 12+ 小窗动画走完才回调 onPictureInPictureModeChanged），
 * 播放页据此判断是暂停还是保持播放，见 BvPlayerHost 里的生命周期处理。
 */
object PictureInPicture {
    /** 当前是否显示在画中画窗口里（界面据此收起所有控制层）。 */
    var isInPictureInPictureMode by mutableStateOf(false)
        private set

    /** [enter] 把进入请求交给系统的时刻（uptimeMillis）；0 表示没有待处理的请求。 */
    private var enterRequestedAt = 0L

    /**
     * 马上要进画中画（[enter] 已经把请求交给系统，小窗还没来）：这之后的 `onPause` 不能暂停播放。
     * 小窗回调迟迟不来时自动失效，不会一直挂着。
     */
    internal val isEnterRequested: Boolean
        get() = enterRequestedAt != 0L && SystemClock.uptimeMillis() - enterRequestedAt < ENTER_REQUEST_VALIDITY_MS

    /**
     * 「按 Home 自动进小窗」是不是交给系统的（Android 12+ 的 `setAutoEnterEnabled`）。
     * 是的话 onPause 之后小窗才姗姗来迟，播放页要等一等；更早的系统要等系统来问，见 [onPictureInPictureRequested]。
     */
    internal val autoEnterBySystem: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    /** App 最近一次自己发起跳转的时刻（uptimeMillis）；-1 表示没有还没结束的跳转。 */
    private var appLaunchAt = -1L

    /** 发起跳转之后 Activity 暂停过没有：暂停过了，回到前台时这次跳转才算结束。 */
    private var pausedSinceAppLaunch = false

    private val appLaunchingActivity: Boolean
        get() = appLaunchAt >= 0 && SystemClock.uptimeMillis() - appLaunchAt < APP_LAUNCH_WINDOW_MS

    /** 当前把画中画用起来的播放页；后来的顶替先来的，先来的退出时不动它留下的登记。 */
    private var owner: Any? = null

    /** 用户要回桌面、系统没有自己进小窗时，问播放页要不要由 App 发起进入；返回是否发起了。 */
    private var onUserLeaving: ((Activity) -> Boolean)? = null

    /**
     * 当前播放页的「进入画中画」入口；没有播放页在用画中画时为 null。
     * 详情页右上角「更多」里的画中画一行靠它（内嵌播放器自己的面板开不到那一页）。
     */
    internal var enterAction by mutableStateOf<(() -> Unit)?>(null)
        private set

    /** 进入 / 退出画中画。用于「进小窗前先被 onPause 暂停」时恢复播放。 */
    internal var onModeChanged: ((Boolean) -> Unit)? = null
        private set

    /** 画中画小窗里的播放 / 暂停按钮被点击。 */
    internal var onTogglePlayback: (() -> Unit)? = null
        private set

    fun isSupported(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    /**
     * 播放页登记回调；同一时间只认最新登记的播放页。
     *
     * @param onUserLeaving 用户要回桌面、系统没有自己进小窗时，要不要由 App 发起进入。
     *   回调里自己调 [enter]，返回系统是否收下了请求
     */
    internal fun attach(
        owner: Any,
        enter: () -> Unit,
        onUserLeaving: (Activity) -> Boolean,
        onModeChanged: (Boolean) -> Unit,
        onTogglePlayback: () -> Unit,
    ) {
        this.owner = owner
        enterAction = enter
        this.onUserLeaving = onUserLeaving
        this.onModeChanged = onModeChanged
        this.onTogglePlayback = onTogglePlayback
    }

    /** 播放页离开组合：撤掉登记并关掉自动进入。已经被别的播放页顶替时不动人家的小窗参数。 */
    internal fun detach(owner: Any, activity: Activity?) {
        if (this.owner !== owner) return
        this.owner = null
        enterAction = null
        onUserLeaving = null
        onModeChanged = null
        onTogglePlayback = null
        activity?.let { clear(it) }
    }

    /** 立即进入画中画；返回系统是否收下了请求。 */
    fun enter(activity: Activity, width: Int, height: Int, isPlaying: Boolean): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        // 系统收下请求后紧跟着的 onPause 就是为了进小窗，先记下来再发请求
        enterRequestedAt = SystemClock.uptimeMillis()
        val entered = runCatching {
            activity.enterPictureInPictureMode(buildParams(activity, width, height, isPlaying, autoEnter = false))
        }.onFailure { logger.warn(it) { "Enter picture-in-picture failed" } }.getOrDefault(false)
        if (!entered) enterRequestedAt = 0L
        return entered
    }

    /**
     * MainActivity 在 `onPictureInPictureRequested` 里调用，返回给系统。
     *
     * Android 11 起系统在 Activity 要被别的界面盖住之前来问（Android 11 里是隐藏接口，12 起公开）：
     * 用户按 Home / 手势回桌面，也包括 App 自己打开的界面（分享面板、外部链接、权限弹窗）。
     * Android 12+ 开着「自动进入画中画」且正在播时，回桌面系统会自己进小窗、不来问；来问的是它没接管的情况
     * （比如起播等待 / 缓冲中按了 Home）。这里由播放页决定要不要自己发起。
     */
    fun onPictureInPictureRequested(activity: Activity): Boolean = requestEnter(activity, "system request")

    /**
     * MainActivity 在 `onUserLeaveHint` 里调用。Android 10 及以下没有上一条的询问：用户离开时
     * 只能由 App 在这里自己发起；Android 11 及以上系统问过之后紧跟着还会走到这里（兜底，通常已经是待进入状态）。
     */
    fun onUserLeaveHint(activity: Activity): Boolean {
        if (autoEnterBySystem) return false
        return requestEnter(activity, "user leave")
    }

    /**
     * MainActivity 自己调用 startActivity / startIntentSender 之前登记：接下来的「要离开前台」
     * 是这次跳转造成的，不是用户回桌面，不能进小窗（否则小窗会盖在分享面板上）。
     */
    fun noteAppActivityLaunch() {
        appLaunchAt = SystemClock.uptimeMillis()
        pausedSinceAppLaunch = false
    }

    /** MainActivity 在 onPause 里调用：用来判断一次跳转是不是已经走完。 */
    fun onActivityPaused() {
        if (appLaunchAt >= 0) pausedSinceAppLaunch = true
    }

    private fun requestEnter(activity: Activity, reason: String): Boolean {
        // 系统问过之后紧跟着还会走 onUserLeaveHint：已经在进了就不重复发起
        //（再发一次会被系统拒绝，还会把「马上要进小窗」的标记冲掉）
        if (isEnterRequested) return true
        // App 自己正把别的界面拉到前面来：不是回桌面
        if (appLaunchingActivity) {
            logger.info { "Picture-in-picture on $reason: decline (app is launching another activity)" }
            return false
        }
        val entered = onUserLeaving?.invoke(activity) == true
        logger.info { "Picture-in-picture on $reason: ${if (entered) "enter" else "decline"}" }
        return entered
    }

    /**
     * 更新小窗参数：[autoEnter] 为 true 时 Android 12+ 按 Home 会直接进入画中画；
     * 离开播放页或暂停后必须传 false，避免在其它页面按 Home 也弹小窗。
     * 只有当前登记的播放页（[owner]）说了算。
     */
    internal fun syncParams(
        owner: Any,
        activity: Activity,
        width: Int,
        height: Int,
        isPlaying: Boolean,
        autoEnter: Boolean,
    ) {
        if (this.owner !== owner) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        runCatching {
            activity.setPictureInPictureParams(buildParams(activity, width, height, isPlaying, autoEnter))
        }.onFailure { logger.warn(it) { "Update picture-in-picture params failed" } }
    }

    /** 离开播放页：关掉自动进入，并撤掉小窗动作。 */
    fun clear(activity: Activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        runCatching {
            activity.setPictureInPictureParams(
                PictureInPictureParams.Builder()
                    .setAspectRatio(aspectRatio(0, 0))
                    .build()
            )
        }.onFailure { logger.warn(it) { "Clear picture-in-picture params failed" } }
    }

    /** MainActivity 在 onPictureInPictureModeChanged 里调用。 */
    fun dispatchModeChanged(isInPictureInPictureMode: Boolean) {
        logger.info { "Picture-in-picture mode changed: $isInPictureInPictureMode" }
        this.isInPictureInPictureMode = isInPictureInPictureMode
        enterRequestedAt = 0L
        onModeChanged?.invoke(isInPictureInPictureMode)
    }

    /**
     * 以 Activity 的实际状态为准同步小窗状态：Activity 在小窗里被重建时系统不会再回调
     * onPictureInPictureModeChanged，关闭小窗时也不保证回调 false；回到前台则说明没有进小窗，
     * 暂停过一次的跳转也已经回来了（onStart 里发起的跳转还没轮到暂停，要留着标记）。
     */
    fun syncMode(activity: Activity) {
        isInPictureInPictureMode =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity.isInPictureInPictureMode
        enterRequestedAt = 0L
        if (pausedSinceAppLaunch) {
            appLaunchAt = -1L
            pausedSinceAppLaunch = false
        }
    }

    private fun buildParams(
        context: Context,
        width: Int,
        height: Int,
        isPlaying: Boolean,
        autoEnter: Boolean,
    ): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(aspectRatio(width, height))
        togglePlaybackAction(context, isPlaying)?.let { builder.setActions(listOf(it)) }
        if (autoEnterBySystem) {
            builder.setAutoEnterEnabled(autoEnter)
        }
        return builder.build()
    }

    private fun aspectRatio(width: Int, height: Int): Rational {
        val ratio = if (width > 0 && height > 0) {
            (width.toFloat() / height).coerceIn(MIN_ASPECT_RATIO, MAX_ASPECT_RATIO)
        } else {
            16f / 9f
        }
        return Rational((ratio * 1000).roundToInt(), 1000)
    }

    private fun togglePlaybackAction(context: Context, isPlaying: Boolean): RemoteAction? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, PictureInPictureActionReceiver::class.java)
                .setAction(context.packageName + ACTION_TOGGLE_PLAYBACK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = context.getString(
            if (isPlaying) PlayerUiR.string.player_ui_cd_pause else PlayerUiR.string.player_ui_cd_play
        )
        val icon = Icon.createWithResource(
            context,
            if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
        )
        return RemoteAction(icon, title, title, pendingIntent)
    }
}

/** 画中画小窗里的播放 / 暂停按钮：转发给播放页注册的回调。 */
class PictureInPictureActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == context.packageName + ACTION_TOGGLE_PLAYBACK) {
            PictureInPicture.onTogglePlayback?.invoke()
        }
    }
}
