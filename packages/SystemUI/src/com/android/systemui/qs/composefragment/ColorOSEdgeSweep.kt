/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.composefragment

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.view.animation.PathInterpolator

/**
 * A light that runs once around the edge of the ColorOS media card when the track changes: a soft
 * glow and a thin line rise on the edge, travel round it and fade out. Drawn over the card, in
 * white.
 */
internal class ColorOSEdgeSweep {
    private val glow = Layer(GLOW_SHARPNESS, GLOW_REACH)
    private val line = Layer(LINE_SHARPNESS, LINE_REACH)
    private var startTurn = 0.25f

    fun setStartAngle(turn: Float) {
        startTurn = turn
    }

    fun setProgress(progress: Float) {
        val turn =
            if (progress < TRAVEL_END) startTurn + (1f - startTurn) * ease(progress / TRAVEL_END)
            else 1f

        val glowLevel =
            when {
                progress < RISE_END -> ease(progress / RISE_END)
                progress < HOLD_END -> 1f
                progress < TRAVEL_END -> 1f - ease((progress - HOLD_END) / (TRAVEL_END - HOLD_END))
                else -> 0f
            }
        glow.set(turn, GLOW_BAND, GLOW_BAND, GLOW_NEAR_ALPHA * glowLevel, GLOW_FAR_ALPHA * glowLevel)

        val lineLevel =
            when {
                progress < RISE_END -> ease(progress / RISE_END)
                progress < HOLD_END -> 1f
                else -> 1f - ease((progress - HOLD_END) / (1f - HOLD_END))
            }
        val lineWidth =
            when {
                progress < RISE_END -> LINE_THIN + ease(progress / RISE_END) * LINE_GROWTH
                progress < HOLD_END -> LINE_THIN + LINE_GROWTH
                progress < NARROW_END ->
                    LINE_THIN + LINE_GROWTH -
                        ease((progress - HOLD_END) / (NARROW_END - HOLD_END)) * LINE_GROWTH
                else -> LINE_THIN
            }
        line.set(turn, LINE_INSET, lineWidth, lineLevel, lineLevel)
    }

    /**
     * With [capsule] the ends are half circles, as the island has, and [cornerRadius] is not used.
     */
    fun draw(
        canvas: Canvas,
        width: Int,
        height: Int,
        cornerRadius: Float,
        capsule: Boolean = false,
    ) {
        if (width <= 0 || height <= 0) return
        glow.draw(canvas, width.toFloat(), height.toFloat(), cornerRadius, capsule)
        line.draw(canvas, width.toFloat(), height.toFloat(), cornerRadius, capsule)
    }

    private class Layer(sharpness: Float, reach: FloatArray) {
        private val shader = RuntimeShader(SOURCE)
        private val paint = Paint().apply { shader = this@Layer.shader }

        init {
            shader.setFloatUniform("uSharpness", sharpness)
            shader.setFloatUniform("uReach", reach)
        }

        fun set(turn: Float, inset: Float, width: Float, nearAlpha: Float, farAlpha: Float) {
            shader.setFloatUniform("uAt", turn)
            shader.setFloatUniform("uDepth", inset, inset + width, inset, inset + width)
            shader.setFloatUniform("uAlpha", nearAlpha.coerceIn(0f, 1f), farAlpha.coerceIn(0f, 1f))
        }

        fun draw(canvas: Canvas, width: Float, height: Float, radius: Float, capsule: Boolean) {
            shader.setFloatUniform("uSize", width, height)
            val half = minOf(width, height) / 2f
            shader.setFloatUniform("uCorner", if (capsule) half else radius.coerceIn(0f, half))
            canvas.drawRect(0f, 0f, width, height, paint)
        }
    }

    companion object {
        const val DURATION_MS = 1200

        private val EASE = PathInterpolator(0.33f, 0f, 0.67f, 1f)

        private fun ease(t: Float) = EASE.getInterpolation(t)

        private const val RISE_END = 0.125f
        private const val HOLD_END = 0.5f
        private const val NARROW_END = 0.683f
        private const val TRAVEL_END = 0.833f

        private const val GLOW_BAND = 60f
        private const val GLOW_NEAR_ALPHA = 0.4f
        private const val GLOW_FAR_ALPHA = 0.5f
        private val GLOW_REACH = floatArrayOf(0f, 0.4f, 0f, 0.3f)
        private const val GLOW_SHARPNESS = 2.4f

        private const val LINE_INSET = 1f
        private const val LINE_THIN = 2f
        private const val LINE_GROWTH = 10f
        private val LINE_REACH = floatArrayOf(0f, 0.2f, 0f, 0.1f)
        private const val LINE_SHARPNESS = 2.6f

        private const val ANTI_ALIAS = 2f

        private val SOURCE =
            """
            uniform float2 uSize;
            uniform float uCorner;
            uniform float uAt;
            uniform float4 uDepth;
            uniform float4 uReach;
            uniform float2 uAlpha;
            uniform float uSharpness;

            ${ColorOSLightShaders.EDGE_DISTANCE}
            ${ColorOSLightShaders.EDGE_LIGHT}

            half4 main(float2 xy) {
                float2 extent = uSize * 0.5;
                float2 p = xy - extent;
                float inside = -edgeDistance(p, extent, uCorner);
                if (inside <= 0.0 || inside >= max(uDepth.y, uDepth.w)) {
                    return half4(0.0);
                }
                float2 light = edgeLight(p, extent, inside, uAt, uDepth, uReach, uSharpness);
                float cover = min(inside / $ANTI_ALIAS, 1.0);
                return half4(half(min(dot(light, uAlpha), 1.0) * cover));
            }
            """
                .trimIndent()
    }
}
