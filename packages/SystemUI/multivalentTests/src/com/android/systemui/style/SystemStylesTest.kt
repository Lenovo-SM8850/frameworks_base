/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.style

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class SystemStylesTest : SysuiTestCase() {
    private fun signal(
        part: SystemStyle,
        isOwn: Boolean = false,
        isCosOn: Boolean = false,
        isCosSet: Boolean = false,
    ) = SystemStyles.mobileSignal(part, isOwn, isCosOn, isCosSet)

    @Test
    fun mobileSignal_followsTheSystemStyle() {
        for (style in SystemStyle.entries) assertThat(signal(style)).isEqualTo(style)
    }

    @Test
    fun mobileSignal_ownStyle_wins() {
        for (style in SystemStyle.entries) {
            assertThat(signal(style, isOwn = true, isCosOn = true, isCosSet = true))
                .isEqualTo(style)
            assertThat(signal(style, isOwn = true, isCosSet = true)).isEqualTo(style)
        }
    }

    @Test
    fun mobileSignal_switchOfTheColorOsExperience_stillCounts() {
        assertThat(signal(SystemStyle.STOCK, isCosOn = true)).isEqualTo(SystemStyle.COLOR_OS)
        assertThat(signal(SystemStyle.COLOR_OS, isCosSet = true)).isEqualTo(SystemStyle.STOCK)
        // AeonLab writes it as off for the other styles
        assertThat(signal(SystemStyle.ONE_UI, isCosSet = true)).isEqualTo(SystemStyle.ONE_UI)
    }
}
