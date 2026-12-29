/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.statusbar.quickactions.popups.ui.compose

import com.android.systemui.statusbar.quickactions.dynamicisland.media.shared.model.MediaControlChipModel
import com.android.systemui.statusbar.quickactions.dynamicisland.media.ui.compose.RedesignedMediaPopup
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Region
import android.os.UserHandle
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.android.systemui.Dependency
import com.android.systemui.broadcast.BroadcastDispatcher
import com.android.systemui.res.R
import com.android.systemui.statusbar.quickactions.alarm.ui.compose.AlarmPopup
import com.android.systemui.statusbar.quickactions.charging.ui.compose.ChargingPopup
import com.android.systemui.statusbar.quickactions.flashlight.ui.compose.FlashlightPopup
import com.android.systemui.statusbar.quickactions.livescore.ui.compose.LiveScorePopup
import com.android.systemui.statusbar.quickactions.dynamicisland.media.ui.compose.LyricsCard
import com.android.systemui.statusbar.quickactions.screenrecord.ui.compose.ScreenRecordPopup
import com.android.systemui.statusbar.quickactions.popups.shared.model.PopupContentModel
import com.android.systemui.statusbar.quickactions.popups.shared.model.QuickActionChipModel
import com.android.systemui.statusbar.quickactions.stopwatch.ui.compose.StopwatchPopup
import com.android.systemui.statusbar.quickactions.popups.shared.DynamicIslandFeatureSettings.FLUID_MOTION
import com.android.systemui.statusbar.quickactions.timer.ui.compose.TimerPopup
import com.android.systemui.statusbar.quickactions.popups.shared.DynamicIslandFeatureSettings.POPUP_COLOR_MODE_BLUR
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The island bounds a popup is placed against while [held]. The island changes shape under an
 * open popup, so the first bounds it reports are kept. A rotation lets them go: the island still
 * reports where it was before the rotation until it is laid out again, so the first bounds that
 * differ from those are kept instead.
 */
@Composable
internal fun rememberHeldIslandBounds(bounds: Rect?, held: Boolean): Rect? {
    val rotation = LocalConfiguration.current.windowConfiguration.rotation
    val state = remember { IslandBoundsHold(rotation) }
    if (state.rotation != rotation) {
        state.rotation = rotation
        state.stale = bounds
        state.kept = null
    }
    if (state.stale != null && bounds != state.stale) state.stale = null
    if (!held) {
        state.kept = null
        state.stale = null
    } else if (state.kept == null && bounds != null && state.stale == null) {
        state.kept = bounds
    }
    val currentBounds by rememberUpdatedState(bounds)
    val currentHeld by rememberUpdatedState(held)
    LaunchedEffect(rotation) {
        // An island at the same place after the rotation, as after a half turn, reports no new
        // bounds; hold its bounds once the rotated window has been laid out.
        delay(IslandBoundsSettleMillis)
        if (state.stale != null) {
            state.stale = null
            if (currentHeld && state.kept == null) state.kept = currentBounds
        }
    }
    return state.kept ?: bounds
}

private const val IslandBoundsSettleMillis = 500L

private class IslandBoundsHold(var rotation: Int) {
    var kept: Rect? = null
    var stale: Rect? = null
}

/**
 * Displays a popup in the status bar area. When [chipBoundsInScreen] is provided, the popup opens
 * from the chip's own top edge, over the status bar and around the camera, and grows out of the
 * chip's on-screen position and aspect ratio with an independent-axis squish animation. Without
 * it the popup is drawn below the status bar.
 *
 * With a [sideEdge] camera the island is docked to the left or right edge, so the popup opens
 * beside the pill instead: next to it on the inner side and centered on the camera, growing out
 * of the pill from that edge.
 *
 * Swiping a single card sideways puts its activity away, as in [IslandCardStack].
 */
