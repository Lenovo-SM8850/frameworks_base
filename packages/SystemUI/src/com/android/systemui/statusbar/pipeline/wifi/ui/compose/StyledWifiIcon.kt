/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.pipeline.wifi.ui.compose

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import com.android.systemui.statusbar.pipeline.wifi.ui.model.WifiSignal
import com.android.systemui.style.SystemStyle
import kotlin.math.asin
import kotlin.math.sin

/**
 * The Wi-Fi icon of another system, as high as its signal bars. Its sizes are in dp, in an area that
 * is [HEIGHT] high.
 */
enum class WifiShape(val width: Float, internal val offAlpha: Float) {
    /** A wedge and three arcs, with small round corners. */
    COLOR_OS(width = 16f, offAlpha = .3f),
    /** A dot and three thin arcs with round ends. */
    ONE_UI(width = 14.2f, offAlpha = .4f),
    /** A wedge and two thick arcs. */
    HYPER_OS(width = 16f, offAlpha = .4f);

    /** What the icon is made of, from the bottom to the top. */
    internal val parts: List<WifiPart> by lazy {
        when (this) {
            COLOR_OS ->
                listOf(
                    wedge(12.3f, 2.57f, 42f, .5f),
                    arc(12.3f, 3.9f, 5.82f, 42f, .5f),
                    arc(12.3f, 7.15f, 9.07f, 42f, .5f),
                    arc(12.3f, 10.4f, 12.3f, 42f, .5f),
                )
            ONE_UI ->
                listOf(
                    dot(9.4f, 1f),
                    line(9.6f, 3.29f, 48f, 1.5f),
                    line(9.6f, 6.09f, 46.3f, 1.5f),
                    line(9.6f, 8.84f, 46f, 1.5f),
                )
            HYPER_OS ->
                listOf(
                    wedge(12.2f, 3.92f, 43f, .45f),
                    arc(12.2f, 5.6f, 7.95f, 43f, .45f),
                    arc(12.2f, 9.63f, 11.99f, 43f, .45f),
                )
        }
    }

    /** How many parts are lit for a [level] from 0 to 4. */
    fun litParts(level: Int): Int =
        when (this) {
            COLOR_OS,
            ONE_UI -> level.coerceIn(0, 4)
            // It has one level less. The two in the middle are the same, as in the stock icon.
            HYPER_OS -> if (level <= 2) level.coerceAtLeast(0) else (level - 1).coerceAtMost(3)
        }

    /** An arc between two circles around a point at [centerY], with round corners. */
    private fun arc(centerY: Float, inner: Float, outer: Float, angle: Float, corner: Float) =
        WifiPart(sector(centerY, inner, outer, angle, corner), corner * 2f)

    private fun wedge(centerY: Float, radius: Float, angle: Float, corner: Float) =
        WifiPart(sector(centerY, 0f, radius, angle, corner), corner * 2f)

    private fun line(centerY: Float, radius: Float, angle: Float, thickness: Float) =
        WifiPart(
            Path().apply { addArc(circle(centerY, radius), UP - angle, angle * 2f) },
            thickness,
            isFilled = false,
        )

    private fun dot(centerY: Float, radius: Float) =
        WifiPart(Path().apply { addOval(circle(centerY, radius)) }, 0f)

    /**
     * The part of a ring up to [angle] on both sides, smaller by [corner] on every side. A line with
     * round corners around it gives it its full size.
     */
    private fun sector(
        centerY: Float,
        inner: Float,
        outer: Float,
        angle: Float,
        corner: Float,
    ): Path {
        val far = outer - corner
        val farAngle = angle - degrees(asin(corner / far))
        return Path().apply {
            arcTo(circle(centerY, far), UP - farAngle, farAngle * 2f, forceMoveTo = true)
            if (inner > 0f) {
                val near = inner + corner
                val nearAngle = angle - degrees(asin(corner / near))
                arcTo(circle(centerY, near), UP + nearAngle, -nearAngle * 2f, forceMoveTo = false)
            } else {
                lineTo(width / 2f, centerY - corner / sin(Math.toRadians(angle.toDouble())).toFloat())
            }
            close()
        }
    }

    private fun circle(centerY: Float, radius: Float) = Rect(Offset(width / 2f, centerY), radius)

    private fun degrees(radians: Float) = Math.toDegrees(radians.toDouble()).toFloat()

    companion object {
        const val HEIGHT = 12f
        private const val UP = 270f

        /** The shape of [style], null for the stock one. */
        fun of(style: SystemStyle): WifiShape? =
            when (style) {
                SystemStyle.STOCK -> null
                SystemStyle.COLOR_OS -> COLOR_OS
                SystemStyle.ONE_UI -> ONE_UI
                SystemStyle.HYPER_OS -> HYPER_OS
            }
    }
}

/** A part of a [WifiShape], filled and with a line of [edge] around it. */
internal class WifiPart(val path: Path, val edge: Float, val isFilled: Boolean = true)

/** Draws [signal] as [shape], in the color of the icons next to it. */
@Composable
fun StyledWifiIcon(
    shape: WifiShape,
    signal: WifiSignal,
    height: Dp,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    val color = LocalContentColor.current
    Canvas(
        modifier
            .width(height * (shape.width / WifiShape.HEIGHT))
            .height(height)
            // For what is cleared and replaced below
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
        contentDescription = contentDescription ?: "",
    ) {
        scale(size.height / WifiShape.HEIGHT, pivot = Offset.Zero) {
            val lit = shape.litParts(signal.level)
            shape.parts.forEachIndexed { index, part ->
                drawPart(
                    part,
                    if (index < lit) color else color.copy(alpha = color.alpha * shape.offAlpha),
                )
            }
            if (!signal.hasInternet) drawNoInternet(shape, color)
        }
    }
}

/** The line around a part lies over its fill, so it replaces the color instead of adding to it. */
private fun DrawScope.drawPart(part: WifiPart, color: Color) {
    if (part.isFilled) drawPath(part.path, color, blendMode = BlendMode.Src)
    if (part.edge > 0f) {
        drawPath(
            part.path,
            color,
            style = Stroke(part.edge, cap = StrokeCap.Round, join = StrokeJoin.Round),
            blendMode = BlendMode.Src,
        )
    }
}

/** An exclamation mark at the lower end. One UI has space for it, the others cut the arcs. */
private fun DrawScope.drawNoInternet(shape: WifiShape, color: Color) {
    if (shape == WifiShape.ONE_UI) {
        drawPill(12.7f, 5.4f, 1.35f, 3.7f, color)
        drawPill(12.6f, 9.5f, 1.5f, 1.5f, color)
        return
    }
    drawPill(12.4f, 2.2f, 5f, 11f, Color.Black, BlendMode.Clear)
    drawPill(13.3f, 3.1f, 1.9f, 5.2f, color)
    drawPill(13.3f, 9.6f, 1.9f, 1.9f, color)
}

private fun DrawScope.drawPill(
    left: Float,
    top: Float,
    width: Float,
    height: Float,
    color: Color,
    blendMode: BlendMode = BlendMode.SrcOver,
) =
    drawRoundRect(
        color,
        Offset(left, top),
        Size(width, height),
        CornerRadius(minOf(width, height) / 2f),
        blendMode = blendMode,
    )
