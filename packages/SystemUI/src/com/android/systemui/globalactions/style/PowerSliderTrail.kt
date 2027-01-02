/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.globalactions.style

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp

/**
 * One of the arrows that run from the knob towards an end of the slider, over and over. They leave
 * one after the other, and the last one is the nearest to the knob and the brightest. The times are
 * parts of a round, [from] and [to] are the distances from the middle in dp.
 */
private class TrailArrow(
    val start: Float,
    val peak: Float,
    val end: Float,
    val from: Float,
    val to: Float,
    val alpha: Float,
) {
    fun alphaAt(time: Float): Float =
        when {
            time <= start || time >= end -> 0f
            time < peak -> alpha * (time - start) / (peak - start)
            else -> alpha * (end - time) / (end - peak)
        }

    fun distanceAt(time: Float): Float {
        val part = TrailEasing.transform(((time - start) / (end - start)).coerceIn(0f, 1f))
        return from + (to - from) * part
    }
}

/** How far the arrows are in their round, from 0 to 1. It rests at 1 without animations. */
@Composable
internal fun powerSliderTrailTime(): State<Float> =
    rememberInfiniteTransition(label = "trail")
        .animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(TRAIL_MILLIS, easing = LinearEasing)),
            label = "trail",
        )

/** Draws the arrows of a slider of any length, which has [scale] of the usual one. */
internal class PowerSliderTrail(
    density: Density,
    private val isVertical: Boolean,
    private val scale: Float,
) {
    private val stroke =
        with(density) {
            Stroke(ArrowStroke.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        }
    private val toStart = arrow(density, -1)
    private val toEnd = arrow(density, 1)

    private fun arrow(density: Density, sign: Int): Path =
        with(density) {
            val half = ArrowWidth.toPx() / 2
            val tip = sign * ArrowHeight.toPx() / 2
            Path().apply {
                if (isVertical) {
                    moveTo(-half, -tip)
                    lineTo(0f, tip)
                    lineTo(half, -tip)
                } else {
                    moveTo(-tip, -half)
                    lineTo(tip, 0f)
                    lineTo(-tip, half)
                }
            }
        }

    /** Draws the arrows that run to the left or the top, or to the other end of the slider. */
    fun DrawScope.draw(time: Float, isToStart: Boolean, alpha: Float) {
        for (arrow in TrailArrows) {
            val arrowAlpha = arrow.alphaAt(time) * alpha
            if (arrowAlpha <= 0f) continue
            val distance = arrow.distanceAt(time).dp.toPx() * scale * if (isToStart) -1 else 1
            translate(
                center.x + if (isVertical) 0f else distance,
                center.y + if (isVertical) distance else 0f,
            ) {
                drawPath(
                    if (isToStart) toStart else toEnd,
                    Color.White,
                    alpha = arrowAlpha,
                    style = stroke,
                )
            }
        }
    }
}

/** As in ColorOS 17, where a round has 60 frames. */
private val TrailArrows =
    listOf(
        TrailArrow(0f, 20 / 60f, 52 / 60f, from = 58.8f, to = 85.2f, alpha = .09f),
        TrailArrow(5 / 60f, 24 / 60f, 56 / 60f, from = 50f, to = 76.4f, alpha = .17f),
        TrailArrow(10 / 60f, 28 / 60f, 1f, from = 41.2f, to = 67.6f, alpha = .26f),
    )
private val TrailEasing = CubicBezierEasing(.33f, 0f, .67f, 1f)
private const val TRAIL_MILLIS = 1000
private val ArrowWidth = 12.dp
private val ArrowHeight = 6.dp
private val ArrowStroke = 1.6.dp