@Composable
fun StatusBarPopup(
    viewModel: QuickActionChipModel.PopupChip,
    isVisible: Boolean,
    chipBoundsInScreen: Rect? = null,
    /**
     * The x the island is moved onto, when it is centred on a top camera. The popup centres on it
     * ahead of the chip bounds, which can lag behind the island's own translation.
     */
    anchorCenterX: Float? = null,
    sideEdge: DynamicIslandCutoutEdge? = null,
    /** Open and close like a ColorOS card: out of the island, behind a growing reveal. */
    cos: Boolean = false,
    /** Every live activity as a stack of cards, when the island opened as one. */
    stackedChips: List<QuickActionChipModel.PopupChip>? = null,
    appHandleBounds: List<android.graphics.Rect> = emptyList(),
    onHidden: () -> Unit = {},
    onShellCovered: (Boolean) -> Unit = {},
    onCardUsed: (QuickActionChipModel.PopupChip) -> Unit = {},
) {
    val currentOnHidden by rememberUpdatedState(onHidden)
    var launchAfterClose by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun finishClose() {
        val launch = launchAfterClose
        launchAfterClose = null
        currentOnHidden()
        launch?.invoke()
    }
    val stacked = stackedChips != null
    val density = Density(LocalContext.current)
    val yOffsetPx =
        with(density) {
            LocalContext.current.resources
                .getDimensionPixelSize(R.dimen.status_bar_height)
                .plus(4.dp.roundToPx())
        }
    val sideGapPx = with(density) { 4.dp.roundToPx() }
    val sideMarginPx = with(density) { 4.dp.roundToPx() }
    val edgePaddingPx = with(density) { PopupEdgePadding.roundToPx() }
    val cardLayout = rememberIslandCardLayout()
    // Room in the window for a card to move aside in before it is cut off.
    val swipeRoom =
        if (sideEdge != null) {
            0.dp
        } else {
            val screen = LocalConfiguration.current.screenWidthDp.dp
            val center =
                with(density) { (anchorCenterX ?: chipBoundsInScreen?.center?.x)?.toDp() }
                    ?: (screen / 2)
            // As much on both sides, so the card stays under the island.
            (minOf(center, screen - center) - StackMaxWidth / 2 - cardLayout.sideMargin)
                .coerceIn(0.dp, SwipeRoomMax)
        }
    val topOffsetPx = with(density) { cardLayout.topOffset.roundToPx() }
    val cameraBottomPx =
        LocalView.current.rootWindowInsets?.displayCutout?.let { cutout ->
            cutout.boundingRectTop.takeUnless { it.isEmpty }?.bottom
        }
    // Only a popup under a top camera opens from the island's edge; side-docked ones sit beside it.
    val popupTopPx = if (sideEdge == null) chipBoundsInScreen?.top?.toInt() else null
    val fluidMotion = rememberFluidIslandMotion()
    val fluid = cos && fluidMotion
    // The resting card can sit below the camera. Include the capsule in the window so
    // the first and last frames of the spring have somewhere to draw.
    val restingY = popupTopPx?.let { top ->
        val y = top - edgePaddingPx
        val belowCamera = if (cardLayout.coverCutout) y else y.coerceAtLeast(cameraBottomPx ?: 0)
        (belowCamera + topOffsetPx).coerceAtLeast(-edgePaddingPx)
    }
    val headroom = if (fluid && restingY != null) restingY.coerceAtLeast(0) else 0
    val positionProvider =
        remember(
            yOffsetPx,
            sideEdge?.edge,
            chipBoundsInScreen,
            anchorCenterX,
            sideGapPx,
            sideMarginPx,
            restingY,
            headroom,
            topOffsetPx,
        ) {
            object : PopupPositionProvider {
                override fun calculatePosition(
                    anchorBounds: IntRect,
                    windowSize: IntSize,
                    layoutDirection: LayoutDirection,
                    popupContentSize: IntSize,
                ): IntOffset {
                    val maxX = (windowSize.width - popupContentSize.width).coerceAtLeast(0)
                    val chip = chipBoundsInScreen
                    if (sideEdge != null && chip != null) {
                        // The anchor is the turned pill, whose parent-reported bounds are not
                        // reliable, so place against the pill's own on-screen bounds. The popup
                        // window is parented to the full-screen island window, so these are
                        // its coordinates.
                        val x =
                            when (sideEdge.edge) {
                                DynamicIslandEdge.RIGHT ->
                                    chip.left.roundToInt() - sideGapPx - popupContentSize.width
                                else -> chip.right.roundToInt() + sideGapPx
                            }.coerceIn(0, maxX)
                        val maxY =
                            (windowSize.height - popupContentSize.height - sideMarginPx)
                                .coerceAtLeast(sideMarginPx)
                        val y =
                            (chip.center.y.roundToInt() - popupContentSize.height / 2)
                                .coerceIn(sideMarginPx, maxY)
                        return IntOffset(x, y)
                    }
                    // The capsule is drawn over the camera with a translation, away from where
                    // it is laid out. The island is moved onto the camera, so that is the centre
                    // to use. Its translation is applied when drawing, so the chip bounds can
                    // still be the old ones when a chip changes width: they are the fallback.
                    val centerX = anchorCenterX ?: chip?.center?.x
                    val x =
                        if (centerX != null) {
                            (centerX - popupContentSize.width / 2f).roundToInt().coerceIn(0, maxX)
                        } else {
                            (anchorBounds.center.x - popupContentSize.width / 2).coerceIn(0, maxX)
                        }
                    val y =
                        if (restingY != null) {
                            restingY - headroom
                        } else {
                            anchorBounds.top + yOffsetPx + topOffsetPx
                        }
                    return IntOffset(x, y)
                }
            }
        }
    // Direction the popup slides in from. Top camera: down from the status bar. Side camera:
    // out from the edge the pill sits on.
    val slideInPx = with(density) { 24.dp.toPx() }
    val slideOutPx = with(density) { 16.dp.toPx() }
    val enterOffset =
        when (sideEdge?.edge) {
            null,
            DynamicIslandEdge.TOP -> Offset(0f, -24f)
            DynamicIslandEdge.LEFT -> Offset(-slideInPx, 0f)
            DynamicIslandEdge.RIGHT -> Offset(slideInPx, 0f)
        }
    val exitOffset =
        when (sideEdge?.edge) {
            null,
            DynamicIslandEdge.TOP -> Offset(0f, -16f)
            DynamicIslandEdge.LEFT -> Offset(-slideOutPx, 0f)
            DynamicIslandEdge.RIGHT -> Offset(slideOutPx, 0f)
        }
    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = { viewModel.hidePopup() },
        properties =
            PopupProperties(
                // Keep Back dismissal without taking IME focus from the app below the popup.
                flags =
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                        WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                        WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM,
                dismissOnBackPress = true,
                dismissOnClickOutside = true,
            ),
    ) {
        val popupView = LocalView.current
        IslandPopupSystemDialogs { viewModel.hidePopup() }
        val extraBottom = if (fluid) with(density) { (FluidBottomSpace - PopupEdgePadding).roundToPx() } else 0
        IslandPopupGestureInsets(
            appHandleBounds,
            headroom,
            extraBottom,
            with(density) { swipeRoom.roundToPx() },
        )
        // Let the popup window reach into the camera cutout so it can open from the island.
        DisposableEffect(popupView) {
            val root = popupView.rootView
            val lp = root.layoutParams as? WindowManager.LayoutParams
            if (lp != null && lp.layoutInDisplayCutoutMode != LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS) {
                lp.layoutInDisplayCutoutMode = LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                root.context.getSystemService(WindowManager::class.java)?.updateViewLayout(root, lp)
            }
            onDispose {}
        }
        var popupBoundsInScreen by remember { mutableStateOf<Rect?>(null) }

        val transformOrigin by remember {
            derivedStateOf {
                val chip = chipBoundsInScreen
                val popup = popupBoundsInScreen
                if (chip == null || popup == null || popup.width <= 0f) {
                    TransformOrigin(0.5f, 0f)
                } else {
                    if (sideEdge != null && sideEdge.edge != DynamicIslandEdge.TOP) {
                        // Grow out of the pill on the edge: pivot on the popup side facing
                        // it, level with the camera.
                        val pivotX =
                            ((chip.center.x - popup.left) / popup.width).coerceIn(0f, 1f)
                        val pivotY =
                            if (popup.height > 0f) {
                                ((chip.center.y - popup.top) / popup.height).coerceIn(0f, 1f)
                            } else {
                                0.5f
                            }
                        TransformOrigin(pivotX, pivotY)
                    } else {
                    val pivotX =
                        ((chip.center.x - popup.left) / popup.width).coerceIn(0.05f, 0.95f)
                    val pivotY =
                        if (popup.height > 0f) {
                            ((chip.center.y - popup.top) / popup.height).coerceIn(0f, 0.3f)
                        } else {
                            0f
                        }
                    TransformOrigin(pivotX, pivotY)
                    }
                }
            }
        }

        val initialScaleFromChip by remember {
            derivedStateOf {
                val chip = chipBoundsInScreen
                val popup = popupBoundsInScreen
                if (chip == null || popup == null || popup.width <= 0f || popup.height <= 0f) {
                    Offset(0.4f, 0.4f)
                } else {
                    Offset(
                        x = (chip.width / popup.width).coerceIn(0.2f, 1f),
                        y = (chip.height / popup.height).coerceIn(0.15f, 1f),
                    )
                }
            }
        }

        val scaleX = remember { Animatable(initialScaleFromChip.x) }
        val scaleY = remember { Animatable(initialScaleFromChip.y) }
        val alpha = remember { Animatable(0f) }
        val translationX = remember { Animatable(enterOffset.x) }
        val translationY = remember { Animatable(enterOffset.y) }
        val cardShiftX = remember { Animatable(0f) }
        val reveal = remember { Animatable(1f) }
        val veil = remember { Animatable(0f) }
        // Another activity can take over the open popup, and must not get the swipe on this one.
        val swipe =
            key(viewModel.chipId) {
                rememberIslandCardSwipe {
                    viewModel.onDismissed?.invoke() ?: viewModel.hide()
                    viewModel.hidePopup()
                }
            }
        LaunchedEffect(isVisible, swipe) { if (isVisible) swipe.reset() }
        // The window blur ignores the veil and the layer alpha, so it fades with them.
        val glassAlpha = remember(swipe) { { alpha.value * (1f - veil.value) * swipe.alpha } }
        val cosCornerPx = with(density) { CosCardCorner.toPx() }
        // Fluid motion: 0 is the island capsule, 1 the full card; the spring may pass 1.
        val widthProgress = remember { Animatable(1f) }
        val heightProgress = remember { Animatable(0f) }
        // Keep the chip visible until the popup has drawn its first capsule. Hand it
        // back before the closing window fades, even on a slow first layout.
        val pastCapsule by remember { derivedStateOf { heightProgress.value > 0.01f } }
        val coversShell = !fluid || pastCapsule
        SideEffect { onShellCovered(coversShell) }
        val blur = remember { Animatable(0f) }
        val fluidBlurPx = with(density) { FluidBlur.toPx() }
        val fluidCornerPx = with(density) { FluidCardCorner.toPx() }
        var stackTopCardHeight by remember { mutableFloatStateOf(0f) }
        val colorMode = rememberPopupColorMode()
        // Glass cards are blurred as well, so they close in place like the blur style.
        val glassCard =
            cos &&
                (stacked || viewModel.popupContent.let {
                    it is PopupContentModel.Stopwatch ||
                        it is PopupContentModel.Alarm ||
                        it is PopupContentModel.ScreenRecord ||
                        it is PopupContentModel.Flashlight ||
                        it is PopupContentModel.Timer
                })
        val skipMotionOnDismiss = colorMode == POPUP_COLOR_MODE_BLUR || glassCard

        // The card grows out of where the chip was, so it waits for its own bounds.
        val cosReady = cos && popupBoundsInScreen != null
        LaunchedEffect(isVisible, cosReady, fluid) {
            if (!isVisible && swipe.gone) {
                // Nothing is left to close, and the window would only be in the way of touches.
                finishClose()
                return@LaunchedEffect
            }
            if (fluid) {
                if (isVisible && popupBoundsInScreen != null) {
                    // The island itself grows into the card: black at first, its content
                    // sharpening out of a blur as the spring settles.
                    scaleX.snapTo(1f)
                    scaleY.snapTo(1f)
                    cardShiftX.snapTo(0f)
                    translationY.snapTo(0f)
                    reveal.snapTo(1f)
                    widthProgress.snapTo(0f)
                    heightProgress.snapTo(0f)
                    veil.snapTo(1f)
                    blur.snapTo(fluidBlurPx)
                    alpha.snapTo(1f)
                    coroutineScope {
                        // Spread across the camera first, then let the bottom edge spring down.
                        launch { widthProgress.animateTo(1f, spring(0.78f, 380f, 0.0005f)) }
                        launch { heightProgress.animateTo(1f, spring(0.60f, 205f, 0.0005f)) }
                        launch {
                            veil.animateTo(0f, tween(220, delayMillis = 20, easing = FastOutSlowInEasing))
                        }
                        launch {
                            blur.animateTo(0f, tween(320, delayMillis = 20, easing = FastOutSlowInEasing))
                        }
                    }
                } else if (!isVisible) {
                    coroutineScope {
                        launch { veil.animateTo(1f, tween(140, easing = FastOutSlowInEasing)) }
                        launch { blur.animateTo(fluidBlurPx, tween(160)) }
                        launch { heightProgress.animateTo(0f, spring(0.90f, 580f, 0.0005f)) }
                        launch { widthProgress.animateTo(0f, spring(0.90f, 380f, 0.0005f)) }
                    }
                }
                if (!isVisible) finishClose()
                return@LaunchedEffect
            }
            if (cos) {
                val chip = chipBoundsInScreen
                val popup = popupBoundsInScreen
                val fromX = if (chip != null && popup != null) chip.center.x - popup.center.x else 0f
                // A stack grows down from its top edge; a single card grows from its centre.
                val fromY =
                    when {
                        chip == null || popup == null -> 0f
                        stacked -> chip.center.y - popup.top - popup.width * 0.12f * 0.4f / 2f
                        else -> chip.center.y - popup.center.y
                    }
                if (isVisible && popup != null) {
                    scaleX.snapTo(0.4f)
                    scaleY.snapTo(0.4f)
                    cardShiftX.snapTo(fromX)
                    translationY.snapTo(fromY)
                    reveal.snapTo(0f)
                    veil.snapTo(1f)
                    alpha.snapTo(1f)
                    coroutineScope {
                        launch { cardShiftX.animateTo(0f, tween(300, easing = CosCardGrow)) }
                        launch { translationY.animateTo(0f, tween(300, easing = CosCardGrow)) }
                        launch { reveal.animateTo(1f, tween(300, easing = CosCardGrow)) }
                        launch {
                            veil.animateTo(0f, tween(200, delayMillis = 100, easing = CosCardEase))
                        }
                        for (scale in listOf(scaleX, scaleY)) {
                            launch {
                                scale.animateTo(1.03f, tween(300, easing = CosCardGrow))
                                scale.animateTo(1f, tween(300, easing = CosCardEase))
                            }
                        }
                    }
                } else if (!isVisible) {
                    if (skipMotionOnDismiss) {
                        // The blur is composited outside this layer and does not follow the
                        // translation or the reveal clip, so it just shrinks and fades in place.
                        coroutineScope {
                            launch { scaleX.animateTo(0.01f, tween(130)) }
                            launch { scaleY.animateTo(0.01f, tween(130)) }
                            alpha.animateTo(0f, tween(120))
                        }
                    } else {
                        coroutineScope {
                            for (scale in listOf(scaleX, scaleY)) {
                                launch {
                                    scale.animateTo(0.4f, tween(CosCardCloseMillis, easing = CosCardEase))
                                }
                            }
                            launch {
                                cardShiftX.animateTo(fromX, tween(CosCardCloseMillis, easing = CosCardMove))
                            }
                            launch {
                                translationY.animateTo(fromY, tween(CosCardCloseMillis, easing = CosCardMove))
                            }
                            launch { reveal.animateTo(0f, tween(CosCardCloseMillis, easing = CosCardEase)) }
                            veil.animateTo(1f, tween(200, easing = CosCardEase))
                        }
                    }
                }
                if (!isVisible) finishClose()
                return@LaunchedEffect
            }
            if (isVisible) {
                scaleX.snapTo(initialScaleFromChip.x)
                scaleY.snapTo(initialScaleFromChip.y)
                alpha.snapTo(0f)
                translationX.snapTo(enterOffset.x)
                translationY.snapTo(enterOffset.y)
                coroutineScope {
                    launch {
                        scaleX.animateTo(
                            targetValue = 1f,
                            animationSpec = DynamicIslandMotion.OpenWidth,
                        )
                    }
                    launch {
                        scaleY.animateTo(
                            targetValue = 1f,
                            animationSpec = DynamicIslandMotion.OpenHeight,
                        )
                    }
                    launch {
                        translationX.animateTo(
                            targetValue = 0f,
                            animationSpec = DynamicIslandMotion.OpenPosition,
                        )
                    }
                    launch {
                        translationY.animateTo(
                            targetValue = 0f,
                            animationSpec = DynamicIslandMotion.OpenPosition,
                        )
                    }
                    launch { alpha.animateTo(1f, animationSpec = tween(180)) }
                }
            } else {
                if (skipMotionOnDismiss) {
                    coroutineScope {
                        launch {
                            scaleX.animateTo(
                                targetValue = 0.01f,
                                animationSpec = tween(130),
                            )
                        }
                        launch {
                            scaleY.animateTo(
                                targetValue = 0.01f,
                                animationSpec = tween(130),
                            )
                        }
                        launch { alpha.animateTo(0f, animationSpec = tween(120)) }
                    }
                } else {
                coroutineScope {
                    launch {
                        scaleX.animateTo(
                            targetValue = initialScaleFromChip.x,
                            animationSpec = DynamicIslandMotion.CloseWidth,
                        )
                    }
                    launch {
                        scaleY.animateTo(
                            targetValue = initialScaleFromChip.y,
                            animationSpec = DynamicIslandMotion.CloseHeight,
                        )
                    }
                    launch {
                        translationX.animateTo(
                            targetValue = exitOffset.x,
                            animationSpec = DynamicIslandMotion.ClosePosition,
                        )
                    }
                    launch {
                        translationY.animateTo(
                            targetValue = exitOffset.y,
                            animationSpec = DynamicIslandMotion.ClosePosition,
                        )
                    }
                    launch { alpha.animateTo(0f, animationSpec = tween(160)) }
                    }
                }
            }
            if (!isVisible) finishClose()
        }

        AnimatedVisibility(
            visible = isVisible,
            enter = if (cos) EnterTransition.None else fadeIn(animationSpec = tween(60)),
            exit =
                if (fluid) {
                    // The capsule is back in its size by then, so its content takes over from the shell.
                    fadeOut(tween(FluidHandoverMillis, delayMillis = FluidCardCloseMillis - FluidHandoverMillis))
                } else if (cos) {
                    fadeOut(tween(50, delayMillis = CosCardCloseMillis - 50))
                } else {
                    fadeOut(animationSpec = tween(160))
                },
        ) {
            Box(
                modifier =
                    Modifier.padding(
                            start = cardLayout.sideMargin + swipeRoom,
                            end = cardLayout.sideMargin + swipeRoom,
                            top = PopupEdgePadding + with(density) { headroom.toDp() },
                            bottom = if (fluid) FluidBottomSpace else PopupEdgePadding,
                        )
                        .wrapContentSize()
                        .onGloballyPositioned { coordinates ->
                            popupBoundsInScreen = coordinates.boundsInScreen(popupView)
                        }
                        .then(
                            if (stacked) Modifier
                            else Modifier.islandCardSwipe(swipe, enabled = isVisible)
                        )
                        .graphicsLayer {
                            this.scaleX = scaleX.value
                            this.scaleY = scaleY.value
                            this.alpha = alpha.value
                            this.translationY = translationY.value
                            if (fluid) {
                                val chip = chipBoundsInScreen
                                val popup = popupBoundsInScreen
                                val x = widthProgress.value.coerceAtLeast(0f)
                                val y = heightProgress.value.coerceAtLeast(0f)
                                this.clip = false
                                this.translationX = 0f
                                if (chip != null && popup != null && size.minDimension > 0f &&
                                    chip.width > 0f && chip.height > 0f && (x != 1f || y != 1f)
                                ) {
                                    // Scale the content with the shell. A reveal alone cuts off
                                    // the capsule whenever its top is above the resting card.
                                    val w = chip.width + (size.width - chip.width) * x
                                    val h = chip.height + (size.height - chip.height) * y
                                    val extra = FluidBottomSpace.toPx()
                                    this.transformOrigin = TransformOrigin(0.5f, 0f)
                                    val maxWidth = size.width + 2 * cardLayout.sideMargin.toPx()
                                    this.scaleX = w.coerceAtMost(maxWidth) / size.width
                                    this.scaleY = h.coerceAtMost(size.height + extra) / size.height
                                    this.translationX = (chip.center.x - popup.center.x) * (1f - x)
                                    this.translationY = (chip.top - popup.top) * (1f - y.coerceAtMost(1f))
                                    val r = chip.height / 2f
                                    this.shape = IslandMorphShape(
                                        r + (fluidCornerPx - r) * y.coerceAtMost(1f),
                                        this.scaleX,
                                        this.scaleY,
                                    )
                                    this.clip = true
                                }
                            } else if (cos) {
                                renderEffect = null
                                this.translationX = cardShiftX.value
                                this.transformOrigin =
                                    if (stacked) TransformOrigin(0.5f, 0f)
                                    else TransformOrigin.Center
                                val f = reveal.value
                                this.clip = f < 1f
                                if (this.clip) {
                                    this.shape =
                                        CosRevealShape(
                                            f,
                                            cosCornerPx,
                                            anchorTop = stacked,
                                            foldHeight =
                                                if (stacked && !isVisible) stackTopCardHeight
                                                else 0f,
                                        )
                                }
                            } else {
                                this.translationX = translationX.value
                                this.transformOrigin = transformOrigin
                            }
                        }
                        .then(
                            if (cos) {
                                Modifier.drawWithContent {
                                    drawContent()
                                    val v = veil.value
                                    if (v > 0f) {
                                        if (stacked) {
                                            // Only the top card comes out of the island; the
                                            // rest slide out from under it.
                                            // Fluid motion scales the whole stack into the
                                            // capsule, which the shell has to fill then.
                                            val open =
                                                if (fluid) heightProgress.value.coerceIn(0f, 1f)
                                                else 1f
                                            val height =
                                                size.height +
                                                    (stackTopCardHeight - size.height) * open
                                            drawRoundRect(
                                                Color.Black,
                                                size = Size(size.width, height),
                                                cornerRadius = CornerRadius(cosCornerPx),
                                                alpha = v,
                                            )
                                        } else {
                                            drawRect(Color.Black, alpha = v)
                                        }
                                    }
                                }
                            } else {
                                Modifier
                            }
                        )
                        .then(
                            if (fluid) {
                                // Blur only the content. Keep the moving black shell sharp.
                                Modifier.graphicsLayer {
                                    val radius = blur.value
                                    renderEffect =
                                        if (radius > 0.5f) BlurEffect(radius, radius, TileMode.Decal)
                                        else null
                                }
                            } else {
                                Modifier
                            }
                        )
            ) {
                CompositionLocalProvider(
                    LocalIslandGlassAlpha provides glassAlpha,
                    LocalIslandCardPadding provides cardLayout.padding,
                    LocalHidePopup provides viewModel.hidePopup,
                    LocalLaunchAfterPopupHidden provides { launch ->
                        launchAfterClose = launch
                        viewModel.hidePopup()
                    },
                ) {
                    if (stackedChips != null) {
                        IslandCardStack(
                            chips = stackedChips,
                            isVisible = isVisible,
                            swipeRoom = swipeRoom,
                            onTopCardHeight = { stackTopCardHeight = it },
                            onCardUsed = onCardUsed,
                        )
                    } else {
                        IslandPopupContent(viewModel)
                    }
                }
            }
        }
    }
}

