/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.composefragment

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RuntimeShader
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.animation.LinearInterpolator

/**
 * The light of the ColorOS media card: a soft glow in the color of the album art along the edge of
 * the card, a lit rim, and a ripple that spreads from the album art when the art changes.
 */
internal class ColorOSCardLight : Drawable() {
    private val shader = RuntimeShader(SOURCE)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = this@ColorOSCardLight.shader }
    private var lit = false
    private var night = false
    private var rippleStart = 0L
    private val ripple =
        ValueAnimator.ofFloat(0f, 1f).apply {
            interpolator = LinearInterpolator()
            duration = RIPPLE_MS
            addUpdateListener { invalidateSelf() }
        }

    init {
        shader.setFloatUniform("uRadius", 0f)
        shader.setFloatUniform("uRippleOn", 0f)
        shader.setFloatUniform("uRippleCenter", 0f, 0f)
        shader.setFloatUniform("uRipple", 0f, 1f, 0f)
        shader.setFloatUniform("uEdgeDepth", EDGE_NEAR, EDGE_NEAR_END, EDGE_FAR, EDGE_FAR_END)
        shader.setFloatUniform("uEdgeReach", EDGE_NEAR_FULL, 1f, EDGE_FAR_FULL, 1f)
        shader.setFloatUniform("uEdgeAlpha", 0f, 0f)
        shader.setFloatUniform("uColor", 0f, 0f, 0f)
        shader.setFloatUniform("uGlowAlpha", 0f)
        shader.setFloatUniform("uGlowReach", 1f, 1f)
        setLit(false)
    }

    fun setCornerRadius(radius: Float) {
        shader.setFloatUniform("uRadius", radius)
        invalidateSelf()
    }

    fun setColor(color: Int, night: Boolean) {
        this.night = night
        shader.setFloatUniform(
            "uColor",
            Color.red(color) / 255f,
            Color.green(color) / 255f,
            Color.blue(color) / 255f,
        )
        shader.setFloatUniform("uGlowAlpha", if (night) GLOW_ALPHA_NIGHT else GLOW_ALPHA)
        shader.setFloatUniform(
            "uEdgeAlpha",
            if (night) EDGE_NEAR_ALPHA_NIGHT else EDGE_NEAR_ALPHA,
            EDGE_FAR_ALPHA,
        )
        setLit(true)
        fitToBounds()
        invalidateSelf()
    }

    fun playRipple(x: Float, y: Float) {
        shader.setFloatUniform("uRippleCenter", x, y)
        ripple.cancel()
        rippleStart = SystemClock.uptimeMillis()
        ripple.start()
        invalidateSelf()
    }

    fun clear() {
        ripple.cancel()
        setLit(false)
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        val rippling = ripple.isRunning
        if (!lit && !rippling) return
        if (!canvas.isHardwareAccelerated) return
        if (rippling) {
            val elapsed = SystemClock.uptimeMillis() - rippleStart
            val t = (elapsed.toFloat() / RIPPLE_MS).coerceIn(0f, 1f)
            val unit = designUnit()
            shader.setFloatUniform(
                "uRipple",
                RIPPLE_TRAVEL * t * unit,
                (RIPPLE_HALF_WIDTH + (RIPPLE_HALF_WIDTH_END - RIPPLE_HALF_WIDTH) * t) * unit,
                RIPPLE_ALPHA * (1f - t * t * t),
            )
        }
        shader.setFloatUniform("uRippleOn", if (rippling) 1f else 0f)
        canvas.drawRect(bounds, paint)
    }

    override fun onBoundsChange(bounds: Rect) {
        shader.setFloatUniform("uSize", bounds.width().toFloat(), bounds.height().toFloat())
        fitToBounds()
        invalidateSelf()
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private fun setLit(lit: Boolean) {
        this.lit = lit
        shader.setFloatUniform("uLit", if (lit) 1f else 0f)
    }

    /** The pixels for one of the card the sizes are made for. */
    private fun designUnit(): Float = (bounds.width() + bounds.height()) / (DESIGN_SIZE * 2f)

    private fun fitToBounds() {
        val width = bounds.width().toFloat()
        val height = bounds.height().toFloat()
        if (width <= 0f || height <= 0f) return
        val unit = designUnit()
        shader.setFloatUniform("uGlowReach", GLOW_REACH_SIDE * unit, GLOW_REACH_BOTTOM * unit)
        // The light covers the same part of the width whatever the height is.
        val scale = width / (width + height)
        shader.setFloatUniform(
            "uEdgeReach",
            EDGE_NEAR_FULL * scale,
            EDGE_NEAR_GONE * scale,
            EDGE_FAR_FULL * scale,
            EDGE_FAR_GONE * scale,
        )
    }

    private companion object {
        /** The width and height of the card on a screen of 1080 pixels. */
        const val DESIGN_SIZE = 483f

        const val GLOW_ALPHA = 0.4f
        const val GLOW_ALPHA_NIGHT = 0.5f
        /** How far the glow reaches into the card from the bottom and from a side. */
        const val GLOW_REACH_BOTTOM = 90f
        const val GLOW_REACH_SIDE = 36f
        /** How much of the glow there is at those edges. */
        const val GLOW_BOTTOM = 0.7f
        const val GLOW_SIDE = 0.2f

        const val EDGE_NEAR = 3f
        const val EDGE_NEAR_END = 23f
        const val EDGE_FAR = 2f
        const val EDGE_FAR_END = 4f
        const val EDGE_NEAR_ALPHA = 0.5f
        const val EDGE_NEAR_ALPHA_NIGHT = 0.3f
        const val EDGE_FAR_ALPHA = 0.2f
        const val EDGE_NEAR_FULL = 0.08f
        const val EDGE_NEAR_GONE = 0.41f
        const val EDGE_FAR_FULL = 0.08f
        const val EDGE_FAR_GONE = 0.33f
        /** The brighter light of the rim is in the middle of the bottom edge. */
        const val EDGE_AT = 0.5f
        const val EDGE_SHARPNESS = 2.2f

        const val RIPPLE_MS = 1667L
        const val RIPPLE_TRAVEL = 1000f
        const val RIPPLE_HALF_WIDTH = 260f
        const val RIPPLE_HALF_WIDTH_END = 200f
        const val RIPPLE_ALPHA = 0.3f

        val SOURCE =
            """
            uniform float2 uSize;
            uniform float uRadius;
            uniform float uLit;
            uniform float3 uColor;

            uniform float uGlowAlpha;
            uniform float2 uGlowReach;

            uniform float4 uEdgeDepth;
            uniform float4 uEdgeReach;
            uniform float2 uEdgeAlpha;

            uniform float uRippleOn;
            uniform float2 uRippleCenter;
            uniform float3 uRipple;

            ${ColorOSLightShaders.EDGE_DISTANCE}
            ${ColorOSLightShaders.EDGE_LIGHT}

            // Light that shines in from below the card, and a little from its sides.
            float glowAt(float2 p, float2 extent) {
                float2 near = clamp(
                    1.0 - float2(extent.x - abs(p.x), extent.y - p.y) / uGlowReach, 0.0, 1.0);
                near *= near;
                return 1.0 - (1.0 - $GLOW_SIDE * near.x) * (1.0 - $GLOW_BOTTOM * near.y);
            }

            // Hides the steps of a faint gradient.
            float grain(float2 xy) {
                return (fract(52.9829189 * fract(dot(xy, float2(0.06711056, 0.00583715)))) - 0.5)
                    / 128.0;
            }

            half4 main(float2 xy) {
                float2 extent = uSize * 0.5;
                float2 p = xy - extent;
                float inside =
                    -edgeDistance(p, extent, min(uRadius, min(extent.x, extent.y)));
                float cover = clamp(inside + 0.5, 0.0, 1.0);
                if (cover <= 0.0) {
                    return half4(0.0);
                }

                // How much of the color and of the white of the ripple there is.
                float colored = 0.0;
                float white = 0.0;
                if (uLit > 0.5) {
                    float glow = glowAt(p, extent) * uGlowAlpha;
                    colored = glow > 0.0 ? clamp(glow + grain(xy), 0.0, 1.0) : 0.0;
                }
                if (uRippleOn > 0.5) {
                    float off = (distance(p, uRippleCenter) - uRipple.x) / uRipple.y;
                    float crest = max(1.0 - off * off, 0.0);
                    white = crest * crest * uRipple.z;
                    colored *= 1.0 - white;
                }
                if (uLit > 0.5 && inside < max(uEdgeDepth.y, uEdgeDepth.w)) {
                    float2 light = uEdgeAlpha *
                        edgeLight(p, extent, inside, $EDGE_AT, uEdgeDepth, uEdgeReach, $EDGE_SHARPNESS);
                    float left = (1.0 - light.x) * (1.0 - light.y);
                    colored = colored * left + 1.0 - left;
                    white *= left;
                }
                return half4(half3(uColor * colored + white), half(colored + white)) * half(cover);
            }
            """
                .trimIndent()
    }
}
