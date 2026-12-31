// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.ui.compose

import android.view.View
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.util.lerp
import com.android.systemui.res.R
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** The side of the square the glyphs are laid out in. */
private const val GLYPH_UNITS = 24f
private const val STROKE_UNITS = 2f
private val GlyphCenter = Offset(GLYPH_UNITS / 2, GLYPH_UNITS / 2)
/** In units of a disc of [AUTO_DISC_UNITS]. */
private val AutoLetterStroke = Stroke(width = 1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
private val SpeakerCornerStroke = Stroke(1.2f, join = StrokeJoin.Round)
private val HeadbandStroke = Stroke(width = STROKE_UNITS)

/** The disc of a sun that turns, and the ends of its rays without their round caps. */
private const val TURNING_DISC = 5.7f
private const val TURNING_RAY_START = 8.1f
private const val TURNING_RAY_END = 9.9f

/** The radius of the disc of a sun that doesn't turn with the letter of automatic brightness. */
private const val AUTO_DISC_UNITS = 6.5f

/** The part of its range a slider is at. */
internal fun sliderGlyphLevel(value: Float, range: ClosedFloatingPointRange<Float>): Float {
    val span = range.endInclusive - range.start
    return if (span > 0f) ((value - range.start) / span).coerceIn(0f, 1f) else 0f
}

/**
 * The radius of the disc of a sun that doesn't turn in units of the glyph, [auto] being how far
 * automatic brightness is on.
 */
internal fun brightnessGlyphDisc(level: Float, auto: Float): Float =
    lerp(3.5f + level.coerceIn(0f, 1f), AUTO_DISC_UNITS, auto)

/** Where its rays start, further out around the larger disc of automatic brightness. */
internal fun brightnessGlyphRayStart(auto: Float): Float = 7f + 1.25f * auto

/** How far its rays reach from the center. */
internal fun brightnessGlyphRayEnd(level: Float, auto: Float = 0f): Float =
    7.5f + 2.5f * level.coerceIn(0f, 1f) + auto

/** How far a sun that turns is at a level: once around over the range, the other way if [isRtl]. */
internal fun brightnessGlyphRotation(level: Float, isRtl: Boolean = false): Float {
    val fraction = level.coerceIn(0f, 1f)
    return 360f * if (isRtl) 1f - fraction else fraction
}

/** Whether the volume slider is muted, which only its [icon] tells above the start of the range. */
internal fun volumeGlyphMuted(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    @DrawableRes icon: Int?,
): Boolean =
    value <= range.start ||
        icon == R.drawable.ic_volume_off ||
        icon == R.drawable.ic_volume_media_bt_mute ||
        icon == R.drawable.ic_volume_ringer_vibrate

/**
 * Whether the screen is right to left. Not the direction around a glyph, which a vertical slider
 * sets for itself.
 */
@Composable
private fun isScreenRtl(): Boolean =
    LocalConfiguration.current.layoutDirection == View.LAYOUT_DIRECTION_RTL

/** Draws in a centered square of [GLYPH_UNITS]. */
private inline fun DrawScope.inGlyphUnits(block: DrawScope.() -> Unit) {
    val side = size.minDimension
    translate((size.width - side) / 2, (size.height - side) / 2) {
        scale(side / GLYPH_UNITS, Offset.Zero, block)
    }
}

/** The A of automatic brightness in a disc of [AUTO_DISC_UNITS] around the center. */
private fun autoLetterPath(): Path =
    Path().apply {
        val (x, y) = GlyphCenter
        moveTo(x - 3.2f, y + 3.5f)
        lineTo(x, y - 4f)
        lineTo(x + 3.2f, y + 3.5f)
        moveTo(x - 2.2f, y + 1.2f)
        lineTo(x + 2.2f, y + 1.2f)
    }

/** Cuts the [letter] out of a disc of [radius], [amount] being how far it shows. */
private fun DrawScope.cutAutoLetter(letter: Path, radius: Float, amount: Float) {
    if (amount <= 0f) return
    scale(radius / AUTO_DISC_UNITS, GlyphCenter) {
        drawPath(
            letter,
            Color.Black.copy(alpha = amount),
            style = AutoLetterStroke,
            blendMode = BlendMode.DstOut,
        )
    }
}

/**
 * A sun that follows [level] the way of [icons], with an A in its disc and [autoColor] as far as
 * [auto] says. Both are only read while drawing.
 */
@Composable
internal fun AxBrightnessGlyph(
    icons: ModularSliderIcons,
    level: () -> Float,
    auto: () -> Float,
    autoColor: Color?,
    modifier: Modifier = Modifier,
) {
    val contentColor = LocalContentColor.current
    val isRtl = isScreenRtl()
    val letter = remember { autoLetterPath() }
    // The letter is cut out of this layer alone.
    Canvas(modifier.graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)) {
        val fraction = level().coerceIn(0f, 1f)
        val automatic = auto().coerceIn(0f, 1f)
        val color = autoColor?.let { lerp(contentColor, it, automatic) } ?: contentColor
        val turns = icons.isSunTurning
        val disc = if (turns) TURNING_DISC else brightnessGlyphDisc(fraction, automatic)
        val rayStart = if (turns) TURNING_RAY_START else brightnessGlyphRayStart(automatic)
        val rayEnd = if (turns) TURNING_RAY_END else brightnessGlyphRayEnd(fraction, automatic)
        val rotation = if (turns) brightnessGlyphRotation(fraction, isRtl) else 0f
        inGlyphUnits {
            drawCircle(color, disc, GlyphCenter)
            cutAutoLetter(letter, disc, automatic)
            repeat(8) { ray ->
                rotate(rotation + ray * 45f, GlyphCenter) {
                    drawLine(
                        color,
                        GlyphCenter + Offset(rayStart, 0f),
                        GlyphCenter + Offset(rayEnd, 0f),
                        STROKE_UNITS,
                        StrokeCap.Round,
                    )
                }
            }
        }
    }
}

