/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.pipeline.battery.ui.composable

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.unit.LayoutDirection
import com.android.systemui.statusbar.pipeline.battery.shared.ui.BatteryColors
import com.android.systemui.statusbar.pipeline.battery.shared.ui.BatteryGlyph
import com.android.systemui.statusbar.pipeline.battery.shared.ui.BatteryLook
import com.android.systemui.statusbar.pipeline.battery.shared.ui.BatterySign
import com.android.systemui.statusbar.pipeline.battery.shared.ui.BatteryState

/**
 * The battery in the look of ColorOS, One UI or HyperOS. ColorOS and HyperOS have an outline without
 * the number and a filled shape with it, One UI has a capsule.
 *
 * All sizes are in dp as in those systems. [STYLED_BATTERY_HEIGHT] of them are as high as the
 * battery of AOSP, so these follow the size of the icons too. What is cut out needs a parent with an
 * offscreen layer, which [BatteryLayout] has.
 */
@Composable
fun StyledBatteryBody(
    look: BatteryLook,
    levelProvider: () -> Int?,
    glyphsProvider: () -> List<BatteryGlyph>,
    attribution: BatteryGlyph?,
    colorsProvider: () -> BatteryColors,
    contentDescription: String = "",
) {
    val level = levelProvider()
    val glyphs = glyphsProvider()
    val battery =
        remember(look, level, glyphs, attribution) { StyledBattery(look, level, glyphs, attribution) }
    Canvas(
        modifier = Modifier.layoutId(BatteryMeasurePolicy.LayoutId.FrameStyled(battery.width)),
        contentDescription = contentDescription,
    ) {
        val colors = colorsProvider()
        scale(size.height / STYLED_BATTERY_HEIGHT, pivot = Offset.Zero) {
            StyledBatteryPainter(
                    scope = this,
                    battery = battery,
                    tint = colors.attribution,
                    isOnDark = colors is BatteryColors.DarkTheme,
                    isRtl = layoutDirection == LayoutDirection.Rtl,
                )
                .draw()
        }
    }
}

/** The height of a [StyledBattery] with the space above and below it. */
const val STYLED_BATTERY_HEIGHT = 15f

/** What a styled battery shows, and how wide that is. */
class StyledBattery(
    val look: BatteryLook,
    level: Int?,
    val glyphs: List<BatteryGlyph>,
    attribution: BatteryGlyph?,
) {
    val state = look.state(level, attribution)
    val sign = look.sign(state, level)
    val filled = look.filled(level)
    val hasNumber = glyphs.isNotEmpty() && state != BatteryState.UNKNOWN

    val numberScale =
        when (look) {
            BatteryLook.COLOR_OS -> .8f
            BatteryLook.ONE_UI -> .88f
            BatteryLook.HYPER_OS -> .78f
        }

    val numberWidth =
        if (hasNumber) {
            numberScale * (glyphs.sumOf { it.width.toDouble() }.toFloat() + GAP * (glyphs.size - 1))
        } else {
            0f
        }

    /** The number has the place of the sign in ColorOS and HyperOS, so that one goes outside. */
    val isSignOutside = look != BatteryLook.ONE_UI && hasNumber && sign != null

    /** The battery without a sign next to it. */
    val bodyWidth =
        when (look) {
            BatteryLook.COLOR_OS -> 25f
            BatteryLook.HYPER_OS -> if (hasNumber) 23f else 22.6f
            BatteryLook.ONE_UI ->
                when {
                    !hasNumber || sign == null || sign == BatterySign.WARNING -> 24f
                    glyphs.size == 1 -> 24f
                    glyphs.size == 2 -> 30f
                    else -> 36f
                }
        }

    val width = if (isSignOutside) bodyWidth + SIGN_MARGIN + SIGN_SPACE else bodyWidth

    companion object {
        /** The space between two digits, before they are scaled. */
        const val GAP = .8f
        /** The space between the battery and a sign outside of it. */
        const val SIGN_MARGIN = 1.5f
        /** The space that a sign outside of the battery has. */
        const val SIGN_SPACE = 7f
    }
}