private val PopupEdgePadding = 8.dp
private val SwipeRoomMax = 96.dp

internal val CosCardEase = CubicBezierEasing(0.33f, 0f, 0.67f, 1f)
private val CosCardMove = CubicBezierEasing(0.6f, 0f, 0.1f, 1f)
internal val CosCardGrow = CubicBezierEasing(0.3f, 0f, 0.1f, 1f)
private val CosCardCorner = 32.dp
internal const val CosCardCloseMillis = 400

private val FluidBlur = 18.dp
private val FluidBottomSpace = 32.dp
private val FluidCardCorner = 32.dp
internal const val FluidCardCloseMillis = 340
private const val FluidHandoverMillis = 120

/** Whether island cards morph out of the capsule instead of the ColorOS card reveal. */
@Composable
internal fun rememberFluidIslandMotion(): Boolean = rememberIslandInt(FLUID_MOTION, 0).value == 1

/** Compensate for the two springs so the corners stay circular on screen. */
private class IslandMorphShape(
    private val radius: Float,
    private val scaleX: Float,
    private val scaleY: Float,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val r = minOf(radius, size.width * scaleX / 2f, size.height * scaleY / 2f)
        val corner = CornerRadius(r / scaleX, r / scaleY)
        return Outline.Rounded(RoundRect(0f, 0f, size.width, size.height, corner))
    }
}

