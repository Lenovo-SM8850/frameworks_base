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

import android.graphics.drawable.Drawable
import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.palette.graphics.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val BAR_COUNT = 4

private const val STALE_SIGNAL_TIMEOUT_MS = 400L

private const val IDLE_STEP_MS = 600L

private val PausedRestLevels = floatArrayOf(0.20f, 0.35f, 0.35f, 0.20f)

private val BeatSpring = spring<Float>(
    dampingRatio = 0.80f,
    stiffness = 700f,
)

private val SettleSpring = spring<Float>(
    dampingRatio = 0.72f,
    stiffness = 140f,
)

private data class IdleConfig(val minLevel: Float, val maxLevel: Float)

private val IdleConfigs = arrayOf(
    IdleConfig(minLevel = 0.14f, maxLevel = 0.26f),
    IdleConfig(minLevel = 0.22f, maxLevel = 0.42f),
    IdleConfig(minLevel = 0.22f, maxLevel = 0.42f),
    IdleConfig(minLevel = 0.14f, maxLevel = 0.26f),
)

@Composable
fun AudioReactiveBars(
    isPlaying: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
    artworkDrawable: Drawable? = null,
    barWidth: Dp = 2.5.dp,
    maxBarHeight: Dp = 13.dp,
    spacing: Dp = 1.6.dp,
    startPadding: Dp = 0.dp,
) {
    var rawAccentColor by remember { mutableStateOf<Color?>(null) }

    LaunchedEffect(artworkDrawable) {
        rawAccentColor = null
        if (artworkDrawable == null) return@LaunchedEffect
        val extracted = withContext(Dispatchers.Default) {
            runCatching {
                val bmp = artworkDrawable.toBitmap(width = 64, height = 64)
                val palette = Palette.from(bmp).generate()
                palette.vibrantSwatch?.rgb
                    ?: palette.lightVibrantSwatch?.rgb
                    ?: palette.mutedSwatch?.rgb
                    ?: palette.dominantSwatch?.rgb
            }.getOrNull()
        }
        rawAccentColor = extracted?.let { Color(it) }
    }

    val accentColor by animateColorAsState(
        targetValue = rawAccentColor?.let { accent ->
            Color(
                red = color.red * 0.70f + accent.red * 0.30f,
                green = color.green * 0.70f + accent.green * 0.30f,
                blue = color.blue * 0.70f + accent.blue * 0.30f,
                alpha = color.alpha,
            )
        } ?: color,
        animationSpec = tween(durationMillis = 600),
        label = "visualizer_accent",
    )

    val rawLevels = remember {
        mutableStateListOf(*PausedRestLevels.toTypedArray())
    }

    val animatedLevels: List<Animatable<Float, AnimationVector1D>> = remember {
        List(BAR_COUNT) { i -> Animatable(PausedRestLevels[i]) }
    }

    var lastCaptureUptimeMs by remember { mutableStateOf(0L) }
    var reactiveActive by remember { mutableStateOf(false) }

    val moving by rememberUpdatedState(isPlaying && LocalIslandOnScreen.current)
    val bands = rememberAudioBands(enabled = moving, bands = BAR_COUNT)
    LaunchedEffect(Unit) {
        snapshotFlow { bands.value }
            .collect { live ->
                if (live == null) return@collect
                lastCaptureUptimeMs = SystemClock.uptimeMillis()
                for (i in live.indices) {
                    rawLevels[i] = live[i].coerceIn(0.08f, 1f)
                }
            }
    }

    LaunchedEffect(Unit) {
        snapshotFlow { rawLevels.toList() to moving }
            .distinctUntilChanged()
            .collect { (targets, playing) ->
                val spec = if (playing && reactiveActive) BeatSpring else SettleSpring
                // Not awaited: a new capture retargets the bars before they settle.
                targets.forEachIndexed { index, target ->
                    launch {
                        animatedLevels[index].animateTo(target, animationSpec = spec)
                    }
                }
            }
    }

    // Idle motion is stepped, not animated each frame, and only while playing without a capture
    // signal. A paused chip holds still, so nothing requests frames and redraws the status bar.
    LaunchedEffect(moving, reactiveActive) {
        if (!moving) {
            PausedRestLevels.forEachIndexed { i, v -> rawLevels[i] = v }
            return@LaunchedEffect
        }
        if (reactiveActive) return@LaunchedEffect
        var high = false
        while (true) {
            for (i in 0 until BAR_COUNT) {
                val cfg = IdleConfigs[i]
                val up = if (i % 2 == 0) high else !high
                rawLevels[i] = if (up) cfg.maxLevel else cfg.minLevel
            }
            high = !high
            kotlinx.coroutines.delay(IDLE_STEP_MS)
        }
    }

    LaunchedEffect(moving) {
        if (!moving) {
            reactiveActive = false
            return@LaunchedEffect
        }
        while (true) {
            reactiveActive =
                (SystemClock.uptimeMillis() - lastCaptureUptimeMs) < STALE_SIGNAL_TIMEOUT_MS
            kotlinx.coroutines.delay(120L)
        }
    }

    val totalWidth = barWidth * BAR_COUNT + spacing * (BAR_COUNT - 1)

    Canvas(
        modifier =
            modifier
                .padding(start = startPadding)
                .size(width = totalWidth, height = maxBarHeight),
    ) {
        val barPx = barWidth.toPx()
        val spacingPx = spacing.toPx()
        val maxH = size.height
        val radius = CornerRadius(barPx / 2f, barPx / 2f)

        for (index in 0 until BAR_COUNT) {
            val level = animatedLevels[index].value.coerceIn(0.08f, 1f)

            val barH = maxH * level
            val left = index * (barPx + spacingPx)
            val top = maxH - barH

            val peakAlpha = (0.65f + level * 0.35f).coerceIn(0.65f, 1.00f)
            val rootAlpha = (0.22f + level * 0.18f).coerceIn(0.22f, 0.40f)

            val brush =
                Brush.verticalGradient(
                    colorStops =
                        arrayOf(
                            0f to accentColor.copy(alpha = peakAlpha * accentColor.alpha),
                            1f to color.copy(alpha = rootAlpha * color.alpha),
                        ),
                    startY = top,
                    endY = maxH,
                )

            drawRoundRect(
                brush = brush,
                topLeft = Offset(left, top),
                size = Size(barPx, barH),
                cornerRadius = radius,
            )
        }
    }
}
