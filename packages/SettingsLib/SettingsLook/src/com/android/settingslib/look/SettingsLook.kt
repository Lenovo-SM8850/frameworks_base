/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.settingslib.look

import android.app.Activity
import android.content.Context
import android.content.res.Resources
import android.provider.Settings
import android.util.Log
import android.util.TypedValue
import androidx.annotation.AttrRes
import androidx.annotation.StyleRes

/**
 * How the lists of Settings are drawn. The values are those of the system style, see
 * com.android.systemui.style.SystemStyle. [overlay] has the sizes and [grayOverlay] the grays that
 * can replace the colors of the wallpaper.
 */
enum class SettingsLook(
    val value: Int,
    @StyleRes internal val overlay: Int,
    @StyleRes internal val grayOverlay: Int,
) {
    /** The look of AOSP. Its theme has none of the attributes of a look. */
    STOCK(0, 0, 0),
    COLOR_OS(
        2,
        R.style.ThemeOverlay_SettingsLook_ColorOs,
        R.style.ThemeOverlay_SettingsLook_ColorOs_Gray,
    ),
    ONE_UI(
        7,
        R.style.ThemeOverlay_SettingsLook_OneUi,
        R.style.ThemeOverlay_SettingsLook_OneUi_Gray,
    ),
    HYPER_OS(
        8,
        R.style.ThemeOverlay_SettingsLook_HyperOs,
        R.style.ThemeOverlay_SettingsLook_HyperOs_Gray,
    );

    companion object {
        /** The look, a secure setting of each user. */
        const val SETTING = "settings_look"

        /** Whether a look has gray pages, a secure setting of each user. */
        const val SETTING_GRAY = "settings_look_gray"

        /** The value of [SETTING] that follows the style of the whole system. */
        const val FOLLOW = -1

        /** The look that the theme of [context] has. */
        @JvmStatic
        fun of(context: Context): SettingsLook {
            val value = TypedValue()
            if (!context.theme.resolveAttribute(R.attr.settingsLook, value, true)) return STOCK
            return of(value.data)
        }

        /** An unknown value is [STOCK]. */
        fun of(value: Int): SettingsLook = entries.firstOrNull { it.value == value } ?: STOCK

        /** A size of the look in pixels, or [default] in a theme with the stock look. */
        @JvmStatic
        fun sizeOf(context: Context, @AttrRes attr: Int, default: Int): Int {
            val value = TypedValue()
            if (!context.theme.resolveAttribute(attr, value, true)) return default
            return TypedValue.complexToDimensionPixelSize(
                value.data, context.resources.displayMetrics)
        }
    }
}

/** What the user chose for the pages of an app. */
data class SettingsLookChoice(val look: SettingsLook, val isGray: Boolean) {

    /** Puts the look on [theme], after the [widgets] that it has in common with the others. */
    fun applyTo(theme: Resources.Theme, @StyleRes widgets: Int) {
        if (look == SettingsLook.STOCK) return
        if (widgets != 0) theme.applyStyle(widgets, true)
        theme.applyStyle(look.overlay, true)
        if (isGray) theme.applyStyle(look.grayOverlay, true)
    }

    companion object {
        private const val TAG = "SettingsLook"
        private const val SETTING_SYSTEM_STYLE = "system_style"
        private const val EXTRA_IS_SETUP_FLOW = "isSetupFlow"

        private val NONE = SettingsLookChoice(SettingsLook.STOCK, false)

        /** The apps whose pages are made for this. Others that use SettingsLib stay as they are. */
        private val PACKAGES = setOf(
            "com.android.settings",
            "com.crdroid.themestore",
            "org.lineageos.lineageparts",
        )

        /** Reads what [activity] should look like. The setup wizard always has the stock look. */
        fun read(activity: Activity): SettingsLookChoice {
            if (activity.packageName !in PACKAGES) return NONE
            return try {
                if (activity.intent?.getBooleanExtra(EXTRA_IS_SETUP_FLOW, false) == true) NONE
                else read { key, default ->
                    Settings.Secure.getInt(activity.contentResolver, key, default)
                }
            } catch (e: RuntimeException) {
                Log.w(TAG, "Using the stock look", e)
                NONE
            }
        }

        /** Takes the choice from [setting], which gets a key and its default. */
        fun read(setting: (String, Int) -> Int): SettingsLookChoice {
            var value = setting(SettingsLook.SETTING, SettingsLook.FOLLOW)
            if (value == SettingsLook.FOLLOW) {
                value = setting(SETTING_SYSTEM_STYLE, SettingsLook.STOCK.value)
            }
            val look = SettingsLook.of(value)
            if (look == SettingsLook.STOCK) return NONE
            return SettingsLookChoice(look, setting(SettingsLook.SETTING_GRAY, 0) != 0)
        }
    }
}
