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
import com.github.mytv.bv.player.entity.PlayMode
import com.github.mytv.bv.player.entity.PlaybackBufferProfile
import com.github.mytv.bv.player.entity.PlayerLongPressAction
import com.github.mytv.bv.player.entity.Resolution
import com.github.mytv.bv.player.entity.VideoCodec
import com.github.mytv.bv.player.entity.VideoRenderMode
import com.github.mytv.bv.ui.PreferenceWrites
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.util.Prefs
import kotlin.math.abs
import kotlin.math.roundToInt

/** 默认倍速可选值（旧电视播放器菜单：0.25–3.0，每档 0.25）。 */
private val QualityOptions = Resolution.entries.reversed()

private val PlaySpeeds =
    listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.25f, 2.5f, 2.75f, 3f)

/** 长按确认键加速播放的可选倍速（与旧电视播放器倍速范围一致）。 */
private val LongPressSpeeds = listOf(1.25f, 1.5f, 1.75f, 2f, 2.25f, 2.5f, 2.75f, 3f)

private fun formatSpeed(speed: Float): String =
    if (speed % 1f == 0f) speed.toInt().toString() else speed.toString()

/**
 * 「播放」：默认画质 / 视频编码 / 音质 / 播放器音量 / 倍速 / 播放模式 / 播放器内核 / 渲染方式 /
 * 音频软解 / 跳过静音 / 长按确认键行为与加速倍速。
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
            speed = Prefs.defaultPlaySpeed,
            playMode = Prefs.defaultPlayMode,
            playerType = Prefs.playerType,
            renderMode = Prefs.videoRenderMode,
            audioBalance = Prefs.playerAudioBalanceLevel,
            bufferProfile = Prefs.playerBufferProfile,
            ffmpegAudio = Prefs.enableFfmpegAudioRenderer,
            skipSilence = Prefs.playerSkipSilence,
            surfaceRecreateCompat = Prefs.surfaceRecreateCompat,
            skipPgcIntroOutro = Prefs.skipPgcIntroOutro,
            skipSponsorSegments = Prefs.skipSponsorSegments,
            showPlayerLogs = Prefs.showPlayerLogs,
            showDebugInfo = Prefs.showDebugInfo,
            showWatchingCount = Prefs.showWatchingCount,
            showProgressBar = Prefs.playerProgressBarEnabled,
            autoPictureInPicture = storedAutoPip && !backgroundAudio,
            backgroundAudio = backgroundAudio,
            detailAutoFullscreen = Prefs.detailAutoFullscreen,
            longPressAction = Prefs.playerLongPressAction,
            longPressSpeed = Prefs.playerLongPressSpeed,
        )
    } ?: return
    var quality by remember { mutableStateOf(initial.quality) }
    var codec by remember { mutableStateOf(initial.codec) }
    var audio by remember { mutableStateOf(initial.audio) }
    var volume by remember { mutableFloatStateOf(initial.volume) }
    var speed by remember { mutableFloatStateOf(initial.speed) }
    var playMode by remember { mutableStateOf(initial.playMode) }
    var playerType by remember { mutableStateOf(initial.playerType) }
    var renderMode by remember { mutableStateOf(initial.renderMode) }
    var audioBalance by remember { mutableStateOf(initial.audioBalance) }
    var bufferProfile by remember { mutableStateOf(initial.bufferProfile) }
    var ffmpegAudio by remember { mutableStateOf(initial.ffmpegAudio) }
    var skipSilence by remember { mutableStateOf(initial.skipSilence) }
    var surfaceRecreateCompat by remember { mutableStateOf(initial.surfaceRecreateCompat) }
    var skipPgcIntroOutro by remember { mutableStateOf(initial.skipPgcIntroOutro) }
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
    var longPressSpeed by remember { mutableFloatStateOf(initial.longPressSpeed) }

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
            isSelected = { it == audioBalance },
            optionLabel = { it.getDisplayName(context) },
            onSelect = {
                audioBalance = it
                PreferenceWrites.enqueue { Prefs.playerAudioBalanceLevel = it }
            },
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
        SettingChoiceGroup(
            label = stringResource(R.string.settings_play_speed),
            options = PlaySpeeds,
            isSelected = { abs(it - speed) < 0.01f },
            optionLabel = { stringResource(R.string.settings_play_speed_value, formatSpeed(it)) },
            onSelect = {
                speed = it
                PreferenceWrites.enqueue { Prefs.defaultPlaySpeed = it }
            },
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
            checked = skipSilence,
            onCheckedChange = {
                skipSilence = it
                PreferenceWrites.enqueue { Prefs.playerSkipSilence = it }
            },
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
        SettingSwitchRow(
            title = stringResource(R.string.settings_play_skip_pgc_intro_outro),
            subtitle = stringResource(R.string.settings_play_skip_pgc_intro_outro_desc),
            checked = skipPgcIntroOutro,
            onCheckedChange = {
                skipPgcIntroOutro = it
                PreferenceWrites.enqueue { Prefs.skipPgcIntroOutro = it }
            },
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
        if (longPressAction == PlayerLongPressAction.SpeedUp) {
            SettingChoiceGroup(
                label = stringResource(R.string.settings_play_long_press_speed),
                options = LongPressSpeeds,
                isSelected = { abs(it - longPressSpeed) < 0.01f },
                optionLabel = { stringResource(R.string.settings_play_speed_value, formatSpeed(it)) },
                onSelect = {
                    longPressSpeed = it
                    PreferenceWrites.enqueue { Prefs.playerLongPressSpeed = it }
                },
            )
        }
    }
}

private data class PlayPreferences(
    val quality: Resolution,
    val codec: VideoCodec,
    val audio: Audio,
    val volume: Float,
    val speed: Float,
    val playMode: PlayMode,
    val playerType: PlayerType,
    val audioBalance: AudioBalanceLevel,
    val bufferProfile: PlaybackBufferProfile,
    val ffmpegAudio: Boolean,
    val skipSilence: Boolean,
    val surfaceRecreateCompat: Boolean,
    val skipPgcIntroOutro: Boolean,
    val skipSponsorSegments: Boolean,
    val showPlayerLogs: Boolean,
    val showDebugInfo: Boolean,
    val showWatchingCount: Boolean,
    val showProgressBar: Boolean,
    val autoPictureInPicture: Boolean,
    val backgroundAudio: Boolean,
    val detailAutoFullscreen: Boolean,
    val longPressAction: PlayerLongPressAction,
    val longPressSpeed: Float,
    val renderMode: VideoRenderMode,
)
