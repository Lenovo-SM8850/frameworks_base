/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.notification.stack.shared.model

import android.content.ContentResolver
import android.os.UserHandle
import android.provider.Settings

/** How the lock screen shows its notifications. The stored value is the setting for it. */
enum class LockscreenNotificationLayout(val value: Int) {
    CARDS(0),
    /** The cards that do not fit lie in the pile of ColorOS, which the shade then has too. */
    PILE(1),
    /** Only the icons, until they are tapped. */
    ICONS(2),
    /** Only how many there are, until the number is tapped. */
    NUMBER(3);

    /** Whether something small stands for the cards until it is tapped. */
    val isSummary: Boolean
        get() = this == ICONS || this == NUMBER

    companion object {
        const val SETTING = "lockscreen_notification_layout"

        fun of(value: Int): LockscreenNotificationLayout =
            entries.firstOrNull { it.value == value } ?: CARDS

        /** Whether the current user chose the pile here. */
        fun isPile(resolver: ContentResolver): Boolean =
            Settings.Secure.getIntForUser(
                resolver,
                SETTING,
                CARDS.value,
                UserHandle.USER_CURRENT,
            ) == PILE.value
    }
}
