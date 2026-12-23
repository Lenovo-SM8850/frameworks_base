/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.quickactions.popups.ui.compose

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.android.systemui.statusbar.quickactions.popups.shared.DynamicIslandFeatureSettings
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal object CosIsland {
    val MinHeight = 30.dp
    val MaxWidth = 202.dp
    /** Narrowest capsule at a width scale of one, wider on tablets. */
    val MinWidth: Dp
        @Composable
        get() = if (LocalConfiguration.current.smallestScreenWidthDp >= 600) 164.dp else 100.dp
    /** End padding for text ends (glyph ends use [glyphInset]). */
    val Padding = 5.dp
    /** Margin on each side of a text after the lens, inside [Padding]. */
    val TextMargin = 4.dp
    val MinGlyphSlot = 16.dp
    const val GlyphSlotFraction = 2f / 3f
    const val OrdinaryIconFraction = 0.8f
    val CameraGapMargin = 8.dp
    val TextSize = 12.sp
    val TextColor = Color(0xE6FFFFFF)

    val ExtraWidth = 16.dp

    val SwitchWidth = 80.dp
    val SwitchSlide = 28.dp

    val StrokeWidth = 1.3.dp
    val StrokeColor = Color(0x40959595)
    val ContentBlur = 9.dp

    val Move = CubicBezierEasing(0.3f, 0f, 0.1f, 1f)
    private val PressDown = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
    private val PressUp = CubicBezierEasing(0f, 0f, 0.2f, 1f)

    /**
     * Calls get a wider pill: the proximity sensor sits by the camera, so the wider pill lets a
     * tap land away from it instead of blanking the screen mid-call.
     */
    val CallMinWidth = 150.dp

    /** The shortest island that still fits its icons and text. */
    private val ContentMinHeight = 24.dp

    /**
     * Island height around a camera [hole]. At 100% it is the
     * stock fit, a little taller than the hole. Above that the user's height [scale] multiplies
     * it. Below it the island closes in on the hole, reaching it at the lowest scale, so the
     * whole slider range does something without the island ever being shorter than the camera.
     */
    fun height(hole: Dp, scale: Float = 1f): Dp {
        val base = maxOf(MinHeight, hole + 4.dp)
        val floor = maxOf(hole, ContentMinHeight).coerceAtMost(base)
        val h =
            if (scale >= 1f) {
                base * scale
            } else {
                val f =
                    ((scale - DynamicIslandFeatureSettings.SCALE_MIN) /
                            (1f - DynamicIslandFeatureSettings.SCALE_MIN))
                        .coerceIn(0f, 1f)
                floor + (base - floor) * f
            }
        return h
    }

    /** Square leading/trailing glyph slot: two-thirds of [capsuleHeight], never below
     *  [MinGlyphSlot]. */
    fun glyphSlot(capsuleHeight: Dp): Dp =
        maxOf(MinGlyphSlot, capsuleHeight * GlyphSlotFraction)

    /** Outer end inset equal to the vertical gap around [slot], so the slot sits concentric with
     *  the capsule's semicircular end at every height scale. */
    fun glyphInset(capsuleHeight: Dp, slot: Dp = glyphSlot(capsuleHeight)): Dp =
        ((capsuleHeight - slot) / 2f).coerceAtLeast(0.dp)

    internal suspend fun press(scale: Animatable<Float, *>, down: Boolean) {
        if (down) scale.animateTo(0.98f, tween(200, easing = PressDown))
        else scale.animateTo(1f, tween(340, easing = PressUp))
    }
}

private const val IslandReducedMotionFadeMillis = 100

// A short opacity-only fallback remains a fade even when the system animator scale is zero.
private val IslandFadeDurationScale = object : MotionDurationScale {
    override val scaleFactor = 1f
}