/** Reveals the card from a small rounded rectangle in its middle out to its full size. */
private class CosRevealShape(
    private val fraction: Float,
    private val cornerPx: Float,
    private val anchorTop: Boolean = false,
    /** A closing stack folds into its top card, so it ends in the island like a single card. */
    private val foldHeight: Float = 0f,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val start = size.width * 0.12f
        val w = start + (size.width - start) * fraction
        val full =
            if (foldHeight > 0f) foldHeight + (size.height - foldHeight) * fraction
            else size.height
        val h = start + (full - start) * fraction
        val left = (size.width - w) / 2f
        val top = if (anchorTop) 0f else (size.height - h) / 2f
        val r = minOf(cornerPx, w / 2f, h / 2f)
        return Outline.Rounded(RoundRect(left, top, left + w, top + h, CornerRadius(r)))
    }
}

/** Renders the per-feature card for [viewModel]; the single popup and the card stack show these. */
@Composable
internal fun IslandPopupContent(
    viewModel: QuickActionChipModel.PopupChip,
    fillWidth: Boolean = false,
) {
    val cardModifier = if (fillWidth) Modifier.fillMaxWidth() else Modifier
    when (val popupContent = viewModel.popupContent) {
        is PopupContentModel.Media -> {
            val model = popupContent.model
            val seekBarStyle = popupContent.seekBarStyle
            val hasLyrics = !model.lyrics.isNullOrBlank() || !model.syncedLines.isNullOrEmpty()
            val openApp = rememberPopupLaunchAction(model.openApp)
            val cardClick = Modifier.clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null, enabled = openApp != null,
            ) { openApp?.invoke() }
            // Keep the player in the same composition while the next track's lyrics load.
            Column(
                modifier = cardModifier.then(cardClick),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                RedesignedMediaPopup(
                    model = model,
                    seekBarStyle = seekBarStyle,
                    modifier = cardModifier,
                )
                IslandLyrics(model = model, visible = hasLyrics, modifier = cardModifier)
            }
        }
        is PopupContentModel.ScreenRecord ->
            ScreenRecordPopup(model = popupContent.model, modifier = cardModifier)
        is PopupContentModel.LiveScore ->
            LiveScorePopup(model = popupContent.model, modifier = cardModifier)
        is PopupContentModel.Flashlight ->
            FlashlightPopup(
                model = popupContent.model,
                hapticsViewModelFactory = popupContent.hapticsViewModelFactory,
                modifier = cardModifier,
            )
        is PopupContentModel.Stopwatch ->
            StopwatchPopup(model = popupContent.model, modifier = cardModifier)
        is PopupContentModel.Timer ->
            TimerPopup(model = popupContent.model, modifier = cardModifier)
        is PopupContentModel.Alarm ->
            AlarmPopup(model = popupContent.model, modifier = cardModifier)
        is PopupContentModel.Charging ->
            ChargingPopup(model = popupContent.model, modifier = cardModifier)
        is PopupContentModel.SystemEvent ->
            SystemEventPopup(model = popupContent, modifier = cardModifier)
        PopupContentModel.None -> Unit
    }
}

