package com.github.mytv.bv.ui.feature.live

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.player.ui.touch.PlayerDrag
import com.github.mytv.bv.player.ui.touch.PlayerGestureHandler
import com.github.mytv.bv.player.ui.touch.PlayerLevelGestureTips
import com.github.mytv.bv.player.ui.touch.playerGestures
import com.github.mytv.bv.player.ui.touch.rememberPlayerLevelGestureState
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.CinemaScrim
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.util.LiveSuperChatMode
import com.github.mytv.bv.util.PlayerPanelPrefs
import com.github.mytv.bv.util.Prefs
import kotlinx.coroutines.delay

/** 控制层显示后自动隐藏的时间 */
private const val AUTO_HIDE_MS = 4_000L

/** 触屏的画面区：视频、弹幕、点一下出来的控制层。内嵌和全屏用同一个，来回搬不中断播放。 */
@Composable
internal fun LiveStage(
    ui: LiveRoomUi,
    playback: LivePlayback,
    fullscreen: LiveFullscreen,
    isFullscreen: Boolean,
    onRetry: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val vm = ui.vm
    var controls by remember { mutableStateOf(true) }
    var touched by remember { mutableIntStateOf(0) }
    val haptics by rememberUpdatedState(LocalHapticFeedback.current)
    val showWatched = remember { Prefs.showWatchingCount }
    val levelGestures = rememberPlayerLevelGestureState()
    val gestureSettings = remember {
        PlayerPanelPrefs.panel.gestures.copy(
            seek = false,
            doubleTapSeek = false,
            centerSwipeFullscreen = false,
        )
    }
    val gestures = remember { PlayerGestureHandler() }
    SideEffect {
        gestures.fullScreen = isFullscreen
        gestures.settings = gestureSettings
        gestures.onTap = {
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            controls = !controls
        }
        gestures.onDoubleTap = {
            if (vm.living) {
                haptics.performHapticFeedback(
                    if (playback.playing) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn
                )
                touched++
                // 继续时重新取地址，直接看最新的画面
                if (playback.playing) playback.pause() else vm.refreshStream()
            }
        }
        gestures.onDrag = { kind, fraction, _ ->
            when (kind) {
                PlayerDrag.Brightness -> levelGestures.moveBrightness(fraction)
                PlayerDrag.Volume -> levelGestures.moveVolume(fraction)
                PlayerDrag.Seek, PlayerDrag.Fullscreen -> Unit
            }
        }
        gestures.onDragEnd = { kind, _, _ ->
            haptics.performHapticFeedback(HapticFeedbackType.GestureEnd)
            when (kind) {
                PlayerDrag.Brightness -> levelGestures.endBrightness()
                PlayerDrag.Volume -> levelGestures.endVolume()
                PlayerDrag.Seek, PlayerDrag.Fullscreen -> Unit
            }
        }
    }
    LaunchedEffect(controls, touched, isFullscreen, ui.sheets.isEmpty()) {
        if (controls && ui.sheets.isEmpty()) {
            delay(AUTO_HIDE_MS)
            controls = false
        }
    }
    Box(modifier) {
        LiveVideo(ui, playback, Modifier.fillMaxSize())
        Box(
            Modifier
                .fillMaxSize()
                .playerGestures(gestures)
        )
        PlayerLevelGestureTips(levelGestures)
        if (isFullscreen && ui.superChatMode != LiveSuperChatMode.Hidden) {
            LivePinnedSuperChat(
                ui,
                Modifier
                    .align(Alignment.BottomStart)
                    .windowInsetsPadding(WindowInsets.displayCutout)
                    .padding(start = 16.dp, bottom = if (controls) 72.dp else 16.dp)
                    .widthIn(max = 320.dp),
            )
        }
        AnimatedVisibility(
            visible = controls,
            enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
            exit = fadeOut(MaterialTheme.motionScheme.defaultEffectsSpec()),
            modifier = Modifier.matchParentSize(),
        ) {
            Box(Modifier.fillMaxSize()) {
                CinemaScrim(Modifier.fillMaxSize())
                val inset = if (isFullscreen) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier
                Row(
                    inset
                        .align(Alignment.TopStart)
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StageButton(R.drawable.ic_arrow_back_24, stringResource(R.string.live_player_back)) {
                        if (isFullscreen) fullscreen.exit() else onExit()
                    }
                    if (isFullscreen) {
                        Column(Modifier.weight(1f)) {
                            StageText(vm.title, bold = true)
                            StageText(vm.anchorName)
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    if (vm.living) LiveWatchedPill(ui)
                }
                LiveStageBar(
                    ui = ui,
                    playback = playback,
                    isFullscreen = isFullscreen,
                    onTouch = { touched++ },
                    onToggleFullscreen = {
                        if (isFullscreen) fullscreen.exit() else fullscreen.enter(playback.aspect < 1f)
                    },
                    modifier = inset.align(Alignment.BottomStart),
                )
            }
        }
        // 设置里开了“显示观看人数”时，控制层收起后也留着
        if (!controls && showWatched && vm.living) {
            LiveWatchedPill(
                ui,
                Modifier
                    .align(Alignment.TopEnd)
                    .then(if (isFullscreen) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier)
                    .padding(horizontal = 8.dp, vertical = 14.dp),
            )
        }
        LiveStageTips(ui, playback, onRetry, onExit)
    }
}

@Composable
private fun LiveStageBar(
    ui: LiveRoomUi,
    playback: LivePlayback,
    isFullscreen: Boolean,
    onTouch: () -> Unit,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val vm = ui.vm
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (vm.living) {
            StageButton(
                if (playback.playing) R.drawable.ic_pause_24 else R.drawable.ic_play_arrow_24,
                stringResource(if (playback.playing) R.string.live_pause else R.string.live_play),
            ) {
                onTouch()
                // 重新取地址，继续时直接看最新的画面
                if (playback.playing) playback.pause() else vm.refreshStream()
            }
            StageButton(R.drawable.ic_refresh_24, stringResource(R.string.live_player_refresh)) {
                onTouch()
                vm.refreshStream()
            }
        }
        StageButton(
            if (ui.danmakuOn) R.drawable.ic_subtitles_24 else R.drawable.ic_subtitles_off_24,
            stringResource(if (ui.danmakuOn) R.string.live_player_danmaku_on else R.string.live_player_danmaku_off),
        ) {
            onTouch()
            ui.danmakuOn = !ui.danmakuOn
        }
        if (isFullscreen) {
            StageChip(stringResource(R.string.live_send_hint)) {
                ui.gate.withLogin { ui.open(LiveSheet.Compose) }
            }
            StageButton(R.drawable.ic_thumb_up_outlined_24, stringResource(R.string.live_like)) {
                onTouch()
                ui.like()
            }
        }
        Spacer(Modifier.weight(1f))
        if (vm.living) {
            StageChip(ui.qualityLabel ?: stringResource(R.string.live_quality_unknown)) { ui.open(LiveSheet.Settings) }
            StageChip(ui.lineLabel) { ui.open(LiveSheet.Settings) }
        }
        if (isFullscreen) {
            StageButton(R.drawable.ic_more_vert_24, stringResource(R.string.live_controls_more)) {
                ui.open(LiveSheet.Settings)
            }
        }
        StageButton(
            if (isFullscreen) R.drawable.ic_fullscreen_exit_24 else R.drawable.ic_fullscreen_24,
            stringResource(if (isFullscreen) R.string.live_exit_fullscreen else R.string.live_player_fullscreen),
            onClick = onToggleFullscreen,
        )
    }
}

@Composable
private fun StageButton(icon: Int, label: String, onClick: () -> Unit) {
    BvIconButton(
        icon = painterResource(icon),
        contentDescription = label,
        onClick = onClick,
        contentColor = Color.White,
    )
}

/** 画面上的文字按钮：半透明黑底，任何主题下都看得清 */
@Composable
internal fun StageChip(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    BvButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        height = 32.dp,
        horizontalPadding = 12.dp,
        textStyle = BvType.Label,
        containerColor = Color.Black.copy(alpha = .45f),
        contentColor = Color.White,
    )
}

