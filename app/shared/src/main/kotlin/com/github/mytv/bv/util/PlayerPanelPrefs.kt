package com.github.mytv.bv.util

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.github.mytv.bv.BVApp
import com.github.mytv.bv.player.entity.AudioChannelMode
import com.github.mytv.bv.player.entity.PlaybackSpeed
import com.github.mytv.bv.player.entity.PlayerAudioEffects
import com.github.mytv.bv.player.entity.PlayerDanmakuStyle
import com.github.mytv.bv.player.entity.PlayerGestureSettings
import com.github.mytv.bv.player.entity.PlayerPanelSettings
import com.github.mytv.bv.player.entity.PlayerSubtitleStyle
import com.github.mytv.bv.player.entity.SleepTimerAction
import de.schnettler.datastore.manager.PreferenceRequest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 打开视频时字幕怎么选 */
enum class SubtitlePolicy {
    Off,

    /** 有人工字幕就用，没有再用 AI */
    PreferManual,

    /** 只用人工字幕 */
    NoAi,

    /** 人工字幕照常用，AI 字幕只在静音时用 */
    AiWhenMuted,
}

/**
 * 播放面板里的一组偏好，在线播放、离线播放和设置页共用。
 * 默认倍速、长按倍速、音量均衡、跳过静音沿用 [Prefs] 里原有的项，其余存成一段 JSON。
 */
object PlayerPanelPrefs {
    private val panelKey = stringPreferencesKey("player_panel_settings")
    private val subtitlePolicyKey = intPreferencesKey("player_subtitle_policy")
    private val subtitleLanguageKey = stringPreferencesKey("player_subtitle_language")
    private val subtitleFolderKey = stringPreferencesKey("player_subtitle_folder")
    private val sleepWaitKey = booleanPreferencesKey("player_sleep_wait_end")
    private val sleepActionKey = intPreferencesKey("player_sleep_action")

    private val dsm get() = BVApp.dataStoreManager
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    /** 会同步读偏好，进页面时读一次就好 */
    var panel: PlayerPanelSettings
        get() {
            val text = runBlocking { dsm.getPreferenceFlow(PreferenceRequest(panelKey, "")).first() }
            val saved = runCatching { json.decodeFromString<SavedPanel>(text) }.getOrElse { SavedPanel() }
            return saved.toSettings()
        }
        set(value) {
            val before = panel
            if (value == before) return
            if (value.defaultSpeed != before.defaultSpeed) Prefs.defaultPlaySpeed = value.defaultSpeed
            if (value.longPressSpeed != before.longPressSpeed) Prefs.playerLongPressSpeed = value.longPressSpeed
            if (value.audio.balance != before.audio.balance) Prefs.playerAudioBalanceLevel = value.audio.balance
            if (value.audio.skipSilence != before.audio.skipSilence) Prefs.playerSkipSilence = value.audio.skipSilence
            runBlocking { dsm.editPreference(panelKey, json.encodeToString(SavedPanel.of(value))) }
        }

    var subtitlePolicy: SubtitlePolicy
        get() = runBlocking {
            val index = dsm.getPreferenceFlow(PreferenceRequest(subtitlePolicyKey, 0)).first()
            SubtitlePolicy.entries.getOrElse(index) { SubtitlePolicy.Off }
        }
        set(value) = runBlocking { dsm.editPreference(subtitlePolicyKey, value.ordinal) }

    /** 上次选的字幕语言，不带 `ai-` 前缀；空字符串表示还没选过 */
    var subtitleLanguage: String
        get() = runBlocking { dsm.getPreferenceFlow(PreferenceRequest(subtitleLanguageKey, "")).first() }
        set(value) = runBlocking { dsm.editPreference(subtitleLanguageKey, value) }

    /** 电视上次打开本地字幕的目录 */
    var subtitleFolder: String
        get() = runBlocking { dsm.getPreferenceFlow(PreferenceRequest(subtitleFolderKey, "")).first() }
        set(value) = runBlocking { dsm.editPreference(subtitleFolderKey, value) }

    var sleepWaitForEnd: Boolean
        get() = runBlocking { dsm.getPreferenceFlow(PreferenceRequest(sleepWaitKey, false)).first() }
        set(value) = runBlocking { dsm.editPreference(sleepWaitKey, value) }

    var sleepAction: SleepTimerAction
        get() = runBlocking {
            val index = dsm.getPreferenceFlow(PreferenceRequest(sleepActionKey, 0)).first()
            SleepTimerAction.entries.getOrElse(index) { SleepTimerAction.Pause }
        }
        set(value) = runBlocking { dsm.editPreference(sleepActionKey, value.ordinal) }