internal enum class AxVolumeGlyphShape {
    NOTE,
    SPEAKER,
    HEADPHONES,
    BLUETOOTH;

    val hasWaves: Boolean
        get() = this == NOTE || this == SPEAKER
}

/** The waves and the mute mark of a volume glyph on the way to their level. */
@Stable
internal class AxVolumeGlyphState(
    val icons: ModularSliderIcons,
    initialWaves: List<Float>,
    isMuted: Boolean,
) {
    val waves = initialWaves.map { Animatable(it) }
    val noteShift = Animatable(icons.noteShift(initialWaves))
    val mute = Animatable(if (isMuted) 1f else 0f)

    suspend fun animateTo(targets: List<Float>, isMuted: Boolean) {
        coroutineScope {
            var order = 0
            waves.forEachIndexed { i, wave ->
                val target = targets[i]
                if (wave.value != target) {
                    val appears = target > wave.value
                    val spec = icons.waveSpec(targets, appears, if (appears) order++ else 0)
                    launch { wave.animateTo(target, spec) }
                }
            }
            launch { noteShift.animateTo(icons.noteShift(targets), icons.shiftSpec()) }
            launch { mute.animateTo(if (isMuted) 1f else 0f, icons.muteSpec(isMuted)) }
        }
    }
}

/** Follows [level], but shows the first one after [isReady] without an animation. */
@Composable
internal fun rememberAxVolumeGlyphState(
    icons: ModularSliderIcons,
    level: Float,
    isMuted: Boolean,
    isReady: Boolean,
): AxVolumeGlyphState {
    val waves = icons.waves(if (isMuted) 0f else level)
    val state = remember(icons, isReady) { AxVolumeGlyphState(icons, waves, isMuted) }
    LaunchedEffect(state, waves, isMuted) { state.animateTo(waves, isMuted) }
    return state
}

/**
 * The arcs around [origin] on the center line, and how far the speaker is moved aside for them, in
 * units of the glyph.
 */
private class WaveLayout(
    val origin: Float,
    val radii: List<Float>,
    val angle: Float,
    strokeWidth: Float,
    val speakerShift: Float,
) {
    val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)
}

private val TwoWaves = WaveLayout(12f, listOf(4f, 8f), 45f, STROKE_UNITS, 1.1f)
private val ThreeWaves = WaveLayout(9.4f, listOf(4.4f, 7.6f, 10.8f), 42f, 1.8f, 0f)

/** How far a note is moved aside for the waves, in units of the glyph. */
private const val NOTE_SHIFT = 4f

private fun speakerPath(): Path =
    Path().apply {
        moveTo(2.5f, 9.6f)
        lineTo(5.7f, 9.6f)
        lineTo(10f, 5.7f)
        lineTo(10f, 18.3f)
        lineTo(5.7f, 14.4f)
        lineTo(2.5f, 14.4f)
        close()
    }

