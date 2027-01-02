// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.ui.media

import android.animation.ValueAnimator
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import kotlin.math.PI
import kotlin.math.sin

/** Whether the media card is on the page of the carousel that is shown. */
internal val LocalAxMediaPageCurrent = compositionLocalOf { true }

private const val WAVE_PERIOD = (2 * PI).toFloat()
private const val WAVE_PERIOD_MS = 1600

/**
 * A progress line, left to right, whose played part is a wave. The wave moves while [waving] on the
 * page that is shown, and flattens otherwise.
 */
@Composable
internal fun AxMediaProgressWave(
    progress: Float,
    waving: Boolean,
    color: Color,
    trackColor: Color,
    modifier: Modifier = Modifier,
) {
    val height = animateFloatAsState(if (waving) 1f else 0f, label = "AxMediaWaveHeight")
    var phase by remember { mutableFloatStateOf(0f) }
    // The shade stays composed while it is closed.
    var started by remember { mutableStateOf(false) }
    LifecycleStartEffect(Unit) {
        started = true
        onStopOrDispose { started = false }
    }
    val moving = waving && started && LocalAxMediaPageCurrent.current
    LaunchedEffect(moving) {
        if (moving && ValueAnimator.areAnimatorsEnabled()) {
            val start = phase % WAVE_PERIOD
            animate(
                initialValue = start,
                targetValue = start + WAVE_PERIOD,
                animationSpec = infiniteRepeatable(tween(WAVE_PERIOD_MS, easing = LinearEasing)),
            ) { value, _ ->
                phase = value
            }
        }
    }
    val path = remember { Path() }
    Canvas(modifier) {
        val end = size.width * progress.coerceIn(0f, 1f)
        val y = center.y
        val width = 3.dp.toPx()
        drawLine(trackColor, Offset(end, y), Offset(size.width, y), width, StrokeCap.Round)
        if (end <= 0f) return@Canvas
        val wavelength = 26.dp.toPx()
        val amplitude = minOf(3.dp.toPx(), y / 2).coerceAtLeast(1f)
        val steps = (end / 1.5.dp.toPx()).toInt().coerceAtLeast(1)
        val angle = phase
        path.reset()
        path.moveTo(0f, y)
        for (step in 1..steps) {
            val x = end * step / steps
            val taper = (minOf(x, end - x) / amplitude).coerceIn(0f, 1f)
            val wave = sin(x / wavelength * WAVE_PERIOD - angle)
            path.lineTo(x, y + wave * taper * amplitude * height.value)
        }
        drawPath(path, color, style = Stroke(width = width, cap = StrokeCap.Round))
    }
}
