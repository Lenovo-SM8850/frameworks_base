/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.globalactions.style

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.Typeface
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.systemui.charging.styles.OneUiFont
import com.android.systemui.cos.CosFont
import com.android.systemui.style.SystemStyle

/**
 * The sizes and colors of a power menu. The sizes are the ones of ColorOS 17, HyperOS 4 and One UI
 * 9, the drawing is our own. All of them are light on dark, whatever the theme is.
 */
internal class PowerMenuLook(
    /** Null if power off and restart are buttons like the others. */
    val slider: Slider?,
    /** A round button, its icon and the color of an ordinary one. */
    val buttonSize: Dp,
    val buttonIconSize: Dp,
    val buttonFill: Color,
    val labelSize: TextUnit,
    val powerOffFill: Color,
    val restartFill: Color,
    val emergencyFill: Color,
    /** How dark it is behind the menu, where that is blurred and where it can't be. */
    val blurredDim: Float,
    val plainDim: Float,
    val fontFamily: FontFamily?,
    /** Whether the settings of the power button are a link at the bottom. */
    val hasKeySettings: Boolean = false,
    /** Keeps the texts readable where little dims what is behind them. */
    val textShadow: Shadow? = null,
) {
    class Slider(
        val width: Dp,
        val length: Dp,
        val knobSize: Dp,
        /** From the end of the slider to the knob there. */
        val inset: Dp,
        val iconSize: Dp,
        val fill: Color,
        /** How much the knob grows under the finger. */
        val heldScale: Float,
        /** From the slider to the two names, and their size. */
        val nameGap: Dp,
        val nameSize: TextUnit,
        /** Whether it is up for power off and down for restart, or the other way around. */
        val isPowerOffFirst: Boolean,
        /** Whether arrows run from the knob to both ends while nobody holds it. */
        val hasTrail: Boolean = false,
    )

    companion object {
        private val White = Color.White
        private const val PLAIN_DIM = .88f
        private const val TEXT_SHADOW_DP = 4f

        fun of(context: Context, style: SystemStyle): PowerMenuLook =
            when (style) {
                SystemStyle.HYPER_OS -> hyperOs(context)
                SystemStyle.ONE_UI -> oneUi(context)
                else -> colorOs(context)
            }

        private fun colorOs(context: Context) =
            PowerMenuLook(
                slider =
                    Slider(
                        width = 78.dp,
                        length = 300.dp,
                        knobSize = 48.dp,
                        inset = 15.dp,
                        iconSize = 24.dp,
                        fill = White.copy(alpha = .2f),
                        heldScale = 1.06f,
                        nameGap = 10.dp,
                        nameSize = 13.sp,
                        isPowerOffFirst = false,
                        hasTrail = true,
                    ),
                buttonSize = 46.dp,
                buttonIconSize = 20.dp,
                buttonFill = White.copy(alpha = .2f),
                labelSize = 12.sp,
                powerOffFill = Color(0xFFE5432F),
                restartFill = Color(0xFF35A853),
                emergencyFill = Color(0xFFD6403B),
                blurredDim = .54f,
                plainDim = PLAIN_DIM,
                fontFamily = CosFont.family(context),
            )

        private fun hyperOs(context: Context): PowerMenuLook {
            val resources = context.resources
            val isNight = resources.configuration.isNightModeActive
            return PowerMenuLook(
                slider =
                    Slider(
                        width = 84.dp,
                        length = 338.dp,
                        knobSize = 72.dp,
                        inset = 6.dp,
                        iconSize = 28.dp,
                        fill = White.copy(alpha = .22f),
                        heldScale = 1.1f,
                        nameGap = 14.dp,
                        nameSize = 14.5.sp,
                        isPowerOffFirst = true,
                    ),
                buttonSize = 50.dp,
                buttonIconSize = 22.dp,
                buttonFill = White.copy(alpha = .16f),
                labelSize = 12.sp,
                powerOffFill = Color(if (isNight) 0xFFE52C20 else 0xFFFA311B),
                restartFill = Color(if (isNight) 0xFF10C550 else 0xFF36D167),
                emergencyFill = White.copy(alpha = .16f),
                blurredDim = .3f,
                plainDim = PLAIN_DIM,
                fontFamily = null,
                textShadow =
                    Shadow(
                        color = Color.Black.copy(alpha = .5f),
                        blurRadius = TEXT_SHADOW_DP * resources.displayMetrics.density,
                    ),
            )
        }

        private fun oneUi(context: Context) =
            PowerMenuLook(
                slider = null,
                buttonSize = 70.dp,
                buttonIconSize = 28.dp,
                buttonFill = Color(0x3DFCFCFF),
                labelSize = 18.sp,
                powerOffFill = Color(0xFFC93C32),
                restartFill = Color(0xFF2B8059),
                emergencyFill = Color(0xFFB95522),
                blurredDim = .58f,
                plainDim = PLAIN_DIM,
                fontFamily =
                    if (OneUiFont.isUsed(context)) FontFamily(Typeface(OneUiFont.typeface(context, 600)))
                    else null,
                hasKeySettings = true,
            )
    }
}
