@file:OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class,
    ExperimentalComposeUiApi::class,
)

package com.github.mytv.bv.player.ui.touch

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.SuspendingPointerInputModifierNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.player.entity.PlayerGestureSettings
import kotlin.math.absoluteValue

internal enum class PlayerDrag { Seek, Brightness, Volume, Fullscreen }

/** 双击落在哪：左右各四分之一宽，其余算中间。 */
internal enum class TapZone { Left, Center, Right }

/**
 * 手势层和控制层之间的约定。[TouchController] 每次重组更新这些字段，手势节点触发时读最新值，
 * 所以不会因为回调变化重建手势检测。
 */
internal class PlayerGestureHandler {
    var fullScreen: Boolean = false
    var settings: PlayerGestureSettings = PlayerGestureSettings()
    var zoomState: VideoZoomState? = null
    var onTap: (Offset) -> Unit = {}
    var onDoubleTap: (TapZone) -> Unit = {}
    var onLongPress: () -> Unit = {}
    var onLongPressEnd: () -> Unit = {}

    /** 划过的距离占画面宽 / 高的比例，向右和向上为正；[cancelling] 表示已经拖到顶部取消区 */
    var onDrag: (kind: PlayerDrag, fraction: Float, cancelling: Boolean) -> Unit = { _, _, _ -> }
    var onDragEnd: (kind: PlayerDrag, fraction: Float, cancelled: Boolean) -> Unit = { _, _, _ -> }
}

/**
 * 播放器手势：单击、双击（区分左右两侧）、长按（松手结束）、横滑进退、左右两侧竖滑调亮度和音量、
 * 中间竖滑进出全屏、双指缩放。哪些打开由 [PlayerGestureSettings] 决定。
 */
internal fun Modifier.playerGestures(handler: PlayerGestureHandler): Modifier =
    this then PlayerGesturesElement(handler)

private data class PlayerGesturesElement(
    val handler: PlayerGestureHandler,
) : ModifierNodeElement<PlayerGesturesNode>() {
    override fun create() = PlayerGesturesNode(handler)

    override fun update(node: PlayerGesturesNode) {
        node.handler = handler
    }
}

