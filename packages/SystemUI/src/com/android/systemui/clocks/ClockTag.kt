/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.clocks

import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
import android.widget.TextView

/**
 * What a clock layout says about one of its views in android:tag, as `name=value` pairs with a `;`
 * between them. AeonLab has a copy of this for its previews, keep both the same.
 * - `font`: font families of the system that go before the one of android:fontFamily, with a `|`
 *   between them. The first one that is installed is used.
 * - `axes`: the font variation settings. The ones of android:fontVariationSettings do not last, as
 *   [ClockStyle] sets the typeface again.
 * - `aod`: the font variation settings for the always-on display, or `outline` to draw only the
 *   outline there, to light up fewer pixels.
 * - `show`: `large` or `small` for a view that is only there while the clock is large or small.
 * - `tint`: `1` for a view that is not a text and has the color of the clock as its background.
 */
class ClockTag private constructor(private val values: Map<String, String>) {
    private val fonts = values["font"]?.split('|').orEmpty()
    private val axes = values["axes"]
    private val aod = values["aod"]

    val hasAodOutline = aod == "outline"
    val isTinted = values["tint"] == "1"

    fun isShown(large: Boolean): Boolean =
        when (values["show"]) {
            "large" -> large
            "small" -> !large
            else -> true
        }

    /** Gives [view] its font, and returns the one for the always-on display if it differs. */
    fun applyFont(view: TextView): Typeface? {
        val current = view.typeface ?: Typeface.DEFAULT
        val base = fonts.firstNotNullOfOrNull { systemFont(it, current.isItalic) } ?: current
        val typeface = axes?.let { withAxes(base, it) } ?: base
        if (typeface != current) setTypeface(view, typeface)
        return if (aod == null || hasAodOutline) null else withAxes(base, aod)
    }

    /** A first baseline that the layout has set is a padding, which fits one font only. */
    private fun setTypeface(view: TextView, typeface: Typeface) {
        val baseline = view.paddingTop + ascent(view)
        view.typeface = typeface
        view.setPaddingRelative(
            view.paddingStart,
            (baseline - ascent(view)).coerceAtLeast(0),
            view.paddingEnd,
            view.paddingBottom,
        )
    }

    private fun ascent(view: TextView): Int =
        view.paint.fontMetricsInt.let { if (view.includeFontPadding) -it.top else -it.ascent }

    /** The family, or null if the system does not have it. */
    private fun systemFont(family: String, italic: Boolean): Typeface? =
        Typeface.create(family, Typeface.NORMAL)
            .takeIf { it.systemFontFamilyName == family }
            ?.let { if (italic) Typeface.create(it, Typeface.ITALIC) else it }

    private fun withAxes(typeface: Typeface, axes: String): Typeface {
        // The weight is also set as such, for a font without that axis
        val weight = WEIGHT.find(axes)?.groupValues?.get(1)?.toInt()
        val base =
            if (weight == null) typeface
            else Typeface.create(typeface, weight, typeface.isItalic)
        val paint = Paint()
        paint.setTypeface(base)
        paint.setFontVariationSettings(axes)
        return paint.typeface ?: base
    }

    companion object {
        private val WEIGHT = Regex("'wght' (\\d+)")

        @JvmStatic
        fun of(view: View): ClockTag? {
            val tag = (view.tag as? String)?.takeIf { '=' in it } ?: return null
            return ClockTag(
                tag.split(';').associate {
                    it.substringBefore('=').trim() to it.substringAfter('=').trim()
                }
            )
        }
    }
}
