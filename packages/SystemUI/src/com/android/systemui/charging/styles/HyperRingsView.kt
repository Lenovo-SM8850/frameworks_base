/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.charging.styles

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RuntimeShader
import android.graphics.Typeface
import kotlin.math.min
import kotlin.math.roundToInt

/** Blue rings that spread from the middle of the screen around a large thin level. */
class HyperRingsView(context: Context) : ChargingStyleView(context) {

    override val durationMs = 6500L
    override val scrimAlpha = 0.4f
    override val scrimMs = 1400f

    private val shader = RuntimeShader(RINGS)
    private val rings = Paint().apply { shader = this@HyperRingsView.shader }
    private val digits =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create(Typeface.SANS_SERIF, 200, false)
            fontFeatureSettings = "tnum"
        }
    private val bolt = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glyph =
        Path().apply {
            moveTo(0.62f, 0f)
            lineTo(0f, 0.56f)
            lineTo(0.45f, 0.56f)
            lineTo(0.36f, 1f)
            lineTo(1f, 0.41f)
            lineTo(0.54f, 0.41f)
            close()
        }

    // These go to their new values over time when the speed is only known later.
    private var last = 0f
    private var energy = 0f
    private var lifted = 0f
    private var sinceFast = 0f

    override fun drawFrame(canvas: Canvas) {
        // Sizes are those for a screen of 1080 pixels.
        val s = min(width, height) / 1080f
        if (s <= 0f) return
        val step = (t - last).coerceAtLeast(0f)
        last = t
        energy = approach(energy, tempo(0f, 0.6f, 1f), step / 2000f)
        lifted = approach(lifted, if (speed == SPEED_NORMAL) 0f else 1f, step / 500f)
        sinceFast = if (speed == SPEED_NORMAL) 0f else sinceFast + step

        val cx = width / 2f
        val cy = height / 2f
        shader.setFloatUniform("center", cx, cy)
        shader.setFloatUniform("unit", s)
        shader.setFloatUniform("time", t / 1000f)
        shader.setFloatUniform("energy", energy)
        shader.setFloatUniform("shown", ramp(0f, 1400f))
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), rings)

        val up = easeOut(lifted)
        val size = 188f * s * (1f - 0.15f * up)
        drawLevel(canvas, cx, cy - (10f + 60f * up) * s, size, easeOut(ramp(0f, 800f)))
        if (sinceFast <= 0f) return

        val ink = if (speed == SPEED_SUPER) AMBER else Color.WHITE
        val seen = (sinceFast / 300f).coerceIn(0f, 1f)
        labelPaint.color = ink
        val strength = if (speed == SPEED_SUPER) 1f / LABEL_ALPHA else 0.55f / LABEL_ALPHA
        drawLabel(canvas, cx, cy + 82f * s, (if (speed == SPEED_SUPER) 44f else 36f) * s, seen * strength)

        val pop = overshoot((sinceFast / 500f).coerceIn(0f, 1f))
        val h = 70f * s * pop
        bolt.color = ink
        canvas.save()
        canvas.translate(cx - h * BOLT_WIDTH / 2f, cy + 275f * s - h / 2f)
        canvas.scale(h * BOLT_WIDTH, h)
        canvas.drawPath(glyph, bolt)
        canvas.restore()
    }

    /** The level with a small percent sign, on whichever side the language has it. */
    private fun drawLevel(canvas: Canvas, x: Float, middle: Float, size: Float, a: Float) {
        val text = percentText(level)
        val from = text.indexOfFirst(Char::isDigit)
        val to = text.indexOfLast(Char::isDigit) + 1
        if (from < 0) return
        digits.alpha = (255 * a).roundToInt()
        digits.textSize = size
        val number = digits.measureText(text, from, to)
        val baseline = middle + 0.36f * size
        digits.textSize = size * SIGN
        val before = digits.measureText(text, 0, from)
        val after = digits.measureText(text, to, text.length)
        var left = x - (before + number + after) / 2f
        canvas.drawText(text, 0, from, left, baseline, digits)
        left += before
        canvas.drawText(text, to, text.length, left + number, baseline, digits)
        digits.textSize = size
        canvas.drawText(text, from, to, left, baseline, digits)
    }

    private fun approach(from: Float, to: Float, by: Float) =
        if (from < to) min(to, from + by) else (from - by).coerceAtLeast(to)

    private fun overshoot(x: Float): Float {
        val y = x - 1f
        return 1f + 2.7f * y * y * y + 1.7f * y * y
    }

    private companion object {
        const val SIGN = 0.34f
        const val BOLT_WIDTH = 0.66f
        const val LABEL_ALPHA = 0.85f
        const val AMBER = 0xFFFFCC00.toInt()

        /** A ring that stays around the level, waves that leave it, and dots for fast chargers. */
        const val RINGS =
            """
            uniform float2 center;
            uniform float unit;
            uniform float time;
            uniform float energy;
            uniform float shown;

            float hash(float n) { return fract(sin(n * 91.345) * 4378.54); }

            float wave(float d, float phase) {
                float r = mix(210.0, 1500.0, phase);
                float x = (d - r) / (34.0 + 0.07 * r);
                return exp(-x * x) * (1.0 - phase) * (1.0 - phase) * smoothstep(0.0, 0.12, phase);
            }

            half4 main(float2 p) {
                float2 q = (p - center) / unit;
                float d = length(q);
                float ring = smoothstep(185.0, 245.0, d) * (1.0 - smoothstep(240.0, 470.0, d));
                float phase = fract(time * 0.6);
                float waves = wave(d, phase) + wave(d, fract(phase + 0.5));
                float light = ring * (0.42 + 0.4 * energy) + waves * (0.3 + 0.35 * energy);

                float turn = atan(q.y, q.x) / 6.2831853 + 0.5;
                float cell = floor(turn * 56.0);
                float at = fract(time * (0.16 + 0.12 * hash(cell)) + hash(cell + 7.0));
                float2 spot = float2((fract(turn * 56.0) - 0.3 - 0.4 * hash(cell + 3.0)) * d * 0.1122,
                                    d - mix(235.0, 640.0, at));
                float dots = energy * (1.0 - smoothstep(1.5, 4.5, length(spot)))
                        * smoothstep(0.0, 0.1, at) * (1.0 - at);

                float a = clamp((light + dots) * shown, 0.0, 1.0);
                half3 blue = mix(half3(0.20, 0.40, 0.90), half3(0.50, 0.78, 1.0),
                                 half(clamp(ring * (0.35 + 0.65 * energy) + dots, 0.0, 1.0)));
                return half4(blue * half(a), half(a));
            }
            """
    }
}
