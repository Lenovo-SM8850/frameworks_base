/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.charging.styles

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import android.view.animation.PathInterpolator
import java.util.Locale
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The capsule that One UI shows at the bottom of the lock screen: the level fills it in colors that
 * turn around in it, which depend on the speed of the charger.
 */
class OneUiCapsuleView(context: Context) : ChargingStyleView(context) {

    override val durationMs = 3600L

    override val scrimAlpha = 0f

    // Small and at the bottom, it is in the way of nothing.
    override val endsOnTouch = false

    private val rtl = resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
    private val share = if (resources.configuration.smallestScreenWidthDp >= 600) .389f else .588f
    private val percentFirst = Locale.getDefault().language in setOf("he", "iw", "tr", "eu", "ur")

    private val pill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = PILL }
    private val blobs =
        Array(COLORS.size) { s -> Array(BLOBS.size) { glow(COLORS[s][it], .55f, .5f) } }
    private val light = glow(Color.WHITE, .5f, .4f)
    private val badge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = INK }
    private val digits =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = INK
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, 600, false)
            textSize = dp(30f)
            setShadowLayer(dp(2.3f), 0f, 0f, SHADOW)
        }
    private val sign =
        Paint(digits).apply {
            textAlign = Paint.Align.LEFT
            textSize = dp(20f)
        }
    private val signWidth = sign.measureText("%")
    private val rise = Rect().let { digits.getTextBounds("0", 0, 1, it); -it.top / 2f }
    private val numbers = Array(101) { String.format(Locale.getDefault(), "%d", it) }
    private val shape = Path()
    private val level1 = badge(fast = false)
    private val level2 = badge(fast = true)
    private val box = RectF()

    private val settle = PathInterpolator(.33f, 0f, .1f, 1f)
    private val soft = PathInterpolator(.33f, 0f, .67f, 1f)
    private val flow = PathInterpolator(.22f, .16f, 0f, 1f)
    private val count = PathInterpolator(.17f, .17f, 0f, 1f)
    private val turn = PathInterpolator(.4f, 0f, .04f, .63f)

    override fun drawFrame(canvas: Canvas) {
        val h = dp(CAP)
        val w = min(width, height) * share
        val cx = width / 2f
        val cy = height - dp(LIFT)
        val out = ramp(LEAVE, LEAVE + 300f)
        val a = ramp(0f, 220f) * (1f - out)
        if (a <= 0f) return
        val grow = spring(ramp(0f, 480f)) * (1f - .3f * easeInOut(out))
        val hw = w * (0.42f + 0.58f * grow) / 2f
        val hh = h * (0.62f + 0.38f * grow) / 2f
        box.set(cx - hw, cy - hh, cx + hw, cy + hh)
        pill.alpha = (Color.alpha(PILL) * a).roundToInt()
        canvas.drawRoundRect(box, hh, hh, pill)

        canvas.save()
        if (rtl) canvas.scale(-1f, 1f, cx, cy)
        drawLevel(canvas, a)
        canvas.restore()

        val moved = settle.getInterpolation(ramp(0f, 1700f))
        val scale = 1.05f - .05f * moved
        val lift = dp(3.4f) * (moved - 1f)
        val badgeAlpha = soft.getInterpolation(ramp(0f, 600f)) * a
        if (badgeAlpha > 0f) {
            val x = box.left + 2f * hw * .057f + dp(BADGE)
            badge.alpha = (255 * badgeAlpha).roundToInt()
            canvas.save()
            canvas.translate(if (rtl) 2f * cx - x else x, cy + lift)
            canvas.scale(scale, scale)
            canvas.drawPath(if (speed == SPEED_NORMAL) level1 else level2, badge)
            canvas.restore()
        }
        val textAlpha = soft.getInterpolation(ramp(200f, 600f)) * a
        if (textAlpha <= 0f) return
        val from = max(level - 12, 0)
        val shown = from + ((level - from) * count.getInterpolation(ramp(0f, 1000f))).roundToInt()
        val n = numbers[shown.coerceIn(0, 100)]
        val ink = (255 * textAlpha).roundToInt()
        digits.alpha = ink
        sign.alpha = ink
        canvas.save()
        canvas.translate(cx, cy + lift)
        canvas.scale(scale, scale)
        canvas.drawText(n, 0f, rise, digits)
        val side = digits.measureText(n) / 2f
        canvas.drawText("%", if (percentFirst) -side - signWidth else side, rise, sign)
        canvas.restore()
    }

    /** The colors from the start of the capsule to the level, behind an edge that calms down. */
    private fun drawLevel(canvas: Canvas, a: Float) {
        val bw = box.width()
        val reach = bw * level / 100f * flow.getInterpolation(ramp(0f, 1350f))
        if (reach <= 0f) return
        val late = 1f - count.getInterpolation(ramp(0f, 2000f))
        val edge = box.left + reach * (1f - .18f * late)
        val swing = bw * .035f * late
        canvas.save()
        shape.rewind()
        shape.addRoundRect(box, box.height() / 2f, box.height() / 2f, Path.Direction.CW)
        canvas.clipPath(shape)
        shape.rewind()
        shape.moveTo(box.left, box.top)
        for (i in 0..EDGE_STEPS) {
            val y = i / EDGE_STEPS.toFloat()
            val wave = sin(2f * PI.toFloat() * (1.3f * y - t / 1400f))
            shape.lineTo(edge + swing * wave, box.top + box.height() * y)
        }
        shape.lineTo(box.left, box.bottom)
        shape.close()
        canvas.clipPath(shape)

        val kind = blobs[speed.coerceIn(0, blobs.size - 1)]
        val alpha = (255 * a).roundToInt()
        // The colors move in with the level, as if they were painted on what slides in.
        val unit = bw / UNITS
        val slide = box.left + reach - bw
        canvas.drawColor(
            Color.argb(
                alpha,
                Color.red(COLORS[speed.coerceIn(0, COLORS.size - 1)][BASE]),
                Color.green(COLORS[speed.coerceIn(0, COLORS.size - 1)][BASE]),
                Color.blue(COLORS[speed.coerceIn(0, COLORS.size - 1)][BASE]),
            )
        )
        canvas.save()
        canvas.translate(slide + 480f * unit, box.centerY())
        canvas.rotate(360f * turn.getInterpolation(ramp(0f, 2000f)) + 24f * ramp(2000f, 3600f))
        for (i in BLOBS.indices) {
            val blob = BLOBS[i]
            drawGlow(canvas, kind[i], blob[0] * unit, blob[1] * unit, blob[2] * unit, alpha)
        }
        canvas.restore()
        val shine = .8f * min(ramp(0f, 500f), 1f - ramp(1000f, 2300f))
        if (shine > 0f) {
            drawGlow(
                canvas,
                light,
                slide + 87f * unit,
                box.centerY() - 187f * unit,
                500f * unit,
                (alpha * shine).roundToInt(),
            )
        }
        canvas.restore()
    }

    private fun drawGlow(canvas: Canvas, paint: Paint, x: Float, y: Float, r: Float, alpha: Int) {
        paint.alpha = alpha
        canvas.save()
        canvas.translate(x, y)
        canvas.scale(r, r)
        canvas.drawCircle(0f, 0f, 1f, paint)
        canvas.restore()
    }

    /** A paint for a circle with a radius of 1 that fades out, with [alpha] at [stop]. */
    private fun glow(color: Int, stop: Float, alpha: Float): Paint {
        val rgb = color and 0xFFFFFF
        val half = ((255 * alpha).roundToInt() shl 24) or rgb
        return Paint().apply {
            shader =
                RadialGradient(
                    0f,
                    0f,
                    1f,
                    intArrayOf(color, half, rgb),
                    floatArrayOf(0f, stop, 1f),
                    Shader.TileMode.CLAMP,
                )
        }
    }

    /** A disc with a bolt cut out of it, or with two for a [fast] charger. */
    private fun badge(fast: Boolean): Path =
        Path().apply {
            fillType = Path.FillType.EVEN_ODD
            addCircle(0f, 0f, dp(BADGE), Path.Direction.CW)
            if (fast) {
                addBolt(dp(2.3f), dp(-1.5f), dp(.85f))
                addBolt(dp(-6.2f), dp(4.6f), dp(.44f))
            } else {
                addBolt(0f, 0f, dp(.93f))
            }
        }

    private fun Path.addBolt(x: Float, y: Float, s: Float) {
        moveTo(x + 1.5f * s, y - 10f * s)
        lineTo(x - 7.5f * s, y + 2f * s)
        lineTo(x - 0.5f * s, y + 2f * s)
        lineTo(x - 1.5f * s, y + 10f * s)
        lineTo(x + 7.5f * s, y - 2f * s)
        lineTo(x + 0.5f * s, y - 2f * s)
        close()
    }

    private fun spring(x: Float): Float {
        val y = x - 1f
        return 1f + 2.2f * y * y * y + 1.2f * y * y
    }

    private companion object {
        const val CAP = 64f
        const val LIFT = 56f
        const val BADGE = 16f
        const val LEAVE = 3300f
        const val EDGE_STEPS = 12
        const val PILL = 0xFF4E5871.toInt()
        const val INK = 0xFFFAFAFF.toInt()
        const val SHADOW = 0x1A000000

        /** The width of the capsule in the units of [BLOBS]. */
        const val UNITS = 848f
        /** The color in [COLORS] that is below the others. */
        const val BASE = 1

        /** Where the colors are around the middle they turn around, and their radius. */
        val BLOBS =
            arrayOf(
                floatArrayOf(40f, 400f, 462f),
                floatArrayOf(-320f, 70f, 756f),
                floatArrayOf(200f, -20f, 630f),
                floatArrayOf(40f, -290f, 420f),
            )
        /** The colors of a normal, a fast and a super fast charger. */
        val COLORS =
            arrayOf(
                intArrayOf(
                    0xFF6982CE.toInt(),
                    0xFF348EC5.toInt(),
                    0xFF18DB83.toInt(),
                    0xFFC9DE90.toInt(),
                ),
                intArrayOf(
                    0xFF8171CF.toInt(),
                    0xFF347BC7.toInt(),
                    0xFF1FE3DF.toInt(),
                    0xFFA1E4A3.toInt(),
                ),
                intArrayOf(
                    0xFFC46ED1.toInt(),
                    0xFF6961D1.toInt(),
                    0xFF0FA3FF.toInt(),
                    0xFF7DE5C6.toInt(),
                ),
            )
    }
}
