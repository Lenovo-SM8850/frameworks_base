/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.composefragment

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.dp
import com.android.systemui.shade.rememberShadeBlur

private val CosSliderFill = Color(0xF7FFFFFF)
private val CosGlassFill = Color(0x73202020)
private val CosGlassEdge = Color(0x33FFFFFF)

/** A translucent dark pane with a thin light edge, for the ColorOS controls. */
fun Modifier.cosGlass(shape: Shape): Modifier =
    clip(shape).background(CosGlassFill).border(1.dp, CosGlassEdge, shape)

@Composable
internal fun rememberCosSliderGlass(): Boolean = rememberShadeBlur()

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
