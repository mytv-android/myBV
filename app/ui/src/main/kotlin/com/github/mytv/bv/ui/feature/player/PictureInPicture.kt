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

/**
 * 画中画（Picture-in-Picture）状态与参数。
 *
 * Activity 侧由 MainActivity 在 `onPictureInPictureModeChanged` 里更新 [isInPictureInPictureMode]；
 * 播放页在播放状态 / 视频尺寸变化时调用 [syncParams]，把画面比例、播放/暂停动作写进小窗，
 * 并在 Android 12+ 打开「按 Home 直接进入画中画」。
 *
 * 系统在进入画中画前会先给 Activity 发 `onPause`，播放页据此判断是暂停还是保持播放，
 * 见 BvPlayerHost 里的生命周期处理。
 */
object PictureInPicture {
    /** 当前是否显示在画中画窗口里（界面据此收起所有控制层）。 */
    var isInPictureInPictureMode by mutableStateOf(false)
        private set

    /** 播放页注册：进入 / 退出画中画。用于「进小窗前先被 onPause 暂停」时恢复播放。 */
    internal var onModeChanged: ((Boolean) -> Unit)? = null

    /** 画中画小窗里的播放 / 暂停按钮被点击。 */
    internal var onTogglePlayback: (() -> Unit)? = null

    fun isSupported(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    /** 立即进入画中画（用户点了「画中画」按钮）。 */
    fun enter(activity: Activity, width: Int, height: Int, isPlaying: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        runCatching {
            activity.enterPictureInPictureMode(buildParams(activity, width, height, isPlaying, autoEnter = false))
        }.onFailure { logger.warn(it) { "Enter picture-in-picture failed" } }
    }

    /**
     * 更新小窗参数：[autoEnter] 为 true 时 Android 12+ 按 Home 会直接进入画中画；
     * 离开播放页或暂停后必须传 false，避免在其它页面按 Home 也弹小窗。
     */
    fun syncParams(activity: Activity, width: Int, height: Int, isPlaying: Boolean, autoEnter: Boolean) {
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
        this.isInPictureInPictureMode = isInPictureInPictureMode
        onModeChanged?.invoke(isInPictureInPictureMode)
    }

    /** Activity 重建 / 重新启动时清掉上次可能残留的小窗状态（关闭小窗时系统不保证回调 false）。 */
    fun resetMode() {
        isInPictureInPictureMode = false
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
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
