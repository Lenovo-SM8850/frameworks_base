/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.globalactions.style

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class PowerSliderTravelTest : SysuiTestCase() {
    // The knob moves by 100 to each side.
    private val travel = travel()

    private fun travel(hasFirst: Boolean = true, hasSecond: Boolean = true) =
        PowerSliderTravel(length = 300f, knobSize = 80f, inset = 10f, hasFirst, hasSecond)

    @Test
    fun knobFollowsTheFinger_upToTheEnds() {
        assertThat(travel.max).isEqualTo(100f)
        assertThat(travel.offsetFor(0f)).isEqualTo(0f)
        assertThat(travel.offsetFor(-40f)).isEqualTo(-40f)
        assertThat(travel.offsetFor(70f)).isEqualTo(70f)
        assertThat(travel.offsetFor(-500f)).isEqualTo(-100f)
        assertThat(travel.offsetFor(500f)).isEqualTo(100f)
    }

    @Test
    fun onlyTheEndsTrigger() {
        assertThat(travel.endAt(0f, null)).isNull()
        assertThat(travel.endAt(-90f, null)).isNull()
        assertThat(travel.endAt(90f, null)).isNull()
        assertThat(travel.endAt(-100f, null)).isEqualTo(PowerSliderEnd.FIRST)
        assertThat(travel.endAt(100f, null)).isEqualTo(PowerSliderEnd.SECOND)
    }

    @Test
    fun anEndIsLeftLaterThanItIsReached() {
        assertThat(travel.endAt(90f, PowerSliderEnd.SECOND)).isEqualTo(PowerSliderEnd.SECOND)
        assertThat(travel.endAt(80f, PowerSliderEnd.SECOND)).isNull()
        // The other end has to be reached first.
        assertThat(travel.endAt(90f, PowerSliderEnd.FIRST)).isNull()
    }

    @Test
    fun anEndWithoutAnActionCannotBeReached() {
        val onlyFirst = travel(hasSecond = false)
        for (pull in listOf(10f, 100f, 10_000f)) {
            val offset = onlyFirst.offsetFor(pull)
            assertThat(offset).isGreaterThan(0f)
            assertThat(offset).isLessThan(20f)
            assertThat(onlyFirst.endAt(offset, null)).isNull()
        }
        assertThat(onlyFirst.offsetFor(-100f)).isEqualTo(-100f)
    }

    @Test
    fun aSliderWithoutRoomNeverTriggers() {
        val tooShort = PowerSliderTravel(50f, 80f, 10f, hasFirst = true, hasSecond = true)
        assertThat(tooShort.offsetFor(50f)).isEqualTo(0f)
        assertThat(tooShort.endAt(tooShort.offsetFor(50f), null)).isNull()
    }

    @Test
    fun fit_standsUprightWhileThereIsRoom() {
        val fit = fit(width = 360f, height = 600f)
        assertThat(fit.isVertical).isTrue()
        assertThat(fit.length).isEqualTo(300f)
    }

    @Test
    fun fit_liesDownInLandscape() {
        val fit = fit(width = 800f, height = 250f)
        assertThat(fit.isVertical).isFalse()
        assertThat(fit.length).isEqualTo(300f)
    }

    @Test
    fun fit_isShortenedInASmallWindow() {
        val upright = fit(width = 320f, height = 360f)
        assertThat(upright.isVertical).isTrue()
        assertThat(upright.length).isEqualTo(260f)

        val tiny = fit(width = 200f, height = 150f)
        assertThat(tiny.length).isEqualTo(120f)
    }

    private fun fit(width: Float, height: Float) =
        PowerSliderFit.of(
            length = 300f,
            minLength = 120f,
            width = width,
            height = height,
            nameWidth = 100f,
            nameHeight = 50f,
        )
}
