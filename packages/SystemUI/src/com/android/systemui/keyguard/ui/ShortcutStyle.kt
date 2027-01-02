/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.keyguard.ui

import android.content.Context
import android.os.UserHandle
import android.provider.Settings
import androidx.compose.runtime.State
import com.android.systemui.util.settings.SharedSetting

/**
 * The look of the two shortcuts at the bottom of the lock screen. The value is what the setting
 * stores, so it never changes. Every style but the default one has a white icon.
 *
 * @param sizeDp the size of the circle, or null for the one of the resources
 * @param fill the color of the circle behind the icon, over the blur
 * @param blurDp how much the circle blurs the wallpaper, 0 for no blur
 */
enum class ShortcutStyle(
    val value: Int,
    val sizeDp: Int? = null,
    val fill: Int = 0,
    val blurDp: Int = 0,
    val hasOutline: Boolean = false,
) {
    DEFAULT(0),
    COLOROS(1, fill = 0x4D808080, blurDp = 15, hasOutline = true),
    ONE_UI(2, sizeDp = 50, fill = 0x4D000000, blurDp = 15),
    ICON_ONLY(3);

    companion object {
        const val SETTING = "lockscreen_shortcut_style"

        /** The style of the current user. */
        fun state(context: Context): State<ShortcutStyle> =
            SharedSetting.state(context, SETTING, listOf(Settings.Secure.getUriFor(SETTING))) {
                val value =
                    Settings.Secure.getIntForUser(
                        it,
                        SETTING,
                        DEFAULT.value,
                        UserHandle.USER_CURRENT,
                    )
                of(value)
            }

        fun of(value: Int): ShortcutStyle = entries.firstOrNull { it.value == value } ?: DEFAULT
    }
}