/** A volume icon with the waves and the mute mark of [state], which are only read while drawing. */
@Composable
internal fun AxVolumeGlyph(
    shape: AxVolumeGlyphShape,
    state: AxVolumeGlyphState,
    modifier: Modifier = Modifier,
) {
    val contentColor = LocalContentColor.current
    val isRtl = isScreenRtl()
    val painter =
        when (shape) {
            AxVolumeGlyphShape.NOTE -> painterResource(R.drawable.ic_music_note)
            AxVolumeGlyphShape.BLUETOOTH -> painterResource(R.drawable.ic_volume_media_bt)
            else -> null
        }
    val speaker = remember { speakerPath() }
    val color = contentColor.copy(alpha = 1f)
    val tint = remember(color) { ColorFilter.tint(color) }
    // The mute mark cuts into this layer alone, whose alpha also covers parts that overlap.
    Canvas(
        modifier.graphicsLayer(
            alpha = contentColor.alpha,
            compositingStrategy = CompositingStrategy.Offscreen,
        )
    ) {
        val side = size.minDimension
        if (painter != null) {
            // The note itself is not mirrored, it only changes sides.
            val shift = if (shape.hasWaves) NOTE_SHIFT * state.noteShift.value else 0f
            val aside = shift * side / GLYPH_UNITS * if (isRtl) 1f else -1f
            translate((size.width - side) / 2 + aside, (size.height - side) / 2) {
                with(painter) { draw(Size(side, side), colorFilter = tint) }
            }
        }
        inGlyphUnits {
            val mute = state.mute.value
            scale(if (isRtl) -1f else 1f, 1f, GlyphCenter) {
                val layout = if (state.waves.size > 2) ThreeWaves else TwoWaves
                if (shape == AxVolumeGlyphShape.SPEAKER) {
                    translate(left = layout.speakerShift) {
                        drawPath(speaker, color)
                        // Rounds the corners.
                        drawPath(speaker, color, style = SpeakerCornerStroke)
                    }
                }
                if (shape.hasWaves) drawWaves(color, layout, state)
                if (!state.icons.isMuteSlash) drawMuteCross(color, mute.coerceIn(0f, 1f))
            }
            if (shape == AxVolumeGlyphShape.HEADPHONES) drawHeadphones(color)
            if (state.icons.isMuteSlash) drawMuteSlash(color, mute)
        }
    }
}

private fun DrawScope.drawWaves(color: Color, layout: WaveLayout, state: AxVolumeGlyphState) {
    state.waves.forEachIndexed { i, wave ->
        val amount = wave.value.coerceIn(0f, 1f)
        if (amount > 0f) {
            val radius = layout.radii[i] * lerp(state.icons.waveStartSize, 1f, amount)
            drawArc(
                color = color.copy(alpha = amount),
                startAngle = -layout.angle,
                sweepAngle = layout.angle * 2,
                useCenter = false,
                topLeft = Offset(layout.origin - radius, GlyphCenter.y - radius),
                size = Size(radius * 2, radius * 2),
                style = layout.stroke,
            )
        }
    }
}

private fun DrawScope.drawHeadphones(color: Color) {
    drawArc(
        color = color,
        startAngle = 180f,
        sweepAngle = 180f,
        useCenter = false,
        topLeft = Offset(4f, 4.5f),
        size = Size(16f, 16f),
        style = HeadbandStroke,
    )
    val cup = Size(4.4f, 8f)
    val corner = CornerRadius(1.8f)
    drawRoundRect(color, Offset(3f, 12.5f), cup, corner)
    drawRoundRect(color, Offset(GLYPH_UNITS - 3f - cup.width, 12.5f), cup, corner)
}

/** A cross where the waves are while not muted. */
private fun DrawScope.drawMuteCross(color: Color, amount: Float) {
    if (amount <= 0f) return
    val middle = GlyphCenter + Offset(6f, 0f)
    val arm = 3f * amount
    val tint = color.copy(alpha = amount)
    val down = Offset(arm, arm)
    val up = Offset(arm, -arm)
    drawLine(tint, middle - down, middle + down, STROKE_UNITS, StrokeCap.Round)
    drawLine(tint, middle - up, middle + up, STROKE_UNITS, StrokeCap.Round)
}

/** A slash that grows from the top left and leaves a gap to what is under it. */
private fun DrawScope.drawMuteSlash(color: Color, amount: Float) {
    if (amount <= 0f) return
    val start = Offset(4.2f, 4.2f)
    // Can go past its end on a spring, for which there is room.
    val end = start + Offset(15.6f, 15.6f) * amount
    drawLine(color, start, end, STROKE_UNITS * 2.2f, StrokeCap.Round, blendMode = BlendMode.Clear)
    drawLine(color, start, end, STROKE_UNITS, StrokeCap.Round)
}
