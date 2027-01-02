/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.clocks

import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.util.settings.FakeSettings
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class CustomClockSettingsTest : SysuiTestCase() {
    private val secureSettings = FakeSettings()
    private val underTest = CustomClockSettings(secureSettings)

    private fun storedMode(user: Int = USER) = secureSettings.getStringForUser(COLOR_MODE, user)

    /** What the clock shows, as [CustomClockSettings.colorMode] decides it. */
    private fun shownMode(user: Int = USER) =
        storedMode(user)
            ?: CustomClockSettings.colorModeWithoutChoice(
                isStepDone =
                    secureSettings.getIntForUser(CustomClockSettings.COLOR_STEP_DONE, 0, user) == 1
            )

    @Test
    fun newUser_matchesTheWallpaper() {
        underTest.keepColorOfExistingClock(USER)
        assertThat(storedMode()).isNull()

        secureSettings.putIntForUser(STYLE, 98, USER)
        underTest.keepColorOfExistingClock(USER)
        assertThat(shownMode()).isEqualTo(ClockStyle.COLOR_MODE_AUTO)
    }

    @Test
    fun existingClockWithoutAColor_staysWhite() {
        secureSettings.putIntForUser(STYLE, 98, USER)
        assertThat(shownMode()).isEqualTo(ClockStyle.COLOR_MODE_DEFAULT)

        underTest.keepColorOfExistingClock(USER)
        assertThat(storedMode()).isEqualTo(ClockStyle.COLOR_MODE_DEFAULT)
    }

    @Test
    fun existingColor_isKept() {
        secureSettings.putIntForUser(STYLE, 98, USER)
        secureSettings.putStringForUser(COLOR_MODE, ClockStyle.COLOR_MODE_ACCENT, USER)
        underTest.keepColorOfExistingClock(USER)
        assertThat(storedMode()).isEqualTo(ClockStyle.COLOR_MODE_ACCENT)
    }

    @Test
    fun eachUser_hasTheirOwnStep() {
        secureSettings.putIntForUser(STYLE, 98, USER)
        underTest.keepColorOfExistingClock(USER)
        underTest.keepColorOfExistingClock(OTHER_USER)
        assertThat(shownMode()).isEqualTo(ClockStyle.COLOR_MODE_DEFAULT)
        assertThat(shownMode(OTHER_USER)).isEqualTo(ClockStyle.COLOR_MODE_AUTO)
    }

    @Test
    fun clockOfThePicker_turnsOursOff() {
        secureSettings.putIntForUser(STYLE, 98, USER)
        secureSettings.putStringForUser(FACE, """{"clockId":"DIGITAL_CLOCK_METRO"}""", USER)
        underTest.onPluginClockStored(USER)
        assertThat(secureSettings.getIntForUser(STYLE, 0, USER)).isEqualTo(0)
    }

    @Test
    fun valueOfOurOwnTakeover_keepsOurs() {
        secureSettings.putIntForUser(STYLE, 98, USER)
        for (face in listOf("0", "", "null", null)) {
            secureSettings.putStringForUser(FACE, face, USER)
            underTest.onPluginClockStored(USER)
            assertThat(secureSettings.getIntForUser(STYLE, 0, USER)).isEqualTo(98)
        }
    }

    private companion object {
        const val USER = 0
        const val OTHER_USER = 10
        const val STYLE = Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_STYLE
        const val COLOR_MODE = Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_COLOR_MODE
        const val FACE = Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_FACE
    }
}
