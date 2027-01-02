/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.cos

import android.graphics.RuntimeShader
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.launch

internal class CosSpotLightParams(
    val intensity: Float,
    val startRadius: Float,
    val endRadius: Float,
    val height: Float,
    val ambient: Float,
    val diffuse: Float,
    val noise: Float,
    val blend: BlendMode = BlendMode.Overlay,
)

internal val CosSpotLightSmall = CosSpotLightParams(1f, 100f, 400f, 200f, 0.4f, 0.4f, 0.08f)

internal val CosSpotLightMedium = CosSpotLightParams(0.3f, 100f, 500f, 200f, 0.4f, 0.4f, 0.08f)

@Composable
internal fun Modifier.cosSpotLight(
    shape: Shape,
    params: CosSpotLightParams = CosSpotLightSmall,
): Modifier {
    val light = rememberSpotLight(shape, params)
    return then(light.input).then(light.overlay)
}

// The volume slider keeps its full touch target while the glass narrows and moves.
internal class CosSpotLightModifiers(val input: Modifier, val overlay: Modifier)

private val NoLight = CosSpotLightModifiers(Modifier, Modifier)

@Composable
internal fun rememberCosSliderLight(
    enabled: Boolean,
    toTrack: DrawScope.(Offset) -> Offset = { it },
): CosSpotLightModifiers {
    if (!enabled) return NoLight
    val density = LocalDensity.current.density
    val params =
        remember(density) {
            CosSpotLightParams(0.38f, 36 * density, 108 * density, 32 * density, 0.35f, 0.5f, 0.04f)
        }
    return rememberSpotLight(null, params, toTrack)
}

@Composable
private fun rememberSpotLight(
    shape: Shape?,
    params: CosSpotLightParams,
    toTrack: DrawScope.(Offset) -> Offset = { it },
): CosSpotLightModifiers {
    val shader = remember { lazy(LazyThreadSafetyMode.NONE) { RuntimeShader(SPOT_LIGHT_SHADER) } }
    val brush = remember { lazy(LazyThreadSafetyMode.NONE) { ShaderBrush(shader.value) } }
    val progress = remember { Animatable(0f) }
    val x = remember { Animatable(0f) }
    val y = remember { Animatable(0f) }
    var fading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val input =
        Modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                scope.launch {
                    if (progress.value == 0f) {
                        x.snapTo(down.position.x)
                        y.snapTo(down.position.y)
                    }
                    fading = false
                    progress.animateTo(1f, cosSpring(0f, 0.15f))
                }
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    val to = change.position
                    scope.launch {
                        x.animateTo(to.x.coerceIn(0f, size.width.toFloat()), cosSpring(0.15f, 0.35f))
                    }
                    scope.launch {
                        y.animateTo(to.y.coerceIn(0f, size.height.toFloat()), cosSpring(0.15f, 0.35f))
                    }
                }
                scope.launch {
                    fading = true
                    progress.animateTo(0f, cosSpring(0f, 0.4f))
                    fading = false
                }
            }
        }
    val overlay =
        Modifier.drawWithContent {
            drawContent()
            val p = progress.value
            if (p <= 0f) return@drawWithContent
            var radius = params.startRadius + (params.endRadius - params.startRadius) * p
            if (fading) radius += (1f - p) * 2f * params.endRadius
            val shader = shader.value
            val center = toTrack(Offset(x.value, y.value))
            shader.setFloatUniform("uLamp", center.x, center.y)
            shader.setFloatUniform("uHeight", params.height)
            shader.setFloatUniform("uRadius", radius)
            shader.setFloatUniform("uAmbient", params.ambient)
            shader.setFloatUniform("uDirect", params.diffuse)
            shader.setFloatUniform("uStrength", LAMP_STRENGTH * params.intensity * p)
            shader.setFloatUniform("uGrain", params.noise)
            if (shape == null) {
                // Slider glass already clips the overlay to the moving track.
                drawRect(brush.value, blendMode = params.blend)
            } else {
                val clip = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithContent)) }
                clipPath(clip) { drawRect(brush.value, blendMode = params.blend) }
            }
        }
    return CosSpotLightModifiers(input, overlay)
}

private const val LAMP_STRENGTH = 1.5f

/** A lamp that hangs over the finger and lights up the surface below it, in white. */
private const val SPOT_LIGHT_SHADER =
    """
    uniform float2 uLamp;
    uniform float uHeight;
    uniform float uRadius;
    uniform float uAmbient;
    uniform float uDirect;
    uniform float uStrength;
    uniform float uGrain;

    half4 main(float2 xy) {
        float2 away = xy - uLamp;
        float squared = dot(away, away) + uHeight * uHeight;
        float left = 1.0 - squared / (uRadius * uRadius);
        if (left <= 0.0) {
            return half4(0.0);
        }
        // The steeper the light falls on the surface, the brighter it is.
        float light = uAmbient + uDirect * uHeight / sqrt(squared);
        light *= left * left * uStrength;
        float grain = fract(52.9829189 * fract(dot(xy, float2(0.06711056, 0.00583715)))) - 0.5;
        light *= 1.0 + grain * uGrain;
        return half4(half(clamp(light, 0.0, 1.0)));
    }
    """
