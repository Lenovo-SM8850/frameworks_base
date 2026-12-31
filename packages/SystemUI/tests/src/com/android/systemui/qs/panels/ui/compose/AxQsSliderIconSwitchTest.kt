// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.ui.compose

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class AxQsSliderIconSwitchTest : SysuiTestCase() {

    @Test
    fun smallIcon_growsAroundItsCenter() {
        assertThat(axQsIconTouchTarget(Rect(40f, 10f, 60f, 30f), 48f))
            .isEqualTo(Rect(26f, -4f, 74f, 44f))
    }

    @Test
    fun largeIcon_keepsItsSize() {
        assertThat(axQsIconTouchTarget(Rect(0f, 0f, 60f, 50f), 48f))
            .isEqualTo(Rect(0f, 0f, 60f, 50f))
    }

    @Test
    fun tap_goesOnWithOneStillFinger() {
        val held = change(FIRST)
        val released = change(FIRST, pressed = false)

        assertThat(tapChange(held)).isSameInstanceAs(held)
        assertThat(tapChange(released)).isSameInstanceAs(released)
    }

    @Test
    fun tap_endsWithASecondFinger() {
        assertThat(tapChange(change(FIRST), change(SECOND, previousPressed = false))).isNull()
        assertThat(tapChange(change(FIRST, pressed = false), change(SECOND, pressed = false)))
            .isNull()
    }

    @Test
    fun tap_endsOnceConsumed() {
        assertThat(tapChange(change(FIRST, consumed = true))).isNull()
    }

    @Test
    fun tap_endsPastTheSlopOrWithoutItsFinger() {
        assertThat(tapChange(change(FIRST, position = Offset(SLOP, 0f)))).isNull()
        assertThat(tapChange()).isNull()
    }

    private fun tapChange(vararg changes: PointerInputChange) =
        axQsTapChange(changes.toList(), FIRST, Offset.Zero, SLOP)

    private fun change(
        id: PointerId,
        position: Offset = Offset.Zero,
        pressed: Boolean = true,
        previousPressed: Boolean = true,
        consumed: Boolean = false,
    ) =
        PointerInputChange(
            id = id,
            uptimeMillis = 1L,
            position = position,
            pressed = pressed,
            previousUptimeMillis = 0L,
            previousPosition = Offset.Zero,
            previousPressed = previousPressed,
            isInitiallyConsumed = consumed,
        )

    private companion object {
        val FIRST = PointerId(1L)
        val SECOND = PointerId(2L)
        const val SLOP = 8f
    }
}
