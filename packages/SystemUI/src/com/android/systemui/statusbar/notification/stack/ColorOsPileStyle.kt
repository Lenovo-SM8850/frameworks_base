/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.notification.stack

import android.content.Context
import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import com.android.systemui.cos.CosFeature
import com.android.systemui.cos.rememberCosFeature
import com.android.systemui.qs.shared.style.LiquidGlass
import com.android.systemui.res.R
import com.android.systemui.style.NotificationCardStyle

/**
 * Whether the notifications lie in a pile as in ColorOS, and the sizes that go with it. The shelf
 * keeps this up to date, as it has the switch and follows the configuration.
 */
object ColorOsPileStyle {
    /** The places of the notifications are the stock ones. */
    const val MODE_OFF = 0
    /** The shade: one card waits behind the last one. */
    const val MODE_SHADE = 1
    /** The lock screen: the edges of two cards under the last one, and their number. */
    const val MODE_LOCK_SCREEN = 2

    internal const val MIN_WINDOW_HEIGHT_DP = 480

    @JvmStatic
    var isOn = false
        private set

    /** Reads again whether there is a pile. A low window has no room for one. */
    fun update(context: Context, isEnabled: Boolean) {
        isOn =
            isEnabled &&
                context.resources.configuration.screenHeightDp >= MIN_WINDOW_HEIGHT_DP
    }

    /** Whether every notification is a card with four round corners, in a pile or not. */
    @JvmStatic
    val isSeparate: Boolean
        get() = isOn || NotificationCardStyle.hasCards()

    /** The space between two notifications, [default] without a pile, a card style or glass. */
    @JvmStatic
    fun gap(resources: Resources, default: Int): Int =
        when {
            isOn -> resources.getDimensionPixelSize(R.dimen.notification_pile_gap)
            NotificationCardStyle.hasCards() -> NotificationCardStyle.gap(resources, default)
            else -> LiquidGlass.notificationGap(resources, default)
        }

    /** The radius of the corners of a notification, which can be a heads-up over an app. */
    @JvmStatic
    @JvmOverloads
    fun cornerRadius(resources: Resources, isHeadsUp: Boolean = false): Int =
        if (isOn) {
            resources.getDimensionPixelSize(R.dimen.notification_pile_corner_radius)
        } else {
            NotificationCardStyle.cornerRadius(
                resources,
                isHeadsUp,
                resources.getDimensionPixelSize(R.dimen.notification_corner_radius),
            )
        }
}

/** Whether the notifications of the shade lie in a pile, for what Compose draws around them. */
@Composable
fun rememberColorOsPile(): Boolean {
    val isEnabled = rememberCosFeature(CosFeature.NotificationPile)
    val height = LocalConfiguration.current.screenHeightDp
    return isEnabled && height >= ColorOsPileStyle.MIN_WINDOW_HEIGHT_DP
}