@Composable
private fun StageText(text: String, bold: Boolean = false) {
    Text(
        text,
        style = if (bold) BvType.BodyBold else BvType.Label,
        color = Color.White.copy(alpha = if (bold) 1f else .75f),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** “1.8 万人看过”，前面一个红点表示正在播 */
@Composable
internal fun LiveWatchedPill(ui: LiveRoomUi, modifier: Modifier = Modifier) {
    val vm = ui.vm
    if (vm.watchedText.isBlank()) return
    Row(
        modifier
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = .45f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.error)
        )
        Text(vm.watchedText, style = BvType.Meta, color = Color.White, maxLines = 1)
    }
}

/** 画面中央：没加载出来、没开播、放不了、缓冲中 */
@Composable
internal fun BoxScope.LiveStageTips(
    ui: LiveRoomUi,
    playback: LivePlayback,
    onRetry: () -> Unit,
    onExit: () -> Unit,
    buttonModifier: Modifier = Modifier,
) {
    val vm = ui.vm
    val error = playback.error
    val loadError = vm.error
    val retry = stringResource(R.string.live_player_retry)
    val back = stringResource(R.string.live_player_back)
    when {
        loadError != null -> LiveTipCard(liveLoadError(loadError)) {
            BvButton(text = retry, onClick = onRetry, modifier = buttonModifier)
            BvButton(text = back, onClick = onExit, style = BvButtonStyle.Tonal)
        }

        vm.roomInfo != null && !vm.living -> LiveTipCard(stringResource(R.string.live_not_living)) {
            BvButton(text = back, onClick = onExit, modifier = buttonModifier)
        }

        vm.roomInfo != null && !vm.playing && !vm.loading -> LiveTipCard(stringResource(R.string.live_no_stream)) {
            BvButton(text = retry, onClick = { vm.refreshStream() }, modifier = buttonModifier)
        }

        error != null && !vm.loading -> LiveTipCard(livePlaybackError(error)) {
            BvButton(text = retry, onClick = { vm.refreshStream() }, modifier = buttonModifier)
            if ((vm.playInfo?.lines?.size ?: 0) > 1) {
                BvButton(
                    text = stringResource(R.string.live_error_next_line),
                    onClick = { ui.stepLine(1) },
                    style = BvButtonStyle.Tonal,
                )
            }
        }

        vm.loading || (playback.buffering && !playback.paused) ->
            LoadingIndicator(Modifier.align(Alignment.Center).size(72.dp))
    }
}

@Composable
private fun BoxScope.LiveTipCard(text: String, buttons: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .align(Alignment.Center)
            .padding(16.dp)
            .widthIn(max = 420.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text,
            style = BvType.Body,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { buttons() }
    }
}