private class StyledBatteryPainter(
    private val scope: DrawScope,
    private val battery: StyledBattery,
    private val tint: Color,
    private val isOnDark: Boolean,
    private val isRtl: Boolean,
) {
    fun draw() =
        when (battery.look) {
            BatteryLook.COLOR_OS -> if (battery.hasNumber) drawColorOs() else drawColorOsOutline()
            BatteryLook.HYPER_OS -> if (battery.hasNumber) drawHyperOs() else drawHyperOsOutline()
            BatteryLook.ONE_UI -> drawOneUi()
        }

    /** The color of the level, null for the one of the icons. */
    private val stateColor: Color? =
        when (battery.look) {
            BatteryLook.COLOR_OS ->
                when (battery.state) {
                    BatteryState.LOW -> pick(0xFFEB493D, 0xFFEB3B2F)
                    BatteryState.POWER_SAVE -> pick(0xFFE5A100, 0xFFFFB200)
                    BatteryState.CHARGING,
                    BatteryState.PROTECTED -> pick(0xFF24B232, 0xFF00BD13)
                    else -> null
                }
            BatteryLook.HYPER_OS ->
                when (battery.state) {
                    BatteryState.LOW -> Color(0xFFFA382E)
                    BatteryState.POWER_SAVE -> Color(0xFFFF9F05)
                    BatteryState.CHARGING,
                    BatteryState.PROTECTED -> Color(0xFF1DCD3A)
                    else -> null
                }
            BatteryLook.ONE_UI -> if (battery.state == BatteryState.LOW) OneUiRed else null
        }

    private fun drawColorOs() {
        mirrored {
            drawPath(ColorOsShape, tint.copy(alpha = .3f))
            clipRect(right = battery.bodyWidth * battery.filled, bottom = STYLED_BATTERY_HEIGHT) {
                drawPath(ColorOsShape, stateColor ?: tint)
            }
            if (stateColor != null) {
                drawPath(ColorOsShape, tint.copy(alpha = .3f), style = Stroke(.6f))
            }
        }
        if (stateColor == null) {
            drawNumber(COLOR_OS_MIDDLE, Color.Black, BlendMode.Clear)
        } else {
            drawNumber(COLOR_OS_MIDDLE, Color.White)
        }
        drawSignOutside()
    }

    private fun drawColorOsOutline() {
        mirrored {
            drawPath(ColorOsFrame, tint, style = Stroke(.8f))
            drawPath(ColorOsCap, tint)
            drawLevel(Rect(2f, 3.5f, 21f, 11.5f), 2f)
        }
        drawSignInside(COLOR_OS_MIDDLE)
    }

    private fun drawHyperOs() {
        mirrored {
            drawPath(HyperOsShape, tint.copy(alpha = .4f))
            clipRect(right = battery.bodyWidth * battery.filled, bottom = STYLED_BATTERY_HEIGHT) {
                drawPath(HyperOsShape, stateColor ?: tint)
            }
        }
        if (stateColor == null) {
            // See-through, but not fully
            drawNumber(HYPER_OS_MIDDLE, Color.Black, BlendMode.Clear)
            drawNumber(HYPER_OS_MIDDLE, tint.copy(alpha = .1f))
        } else {
            drawNumber(HYPER_OS_MIDDLE, Color.White)
        }
        drawSignOutside()
    }

    private fun drawHyperOsOutline() {
        mirrored {
            drawPath(HyperOsFrame, tint, style = Stroke(1.03f))
            drawPath(HyperOsNub, tint)
            drawLevel(Rect(2.35f, 3.97f, 18.9f, 11.03f), 1.9f)
        }
        drawSignInside(HYPER_OS_OUTLINE_MIDDLE)
    }

    /** The level in an outline, which gets narrower and keeps its round corners. */
    private fun DrawScope.drawLevel(full: Rect, corner: Float) {
        drawRoundRect(
            color = stateColor ?: tint,
            topLeft = full.topLeft,
            size = Size(full.width * battery.filled, full.height),
            cornerRadius = CornerRadius(corner),
        )
    }

    private fun drawOneUi() {
        val width = battery.bodyWidth
        val isWarning = battery.sign == BatterySign.WARNING
        val fill = if (isOnDark) Color(0xE6FFFFFF) else Color(0x80000000)
        mirrored {
            val capsule = roundRect(0f, .5f, width, 14.5f, 7f)
            drawPath(capsule, if (isOnDark) Color(0x99FFFFFF) else Color(0x66000000))
            // Nearly empty, so that the red sign has a calm background
            clipRect(
                right = if (isWarning) width else width * battery.filled,
                bottom = STYLED_BATTERY_HEIGHT,
            ) {
                drawPath(capsule, stateColor.takeUnless { isWarning } ?: fill)
            }
        }

        val content = if (isOnDark) Color(0xFF4D4D52) else Color(0xFFE9E9EC)
        val sign = battery.sign
        val signColor = if (isWarning) OneUiRed else content
        when {
            sign == null -> drawNumber(width / 2f, content)
            !battery.hasNumber -> drawSign(sign, width / 2f, signColor)
            else -> {
                // The sign and the number are in the middle together, the sign comes first.
                val start = (width - ONE_UI_SIGN_SPACE - battery.numberWidth) / 2f
                drawSign(sign, start + ONE_UI_SIGN_SIZE / 2f, signColor)
                drawNumber(start + ONE_UI_SIGN_SPACE + battery.numberWidth / 2f, content)
            }
        }
    }

    private fun drawSignOutside() {
        val sign = battery.sign ?: return
        val middle =
            battery.bodyWidth + StyledBattery.SIGN_MARGIN + StyledBattery.SIGN_SPACE / 2f
        drawSign(sign, middle, tint)
    }

    /** In an outline, with some space between the sign and what is behind it. */
    private fun drawSignInside(middle: Float) {
        val sign = battery.sign ?: return
        drawSign(sign, middle, Color.Black, cutout = .9f)
        drawSign(sign, middle, tint)
    }

    /**
     * Draws [sign] around [middle]. With a [cutout] it clears the sign and as much around it
     * instead.
     */
    private fun drawSign(sign: BatterySign, middle: Float, color: Color, cutout: Float = 0f) {
        val isOneUi = battery.look == BatteryLook.ONE_UI
        when (sign) {
            BatterySign.BOLT -> {
                val (width, height) =
                    when {
                        isOneUi -> 6f to 8f
                        battery.look == BatteryLook.COLOR_OS -> 6.6f to 12f
                        battery.hasNumber -> 5.9f to 10.6f
                        else -> 6.5f to 11.8f
                    }
                val edge = if (isOneUi) .6f else .25f
                drawSignPath(bolt(width, height, edge), width, height, middle, color, edge, cutout)
            }
            BatterySign.LEAF -> drawSignPath(Leaf, 7f, 6f, middle, color, 0f, cutout)
            BatterySign.WARNING -> drawSignPath(Warning, 2f, 8.6f, middle, color, 0f, cutout)
            BatterySign.SHIELD -> drawGlyph(BatteryGlyph.Defend, middle, color, .9f, cutout)
            BatterySign.QUESTION -> drawGlyph(BatteryGlyph.Question, middle, color, .9f, cutout)
        }
    }

    private fun drawGlyph(
        glyph: BatteryGlyph,
        middle: Float,
        color: Color,
        size: Float,
        cutout: Float,
    ) {
        scope.at(middle, glyph.width * size, glyph.height * size) {
            scale(size, pivot = Offset.Zero) {
                if (cutout > 0f) {
                    drawCutout(glyph.path, cutout * 2f / size)
                } else {
                    drawPath(glyph.path, color)
                }
            }
        }
    }

    private fun drawSignPath(
        path: Path,
        width: Float,
        height: Float,
        middle: Float,
        color: Color,
        edge: Float,
        cutout: Float,
    ) {
        scope.at(middle, width, height) {
            if (cutout > 0f) {
                drawCutout(path, (edge + cutout) * 2f)
            } else {
                drawPath(path, color)
                if (edge > 0f) {
                    drawPath(path, color, style = Stroke(edge * 2f, join = StrokeJoin.Round))
                }
            }
        }
    }

    private fun DrawScope.drawCutout(path: Path, width: Float) {
        drawPath(path, Color.Black, blendMode = BlendMode.Clear)
        drawPath(
            path,
            Color.Black,
            style = Stroke(width, join = StrokeJoin.Round),
            blendMode = BlendMode.Clear,
        )
    }

    private fun drawNumber(
        middle: Float,
        color: Color,
        blendMode: BlendMode = BlendMode.SrcOver,
    ) {
        if (!battery.hasNumber) return
        val size = battery.numberScale
        var x = flip(middle) - battery.numberWidth / 2f
        for (glyph in battery.glyphs) {
            scope.translate(x, (STYLED_BATTERY_HEIGHT - glyph.height * size) / 2f) {
                scale(size, pivot = Offset.Zero) {
                    drawPath(glyph.path, color, blendMode = blendMode)
                }
            }
            x += (glyph.width + StyledBattery.GAP) * size
        }
    }

    /** Draws something of this size around [middle], in the middle of the height. */
    private fun DrawScope.at(
        middle: Float,
        width: Float,
        height: Float,
        block: DrawScope.() -> Unit,
    ) = translate(flip(middle) - width / 2f, (STYLED_BATTERY_HEIGHT - height) / 2f, block)

    /** The battery is mirrored in a layout from right to left, the numbers and signs are not. */
    private fun mirrored(block: DrawScope.() -> Unit) =
        scope.withTransform(
            { if (isRtl) scale(-1f, 1f, Offset(battery.width / 2f, 0f)) },
            block,
        )

    private fun flip(x: Float): Float = if (isRtl) battery.width - x else x

    private fun pick(onDark: Long, onLight: Long) = Color(if (isOnDark) onDark else onLight)
}

