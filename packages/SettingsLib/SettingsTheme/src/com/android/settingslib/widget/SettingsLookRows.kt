/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.settingslib.widget

import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.annotation.DrawableRes
import androidx.preference.Preference
import com.android.settingslib.look.R as LookR
import com.android.settingslib.look.SettingsLook
import com.android.settingslib.widget.theme.R

/** Draws the rows of a list in a [SettingsLook]. Nothing changes here with the stock look. */
object SettingsLookRows {

    /**
     * The background that the look of [context] has in place of the [stock] one, such as
     * [R.drawable.settingslib_round_background_top]. The line below the row of [preference] starts
     * at its text.
     */
    @JvmStatic
    @JvmOverloads
    @DrawableRes
    fun backgroundFor(
        context: Context,
        @DrawableRes stock: Int,
        preference: Preference? = null,
    ): Int {
        if (SettingsLook.of(context) == SettingsLook.STOCK) return stock
        val hasIcon =
            preference != null && (preference.icon != null || preference.isIconSpaceReserved)
        return when (stock) {
            R.drawable.settingslib_round_background -> R.drawable.settingslib_look_background
            R.drawable.settingslib_round_background_top ->
                if (hasIcon) R.drawable.settingslib_look_background_top_icon
                else R.drawable.settingslib_look_background_top
            R.drawable.settingslib_round_background_center ->
                if (hasIcon) R.drawable.settingslib_look_background_center_icon
                else R.drawable.settingslib_look_background_center
            R.drawable.settingslib_round_background_bottom ->
                R.drawable.settingslib_look_background_bottom
            R.drawable.settingslib_round_background_selected ->
                R.drawable.settingslib_look_background_selected
            R.drawable.settingslib_round_background_top_selected ->
                R.drawable.settingslib_look_background_top_selected
            R.drawable.settingslib_round_background_center_selected ->
                R.drawable.settingslib_look_background_center_selected
            R.drawable.settingslib_round_background_bottom_selected ->
                R.drawable.settingslib_look_background_bottom_selected
            R.drawable.settingslib_round_background_highlighted ->
                R.drawable.settingslib_look_background_highlighted
            R.drawable.settingslib_round_background_top_highlighted ->
                R.drawable.settingslib_look_background_top_highlighted
            R.drawable.settingslib_round_background_center_highlighted ->
                R.drawable.settingslib_look_background_center_highlighted
            R.drawable.settingslib_round_background_bottom_highlighted ->
                R.drawable.settingslib_look_background_bottom_highlighted
            else -> stock
        }
    }

    /**
     * Gives a new [row] the sizes of the look. Only what has the size of the stock look changes, so
     * a layout with sizes of its own keeps them. All are lower limits: large text still grows a row.
     */
    @JvmStatic
    fun adapt(row: View) {
        val context = row.context
        if (SettingsLook.of(context) == SettingsLook.STOCK) return
        if (row is DrawableStateLayout) {
            row.setBackgroundResource(R.drawable.settingslib_look_background_stateful)
        }

        val stockHeight = row.pixels(R.dimen.settingslib_expressive_space_large3)
        val height =
            SettingsLook.sizeOf(context, LookR.attr.settingsLookRowMinHeight, stockHeight)
        if (row.minimumHeight == stockHeight) row.minimumHeight = height
        if (row is ViewGroup) {
            for (i in 0 until row.childCount) {
                val child = row.getChildAt(i)
                if (child.minimumHeight == stockHeight) child.minimumHeight = height
            }
        }

        val stockPadding = row.pixels(R.dimen.settingslib_expressive_space_small1)
        val padding =
            SettingsLook.sizeOf(context, LookR.attr.settingsLookRowPaddingVertical, stockPadding)
        (row.findViewById<View>(android.R.id.title)?.parent as? View)?.let {
            if (it.paddingTop == stockPadding && it.paddingBottom == stockPadding) {
                it.setPaddingRelative(it.paddingStart, padding, it.paddingEnd, padding)
            }
        }

        val stockIcon = row.pixels(R.dimen.settingslib_expressive_space_medium3)
        val icon = row.pixels(R.dimen.settingslib_expressive_space_medium1)
        val frame: View? =
            row.findViewById(androidx.preference.R.id.icon_frame)
                ?: row.findViewById(android.R.id.icon_frame)
        if (frame != null && frame.minimumWidth == stockIcon) {
            frame.minimumWidth = icon
            frame.minimumHeight = icon
            val params = row.findViewById<View>(android.R.id.icon)?.layoutParams
            if (params != null && params.width == stockIcon && params.height == stockIcon) {
                params.width = icon
                params.height = icon
            }
        }
    }

    private fun View.pixels(dimen: Int): Int = resources.getDimensionPixelSize(dimen)
}
