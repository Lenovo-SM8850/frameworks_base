/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.style

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.Typeface
import com.android.systemui.charging.styles.OneUiFont
import com.android.systemui.cos.CosFont

/**
 * The font of [style], null for the one of the system. A font that the user picked stays. The one of
 * One UI has only [weight].
 */
@Composable
fun rememberSystemStyleFont(style: SystemStyle, weight: Int): FontFamily? {
    val context = LocalContext.current
    // A new font comes with a new configuration.
    val configuration = LocalConfiguration.current
    return remember(style, weight, context, configuration) {
        when (style) {
            SystemStyle.COLOR_OS -> CosFont.family(context)
            SystemStyle.ONE_UI ->
                if (OneUiFont.isUsed(context)) {
                    FontFamily(Typeface(OneUiFont.typeface(context, weight)))
                } else {
                    null
                }
            SystemStyle.HYPER_OS,
            SystemStyle.STOCK -> null
        }
    }
}
