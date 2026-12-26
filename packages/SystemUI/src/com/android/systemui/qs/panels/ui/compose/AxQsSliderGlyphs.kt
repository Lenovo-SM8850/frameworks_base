// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.ui.compose

import androidx.compose.foundation.Canvas
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.LayoutDirection
import com.android.systemui.res.R

/** The side of the square the glyphs are laid out in. */
private const val GLYPH_UNITS = 24f
private const val STROKE_UNITS = 2f

/** The part of its range a slider is at. */
internal fun sliderGlyphLevel(value: Float, range: ClosedFloatingPointRange<Float>): Float {
    val span = range.endInclusive - range.start
    return if (span > 0f) ((value - range.start) / span).coerceIn(0f, 1f) else 0f
}

/** How far the rays of the sun reach from its center, in units of the glyph. */
internal fun brightnessGlyphRayEnd(level: Float): Float = 7.5f + 2.5f * level.coerceIn(0f, 1f)

/** The number of waves of the volume glyph at a level. */
internal fun volumeGlyphWaves(level: Float): Float =
    when {
        level < 1f / 3 -> 0f
        level < 2f / 3 -> 1f
        else -> 2f
    }

/** A sun whose rays grow with [level], which is only read while drawing. */
@Composable
internal fun AxBrightnessGlyph(level: () -> Float, modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier) {
        val unit = size.minDimension / GLYPH_UNITS
        val fraction = level().coerceIn(0f, 1f)
        drawCircle(color, (3.5f + fraction) * unit)
        val start = center + Offset(7f * unit, 0f)
        val end = center + Offset(brightnessGlyphRayEnd(fraction) * unit, 0f)
        repeat(8) { ray ->
            rotate(ray * 45f) {
                drawLine(color, start, end, STROKE_UNITS * unit, StrokeCap.Round)
            }
        }
    }
}

internal enum class AxVolumeGlyphShape {
    NOTE,
    SPEAKER,
}

/**
 * A note or a speaker followed by up to two [waves], or by a cross as far as [cross] says while
 * muted. Both are only read while drawing.
 */
@Composable
internal fun AxVolumeGlyph(
    shape: AxVolumeGlyphShape,
    waves: () -> Float,
    cross: () -> Float,
    modifier: Modifier = Modifier,
) {
    val color = LocalContentColor.current
    val note = painterResource(R.drawable.ic_music_note)
    val speaker = remember { Path() }
    val lines = remember { Path() }
    Canvas(modifier) {
        val unit = size.minDimension / GLYPH_UNITS
        val mirror = if (layoutDirection == LayoutDirection.Rtl) -1f else 1f
        if (shape == AxVolumeGlyphShape.NOTE) {
            // The note itself is not mirrored, it only changes sides.
            translate(left = -4f * unit * mirror) {
                with(note) { draw(size, colorFilter = ColorFilter.tint(color)) }
            }
        }
        scale(mirror, 1f) {
            if (shape == AxVolumeGlyphShape.SPEAKER) {
                speaker.reset()
                speaker.moveTo(3f * unit, 9f * unit)
                speaker.lineTo(7f * unit, 9f * unit)
                speaker.lineTo(12f * unit, 4f * unit)
                speaker.lineTo(12f * unit, 20f * unit)
                speaker.lineTo(7f * unit, 15f * unit)
                speaker.lineTo(3f * unit, 15f * unit)
                speaker.close()
                drawPath(speaker, color)
            }
            val stroke = Stroke(width = STROKE_UNITS * unit, cap = StrokeCap.Round)
            repeat(2) { wave ->
                val amount = (waves() - wave).coerceIn(0f, 1f)
                if (amount > 0f) {
                    val radius = (4f * (wave + 1) - 1.5f * (1f - amount)) * unit
                    drawArc(
                        color = color.copy(alpha = color.alpha * amount),
                        startAngle = -45f,
                        sweepAngle = 90f,
                        useCenter = false,
                        topLeft = center - Offset(radius, radius),
                        size = Size(radius * 2, radius * 2),
                        style = stroke,
                    )
                }
            }
            val muted = cross().coerceIn(0f, 1f)
            if (muted > 0f) {
                val middle = center + Offset(6f * unit, 0f)
                val arm = 3f * muted * unit
                lines.reset()
                lines.moveTo(middle.x - arm, middle.y - arm)
                lines.lineTo(middle.x + arm, middle.y + arm)
                lines.moveTo(middle.x + arm, middle.y - arm)
                lines.lineTo(middle.x - arm, middle.y + arm)
                drawPath(lines, color.copy(alpha = color.alpha * muted), style = stroke)
            }
        }
    }
}