/** The lyrics under the player, which come later than the card and go between two tracks. */
@Composable
private fun IslandLyrics(model: MediaControlChipModel, visible: Boolean, modifier: Modifier) {
    // What the card shows while it goes, when the lyrics are gone already.
    val lastWithLyrics = remember { arrayOf(model) }
    if (visible) lastWithLyrics[0] = model
    val shownModel = lastWithLyrics[0]
    val parentGlassAlpha = LocalIslandGlassAlpha.current
    AnimatedVisibility(
        visible = visible,
        enter =
            expandVertically(tween(320, easing = CosCardGrow), Alignment.Top) +
                fadeIn(tween(220, delayMillis = 80)),
        exit =
            shrinkVertically(tween(260, easing = CosCardEase), Alignment.Top) +
                fadeOut(tween(160)),
    ) {
        // The window blur does not fade with the content.
        val presence by
            transition.animateFloat(
                transitionSpec = {
                    if (targetState == EnterExitState.Visible) tween(220, delayMillis = 80)
                    else tween(160)
                },
                label = "island lyrics presence",
            ) {
                if (it == EnterExitState.Visible) 1f else 0f
            }
        CompositionLocalProvider(
            LocalIslandGlassAlpha provides { parentGlassAlpha() * presence }
        ) {
            Box(Modifier.padding(top = 8.dp)) {
                LyricsCard(model = shownModel, modifier = modifier)
            }
        }
    }
}

