/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.clocks

import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.graphics.ColorUtils
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class ClockContrastTest : SysuiTestCase() {

    private fun isLight(tone: ClockTone) = ColorUtils.calculateLuminance(tone.color) > .5

    @Test
    fun brightPicture_darkDigitsWithoutShadow() {
        val tone = ClockContrast.choose(mapOf(Color.WHITE to 90, SKY to 10), seed = SKY)
        assertThat(isLight(tone)).isFalse()
        assertThat(tone.shadow).isEqualTo(Color.TRANSPARENT)
    }

    @Test
    fun darkPicture_lightDigitsWithoutShadow() {
        val tone = ClockContrast.choose(mapOf(Color.BLACK to 70, NIGHT to 30), seed = NIGHT)
        assertThat(isLight(tone)).isTrue()
        assertThat(tone.shadow).isEqualTo(Color.TRANSPARENT)
    }

    @Test
    fun anyPlainColor_hasEnoughContrast() {
        for (level in 0..255) {
            val gray = Color.rgb(level, level, level)
            val tone = ClockContrast.choose(mapOf(gray to 1), seed = SKY)
            assertThat(ColorUtils.calculateContrast(tone.color, gray))
                .isAtLeast(ClockContrast.MIN_CONTRAST)
            assertThat(tone.shadow).isEqualTo(Color.TRANSPARENT)
        }
    }

    @Test
    fun anyColor_isReadableOnTheAlwaysOnDisplay_andDarkerThanWhite() {
        val colors = listOf(Color.BLACK, Color.WHITE, Color.BLUE, Color.YELLOW, SKY, NIGHT)
        for (color in colors) {
            val shown = ClockContrast.onAlwaysOnDisplay(color)
            assertThat(ColorUtils.calculateContrast(shown, Color.BLACK))
                .isAtLeast(ClockContrast.MIN_CONTRAST)
            assertThat(ColorUtils.calculateLuminance(shown)).isLessThan(.7)
        }
    }

    @Test
    fun mixedPicture_takesTheLargerPartAndAShadow() {
        val mostlyBright =
            ClockContrast.choose(mapOf(Color.WHITE to 60, Color.BLACK to 40), seed = SKY)
        assertThat(isLight(mostlyBright)).isFalse()
        assertThat(mostlyBright.shadow).isEqualTo(ClockContrast.LIGHT_SHADOW)

        val mostlyDark =
            ClockContrast.choose(mapOf(Color.WHITE to 40, Color.BLACK to 60), seed = SKY)
        assertThat(isLight(mostlyDark)).isTrue()
        assertThat(mostlyDark.shadow).isEqualTo(ClockContrast.DARK_SHADOW)
    }

    @Test
    fun dimmedBrightPicture_lightDigits() {
        val tone = ClockContrast.choose(mapOf(Color.WHITE to 1), seed = SKY, dim = .7f)
        assertThat(isLight(tone)).isTrue()
    }

    @Test
    fun noColors_staysWhiteWithAShadow() {
        assertThat(ClockContrast.choose(emptyMap(), seed = SKY)).isEqualTo(ClockTone.UNKNOWN)
        assertThat(ClockTone.UNKNOWN.color).isEqualTo(Color.WHITE)
        assertThat(ClockTone.UNKNOWN.shadow).isNotEqualTo(Color.TRANSPARENT)
    }

    @Test
    fun grayPicture_grayDigits() {
        val color = ClockContrast.choose(mapOf(Color.WHITE to 1), seed = Color.GRAY).color
        assertThat(Color.red(color) - Color.blue(color)).isIn(-2..2)
    }

    @Test
    fun region_isRoundedAndStaysOnThePage() {
        val region = ClockBackdrop.roundRegion(0f, .12f, 1f, .33f)!!
        assertThat(region.left).isEqualTo(0f)
        assertThat(region.top).isWithin(.001f).of(.1f)
        assertThat(region.right).isLessThan(1f)
        assertThat(region.bottom).isWithin(.001f).of(.35f)
    }

    @Test
    fun region_atAnyPlace_hasASizeWithinTheScreen() {
        for (step in -10..30) {
            val start = step / 20f
            val region = ClockBackdrop.roundRegion(start, start, start + .01f, start + .01f)!!
            assertThat(region.left).isAtLeast(0f)
            assertThat(region.bottom).isLessThan(1f)
            assertThat(region.width()).isGreaterThan(0f)
            assertThat(region.height()).isGreaterThan(0f)
        }
    }

    @Test
    fun region_withoutASize_isNone() {
        assertThat(ClockBackdrop.roundRegion(.2f, .2f, .2f, .4f)).isNull()
        assertThat(ClockBackdrop.roundRegion(Float.NaN, .2f, .5f, .4f)).isNull()
    }

    private companion object {
        val SKY = Color.rgb(150, 200, 230)
        val NIGHT = Color.rgb(20, 30, 70)
    }
}
