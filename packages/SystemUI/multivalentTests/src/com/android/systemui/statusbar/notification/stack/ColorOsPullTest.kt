/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.notification.stack

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class ColorOsPullTest : SysuiTestCase() {
    private val pull = ColorOsPull().apply { setCount(4) }

    private fun assertOffsets(vararg offsets: Float) {
        for (i in offsets.indices) {
            assertThat(pull.offset(i)).isWithin(TOLERANCE).of(offsets[i])
        }
    }

    private fun frame() = pull.step(seconds = 0.016f, pixel = 1f)

    @Test
    fun pullPastTop_furtherCardsMoveMore() {
        assertThat(pull.set(100f, isHeld = true)).isTrue()
        assertOffsets(24f, 30f, 36f, 42f)
        assertThat(pull.isSpringing).isFalse()
    }

    @Test
    fun pullPastBottom_cardsFurtherUpMoveMore() {
        pull.set(-100f, isHeld = true)
        assertOffsets(-48f, -42f, -36f, -30f)
    }

    @Test
    fun fingerBringsListBack_noSpring() {
        pull.set(100f, isHeld = true)
        pull.set(0f, isHeld = true)
        assertOffsets(0f, 0f, 0f, 0f)
        assertThat(pull.isSpringing).isFalse()
    }

    @Test
    fun letGo_springsBackAndEnds() {
        pull.set(100f, isHeld = true)
        assertThat(pull.set(100f, isHeld = false)).isTrue()
        assertThat(pull.isSpringing).isTrue()
        frame()
        assertThat(pull.offset(0)).isLessThan(24f)
        assertThat(pull.offset(3)).isGreaterThan(pull.offset(0))
        // What the panel would do on its way back does not matter to the cards.
        assertThat(pull.set(40f, isHeld = false)).isFalse()
        var frames = 0
        while (pull.isSpringing && frames < 200) {
            frame()
            frames++
        }
        assertThat(frames).isLessThan(200)
        assertOffsets(0f, 0f, 0f, 0f)
    }

    @Test
    fun flingPastEnd_goesOutAndBack() {
        pull.set(20f, isHeld = false)
        pull.set(60f, isHeld = false)
        assertOffsets(14.4f)
        assertThat(pull.isSpringing).isFalse()
        pull.set(50f, isHeld = false)
        assertThat(pull.isSpringing).isTrue()
    }

    @Test
    fun grabWhileSpringing_staysWhereTheCardIs() {
        pull.set(100f, isHeld = true)
        pull.set(100f, isHeld = false)
        repeat(3) { frame() }
        val first = pull.offset(0)
        pull.set(70f, isHeld = true)
        assertThat(pull.isSpringing).isFalse()
        assertOffsets(first)
    }

    @Test
    fun removedCards_haveNoOffset() {
        pull.set(100f, isHeld = true)
        pull.setCount(2)
        assertThat(pull.offset(2)).isEqualTo(0f)
        assertOffsets(24f, 30f)
    }

    @Test
    fun noCards() {
        pull.setCount(0)
        pull.set(100f, isHeld = true)
        pull.set(100f, isHeld = false)
        frame()
        assertThat(pull.isSpringing).isFalse()
    }

    private companion object {
        const val TOLERANCE = 0.01f
    }
}
