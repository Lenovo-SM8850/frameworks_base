/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.pipeline.battery.shared.ui

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.statusbar.pipeline.battery.data.repository.BatteryRepository
import com.android.systemui.statusbar.pipeline.battery.ui.composable.StyledBattery
import com.android.systemui.statusbar.pipeline.battery.ui.viewmodel.BatteryViewModel.Companion.glyphRepresentation
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class BatteryLookTest : SysuiTestCase() {
    @Test
    fun ownStyles_haveNoLook() {
        for (style in BatteryRepository.ICON_STYLE_DEFAULT..BatteryRepository.ICON_STYLE_THEMED) {
            assertThat(BatteryLook.of(style)).isNull()
        }
    }

    @Test
    fun low_startsAtTheLevelOfEachSystem() {
        val lowest = mapOf(BatteryLook.COLOR_OS to 20, BatteryLook.ONE_UI to 15, BatteryLook.HYPER_OS to 19)
        for ((look, level) in lowest) {
            assertThat(look.state(level, null)).isEqualTo(BatteryState.LOW)
            assertThat(look.state(level + 1, null)).isEqualTo(BatteryState.NORMAL)
            assertThat(look.state(level, BatteryGlyph.Bolt)).isEqualTo(BatteryState.CHARGING)
        }
    }

    @Test
    fun unknownLevel_isAQuestion() {
        for (look in BatteryLook.entries) {
            val state = look.state(null, null)
            assertThat(state).isEqualTo(BatteryState.UNKNOWN)
            assertThat(look.sign(state, null)).isEqualTo(BatterySign.QUESTION)
            assertThat(look.filled(null)).isEqualTo(0f)
        }
    }

    @Test
    fun batterySaver_hasASignInOneUiOnly() {
        for (look in BatteryLook.entries) {
            val state = look.state(50, BatteryGlyph.Plus)
            assertThat(state).isEqualTo(BatteryState.POWER_SAVE)
            assertThat(look.sign(state, 50))
                .isEqualTo(if (look == BatteryLook.ONE_UI) BatterySign.LEAF else null)
        }
    }

    @Test
    fun oneUi_warnsWhenNearlyEmpty() {
        val look = BatteryLook.ONE_UI
        assertThat(look.sign(BatteryState.LOW, 4)).isEqualTo(BatterySign.WARNING)
        assertThat(look.sign(BatteryState.LOW, 5)).isNull()
        assertThat(look.sign(BatteryState.CHARGING, 4)).isEqualTo(BatterySign.BOLT)
    }

    @Test
    fun filled_isTheLevel_exceptAtTheEndsOfOneUi() {
        for (look in listOf(BatteryLook.COLOR_OS, BatteryLook.HYPER_OS)) {
            for (level in 0..100) assertThat(look.filled(level)).isEqualTo(level / 100f)
        }
        val oneUi = BatteryLook.ONE_UI
        assertThat(oneUi.filled(4)).isEqualTo(0f)
        assertThat(oneUi.filled(5)).isEqualTo(.15f)
        assertThat(oneUi.filled(15)).isEqualTo(.15f)
        assertThat(oneUi.filled(50)).isEqualTo(.5f)
        assertThat(oneUi.filled(95)).isEqualTo(.95f)
        assertThat(oneUi.filled(96)).isEqualTo(1f)
    }

    @Test
    fun oneUi_isWiderWithASignAndMoreDigits() {
        fun width(level: Int, attribution: BatteryGlyph?) =
            StyledBattery(BatteryLook.ONE_UI, level, level.glyphRepresentation(), attribution).width

        assertThat(width(50, null)).isEqualTo(24f)
        assertThat(width(100, null)).isEqualTo(24f)
        assertThat(width(5, BatteryGlyph.Bolt)).isEqualTo(24f)
        assertThat(width(50, BatteryGlyph.Bolt)).isEqualTo(30f)
        assertThat(width(100, BatteryGlyph.Bolt)).isEqualTo(36f)
    }

    @Test
    fun colorOsAndHyperOs_haveTheBoltNextToTheNumber() {
        for (look in listOf(BatteryLook.COLOR_OS, BatteryLook.HYPER_OS)) {
            val withNumber = StyledBattery(look, 50, 50.glyphRepresentation(), BatteryGlyph.Bolt)
            val withoutNumber = StyledBattery(look, 50, emptyList(), BatteryGlyph.Bolt)
            assertThat(withNumber.isSignOutside).isTrue()
            assertThat(withNumber.width).isGreaterThan(withNumber.bodyWidth)
            assertThat(withoutNumber.isSignOutside).isFalse()
            assertThat(withoutNumber.width).isEqualTo(withoutNumber.bodyWidth)
        }
    }

    @Test
    fun number_fitsInEveryBattery() {
        for (look in BatteryLook.entries) {
            for (level in listOf(0, 8, 20, 88, 100)) {
                val battery = StyledBattery(look, level, level.glyphRepresentation(), null)
                assertThat(battery.numberWidth).isLessThan(battery.bodyWidth - 4f)
            }
        }
    }
}
