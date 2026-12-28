package com.github.mytv.bv.player.ui.touch

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioManager
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlin.math.roundToInt

/** 竖滑这么多个画面高度，亮度或音量从最低到最高 */
private const val LevelTravel = 0.7f
private const val DefaultScreenBrightness = 128

/** 视频和直播共用的屏幕亮度、系统媒体音量调节状态。 */
@Stable
class PlayerLevelGestureState internal constructor(private val context: Context) {
    var isMovingBrightness by mutableStateOf(false)
        private set
    private var movedBrightness by mutableStateOf(false)
    private var moveStartBrightness by mutableFloatStateOf(0f)
    var brightnessProgress by mutableFloatStateOf(0f)
        private set

    var isMovingVolume by mutableStateOf(false)
        private set
    private var moveStartVolume by mutableIntStateOf(0)
    var volumeProgress by mutableFloatStateOf(0f)
        private set

    fun moveBrightness(fraction: Float) {
        context.findActivity()?.window?.let { window ->
            val attr = window.attributes
            if (!isMovingBrightness) {
                // Settings.System.SCREEN_BRIGHTNESS [0, 255]，attr.screenBrightness [0, 1]
                moveStartBrightness = if (movedBrightness) {
                    attr.screenBrightness
                } else {
                    Settings.System.getInt(
                        context.contentResolver,
                        Settings.System.SCREEN_BRIGHTNESS,
                        DefaultScreenBrightness,
                    ) / 255f
                }
                isMovingBrightness = true
                movedBrightness = true
            }
            val brightness = (moveStartBrightness + fraction / LevelTravel).coerceIn(0f, 1f)
            attr.screenBrightness = brightness
            window.attributes = attr
            brightnessProgress = brightness
        }
    }

    fun endBrightness() {
        isMovingBrightness = false
    }

    fun moveVolume(fraction: Float) {
        context.getSystemService(AudioManager::class.java)?.let { audioManager ->
            val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            if (!isMovingVolume) {
                moveStartVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                isMovingVolume = true
            }
            val volume = (moveStartVolume + fraction / LevelTravel * maxVolume).roundToInt().coerceIn(0, maxVolume)
            volumeProgress = volume / maxVolume.toFloat()
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0)
        }
    }

    fun endVolume() {
        isMovingVolume = false
    }
}

@Composable
fun rememberPlayerLevelGestureState(): PlayerLevelGestureState {
    val context = LocalContext.current
    return remember(context) { PlayerLevelGestureState(context) }
}

@Composable
fun PlayerLevelGestureTips(state: PlayerLevelGestureState, modifier: Modifier = Modifier) {
    BrightnessTip(show = state.isMovingBrightness, progress = state.brightnessProgress, modifier = modifier)
    VolumeTip(show = state.isMovingVolume, progress = state.volumeProgress, modifier = modifier)
}

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}
