/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.charging.styles

import android.content.Context
import android.graphics.Typeface
import com.android.internal.util.android.FontController

/** The font of the One UI styles. */
object OneUiFont {
    const val FAMILY = "oneuisans"

    /** Whether the build has the font, and the user did not pick another one for the system. */
    @JvmStatic
    fun isUsed(context: Context): Boolean =
        Typeface.getSystemTypeface(FAMILY) != null &&
            !FontController.hasCustomFont() &&
            FontController.isDefaultFont(
                context.getString(com.android.internal.R.string.config_bodyFontFamily)
            )

    /** The font with [weight], or the one of the system where it is not used. */
    @JvmStatic
    fun typeface(context: Context, weight: Int): Typeface {
        val family =
            if (isUsed(context)) Typeface.create(FAMILY, Typeface.NORMAL) else Typeface.SANS_SERIF
        return Typeface.create(family, weight, false)
    }
}
