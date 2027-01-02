/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.statusbar.quickactions.dynamicisland.media.ui.compose

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RuntimeShader

/** The conic light that follows the progress of the ColorOS media card seek bar. */
internal class SeekLight {
    data class Shape(
        val height: Float,
        val heightFalloff: Float,
        val coneK: Float,
        val secondConeK: Float,
        val w0: Float,
        val alpha1: Float,
        val alpha2: Float,
    )

    private val shader = RuntimeShader(SOURCE)
    private val paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = this@SeekLight.shader
            blendMode = BlendMode.SCREEN
        }
    private var height = 0.1f
    private var heightFalloff = 0f

    init {
        setColor(Color.WHITE)
        setShape(Shape(0.1f, 0f, 0f, 0f, 0.008f, 0f, 0f))
    }

    fun setColor(color: Int) {
        shader.setFloatUniform(
            "uColor",
            Color.red(color) / 255f,
            Color.green(color) / 255f,
            Color.blue(color) / 255f,
        )
    }

    fun setShape(shape: Shape) {
        height = shape.height
        heightFalloff = shape.heightFalloff
        shader.setFloatUniform("uCones", shape.coneK, shape.secondConeK)
        shader.setFloatUniform("uAlphas", shape.alpha1, shape.alpha2)
        shader.setFloatUniform("uHeadWidth", shape.w0)
    }

    fun draw(
        canvas: Canvas,
        trackStart: Float,
        centerY: Float,
        length: Float,
        fraction: Float,
        rtl: Boolean,
    ) {
        if (length <= 0f) return
        val grown = if (fraction <= GROW_UNTIL) (fraction / (GROW_UNTIL + 0.01f)).coerceIn(0f, 1f) else 1f
        val width = PADDING * 2f + length
        shader.setFloatUniform("uSize", width, LIGHT_HEIGHT)
        shader.setFloatUniform("uTrack", fraction, length)
        shader.setFloatUniform("uReach", height * grown, heightFalloff * grown)
        shader.setFloatUniform("uRtl", if (rtl) 1f else 0f)
        val save = canvas.save()
        canvas.translate(trackStart - PADDING, centerY - LIGHT_HEIGHT / 2f)
        canvas.drawRect(0f, 0f, width, LIGHT_HEIGHT, paint)
        canvas.restoreToCount(save)
    }

    private companion object {
        const val LIGHT_HEIGHT = 450f
        const val PADDING = 300f
        const val GROW_UNTIL = 0.2f
        /** The length that the sizes of a [Shape] are parts of. */
        const val UNIT = 500f
        const val HEAD_FADE = 15f
        const val GAIN = 1.7f

        val SOURCE =
            """
            uniform float2 uSize;
            uniform float2 uTrack;
            uniform float2 uReach;
            uniform float2 uCones;
            uniform float2 uAlphas;
            uniform float uHeadWidth;
            uniform float uRtl;
            uniform float3 uColor;

            const float UNIT = $UNIT;

            // A beam that is as wide as the head and opens towards the start of the track.
            float beam(float behind, float across, float opening) {
                float a = across / (uHeadWidth * UNIT + opening * behind + 0.01);
                float side = max(1.0 - a * a * 0.25, 0.0);
                side *= side;
                return side * side;
            }

            half4 main(float2 xy) {
                float head = uSize.x * 0.5 + (uTrack.x - 0.5) * uTrack.y;
                float behind = (head - xy.x) * (1.0 - 2.0 * uRtl);
                float weight = uAlphas.x + uAlphas.y;
                float end = uReach.x * UNIT;
                if (behind <= 0.0 || behind >= end || weight <= 0.0) {
                    return half4(0.0);
                }

                // Fades out towards the end of the tail, and a bit with the distance from the head.
                float fade = pow(1.0 - behind / end, max(1.0 / max(uReach.y, 0.01), 0.8));
                float far = 1.0 + behind / UNIT;
                fade *= min(behind / $HEAD_FADE, 1.0) / (far * far);

                float across = abs(xy.y - uSize.y * 0.5);
                float light = dot(
                    float2(beam(behind, across, uCones.x), beam(behind, across, uCones.y)),
                    uAlphas / weight);
                light = min(light * fade * $GAIN * min(weight * 2.0, 1.0), 1.0);
                return half4(half3(uColor * light), half(light));
            }
            """
                .trimIndent()
    }
}
