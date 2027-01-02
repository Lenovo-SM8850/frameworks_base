/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.cos

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight

/**
 * The font of the ColorOS style.
 *
 * ColorOS has OPPO Sans, which we can't ship. Where it is installed as [OWN_FAMILY] it is used.
 * Else it is Google Sans Flex, made a bit narrower and lighter: of the fonts we have that is the
 * closest one in width, height of the letters, strokes and digits, in every weight.
 */
object CosFont {
    private const val OWN_FAMILY = "opposans"
    private const val CLOSEST_FAMILY = "google-sans-flex"
    private const val CLOSEST_WIDTH = 96f

    /** How much lighter than its name a weight is, to have strokes as thick as in OPPO Sans. */
    private const val CLOSEST_WEIGHT_OFFSET = 18

    private val WEIGHTS = listOf(400, 500, 600, 700)

    /** The families that are the default of the system and not one that the user has picked. */
    private val DEFAULT_FAMILIES = listOf("sans-serif", "google-sans", "variable-")

    private val isOwnInstalled: Boolean by lazy {
        Typeface.getSystemDefaultTypeface(OWN_FAMILY) != Typeface.DEFAULT
    }

    private val family: FontFamily by lazy {
        FontFamily(
            WEIGHTS.map { weight ->
                if (isOwnInstalled) {
                    Font(DeviceFontFamilyName(OWN_FAMILY), FontWeight(weight))
                } else {
                    Font(
                        DeviceFontFamilyName(CLOSEST_FAMILY),
                        FontWeight(weight),
                        variationSettings =
                            FontVariation.Settings(
                                FontVariation.weight(weight - CLOSEST_WEIGHT_OFFSET),
                                FontVariation.width(CLOSEST_WIDTH),
                            ),
                    )
                }
            }
        )
    }

    /** Whether the font of the system is the default. One that the user has picked stays. */
    private fun isSystemFontDefault(context: Context): Boolean {
        val name = context.getString(com.android.internal.R.string.config_bodyFontFamily)
        return DEFAULT_FAMILIES.any { name.startsWith(it) }
    }

    /** The font for Compose, null to keep the one that the user has picked. */
    fun family(context: Context): FontFamily? = family.takeIf { isSystemFontDefault(context) }

    /** The same font for views and drawings, in the font of the system if the user has one. */
    fun typeface(context: Context, weight: Int): Typeface =
        when {
            !isSystemFontDefault(context) -> Typeface.create(Typeface.DEFAULT, weight, false)
            isOwnInstalled ->
                Typeface.create(Typeface.create(OWN_FAMILY, Typeface.NORMAL), weight, false)
            else -> {
                val paint = Paint()
                paint.typeface = Typeface.create(CLOSEST_FAMILY, Typeface.NORMAL)
                paint.setFontVariationSettings(
                    "'wght' ${weight - CLOSEST_WEIGHT_OFFSET}, 'wdth' $CLOSEST_WIDTH"
                )
                paint.typeface ?: Typeface.DEFAULT
            }
        }
}

/** [CosFont.family], which follows the font that the user picks. */
@Composable
fun rememberCosFont(): FontFamily? {
    val context = LocalContext.current
    // A new font comes with a new configuration.
    val configuration = LocalConfiguration.current
    return remember(context, configuration) { CosFont.family(context) }
}

/** The same text styles in [family]. */
fun Typography.inFamily(family: FontFamily): Typography {
    fun TextStyle.inFamily() = copy(fontFamily = family)
    return copy(
        displayLarge = displayLarge.inFamily(),
        displayMedium = displayMedium.inFamily(),
        displaySmall = displaySmall.inFamily(),
        headlineLarge = headlineLarge.inFamily(),
        headlineMedium = headlineMedium.inFamily(),
        headlineSmall = headlineSmall.inFamily(),
        titleLarge = titleLarge.inFamily(),
        titleMedium = titleMedium.inFamily(),
        titleSmall = titleSmall.inFamily(),
        bodyLarge = bodyLarge.inFamily(),
        bodyMedium = bodyMedium.inFamily(),
        bodySmall = bodySmall.inFamily(),
        labelLarge = labelLarge.inFamily(),
        labelMedium = labelMedium.inFamily(),
        labelSmall = labelSmall.inFamily(),
    )
}