    @Serializable
    private data class SavedPanel(
        val speedPresets: List<Float> = PlaybackSpeed.DefaultPresets,
        val speedSessionOnly: Boolean = true,
        val gestures: SavedGestures = SavedGestures(),
        val gainPercent: Int = 100,
        val channelMode: AudioChannelMode = AudioChannelMode.Stereo,
        val danmaku: SavedDanmaku = SavedDanmaku(),
        val subtitle: SavedSubtitle = SavedSubtitle(),
    ) {
        fun toSettings() = PlayerPanelSettings(
            speedPresets = speedPresets
                .filter { it in PlaybackSpeed.MIN..PlaybackSpeed.MAX }
                .ifEmpty { PlaybackSpeed.DefaultPresets },
            defaultSpeed = Prefs.defaultPlaySpeed,
            speedSessionOnly = speedSessionOnly,
            longPressSpeed = Prefs.playerLongPressSpeed,
            gestures = gestures.toSettings(),
            audio = PlayerAudioEffects(
                balance = Prefs.playerAudioBalanceLevel,
                gainPercent = gainPercent.coerceIn(100, PlayerAudioEffects.MAX_GAIN),
                channelMode = channelMode,
                skipSilence = Prefs.playerSkipSilence,
            ),
            danmaku = danmaku.toStyle(),
            subtitle = subtitle.toStyle(),
        )

        companion object {
            fun of(value: PlayerPanelSettings) = SavedPanel(
                speedPresets = value.speedPresets,
                speedSessionOnly = value.speedSessionOnly,
                gestures = SavedGestures.of(value.gestures),
                gainPercent = value.audio.gainPercent,
                channelMode = value.audio.channelMode,
                danmaku = SavedDanmaku.of(value.danmaku),
                subtitle = SavedSubtitle.of(value.subtitle),
            )
        }
    }

    @Serializable
    private data class SavedGestures(
        val brightness: Boolean = true,
        val volume: Boolean = true,
        val swapSides: Boolean = false,
        val seek: Boolean = true,
        val seekSpanSeconds: Int = 90,
        val seekByDuration: Boolean = false,
        val reverseSeek: Boolean = false,
        val doubleTapSeek: Boolean = false,
        val doubleTapSeconds: Int = 10,
        val centerSwipeFullscreen: Boolean = false,
        val pinchZoom: Boolean = true,
        val longPressFollowSpeed: Boolean = false,
    ) {
        fun toSettings() = PlayerGestureSettings(
            brightness = brightness,
            volume = volume,
            swapSides = swapSides,
            seek = seek,
            seekSpanSeconds = seekSpanSeconds.coerceIn(10, 600),
            seekByDuration = seekByDuration,
            reverseSeek = reverseSeek,
            doubleTapSeek = doubleTapSeek,
            doubleTapSeconds = doubleTapSeconds.coerceIn(1, 180),
            centerSwipeFullscreen = centerSwipeFullscreen,
            pinchZoom = pinchZoom,
            longPressFollowSpeed = longPressFollowSpeed,
        )

        companion object {
            fun of(value: PlayerGestureSettings) = SavedGestures(
                brightness = value.brightness,
                volume = value.volume,
                swapSides = value.swapSides,
                seek = value.seek,
                seekSpanSeconds = value.seekSpanSeconds,
                seekByDuration = value.seekByDuration,
                reverseSeek = value.reverseSeek,
                doubleTapSeek = value.doubleTapSeek,
                doubleTapSeconds = value.doubleTapSeconds,
                centerSwipeFullscreen = value.centerSwipeFullscreen,
                pinchZoom = value.pinchZoom,
                longPressFollowSpeed = value.longPressFollowSpeed,
            )
        }
    }

    @Serializable
    private data class SavedDanmaku(
        val bold: Boolean = true,
        val strokeWidth: Int = 3,
        val lineHeight: Float = 1f,
        val mergeDuplicates: Boolean = false,
        val showAdvanced: Boolean = true,
    ) {
        fun toStyle() = PlayerDanmakuStyle(bold, strokeWidth, lineHeight, mergeDuplicates, showAdvanced)

        companion object {
            fun of(value: PlayerDanmakuStyle) = SavedDanmaku(
                bold = value.bold,
                strokeWidth = value.strokeWidth,
                lineHeight = value.lineHeight,
                mergeDuplicates = value.mergeDuplicates,
                showAdvanced = value.showAdvanced,
            )
        }
    }

    @Serializable
    private data class SavedSubtitle(
        val weight: Int = 6,
        val stroke: Float = 0f,
        val color: Int = -1,
        val atTop: Boolean = false,
        val horizontalMargin: Int = 24,
        val useFileStyle: Boolean = true,
    ) {
        fun toStyle() = PlayerSubtitleStyle(weight, stroke, color, atTop, horizontalMargin, useFileStyle)

        companion object {
            fun of(value: PlayerSubtitleStyle) = SavedSubtitle(
                weight = value.weight,
                stroke = value.stroke,
                color = value.color,
                atTop = value.atTop,
                horizontalMargin = value.horizontalMargin,
                useFileStyle = value.useFileStyle,
            )
        }
    }
}