@Composable
internal fun CosIslandShell(
    key: Any,
    visible: Boolean,
    hole: Dp,
    onGone: () -> Unit,
    modifier: Modifier = Modifier,
    rim: IslandRim? = null,
    popupOwnsShell: Boolean,
    /** The way the content moves in a switch: -1 for left, 1 for right, 0 for in place. */
    slide: Int = 0,
    /** How far a finger has moved the content. */
    pull: () -> Float = { 0f },
    content: @Composable (Boolean) -> Unit,
) {
    val density = LocalDensity.current
    val holePx = with(density) { hole.toPx() }
    val (_, heightScale) = rememberDynamicIslandSizeScale()
    val heightPx = with(density) { CosIsland.height(hole, heightScale).toPx() }
    val currentHeightPx by rememberUpdatedState(heightPx)
    val extraPx = with(density) { CosIsland.ExtraWidth.toPx() }
    val switchPx = with(density) { CosIsland.SwitchWidth.toPx() }
    val blurPx = with(density) { CosIsland.ContentBlur.toPx() }
    val slidePx = with(density) { CosIsland.SwitchSlide.toPx() }
    val currentSlide by rememberUpdatedState(slide)

    val width = remember { Animatable(0f) }
    val height = remember { Animatable(0f) }
    val scale = remember { Animatable(0f) }
    val alpha = remember { Animatable(0f) }
    val blur = remember { Animatable(blurPx) }
    val shift = remember { Animatable(0f) }
    val press = remember { Animatable(1f) }
    val surfaceAlpha = remember { Animatable(1f) }
    val motionMutex = remember { MutatorMutex() }

    var natural by remember { mutableStateOf(IntSize.Zero) }
    var shownKey by remember { mutableStateOf(key) }
    var busy by remember { mutableStateOf(true) }
    var shownContent by remember { mutableStateOf(content) }
    if (key == shownKey) {
        SideEffect { shownContent = content }
    }
    val body = if (key == shownKey) content else shownContent
    val currentKey by rememberUpdatedState(key)
    val currentVisible by rememberUpdatedState(visible || popupOwnsShell)
    val currentOnGone by rememberUpdatedState(onGone)

    suspend fun nextNatural(): IntSize {
        withFrameNanos {}
        withFrameNanos {}
        return snapshotFlow { natural }.first { it.width > 0 }
    }

    suspend fun appear() = coroutineScope {
        val target = nextNatural().width.toFloat()
        launch { width.animateTo(holePx, tween(50, easing = CosIsland.Move)) }
        height.animateTo(holePx, tween(50, easing = CosIsland.Move))
        launch { width.animateTo(target + extraPx, tween(300, easing = CosIsland.Move)) }
        launch { height.animateTo(currentHeightPx, tween(300, easing = CosIsland.Move)) }
        launch { alpha.animateTo(1f, tween(250, delayMillis = 50, easing = CosIsland.Move)) }
        launch { blur.animateTo(0f, tween(250, delayMillis = 50, easing = CosIsland.Move)) }
        scale.animateTo(1.1f, tween(300, easing = CosIsland.Move))
        launch { width.animateTo(target, tween(500, easing = CosIsland.Move)) }
        scale.animateTo(1f, tween(500, easing = CosIsland.Move))
    }

    suspend fun disappear() = coroutineScope {
        val linear300 = tween<Float>(300, easing = LinearEasing)
        val linear200 = tween<Float>(200, easing = LinearEasing)
        launch { width.animateTo(holePx, linear300) }
        launch { height.animateTo(holePx, linear300) }
        launch { alpha.animateTo(0f, linear200) }
        launch { blur.animateTo(blurPx, linear200) }
        scale.animateTo(0.1f, linear300)
        launch { width.animateTo(0f, tween(50, easing = LinearEasing)) }
        height.animateTo(0f, tween(50, easing = LinearEasing))
    }

    suspend fun switchTo(newKey: Any) = coroutineScope {
        val from = currentSlide * slidePx
        if (shownKey != newKey) {
            val old = natural.width.toFloat().coerceAtLeast(1f)
            // A switch that comes in during another one only has to close what is open.
            val close = tween<Float>((200 * alpha.value).roundToInt(), easing = LinearEasing)
            launch { width.animateTo(switchPx, close) }
            launch { height.animateTo(currentHeightPx, close) }
            launch { blur.animateTo(blurPx, close) }
            launch { shift.animateTo(from, close) }
            launch { scale.animateTo((switchPx / old).coerceAtMost(1f), close) }
            alpha.animateTo(0f, close)
            shownKey = newKey
            shift.snapTo(-from)
        }
        val target = nextNatural().width.toFloat()
        if (alpha.value == 0f) scale.snapTo((switchPx / target).coerceAtMost(1f))
        launch { height.animateTo(currentHeightPx, tween(200, easing = CosIsland.Move)) }
        launch { shift.animateTo(0f, tween(400, easing = CosIsland.Move)) }
        launch { alpha.animateTo(1f, tween(200, easing = CosIsland.Move)) }
        launch { blur.animateTo(0f, tween(200, easing = CosIsland.Move)) }
        launch { scale.animateTo((target + extraPx) / target, tween(200, easing = CosIsland.Move)) }
        width.animateTo(target + extraPx, tween(200, easing = CosIsland.Move))
        launch { scale.animateTo(1f, tween(500, easing = CosIsland.Move)) }
        width.animateTo(target, tween(500, easing = CosIsland.Move))
    }

    suspend fun fadeSurfaceTo(target: Float) {
        withContext(IslandFadeDurationScale) {
            surfaceAlpha.animateTo(target, tween(IslandReducedMotionFadeMillis))
        }
    }

    LaunchedEffect(Unit) {
        snapshotFlow { currentVisible to currentKey }
            .collectLatest { (shown, newKey) ->
                motionMutex.mutate(MutatePriority.UserInput) {
                    busy = true
                    try {
                        val reducedMotion =
                            currentCoroutineContext()[MotionDurationScale]?.scaleFactor == 0f
                        if (!reducedMotion) surfaceAlpha.snapTo(1f)
                        when {
                            !shown -> {
                                if (reducedMotion && width.value > 0f) fadeSurfaceTo(0f)
                                disappear()
                                currentOnGone()
                            }
                            width.value > holePx &&
                                (newKey != shownKey || alpha.value < 1f || scale.value != 1f) ->
                                switchTo(newKey)
                            else -> {
                                shownKey = newKey
                                shift.snapTo(0f)
                                if (reducedMotion && width.value < 1f) surfaceAlpha.snapTo(0f)
                                if (alpha.value < 1f || width.value < 1f) appear()
                            }
                        }
                        if (shown && reducedMotion && surfaceAlpha.value < 1f) fadeSurfaceTo(1f)
                    } finally {
                        busy = false
                    }
                }
            }
    }

    // Resize only when the primary transition is idle, under the same mutation lock.
    LaunchedEffect(Unit) {
        snapshotFlow { Triple(natural.width, currentHeightPx, busy) }
            .collectLatest { (w, h, isBusy) ->
                if (!isBusy && currentVisible && w > 0 && height.value > 0f) {
                    motionMutex.mutate {
                        if (!busy && currentVisible) coroutineScope {
                            launch { width.animateTo(w.toFloat(), tween(300, easing = CosIsland.Move)) }
                            height.animateTo(h, tween(300, easing = CosIsland.Move))
                        }
                    }
                }
            }
    }

    val scope = rememberCoroutineScope()
    val shape = RoundedCornerShape(50)
    Box(
        modifier =
            modifier
                .graphicsLayer {
                    scaleX = press.value
                    scaleY = press.value
                    this.alpha = if (popupOwnsShell) 0f else surfaceAlpha.value
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        scope.launch { CosIsland.press(press, true) }
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                        } while (event.changes.any { it.pressed })
                        scope.launch { CosIsland.press(press, false) }
                    }
                }
    ) {
        Layout(
            content = {
                Box(
                    Modifier.wrapContentSize()
                        // The content lambda already shows the new chip while the old one
                        // closes, so its size has to be taken whatever the shown key is.
                        .onSizeChanged { natural = it }
                        .graphicsLayer {
                            scaleX = scale.value
                            scaleY = scale.value
                            translationX = shift.value + pull()
                            this.alpha = alpha.value
                            val radius = blur.value
                            renderEffect =
                                if (radius > 0.5f) BlurEffect(radius, radius, TileMode.Decal)
                                else null
                        }
                ) {
                    val acceptingTap =
                        visible && !busy && !width.isRunning && !height.isRunning && !popupOwnsShell
                    body(acceptingTap)
                }
            },
            modifier =
                Modifier.graphicsLayer {
                        this.shape = shape
                        clip = true
                    }
                    .drawWithContent {
                        drawRoundRect(
                            Color.Black,
                            cornerRadius = CornerRadius(size.height / 2f),
                        )
                        drawContent()
                        val stroke = CosIsland.StrokeWidth.toPx()
                        if (rim != null) {
                            drawIslandRim(rim, IslandRimStroke.toPx(), alpha.value)
                        } else if (size.minDimension > stroke * 2) {
                            drawRoundRect(
                                CosIsland.StrokeColor,
                                topLeft = Offset(stroke / 2f, stroke / 2f),
                                size = Size(size.width - stroke, size.height - stroke),
                                cornerRadius = CornerRadius((size.height - stroke) / 2f),
                                style = Stroke(stroke),
                            )
                        }
                    },
        ) { measurables, _ ->
            // The chip bounds its own width from its glyphs, insets and the width scale; a cap
            // here would squeeze a chip with several glyphs at a small width scale.
            val placeable = measurables.first().measure(Constraints())
            val w = width.value.roundToInt().coerceAtLeast(0)
            val h = height.value.roundToInt().coerceAtLeast(0)
            layout(w, h) {
                placeable.place((w - placeable.width) / 2, (h - placeable.height) / 2)
            }
        }
    }
}
