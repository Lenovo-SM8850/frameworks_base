/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.settingslib.widget

import com.android.settingslib.look.R as LookR
import com.android.settingslib.look.SettingsLook
import com.android.settingslib.widget.theme.R
import com.google.android.material.materialswitch.MaterialSwitch

/** Draws a switch that has a fixed style as SettingslibSwitchStyle.Expressive.Look does. */
object SettingsLookSwitch {

    @JvmStatic
    fun applyTo(switch: MaterialSwitch) {
        val context = switch.context
        if (SettingsLook.of(context) == SettingsLook.STOCK) return
        switch.thumbDrawable = context.getDrawable(R.drawable.settingslib_look_switch_thumb)
        switch.thumbIconDrawable = null
        switch.thumbTintList = context.getColorStateList(R.color.settingslib_look_switch_thumb)
        switch.trackDrawable = context.getDrawable(R.drawable.settingslib_look_switch_track)
        switch.trackDecorationDrawable = null
        switch.trackTintList = context.getColorStateList(R.color.settingslib_look_switch_track)
        switch.switchMinWidth =
            SettingsLook.sizeOf(
                context, LookR.attr.settingsLookSwitchWidth, switch.switchMinWidth)
    }
}
