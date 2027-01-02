/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.style

import android.content.Context
import android.net.Uri
import android.os.UserHandle
import android.provider.Settings

/**
 * The look that the parts of the system can take over together. The values are those of
 * [Settings.System.QS_PANEL_STYLE], so that a style has the same number everywhere.
 */
enum class SystemStyle(val value: Int) {
    /** The look of Synkaeon and AOSP. */
    STOCK(0),
    COLOR_OS(2),
    ONE_UI(7),
    HYPER_OS(8);

    /**
     * A part that has looks of its own. Its setting is the value of a style, and while it is not
     * set the part follows [SETTING]. Parts that are older than this keep their own settings, which
     * AeonLab writes when a style is chosen.
     */
    enum class Part(val setting: String) {
        NOTIFICATION_CARDS("notification_card_style"),
        HEADS_UP("heads_up_card_style"),
        TOAST("toast_style"),
        POWER_MENU("power_menu_style");

        /** What to observe for a change of [of], for all users. */
        val uris: List<Uri>
            get() = listOf(Settings.Secure.getUriFor(setting), Settings.Secure.getUriFor(SETTING))
    }

    companion object {
        /** The style of the whole system, a secure setting for each user. */
        const val SETTING = "system_style"

        /** The value of a part that follows [SETTING]. */
        const val FOLLOW = -1

        /** The style that [part] has now for the current user. An unknown value is [STOCK]. */
        @JvmStatic
        fun of(context: Context, part: Part): SystemStyle {
            val own = read(context, part.setting, FOLLOW)
            val value = if (own == FOLLOW) read(context, SETTING, STOCK.value) else own
            return entries.firstOrNull { it.value == value } ?: STOCK
        }

        private fun read(context: Context, key: String, default: Int): Int =
            Settings.Secure.getIntForUser(
                context.contentResolver,
                key,
                default,
                UserHandle.USER_CURRENT,
            )
    }
}