private val OneUiRed = Color(0xFFD93E36)
/** The sign and the space to the number. */
private const val ONE_UI_SIGN_SPACE = 10f
private const val ONE_UI_SIGN_SIZE = 9f

// The middle of the battery without the contact at its end
private const val COLOR_OS_MIDDLE = 11.5f
private const val HYPER_OS_MIDDLE = 10.8f
private const val HYPER_OS_OUTLINE_MIDDLE = 10.6f

private fun roundRect(left: Float, top: Float, right: Float, bottom: Float, corner: Float) =
    Path().apply { addRoundRect(RoundRect(left, top, right, bottom, CornerRadius(corner))) }

private val ColorOsCap by lazy { roundRect(23.67f, 5f, 25f, 10f, .66f) }
private val ColorOsShape by lazy { roundRect(0f, 1.5f, 23f, 13.5f, 4.6f).apply { addPath(ColorOsCap) } }
private val ColorOsFrame by lazy { roundRect(.4f, 1.9f, 22.6f, 13.1f, 4.2f) }

private val HyperOsShape by lazy {
    // One shape, as it is drawn half clear
    Path.combine(
        PathOperation.Union,
        roundRect(0f, 1.4f, 21.6f, 13.6f, 4.9f),
        roundRect(19f, 5.45f, 23f, 9.55f, 1.2f),
    )
}
private val HyperOsFrame by lazy { roundRect(.5f, 2.1f, 20.7f, 12.9f, 4.3f) }
private val HyperOsNub by lazy { roundRect(20.4f, 5.4f, 22.6f, 9.6f, 1.1f) }

