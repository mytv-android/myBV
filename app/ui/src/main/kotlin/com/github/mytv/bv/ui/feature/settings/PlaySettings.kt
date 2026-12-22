package com.github.mytv.bv.ui.feature.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.entity.PlayerType
import com.github.mytv.bv.network.SponsorBlockConfig
import com.github.mytv.bv.player.entity.Audio
import com.github.mytv.bv.player.entity.AudioBalanceLevel
import com.github.mytv.bv.player.entity.AudioChannelMode
import com.github.mytv.bv.player.entity.PgcClipSkipMode
import com.github.mytv.bv.player.entity.PlayMode
import com.github.mytv.bv.player.entity.PlaybackBufferProfile
import com.github.mytv.bv.player.entity.PlaybackSpeed
import com.github.mytv.bv.player.entity.PlayerAudioEffects
import com.github.mytv.bv.player.entity.PlayerGestureSettings
import com.github.mytv.bv.player.entity.PlayerLongPressAction
import com.github.mytv.bv.player.entity.PlayerPanelSettings
import com.github.mytv.bv.player.entity.Resolution
import com.github.mytv.bv.player.entity.SleepTimerAction
import com.github.mytv.bv.player.entity.VideoCodec
import com.github.mytv.bv.player.entity.VideoRenderMode
import com.github.mytv.bv.player.ui.label
import com.github.mytv.bv.player.ui.R as PlayerUiR
import com.github.mytv.bv.ui.PreferenceWrites
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.util.PgcPrefs
import com.github.mytv.bv.util.PlayerPanelPrefs
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.util.SubtitlePolicy
import kotlin.math.abs
import kotlin.math.roundToInt

private val QualityOptions = Resolution.entries.reversed()

/** 长按倍速的几个快捷值，其余用滑块调 */
private val LongPressSpeeds = listOf(1.5f, 2f, 2.5f, 3f)

private val SeekSpans = listOf(30, 60, 90, 120, 180, 300)
private val DoubleTapSeconds = listOf(5, 10, 15, 30, 60)

private fun formatSpeed(speed: Float): String =
    if (speed % 1f == 0f) speed.toInt().toString() else speed.toString()

