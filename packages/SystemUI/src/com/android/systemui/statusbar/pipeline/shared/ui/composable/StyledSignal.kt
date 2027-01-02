/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.pipeline.shared.ui.composable

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import com.android.systemui.statusbar.pipeline.shared.ui.SignalBars
import com.android.systemui.statusbar.pipeline.shared.ui.SignalMark

/** Draws [bars] over the whole area, and the sign of their system for a phone without service. */
internal fun DrawScope.drawSignalBars(
    bars: SignalBars,
    level: Int,
    mark: SignalMark,
    color: Color,
) = inBarUnits {
    bars.heights.forEachIndexed { index, height ->
        drawBar(bars, index, SignalBars.HEIGHT, height, level, color)
    }
    if (mark == SignalMark.NO_SERVICE) drawNoService(bars, color)
}

/** The same for two SIMs, the active one on top. */
internal fun DrawScope.drawStackedSignalBars(
    bars: SignalBars,
    primaryLevel: Int,
    secondaryLevel: Int,
    mark: SignalMark,
    color: Color,
) = inBarUnits {
    // The tallest bar reaches the top.
    val bottom = bars.stackedHeights.last()
    bars.stackedHeights.forEachIndexed { index, height ->
        drawBar(bars, index, bottom, height, primaryLevel, color)
        drawBar(bars, index, SignalBars.HEIGHT, bars.dotHeight, secondaryLevel, color)
    }
    if (mark == SignalMark.NO_SERVICE) drawNoService(bars, color)
}

private fun DrawScope.inBarUnits(block: DrawScope.() -> Unit) =
    scale(size.height / SignalBars.HEIGHT, pivot = Offset.Zero, block)

private fun DrawScope.drawBar(
    bars: SignalBars,
    index: Int,
    bottom: Float,
    height: Float,
    level: Int,
    color: Color,
) =
    drawRoundRect(
        color = if (level > index) color else color.copy(alpha = color.alpha * bars.offAlpha),
        topLeft = Offset(index * (bars.barWidth + bars.gap), bottom - height),
        size = Size(bars.barWidth, height),
        cornerRadius = CornerRadius(bars.corner),
    )

private fun DrawScope.drawNoService(bars: SignalBars, color: Color) {
    when (bars) {
        // A cross over the short bars
        SignalBars.COLOR_OS_FOUR,
        SignalBars.COLOR_OS_FIVE -> drawCross(length = 4f, thickness = 1.3f, color)
        SignalBars.HYPER_OS_FOUR,
        SignalBars.HYPER_OS_FIVE -> drawCross(length = 5.2f, thickness = 1.5f, color)
        // A line through the icon, as pale as the bars and with some space above it
        SignalBars.ONE_UI_FOUR,
        SignalBars.ONE_UI_FIVE -> {
            val start = Offset(.75f, .75f)
            val end = Offset(bars.width - .75f, SignalBars.HEIGHT - .75f)
            val space = Offset(1.2f, -1.2f)
            drawLine(Color.Black, start + space, end + space, 2.2f, blendMode = BlendMode.Clear)
            drawLine(Color.Black, start, end, 1.5f, StrokeCap.Round, blendMode = BlendMode.Clear)
            val pale = color.copy(alpha = color.alpha * bars.offAlpha)
            drawLine(pale, start, end, 1.5f, StrokeCap.Round)
        }
    }
}

private fun DrawScope.drawCross(length: Float, thickness: Float, color: Color) {
    val near = thickness / 2f
    val far = length - near
    drawLine(color, Offset(near, near), Offset(far, far), thickness, StrokeCap.Round)
    drawLine(color, Offset(far, near), Offset(near, far), thickness, StrokeCap.Round)
}
