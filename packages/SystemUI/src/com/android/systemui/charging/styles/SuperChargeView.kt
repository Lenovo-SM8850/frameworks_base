/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.charging.styles

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** A ring with the level in it, which the light of the charger flows into. */
class SuperChargeView(context: Context) : ChargingStyleView(context) {

    override val durationMs = 5200L

    private val k get() = min(width / 150f, height / 300f)
    private val core =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            color = GREEN
        }
    private val hot =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            color = HOT
        }
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val inner = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tip = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = HOT }
    private val streak =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(-1f, 0f, 0f, 0f, STREAK, STREAK_AT, Shader.TileMode.CLAMP)
        }
    private val number =
        Paint(percentPaint).apply {
            textAlign = Paint.Align.LEFT
            setCosFont(400)
        }
    private val sign = Paint(number)
    private val ring = RectF()
    private val period = FloatArray(STREAKS) { 1500f + 900f * hash(it, 1) }
    private val flight = FloatArray(STREAKS) { 700f + 350f * hash(it, 2) }
    private val delay = FloatArray(STREAKS) { 250f + it * 115f + 60f * hash(it, 3) }
    // The level as it is shown: what is before its digits, the digits and what is after them.
    private var shown = ""
    private var before = ""
    private var digits = ""
    private var after = ""
    private var cx = 0f
    private var cy = 0f
    private var rr = 0f

    init {
        labelPaint.setCosFont(500)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val k = k
        cx = w / 2f
        cy = h / 2f
        rr = 34f * k
        if (rr <= 0f) return
        ring.set(cx - rr, cy - rr, cx + rr, cy + rr)
        core.strokeWidth = 1.6f * k
        hot.strokeWidth = 0.45f * k
        halo.strokeWidth = 14f * k
        val edge = rr + 7f * k
        halo.shader =
            RadialGradient(
                cx,
                cy,
                edge,
                intArrayOf(CLEAR, CLEAR, HALO, CLEAR),
                floatArrayOf(0f, (rr - 7f * k) / edge, rr / edge, 1f),
                Shader.TileMode.CLAMP,
            )
        inner.shader = RadialGradient(cx, cy, rr, INNER, INNER_AT, Shader.TileMode.CLAMP)
        number.textSize = min(dp(DIGITS_DP), rr * DIGITS_IN_RING)
        sign.textSize = number.textSize * SIGN_DP / DIGITS_DP
    }

    override fun drawFrame(canvas: Canvas) {
        if (rr <= 0f) return
        val k = k
        val sp = tempo(1f, 1.5f, 2.1f)
        val thick = dp(1.3f)
        val mid = dp(2.6f)
        val wide = dp(5f)
        var hit = 0f
        for (i in 0 until STREAKS) {
            val pd = period[i] / sp
            val run = t - delay[i]
            if (run <= 0f) continue
            val n = floor(run / pd)
            val p = (run - n * pd) * sp / flight[i]
            if (p >= 1f) continue
            val seed = n.toInt() * 7 + 3
            val ang = (if (i % 2 == 0) 180f else 0f) + (hash(i, seed) - 0.5f) * 76f
            val far = (66f + 16f * hash(i, seed + 1)) * k
            val dist = far + (0.7f * rr - far) * p * p
            val fade = min(1f, p * 5f) * ((dist - 0.8f * rr) / (0.35f * rr)).coerceIn(0f, 1f)
            if (fade <= 0f) continue
            hit += max(0f, 1f - abs(dist - rr) / (0.3f * rr))
            val len = (14f + 12f * hash(i, seed + 2)) * k * (0.55f + 0.9f * p * p)
            val a = ang * DEG
            canvas.save()
            canvas.translate(cx + dist * cos(a), cy + dist * sin(a))
            canvas.rotate(ang + 180f)
            canvas.save()
            canvas.scale(len, 1f)
            streak.alpha = (45 * fade).roundToInt()
            canvas.drawRect(-1f, -wide, 0f, wide, streak)
            streak.alpha = (100 * fade).roundToInt()
            canvas.drawRect(-1f, -mid, 0f, mid, streak)
            streak.alpha = (255 * fade).roundToInt()
            canvas.drawRect(-1f, -thick, 0f, thick, streak)
            canvas.restore()
            tip.alpha = streak.alpha
            canvas.drawCircle(0f, 0f, thick * 1.25f, tip)
            canvas.restore()
        }
        val lit = ramp(300f, 900f)
        if (lit > 0f) {
            inner.alpha = (255 * lit).roundToInt()
            canvas.drawCircle(cx, cy, rr, inner)
        }
        val drawn = easeInOut(ramp(150f, 850f))
        if (drawn > 0f) {
            val sweep = 360f * drawn
            val pulse = 0.62f + 0.38f * min(1f, hit) + 0.08f * sin(TAU * sp * t / 1400f)
            halo.alpha = (255 * drawn * min(1f, pulse)).roundToInt()
            canvas.drawArc(ring, -90f, sweep, false, halo)
            canvas.drawArc(ring, -90f, sweep, false, core)
            canvas.drawArc(ring, -90f, sweep, false, hot)
        }
        val pop = spring(ramp(450f, 900f))
        if (pop > 0f) {
            canvas.save()
            canvas.translate(cx, cy)
            canvas.scale(pop, pop)
            drawLevel(canvas, percentText(counted(720f, 2400f)), min(1f, pop))
            canvas.restore()
        }
        drawLabel(canvas, cx, cy + rr + 7f * k + dp(28f), dp(16f), ramp(840f, 1320f))
    }

    /** The digits in the middle, with a smaller sign on the side where the language has it. */
    private fun drawLevel(canvas: Canvas, text: String, a: Float) {
        if (text != shown) {
            shown = text
            val first = text.indexOfFirst { it.isDigit() }.coerceAtLeast(0)
            val end = text.indexOfLast { it.isDigit() } + 1
            before = text.substring(0, first)
            digits = text.substring(first, max(first, end))
            after = text.substring(max(first, end))
        }
        val beforeWidth = sign.measureText(before)
        val digitsWidth = number.measureText(digits)
        var x = -(beforeWidth + digitsWidth + sign.measureText(after)) / 2f
        val baseline = -(number.ascent() + number.descent()) / 2f
        number.alpha = (255 * a).roundToInt()
        sign.alpha = number.alpha
        canvas.drawText(before, x, baseline, sign)
        x += beforeWidth
        canvas.drawText(digits, x, baseline, number)
        x += digitsWidth
        canvas.drawText(after, x, baseline, sign)
    }

    /** OPPO Sans where it is installed, or the closest font there is, as CosFont of SystemUI. */
    private fun Paint.setCosFont(weight: Int) {
        val own = Typeface.create("opposans", Typeface.NORMAL)
        if (own != Typeface.DEFAULT) {
            typeface = Typeface.create(own, weight, false)
        } else {
            typeface = Typeface.create("google-sans-flex", Typeface.NORMAL)
            setFontVariationSettings("'wght' ${weight - 18}, 'wdth' 96")
        }
    }

    private fun spring(x: Float): Float {
        val y = x - 1f
        return 1f + 2.2f * y * y * y + 1.2f * y * y
    }

    private companion object {
        const val STREAKS = 14
        // The sizes of ColorOS 17, and the most that 100% takes of the radius on a small screen.
        const val DIGITS_DP = 64f
        const val SIGN_DP = 22f
        const val DIGITS_IN_RING = 0.72f
        const val TAU = 6.2831855f
        const val DEG = 0.017453292f
        const val GREEN = 0xFF36E0A0.toInt()
        const val HOT = 0xFFD2FFEC.toInt()
        const val HALO = 0x9936E0A0.toInt()
        const val CLEAR = 0x0036E0A0
        val INNER = intArrayOf(0x4036E0A0, 0x1436E0A0, CLEAR)
        val INNER_AT = floatArrayOf(0f, 0.65f, 1f)
        val STREAK = intArrayOf(CLEAR, 0xB336E0A0.toInt(), 0xFF8CFFCF.toInt())
        val STREAK_AT = floatArrayOf(0f, 0.7f, 1f)

        fun hash(i: Int, s: Int): Float {
            var h = i * 374761393 + s * 668265263
            h = (h xor (h ushr 13)) * 1274126177
            return ((h xor (h ushr 16)) and 0xFFFFFF) / 16777216f
        }
    }
}
