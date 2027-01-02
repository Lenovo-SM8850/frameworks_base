/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.pipeline.shared.ui

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.style.SystemStyle
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class SignalBarsTest : SysuiTestCase() {
    @Test
    fun stock_hasNoBarsOfItsOwn() {
        for (count in 4..5) assertThat(SignalBars.of(SystemStyle.STOCK, count)).isNull()
    }

    @Test
    fun everyStyle_hasFourOrFiveBars() {
        for (style in SystemStyle.entries - SystemStyle.STOCK) {
            for (count in 4..5) {
                val bars = checkNotNull(SignalBars.of(style, count))
                assertThat(bars.heights).hasSize(count)
                assertThat(bars.stackedHeights).hasSize(count)
            }
        }
    }

    @Test
    fun bars_growToTheFullHeight() {
        for (bars in SignalBars.entries) {
            assertThat(bars.heights).isInStrictOrder()
            assertThat(bars.heights.last()).isEqualTo(SignalBars.HEIGHT)
            assertThat(bars.stackedHeights).isInStrictOrder()
            // With a space between the two SIMs
            assertThat(bars.stackedHeights.last() + bars.dotHeight).isLessThan(SignalBars.HEIGHT)
        }
    }

    @Test
    fun mark_isNoServiceWithoutAnyBar() {
        assertThat(SignalMark.of(level = 0, isMarked = false)).isEqualTo(SignalMark.NONE)
        assertThat(SignalMark.of(level = 3, isMarked = false)).isEqualTo(SignalMark.NONE)
        assertThat(SignalMark.of(level = 0, isMarked = true)).isEqualTo(SignalMark.NO_SERVICE)
        assertThat(SignalMark.of(level = 1, isMarked = true)).isEqualTo(SignalMark.NO_INTERNET)
    }
}