/** A bolt that fills [width] by [height] once it is drawn with an edge of [edge]. */
private fun bolt(width: Float, height: Float, edge: Float): Path {
    val w = width - 2 * edge
    val h = height - 2 * edge
    return Path().apply {
        moveTo(edge + w * .66f, edge)
        lineTo(edge, edge + h * .585f)
        lineTo(edge + w * .44f, edge + h * .585f)
        lineTo(edge + w * .34f, edge + h)
        lineTo(edge + w, edge + h * .415f)
        lineTo(edge + w * .56f, edge + h * .415f)
        close()
    }
}

/** A leaf of 7 by 6 with its stem, and a notch for the vein. */
private val Leaf by lazy {
    val leaf =
        Path().apply {
            moveTo(7f, 0f)
            lineTo(4.2f, 0f)
            cubicTo(2.3f, 0f, 1.2f, 1.4f, 1.2f, 3f)
            cubicTo(1.2f, 3.5f, 1.25f, 3.8f, 1.4f, 4.2f)
            lineTo(3.9f, 2.5f)
            lineTo(4.3f, 3f)
            lineTo(2.2f, 4.9f)
            cubicTo(2.8f, 5.7f, 3.6f, 6f, 4.4f, 6f)
            cubicTo(6.2f, 6f, 7f, 4.6f, 7f, 2.7f)
            close()
        }
    val stem =
        Path().apply {
            moveTo(0f, 5.4f)
            lineTo(1.5f, 4.7f)
            lineTo(1.9f, 5.2f)
            lineTo(.2f, 6f)
            close()
        }
    leaf.apply { addPath(stem) }
}

/** An exclamation mark of 2 by 8.6. */
private val Warning by lazy {
    roundRect(0f, 0f, 2f, 5.7f, 1f).apply { addPath(roundRect(0f, 6.6f, 2f, 8.6f, 1f)) }
}