/**
 * 「播放」：默认画质 / 视频编码 / 音质 / 播放器音量 / 倍速 / 播放模式 / 播放器内核 / 渲染方式 /
 * 音频软解 / 跳过静音 / 长按确认键行为与加速倍速 / 手势 / 声音效果 / 字幕策略 / 睡眠定时的默认值。
 * 播放面板里的那组偏好（[PlayerPanelPrefs]）整组读写，和播放器里改的是同一份。
 * 照搬旧电视 ResolutionSetting、VideoCodecSetting、AudioSetting、PlayerTypeSetting、OtherSetting（FFmpeg）
 * 与旧手机 PlayContent，单选列表改为 BvChip。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlaySettings(container: SettingsContainer) {
    val context = LocalContext.current
    // 自动进入画中画只管触屏端；电视端仍从控制栏手动进入
    val isTv = LocalDeviceProfile.current.isTv
    val initial = rememberPreferenceSnapshot {
        val backgroundAudio = Prefs.backgroundAudio
        val storedAutoPip = Prefs.autoPictureInPicture
        // 画中画与后台听互斥：旧版本可能同时开启，以后台听为准并落盘修正
        if (backgroundAudio && storedAutoPip) {
            Prefs.autoPictureInPicture = false
        }
        PlayPreferences(
            quality = Prefs.defaultQuality,
            codec = Prefs.defaultVideoCodec,
            audio = Prefs.defaultAudio,
            volume = Prefs.playerVolume,
            playMode = Prefs.defaultPlayMode,
            playerType = Prefs.playerType,
            renderMode = Prefs.videoRenderMode,
            bufferProfile = Prefs.playerBufferProfile,
            ffmpegAudio = Prefs.enableFfmpegAudioRenderer,
            surfaceRecreateCompat = Prefs.surfaceRecreateCompat,
            pgcClipSkip = PgcPrefs.clipSkip,
            skipSponsorSegments = Prefs.skipSponsorSegments,
            showPlayerLogs = Prefs.showPlayerLogs,
            showDebugInfo = Prefs.showDebugInfo,
            showWatchingCount = Prefs.showWatchingCount,
            showProgressBar = Prefs.playerProgressBarEnabled,
            autoPictureInPicture = storedAutoPip && !backgroundAudio,
            backgroundAudio = backgroundAudio,
            detailAutoFullscreen = Prefs.detailAutoFullscreen,
            longPressAction = Prefs.playerLongPressAction,
            panel = PlayerPanelPrefs.panel,
            subtitlePolicy = PlayerPanelPrefs.subtitlePolicy,
            sleepWaitForEnd = PlayerPanelPrefs.sleepWaitForEnd,
            sleepAction = PlayerPanelPrefs.sleepAction,
        )
    } ?: return
    var quality by remember { mutableStateOf(initial.quality) }
    var codec by remember { mutableStateOf(initial.codec) }
    var audio by remember { mutableStateOf(initial.audio) }
    var volume by remember { mutableFloatStateOf(initial.volume) }
    var playMode by remember { mutableStateOf(initial.playMode) }
    var playerType by remember { mutableStateOf(initial.playerType) }
    var renderMode by remember { mutableStateOf(initial.renderMode) }
    var bufferProfile by remember { mutableStateOf(initial.bufferProfile) }
    var ffmpegAudio by remember { mutableStateOf(initial.ffmpegAudio) }
    var surfaceRecreateCompat by remember { mutableStateOf(initial.surfaceRecreateCompat) }
    var pgcClipSkip by remember { mutableStateOf(initial.pgcClipSkip) }
    var skipSponsorSegments by remember { mutableStateOf(initial.skipSponsorSegments) }
    var showPlayerLogs by remember { mutableStateOf(initial.showPlayerLogs) }
    var showDebugInfo by remember { mutableStateOf(initial.showDebugInfo) }
    var showWatchingCount by remember { mutableStateOf(initial.showWatchingCount) }
    var showProgressBar by remember { mutableStateOf(initial.showProgressBar) }
    var autoPictureInPicture by remember { mutableStateOf(initial.autoPictureInPicture) }
    var backgroundAudio by remember { mutableStateOf(initial.backgroundAudio) }
    var detailAutoFullscreen by remember { mutableStateOf(initial.detailAutoFullscreen) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    var longPressAction by remember { mutableStateOf(initial.longPressAction) }
    var panel by remember { mutableStateOf(initial.panel) }
    var subtitlePolicy by remember { mutableStateOf(initial.subtitlePolicy) }
    var sleepWaitForEnd by remember { mutableStateOf(initial.sleepWaitForEnd) }
    var sleepAction by remember { mutableStateOf(initial.sleepAction) }
    val updatePanel: (PlayerPanelSettings) -> Unit = { settings ->
        panel = settings
        PreferenceWrites.enqueueLatest("player-panel") { PlayerPanelPrefs.panel = settings }
    }

    container {
        SettingChoiceGroup(
            label = stringResource(R.string.settings_play_quality),
            options = QualityOptions,
            isSelected = { it == quality },
            optionLabel = { it.getDisplayName(context) },
            onSelect = {
                quality = it
                PreferenceWrites.enqueue { Prefs.defaultQuality = it }
            },
        )
        SettingChoiceGroup(
            label = stringResource(R.string.settings_play_codec),
            // 播放器菜单里能选到的编码都可以设为默认，包括杜比视界（DVH1 / HVC1）
            options = VideoCodec.entries,
            isSelected = { it == codec },
            optionLabel = { it.getDisplayName(context) },
            onSelect = {
                codec = it
                PreferenceWrites.enqueue { Prefs.defaultVideoCodec = it }
            },
        )
        SettingChoiceGroup(
            label = stringResource(R.string.settings_play_audio),
            options = Audio.entries,
            isSelected = { it == audio },
            optionLabel = { it.getDisplayName(context) },
            onSelect = {
                audio = it
                PreferenceWrites.enqueue { Prefs.defaultAudio = it }
            },
        )
        SettingChoiceGroup(
            label = stringResource(R.string.settings_play_audio_balance),
            options = AudioBalanceLevel.entries,
            isSelected = { it == panel.audio.balance },
            optionLabel = { it.getDisplayName(context) },
            onSelect = { updatePanel(panel.copy(audio = panel.audio.copy(balance = it))) },
        )
        SettingGroup(
            stringResource(PlayerUiR.string.player_ui_audio_gain),
            stringResource(R.string.settings_percent, panel.audio.gainPercent),
        ) {
            SettingSlider(
                value = panel.audio.gainPercent.toFloat(),
                onValueChange = {
                    val gain = (it / PlayerAudioEffects.GAIN_STEP).roundToInt() * PlayerAudioEffects.GAIN_STEP
                    updatePanel(panel.copy(audio = panel.audio.copy(gainPercent = gain)))
                },
                valueRange = 100f..PlayerAudioEffects.MAX_GAIN.toFloat(),
                steps = (PlayerAudioEffects.MAX_GAIN - 100) / PlayerAudioEffects.GAIN_STEP - 1,
            )
            SettingNote(stringResource(R.string.settings_play_gain_desc))
        }
        SettingChoiceGroup(
            label = stringResource(PlayerUiR.string.player_ui_section_channel),
            options = AudioChannelMode.entries,
            isSelected = { it == panel.audio.channelMode },
            optionLabel = { it.label(context) },
            onSelect = { updatePanel(panel.copy(audio = panel.audio.copy(channelMode = it))) },
            description = stringResource(R.string.settings_play_channel_desc),
        )
        SettingChoiceGroup(
            label = stringResource(R.string.settings_play_buffer_profile),
            options = PlaybackBufferProfile.entries,
            isSelected = { it == bufferProfile },
            optionLabel = { it.getDisplayName(context) },
            onSelect = {
                bufferProfile = it
                PreferenceWrites.enqueue { Prefs.playerBufferProfile = it }
            },
            description = stringResource(R.string.settings_play_buffer_profile_desc),
        )
        // 播放器自身的音量：与系统音量（侧键 / 遥控音量键）互不影响，播放菜单里也能随时调
        PrefSliderGroup(
            label = stringResource(R.string.settings_play_volume),
            valueText = stringResource(R.string.settings_percent, (volume * 100).roundToInt()),
            value = volume,
            onValueChange = { volume = it },
            save = { Prefs.playerVolume = it },
            valueRange = 0f..1f,
            steps = 19,
            description = stringResource(R.string.settings_play_volume_desc),
        )
        SpeedGroup(
            label = stringResource(R.string.settings_play_speed),
            speed = panel.defaultSpeed,
            shortcuts = panel.speedPresets,
            onChange = { updatePanel(panel.copy(defaultSpeed = it)) },
            description = stringResource(R.string.settings_play_speed_desc),
        )
        SettingSwitchRow(
            title = stringResource(R.string.settings_play_speed_session),
            subtitle = stringResource(R.string.settings_play_speed_session_desc),
            checked = panel.speedSessionOnly,
            onCheckedChange = { updatePanel(panel.copy(speedSessionOnly = it)) },
        )
        SettingChoiceGroup(
            label = stringResource(R.string.settings_play_mode),
            options = PlayMode.entries,
            isSelected = { it == playMode },
            optionLabel = { it.getDisplayName(context) },
            onSelect = {
                playMode = it
                PreferenceWrites.enqueue { Prefs.defaultPlayMode = it }
            },
        )
        SettingChoiceGroup(
            label = stringResource(R.string.settings_play_player_type),
            options = PlayerType.entries,
            isSelected = { it == playerType },
            optionLabel = { it.name },
            onSelect = {
                playerType = it
                PreferenceWrites.enqueue { Prefs.playerType = it }
            },
        )
        // 渲染方式：默认 SurfaceView。另两种把解码帧交给 App 的 SurfaceTexture 采样，
        // 用来绕开部分电视盒子 SurfaceView 下把有限范围 YUV 按全范围合成导致的发白；
        // 代价（多一次 GPU 拷贝、不做 HDR 色调映射）写在说明文案里。
        SettingGroup(stringResource(R.string.settings_play_render_mode)) {
            FlowRow(
                Modifier
                    .fillMaxWidth()
                    .focusRestorer()
                    .focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                VideoRenderMode.entries.forEach { option ->
                    BvChip(
                        text = option.getDisplayName(context),
                        selected = option == renderMode,
                        onClick = {
                            renderMode = option
                            PreferenceWrites.enqueue { Prefs.videoRenderMode = option }
                        },
                    )
                }
            }
            Text(
                text = stringResource(R.string.settings_play_render_mode_desc),
                style = BvType.Meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        SettingSwitchRow(
            title = stringResource(R.string.settings_play_ffmpeg),
            subtitle = stringResource(R.string.settings_play_ffmpeg_desc),
            checked = ffmpegAudio,
            onCheckedChange = {
                ffmpegAudio = it
                PreferenceWrites.enqueue { Prefs.enableFfmpegAudioRenderer = it }
            },
        )
        SettingSwitchRow(
            title = stringResource(R.string.settings_play_skip_silence),
            subtitle = stringResource(R.string.settings_play_skip_silence_desc),
            checked = panel.audio.skipSilence,
            onCheckedChange = { updatePanel(panel.copy(audio = panel.audio.copy(skipSilence = it))) },
        )
        SettingSwitchRow(
            title = stringResource(R.string.settings_play_surface_recreate_compat),
            subtitle = if (surfaceRecreateCompat) {
                stringResource(R.string.settings_play_surface_recreate_compat_on)
            } else {
                stringResource(R.string.settings_play_surface_recreate_compat_off)
            },
            checked = surfaceRecreateCompat,
            onCheckedChange = {
                surfaceRecreateCompat = it
                PreferenceWrites.enqueue { Prefs.surfaceRecreateCompat = it }
            },
        )
        SettingChoiceGroup(
            label = stringResource(R.string.settings_play_skip_pgc_intro_outro),
            options = PgcClipSkipMode.entries,
            isSelected = { it == pgcClipSkip },
            optionLabel = {
                stringResource(
                    when (it) {
                        PgcClipSkipMode.Once -> R.string.pgc2_clip_once
                        PgcClipSkipMode.Always -> R.string.pgc2_clip_always
                        PgcClipSkipMode.Manual -> R.string.pgc2_clip_manual
                        PgcClipSkipMode.Notice -> R.string.pgc2_clip_notice
                        PgcClipSkipMode.Off -> R.string.pgc2_clip_off
                    }
                )
            },
            onSelect = {
                pgcClipSkip = it
                PreferenceWrites.enqueue { PgcPrefs.clipSkip = it }
            },
            description = stringResource(R.string.settings_play_skip_pgc_intro_outro_desc),
        )
        SettingSwitchRow(
            title = stringResource(R.string.settings_play_skip_sponsor_segments),
            subtitle = if (SponsorBlockConfig.AVAILABLE) {
                stringResource(R.string.settings_play_skip_sponsor_segments_desc)
            } else {
                stringResource(R.string.settings_play_skip_sponsor_segments_unavailable)
            },
            checked = SponsorBlockConfig.AVAILABLE && skipSponsorSegments,
            onCheckedChange = {
                skipSponsorSegments = it
                PreferenceWrites.enqueue { Prefs.skipSponsorSegments = it }
            },
            enabled = SponsorBlockConfig.AVAILABLE,
        )
        SettingSwitchRow(
            title = stringResource(R.string.settings_play_show_player_logs),
            subtitle = stringResource(R.string.settings_play_show_player_logs_desc),
            checked = showPlayerLogs,
            onCheckedChange = {
                showPlayerLogs = it
                PreferenceWrites.enqueue { Prefs.showPlayerLogs = it }
            },
        )
        SettingSwitchRow(
            title = stringResource(R.string.settings_play_show_debug_info),
            subtitle = stringResource(R.string.settings_play_show_debug_info_desc),
            checked = showDebugInfo,
            onCheckedChange = {
                showDebugInfo = it
                PreferenceWrites.enqueue { Prefs.showDebugInfo = it }
            },
        )
        SettingSwitchRow(
            title = stringResource(R.string.settings_play_show_watching_count),
            subtitle = stringResource(R.string.settings_play_show_watching_count_desc),
            checked = showWatchingCount,
            onCheckedChange = {
                showWatchingCount = it
                PreferenceWrites.enqueue { Prefs.showWatchingCount = it }
            },
        )
        SettingSwitchRow(
            title = stringResource(R.string.settings_play_show_progress_bar),
            subtitle = stringResource(R.string.settings_play_show_progress_bar_desc),
            checked = showProgressBar,
            onCheckedChange = {
                showProgressBar = it
                PreferenceWrites.enqueue { Prefs.playerProgressBarEnabled = it }
            },
        )
        if (!isTv) {
            SettingSwitchRow(
                title = stringResource(R.string.settings_play_detail_auto_fullscreen),
                subtitle = stringResource(R.string.settings_play_detail_auto_fullscreen_desc),
                checked = detailAutoFullscreen,
                onCheckedChange = {
                    detailAutoFullscreen = it
                    PreferenceWrites.enqueue { Prefs.detailAutoFullscreen = it }
                },
            )
            SettingSwitchRow(
                title = stringResource(R.string.settings_play_auto_picture_in_picture),
                subtitle = stringResource(R.string.settings_play_auto_picture_in_picture_desc),
                checked = autoPictureInPicture,
                onCheckedChange = { enabled ->
                    autoPictureInPicture = enabled
                    PreferenceWrites.enqueue { Prefs.autoPictureInPicture = enabled }
                    // 与「后台听」互斥：开启画中画时关闭后台听
                    if (enabled && backgroundAudio) {
                        backgroundAudio = false
                        PreferenceWrites.enqueue { Prefs.backgroundAudio = false }
                    }
                },
            )
            SettingSwitchRow(
                title = stringResource(R.string.settings_play_background_audio),
                subtitle = stringResource(R.string.settings_play_background_audio_desc),
                checked = backgroundAudio,
                onCheckedChange = { enabled ->
                    backgroundAudio = enabled
                    PreferenceWrites.enqueue { Prefs.backgroundAudio = enabled }
                    // 与画中画互斥：开启后台听时关闭自动进入画中画
                    if (enabled && autoPictureInPicture) {
                        autoPictureInPicture = false
                        PreferenceWrites.enqueue { Prefs.autoPictureInPicture = false }
                    }
                    if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.POST_NOTIFICATIONS,
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                },
            )
        }
        SettingChoiceGroup(
            label = stringResource(R.string.settings_play_long_press_action),
            options = PlayerLongPressAction.entries,
            isSelected = { it == longPressAction },
            optionLabel = { it.getDisplayName(context) },
            onSelect = {
                longPressAction = it
                PreferenceWrites.enqueue { Prefs.playerLongPressAction = it }
            },
        )
        // 触屏长按画面总是加速；电视要看长按确认键选的是什么
        if (!isTv || longPressAction == PlayerLongPressAction.SpeedUp) {
            SpeedGroup(
                label = stringResource(R.string.settings_play_long_press_speed),
                speed = panel.longPressSpeed,
                shortcuts = LongPressSpeeds,
                onChange = { updatePanel(panel.copy(longPressSpeed = it)) },
                description = stringResource(R.string.settings_play_long_press_speed_desc),
            )
        }
        if (!isTv) GestureSettings(panel.gestures) { updatePanel(panel.copy(gestures = it)) }
        SettingChoiceGroup(
            label = stringResource(R.string.settings_play_subtitle_policy),
            options = SubtitlePolicy.entries,
            isSelected = { it == subtitlePolicy },
            optionLabel = {
                stringResource(
                    when (it) {
                        SubtitlePolicy.Off -> R.string.settings_play_subtitle_off
                        SubtitlePolicy.PreferManual -> R.string.settings_play_subtitle_manual
                        SubtitlePolicy.NoAi -> R.string.settings_play_subtitle_no_ai
                        SubtitlePolicy.AiWhenMuted -> R.string.settings_play_subtitle_muted
                    }
                )
            },
            onSelect = {
                subtitlePolicy = it
                PreferenceWrites.enqueue { PlayerPanelPrefs.subtitlePolicy = it }
            },
        )
        SettingSwitchRow(
            title = stringResource(PlayerUiR.string.player_ui_danmaku_advanced),
            subtitle = stringResource(PlayerUiR.string.player_ui_danmaku_advanced_note),
            checked = panel.danmaku.showAdvanced,
            onCheckedChange = { updatePanel(panel.copy(danmaku = panel.danmaku.copy(showAdvanced = it))) },
        )
        SettingChoiceGroup(
            label = stringResource(PlayerUiR.string.player_ui_section_sleep_timer),
            options = SleepTimerAction.entries,
            isSelected = { it == sleepAction },
            optionLabel = { it.label(context) },
            onSelect = {
                sleepAction = it
                PreferenceWrites.enqueue { PlayerPanelPrefs.sleepAction = it }
            },
        )
        SettingSwitchRow(
            title = stringResource(PlayerUiR.string.player_ui_sleep_wait_end),
            subtitle = stringResource(R.string.settings_play_sleep_wait_desc),
            checked = sleepWaitForEnd,
            onCheckedChange = {
                sleepWaitForEnd = it
                PreferenceWrites.enqueue { PlayerPanelPrefs.sleepWaitForEnd = it }
            },
        )
    }
}

@Composable
private fun SettingNote(text: String) {
    Text(text, style = BvType.Meta, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** 倍速：常用值直接点，其余用滑块按 0.05 微调。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpeedGroup(
    label: String,
    speed: Float,
    shortcuts: List<Float>,
    onChange: (Float) -> Unit,
    description: String,
) {
    SettingGroup(label, stringResource(R.string.settings_play_speed_value, formatSpeed(speed))) {
        FlowRow(
            Modifier
                .fillMaxWidth()
                .focusRestorer()
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            shortcuts.forEach { option ->
                BvChip(
                    text = stringResource(R.string.settings_play_speed_value, formatSpeed(option)),
                    selected = abs(option - speed) < 0.01f,
                    onClick = { onChange(option) },
                )
            }
        }
        SettingSlider(
            value = speed,
            onValueChange = { onChange(PlaybackSpeed.snap(it)) },
            valueRange = PlaybackSpeed.MIN..PlaybackSpeed.MAX,
            steps = ((PlaybackSpeed.MAX - PlaybackSpeed.MIN) / PlaybackSpeed.STEP).roundToInt() - 1,
        )
        SettingNote(description)
    }
}

/** 触屏手势的默认值，名字和播放器「更多」里的一样。 */
@Composable
private fun GestureSettings(gestures: PlayerGestureSettings, onChange: (PlayerGestureSettings) -> Unit) {
    SettingSwitchRow(
        title = stringResource(PlayerUiR.string.player_ui_gesture_long_press_follow),
        subtitle = stringResource(R.string.settings_play_long_press_follow_desc),
        checked = gestures.longPressFollowSpeed,
        onCheckedChange = { onChange(gestures.copy(longPressFollowSpeed = it)) },
    )
    SettingLabel(stringResource(R.string.settings_play_gestures))
    SettingSwitchRow(
        title = stringResource(PlayerUiR.string.player_ui_gesture_double_tap),
        subtitle = if (gestures.doubleTapSeek) {
            stringResource(PlayerUiR.string.player_ui_gesture_double_tap_note, gestures.doubleTapSeconds)
        } else {
            stringResource(R.string.settings_play_gesture_double_tap_off)
        },
        checked = gestures.doubleTapSeek,
        onCheckedChange = { onChange(gestures.copy(doubleTapSeek = it)) },
    )
    if (gestures.doubleTapSeek) {
        SettingChoiceGroup(
            label = stringResource(PlayerUiR.string.player_ui_gesture_double_tap_step),
            options = (DoubleTapSeconds + gestures.doubleTapSeconds).distinct().sorted(),
            isSelected = { it == gestures.doubleTapSeconds },
            optionLabel = { stringResource(R.string.settings_play_gesture_seconds, it) },
            onSelect = { onChange(gestures.copy(doubleTapSeconds = it)) },
        )
    }
    SettingSwitchRow(
        title = stringResource(PlayerUiR.string.player_ui_gesture_seek),
        subtitle = null,
        checked = gestures.seek,
        onCheckedChange = { onChange(gestures.copy(seek = it)) },
    )
    if (gestures.seek) {
        SettingSwitchRow(
            title = stringResource(PlayerUiR.string.player_ui_gesture_seek_by_duration),
            subtitle = stringResource(PlayerUiR.string.player_ui_gesture_seek_by_duration_note),
            checked = gestures.seekByDuration,
            onCheckedChange = { onChange(gestures.copy(seekByDuration = it)) },
        )
        if (!gestures.seekByDuration) {
            SettingChoiceGroup(
                label = stringResource(PlayerUiR.string.player_ui_gesture_seek_span),
                options = (SeekSpans + gestures.seekSpanSeconds).distinct().sorted(),
                isSelected = { it == gestures.seekSpanSeconds },
                optionLabel = { stringResource(R.string.settings_play_gesture_seconds, it) },
                onSelect = { onChange(gestures.copy(seekSpanSeconds = it)) },
            )
        }
        SettingSwitchRow(
            title = stringResource(PlayerUiR.string.player_ui_gesture_seek_reverse),
            subtitle = null,
            checked = gestures.reverseSeek,
            onCheckedChange = { onChange(gestures.copy(reverseSeek = it)) },
        )
    }
    SettingSwitchRow(
        title = stringResource(R.string.settings_play_gesture_brightness),
        subtitle = null,
        checked = gestures.brightness,
        onCheckedChange = { onChange(gestures.copy(brightness = it)) },
    )
    SettingSwitchRow(
        title = stringResource(R.string.settings_play_gesture_volume),
        subtitle = null,
        checked = gestures.volume,
        onCheckedChange = { onChange(gestures.copy(volume = it)) },
    )
    SettingSwitchRow(
        title = stringResource(PlayerUiR.string.player_ui_gesture_swap_sides),
        subtitle = stringResource(R.string.settings_play_gesture_swap_desc),
        checked = gestures.swapSides,
        onCheckedChange = { onChange(gestures.copy(swapSides = it)) },
    )
    SettingSwitchRow(
        title = stringResource(PlayerUiR.string.player_ui_gesture_center_swipe),
        subtitle = null,
        checked = gestures.centerSwipeFullscreen,
        onCheckedChange = { onChange(gestures.copy(centerSwipeFullscreen = it)) },
    )
    SettingSwitchRow(
        title = stringResource(PlayerUiR.string.player_ui_gesture_pinch),
        subtitle = null,
        checked = gestures.pinchZoom,
        onCheckedChange = { onChange(gestures.copy(pinchZoom = it)) },
    )
}

private data class PlayPreferences(
    val quality: Resolution,
    val codec: VideoCodec,
    val audio: Audio,
    val volume: Float,
    val playMode: PlayMode,
    val playerType: PlayerType,
    val bufferProfile: PlaybackBufferProfile,
    val ffmpegAudio: Boolean,
    val surfaceRecreateCompat: Boolean,
    val pgcClipSkip: PgcClipSkipMode,
    val skipSponsorSegments: Boolean,
    val showPlayerLogs: Boolean,
    val showDebugInfo: Boolean,
    val showWatchingCount: Boolean,
    val showProgressBar: Boolean,
    val autoPictureInPicture: Boolean,
    val backgroundAudio: Boolean,
    val detailAutoFullscreen: Boolean,
    val longPressAction: PlayerLongPressAction,
    val panel: PlayerPanelSettings,
    val subtitlePolicy: SubtitlePolicy,
    val sleepWaitForEnd: Boolean,
    val sleepAction: SleepTimerAction,
    val renderMode: VideoRenderMode,
)