private class PlayerGesturesNode(
    var handler: PlayerGestureHandler,
) : DelegatingNode(), LayoutAwareModifierNode {

    private var componentWidth = 0
    private var componentHeight = 0
    private var longPressing = false

    private var dragAllowed = false
    private var isPanning = false
    private var dragStart = Offset.Zero
    private var dragMove = Offset.Zero
    private var dragDecided = false
    private var dragKind: PlayerDrag? = null

    private val tapNode = delegate(
        SuspendingPointerInputModifierNode {
            detectTapGestures(
                onTap = { if (!longPressing) handler.onTap(it) },
                onLongPress = {
                    longPressing = true
                    handler.onLongPress()
                },
                onDoubleTap = { if (!longPressing) handler.onDoubleTap(zoneOf(it.x)) },
                onPress = {
                    tryAwaitRelease()
                    if (longPressing) handler.onLongPressEnd()
                    longPressing = false
                },
            )
        }
    )

    private val dragNode = delegate(
        SuspendingPointerInputModifierNode {
            detectDragGestures(
                onDragStart = { start ->
                    resetDrag()
                    if (handler.zoomState?.isZoomed == true) {
                        isPanning = true
                        return@detectDragGestures
                    }
                    // 长按加速期间手指移动不算横滑
                    if (longPressing) return@detectDragGestures
                    dragStart = start
                    dragAllowed = !handler.fullScreen || inSafetyArea(start)
                },
                onDragEnd = { finishDrag(cancelled = false) },
                onDragCancel = { finishDrag(cancelled = true) },
            ) { change, dragAmount ->
                if (isPanning) {
                    handler.zoomState?.onPan(dragAmount)
                    change.consume()
                    return@detectDragGestures
                }
                if (!dragAllowed) return@detectDragGestures
                dragMove += dragAmount
                if (!dragDecided) {
                    when {
                        dragMove.x.absoluteValue > DirectionSlop -> {
                            dragDecided = true
                            dragKind = PlayerDrag.Seek.takeIf { handler.settings.seek }
                        }

                        dragMove.y.absoluteValue > DirectionSlop -> {
                            dragDecided = true
                            dragKind = verticalKind(dragStart.x)
                        }
                    }
                }
                dragKind?.let { kind ->
                    val cancelling = kind == PlayerDrag.Seek && inCancelArea(CancelTravel.toPx())
                    handler.onDrag(kind, dragFraction(kind), cancelling)
                }
            }
        }
    )

    private val pinchNode = delegate(
        SuspendingPointerInputModifierNode {
            detectPinchGestures(
                zoomState = { handler.zoomState },
                onStart = { state ->
                    state.viewportSize = IntSize(componentWidth, componentHeight)
                    state.gestureCenter = Offset(componentWidth / 2f, componentHeight / 2f)
                },
                onGesture = { state, centroid, pan, zoom -> state.onZoom(centroid, pan, zoom) },
                onEnd = { state -> state.onGestureEnd() },
            )
        }
    )

    override fun onRemeasured(size: IntSize) {
        componentWidth = size.width
        componentHeight = size.height
    }

    private fun zoneOf(x: Float): TapZone = when {
        x < componentWidth * 0.25f -> TapZone.Left
        x > componentWidth * 0.75f -> TapZone.Right
        else -> TapZone.Center
    }

    private fun inSafetyArea(position: Offset): Boolean =
        position.x in componentWidth * 0.05f..componentWidth * 0.95f &&
            position.y in componentHeight * 0.1f..componentHeight * 0.9f

    private fun verticalKind(startX: Float): PlayerDrag? {
        val settings = handler.settings
        val third = componentWidth / 3f
        if (settings.centerSwipeFullscreen && startX > third && startX < third * 2) {
            return PlayerDrag.Fullscreen
        }
        val onLeft = startX < componentWidth * 0.5f
        return if (onLeft != settings.swapSides) {
            PlayerDrag.Brightness.takeIf { settings.brightness }
        } else {
            PlayerDrag.Volume.takeIf { settings.volume }
        }
    }

    /** 从下面拖到顶部才算取消，在顶部附近起手的横滑不受影响 */
    private fun inCancelArea(minTravel: Float): Boolean {
        val y = dragStart.y + dragMove.y
        return handler.fullScreen && y < componentHeight * 0.18f && dragStart.y - y > minTravel
    }

    private fun dragFraction(kind: PlayerDrag): Float = if (kind == PlayerDrag.Seek) {
        dragMove.x / componentWidth.coerceAtLeast(1)
    } else {
        -dragMove.y / componentHeight.coerceAtLeast(1)
    }

    private fun PointerInputScope.finishDrag(cancelled: Boolean) {
        dragKind?.let { kind ->
            val inCancel = kind == PlayerDrag.Seek && inCancelArea(CancelTravel.toPx())
            handler.onDragEnd(kind, dragFraction(kind), cancelled || inCancel)
        }
        resetDrag()
    }

    private fun resetDrag() {
        isPanning = false
        dragAllowed = false
        dragDecided = false
        dragKind = null
        dragMove = Offset.Zero
    }
}

private const val DirectionSlop = 20f
private val CancelTravel = 24.dp

/**
 * 双指捏合 + 平移。只有第二根手指落下后才消费事件，
 * 从而取消单击/长按/单指拖动，不影响其它手势。
 */
private suspend fun PointerInputScope.detectPinchGestures(
    zoomState: () -> VideoZoomState?,
    onStart: (VideoZoomState) -> Unit,
    onGesture: (VideoZoomState, centroid: Offset, pan: Offset, zoom: Float) -> Unit,
    onEnd: (VideoZoomState) -> Unit,
) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        val state = zoomState() ?: return@awaitEachGesture
        var zooming = false
        var pastSlop = false
        var pendingPan = Offset.Zero
        var pendingZoom = 1f
        do {
            val event = awaitPointerEvent()
            if (event.changes.size >= 2) {
                // 先计算再消费：calculate* 只统计未消费的指针，消费后再算会恒等于无手势
                val zoomChange = event.calculateZoom()
                val panChange = event.calculatePan()
                val centroid = event.calculateCentroid(useCurrent = true)
                // 第二指落下立即消费，取消 tap / 长按 / seek / 亮度 / 音量
                event.changes.forEach { it.consume() }
                pendingPan += panChange
                pendingZoom *= zoomChange
                if (!pastSlop) {
                    pastSlop = (1f - pendingZoom).absoluteValue > ZoomSlop ||
                        pendingPan.getDistance() > viewConfiguration.touchSlop
                }
                if (pastSlop) {
                    val isFirst = !zooming
                    if (isFirst) {
                        zooming = true
                        onStart(state)
                    }
                    onGesture(
                        state,
                        centroid,
                        if (isFirst) pendingPan else panChange,
                        if (isFirst) pendingZoom else zoomChange,
                    )
                    pendingPan = Offset.Zero
                    pendingZoom = 1f
                }
            }
        } while (event.changes.any { it.pressed })
        if (zooming) onEnd(state)
    }
}

private const val ZoomSlop = 0.02f
