/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.pipeline.shared.ui.composable

import android.content.Context
import android.graphics.Typeface
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import com.android.systemui.charging.styles.OneUiFont
import com.android.systemui.cos.CosFont
import com.android.systemui.style.SystemStyle
import com.android.systemui.style.rememberSystemStyleFont

/**
 * What another system changes about the clock in the status bar. The one of HyperOS is as large and
 * as bold as the stock one, and we do not have its font.
 */
enum class ClockLook(
    private val style: SystemStyle,
    /** The size, as a part of the 14 sp of the stock clock. */
    val scale: Float,
    val weight: Int,
) {
    COLOR_OS(SystemStyle.COLOR_OS, scale = 13f / 14f, weight = 500),
    ONE_UI(SystemStyle.ONE_UI, scale = 15f / 14f, weight = 600);

    /** The font for a view. */
    fun typeface(context: Context): Typeface =
        when (this) {
            COLOR_OS -> CosFont.typeface(context, weight)
            ONE_UI -> OneUiFont.typeface(context, weight)
        }

    /** [base] in the size and font of this clock. */
    @Composable
    fun textStyle(base: TextStyle): TextStyle =
        base.copy(
            fontSize = base.fontSize * scale,
            fontWeight = FontWeight(weight),
            fontFamily = rememberSystemStyleFont(style, weight) ?: base.fontFamily,
        )

    companion object {
        /** The clock of [style], null for the stock one. */
        fun of(style: SystemStyle): ClockLook? = entries.firstOrNull { it.style == style }
    }
}

/** The text style of the clock in the status bar. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun statusBarClockTextStyle(look: ClockLook?): TextStyle {
    val stock = MaterialTheme.typography.bodyMediumEmphasized
    return look?.textStyle(stock) ?: stock
}
