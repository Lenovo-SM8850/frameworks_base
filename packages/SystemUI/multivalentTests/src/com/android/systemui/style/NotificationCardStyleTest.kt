/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.style

import android.content.res.Resources
import android.graphics.Color
import android.provider.Settings
import android.util.DisplayMetrics
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.statusbar.notification.stack.ColorOsPileStyle
import com.android.systemui.style.NotificationCardStyle.Place
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock

@SmallTest
@RunWith(AndroidJUnit4::class)
class NotificationCardStyleTest : SysuiTestCase() {
    private val resources =
        mock<Resources> { on { displayMetrics } doReturn DisplayMetrics().apply { density = 2f } }

    @Before
    fun setUp() {
        for (key in KEYS) Settings.Secure.putString(mContext.contentResolver, key, null)
        NotificationCardStyle.update(mContext)
    }

    @After
    fun tearDown() {
        NotificationCardStyle.set(SystemStyle.STOCK, SystemStyle.STOCK)
    }

    private fun put(key: String, value: Int) {
        Settings.Secure.putInt(mContext.contentResolver, key, value)
        NotificationCardStyle.update(mContext)
    }

    @Test
    fun unset_isTheStockLook() {
        assertThat(NotificationCardStyle.hasCards()).isFalse()
        assertThat(NotificationCardStyle.hasHeadsUp()).isFalse()
        assertThat(ColorOsPileStyle.isSeparate).isFalse()
        for (isHeadsUp in listOf(false, true)) {
            assertThat(NotificationCardStyle.cornerRadius(resources, isHeadsUp, 77)).isEqualTo(77)
            for (place in Place.entries) {
                assertThat(NotificationCardStyle.fill(isHeadsUp, place, true, 5)).isEqualTo(5)
                assertThat(NotificationCardStyle.fill(isHeadsUp, place, false, 5)).isEqualTo(5)
            }
        }
        assertThat(NotificationCardStyle.gap(resources, 4)).isEqualTo(4)
        assertThat(NotificationCardStyle.groupGap(resources, 1)).isEqualTo(1)
        assertThat(NotificationCardStyle.groupRoundness()).isEqualTo(0f)
        assertThat(NotificationCardStyle.iconSize(resources, 80)).isEqualTo(80)
        assertThat(NotificationCardStyle.headsUpEdge(true)).isEqualTo(Color.TRANSPARENT)
    }

    @Test
    fun systemStyle_isFollowedByBoth() {
        put("system_style", 8)
        assertThat(NotificationCardStyle.cards).isEqualTo(SystemStyle.HYPER_OS)
        assertThat(NotificationCardStyle.headsUp).isEqualTo(SystemStyle.HYPER_OS)
    }

    @Test
    fun ownStyle_goesBeforeTheSystemStyle() {
        put("system_style", 7)
        put("notification_card_style", 0)
        put("heads_up_card_style", 2)
        assertThat(NotificationCardStyle.cards).isEqualTo(SystemStyle.STOCK)
        assertThat(NotificationCardStyle.headsUp).isEqualTo(SystemStyle.COLOR_OS)
    }

    @Test
    fun sizes() {
        NotificationCardStyle.set(SystemStyle.COLOR_OS, SystemStyle.HYPER_OS)
        assertThat(NotificationCardStyle.cornerRadius(resources, false, 1)).isEqualTo(32)
        assertThat(NotificationCardStyle.cornerRadius(resources, true, 1)).isEqualTo(44)
        assertThat(NotificationCardStyle.gap(resources, 1)).isEqualTo(16)
        assertThat(NotificationCardStyle.iconSize(resources, 80)).isEqualTo(64)
        assertThat(NotificationCardStyle.groupGap(resources, 1)).isEqualTo(1)
        NotificationCardStyle.set(SystemStyle.ONE_UI, SystemStyle.STOCK)
        assertThat(NotificationCardStyle.cornerRadius(resources, false, 1)).isEqualTo(72)
        assertThat(NotificationCardStyle.groupGap(resources, 1)).isEqualTo(12)
        assertThat(NotificationCardStyle.groupRoundness()).isGreaterThan(0f)
        assertThat(NotificationCardStyle.headsUpEdge(false)).isEqualTo(Color.TRANSPARENT)
    }

    @Test
    fun solidFill_coversWhatIsBehind() {
        for (style in SystemStyle.entries - SystemStyle.STOCK) {
            NotificationCardStyle.set(style, style)
            for (isNight in listOf(false, true)) {
                val fill = NotificationCardStyle.fill(false, Place.SOLID, isNight, 0)
                assertThat(Color.alpha(fill)).isEqualTo(255)
            }
        }
    }

    private companion object {
        val KEYS = SystemStyle.Part.entries.map { it.setting } + SystemStyle.SETTING
    }
}