internal fun islandPopupTouchableBottom(view: View): Int {
    val metrics = view.context.getSystemService(WindowManager::class.java).maximumWindowMetrics
    val insets =
        metrics.windowInsets.getInsets(
            WindowInsets.Type.systemGestures() or WindowInsets.Type.navigationBars()
        )
    val location = IntArray(2)
    view.getLocationOnScreen(location)
    return (metrics.bounds.bottom - insets.bottom - location[1]).coerceIn(0, view.height)
}

@Composable
internal fun IslandPopupSystemDialogs(onDismiss: () -> Unit) {
    val view = LocalView.current
    val dismiss by rememberUpdatedState(onDismiss)
    DisposableEffect(view) {
        val dispatcher = Dependency.get(BroadcastDispatcher::class.java)
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (intent.action == Intent.ACTION_CLOSE_SYSTEM_DIALOGS) dismiss()
                }
            }
        dispatcher.registerReceiver(
            receiver,
            IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS),
            executor = view.context.mainExecutor,
            user = UserHandle.ALL,
        )
        onDispose { dispatcher.unregisterReceiver(receiver) }
    }
}

internal fun excludeIslandAppHandles(region: Region, view: View, bounds: List<android.graphics.Rect>) {
    val location = IntArray(2)
    view.getLocationOnScreen(location)
    bounds.forEach { handle ->
        val local = android.graphics.Rect(handle)
        local.offset(-location[0], -location[1])
        region.op(local, Region.Op.DIFFERENCE)
    }
}

@Composable
internal fun IslandPopupGestureInsets(
    appHandleBounds: List<android.graphics.Rect>,
    topInset: Int = 0,
    bottomInset: Int = 0,
    sideInset: Int = 0,
) {
    val view = LocalView.current
    val handles by rememberUpdatedState(appHandleBounds)
    DisposableEffect(view, topInset, bottomInset, sideInset) {
        val listener =
            ViewTreeObserver.OnComputeInternalInsetsListener { info ->
                // Home starts below the popup even when the window covers the whole screen.
                info.setTouchableInsets(ViewTreeObserver.InternalInsetsInfo.TOUCHABLE_INSETS_REGION)
                val bottom = minOf(view.height - bottomInset, islandPopupTouchableBottom(view))
                info.touchableRegion.set(sideInset, topInset, view.width - sideInset, bottom)
                excludeIslandAppHandles(info.touchableRegion, view, handles)
            }
        view.viewTreeObserver.addOnComputeInternalInsetsListener(listener)
        onDispose { view.viewTreeObserver.removeOnComputeInternalInsetsListener(listener) }
    }
}
