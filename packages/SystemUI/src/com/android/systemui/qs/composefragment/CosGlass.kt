/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.composefragment

import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.systemui.cos.rememberCosSliderLight
import com.android.systemui.qs.panels.ui.compose.infinitegrid.rememberCrossWindowBlurEnabled
import com.android.systemui.qs.shared.style.glassBlurRegion
import com.android.systemui.shade.rememberShadeBlur

val CosAutoBrightnessTint = Color(0xFFFFC000)
val CosVolumeTint = Color(0xFF2F6BFF)
private val CosSliderFill = Color(0xF7FFFFFF)
private val CosIconOnGlass = Color(0xE6FFFFFF)
private val CosIconOnFill = Color(0xB3000000)

@Composable
internal fun rememberCosSliderGlass(): Boolean =
    rememberCrossWindowBlurEnabled() && rememberShadeBlur()

/** Clip a full capsule to the level so the curved ends stay put as the fill moves. */
@Composable
internal fun Modifier.cosSliderFill(fraction: Float, glass: Boolean): Modifier {
    val level = rememberUpdatedState(fraction.coerceIn(0f, 1f))
    val fill =
        remember(glass) {
            Modifier.drawWithCache {
                val rim = Stroke(2.dp.toPx())
                val corners = CornerRadius(size.minDimension / 2f)
                val reflection =
                    Brush.linearGradient(
                        listOf(Color(0xB3FFFFFF), Color(0x21FFFFFF), Color(0x80FFFFFF)),
                        end = Offset(size.width, size.height),
                    )
                val edge = 1.dp.toPx()
                onDrawBehind {
                    val top = size.height * (1f - level.value)
                    if (top >= size.height) return@onDrawBehind
                    clipRect(top = top) {
                        drawRect(if (glass) Color(0xCEFFFFFF) else CosSliderFill)
                        if (glass) {
                            drawRoundRect(reflection, cornerRadius = corners, style = rim)
                            drawRect(Color(0x99FFFFFF), Offset(0f, top), Size(size.width, edge))
                        }
                    }
                }
            }
        }
    return then(fill)
}

@Composable
fun Modifier.cosGlass(shape: Shape, active: Boolean = false): Modifier =
    clip(shape)
        .glassBlurRegion(
            shape,
            material = (if (active) 2 else 1) + if (isSystemInDarkTheme()) 0 else 2,
        )

@Composable
fun CosGlassSlider(
    width: Dp,
    height: Dp,
    fraction: Float,
    icon: Painter,
    iconTint: Color?,
    slider: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(50)
    val iconSize = 26.dp
    val iconBottom = 18.dp
    val covered = fraction * height.value > iconBottom.value + iconSize.value / 2
    val glass = rememberCosSliderGlass()
    val light = rememberCosSliderLight(glass)
    Box(
        Modifier.size(width, height)
            .cosGlass(shape)
            .then(light.input)
            .then(light.overlay)
            .cosSliderFill(fraction, glass),
    ) {
        slider()
        Image(
            painter = icon,
            contentDescription = null,
            colorFilter = ColorFilter.tint(
                iconTint ?: if (covered) CosIconOnFill else CosIconOnGlass
            ),
            modifier = Modifier.align(Alignment.BottomCenter)
                .padding(bottom = iconBottom)
                .size(iconSize),
        )
    }
}
