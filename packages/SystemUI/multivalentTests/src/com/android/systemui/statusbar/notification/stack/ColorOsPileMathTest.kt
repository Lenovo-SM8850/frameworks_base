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
class ColorOsPileMathTest : SysuiTestCase() {
    private val sizes =
        ColorOsPileMath.Sizes(
            gap = 8f,
            slowY = 40f,
            slowScale = 30f,
            fade = 12f,
            tall = 134f,
            tallHeld = 98f,
            firstEdge = 33f,
            secondEdge = 30f,
        )
    private val math = ColorOsPileMath(sizes)

    /** The cards of a list that is scrolled by [scroll]. */
    private fun list(vararg heights: Float, scroll: Float = 0f) {
        math.clear()
        var y = -scroll
        for (height in heights) {
            math.add(y, height)
            y += height + sizes.gap
        }
    }

    private fun assertIsInList(i: Int, y: Float) {
        assertThat(math.y[i]).isWithin(TOLERANCE).of(y)
        assertThat(math.scale[i]).isEqualTo(1f)
        assertThat(math.alpha[i]).isEqualTo(1f)
        assertThat(math.hidden[i]).isFalse()
    }

    @Test
    fun slide_noCards() {
        list()
        math.slide(bottom = 300f, slowsLast = true)
        assertThat(math.count).isEqualTo(0)
    }

    @Test
    fun slide_singleCard_staysInPlace() {
        list(80f)
        math.slide(bottom = 300f, slowsLast = true)
        assertIsInList(0, 0f)
    }

    @Test
    fun slide_allFit_stayInPlace() {
        list(80f, 80f, 80f)
        math.slide(bottom = 400f, slowsLast = true)
        assertIsInList(0, 0f)
        assertIsInList(1, 88f)
        assertIsInList(2, 176f)
    }

    @Test
    fun slide_oneWaitsBehindLastWhole_restIsHidden() {
        list(80f, 80f, 80f, 80f, 80f, 80f)
        math.slide(bottom = 200f, slowsLast = true)
        assertIsInList(0, 0f)
        assertIsInList(1, 88f)
        // It stops at the bottom, under the card above.
        assertThat(math.y[2]).isWithin(TOLERANCE).of(120f)
        assertThat(math.scale[2]).isLessThan(1f)
        assertThat(math.hidden[2]).isFalse()
        assertThat(math.hidden[3]).isTrue()
        assertThat(math.hidden[4]).isTrue()
    }

    @Test
    fun slide_endOfList_lastIsWhole() {
        // The footer leaves the last card 48 above the bottom.
        list(80f, 80f, 80f, 80f, scroll = 200f)
        math.slide(bottom = 192f, slowsLast = true)
        for (i in 0 until 4) assertIsInList(i, i * 88f - 200f)
    }

    @Test
    fun slide_lastCardWithoutFooter_isNotSlowed() {
        list(80f, 80f)
        math.slide(bottom = 168f, slowsLast = false)
        assertIsInList(1, 88f)
    }

    @Test
    fun slide_lastCard_slowsBeforeItStops() {
        list(80f, 80f)
        math.slide(bottom = 168f, slowsLast = true)
        assertThat(math.y[1]).isGreaterThan(48f)
        assertThat(math.y[1]).isLessThan(88f)
        assertThat(math.scale[1]).isLessThan(1f)
    }

    @Test
    fun slide_waitingCardFadesWithTheStripLeftForIt() {
        list(80f, 80f)
        math.slide(bottom = 86f, slowsLast = false)
        assertThat(math.alpha[1]).isWithin(TOLERANCE).of(0.5f)
        list(80f, 80f)
        math.slide(bottom = 80f, slowsLast = false)
        assertThat(math.alpha[1]).isEqualTo(0f)
        assertThat(math.hidden[1]).isTrue()
    }

    @Test
    fun slide_tallCard_isHeldByItsTop() {
        list(80f, 300f, 80f)
        math.slide(bottom = 250f, slowsLast = false)
        // There is room for the part that is held, so the card is in its place.
        assertIsInList(1, 88f)
        assertThat(math.hidden[2]).isTrue()

        list(80f, 300f, 80f)
        math.slide(bottom = 150f, slowsLast = false)
        assertThat(math.y[1]).isWithin(TOLERANCE).of(52f)
    }

    @Test
    fun slide_isContinuousWhileScrolling() {
        val heights = floatArrayOf(68f, 104f, 200f, 86f, 68f, 104f)
        var before: FloatArray? = null
        for (step in 0..800) {
            list(*heights, scroll = step * 0.5f)
            math.slide(bottom = 260f, slowsLast = true)
            val now = FloatArray(math.count) { math.topOf(it) }
            before?.forEachIndexed { i, y -> assertThat(now[i]).isWithin(1f).of(y) }
            before = now
        }
    }

    @Test
    fun pile_allFit_noPile() {
        list(80f, 80f)
        assertThat(math.pile(bottom = 168f)).isEqualTo(2)
        assertIsInList(0, 0f)
        assertIsInList(1, 88f)
    }

    @Test
    fun pile_edgesAreRightUnderLastWhole() {
        list(80f, 104f, 68f, 86f, 80f)
        val whole = 88f + 104f
        assertThat(math.pile(bottom = whole + 63f)).isEqualTo(2)
        assertIsInList(1, 88f)
        assertThat(math.wholeBottom).isEqualTo(whole)
        assertThat(math.bottomOf(2)).isWithin(TOLERANCE).of(whole + 33f)
        assertThat(math.scale[2]).isEqualTo(0.9f)
        assertThat(math.bottomOf(3)).isWithin(TOLERANCE).of(whole + 63f)
        assertThat(math.scale[3]).isEqualTo(0.8f)
        assertThat(math.hidden[3]).isFalse()
        assertThat(math.hidden[4]).isTrue()
    }

    @Test
    fun pile_moreRoomThanNeeded_edgesStayAtTheCard() {
        list(80f, 80f, 80f)
        assertThat(math.pile(bottom = 150f)).isEqualTo(1)
        assertThat(math.bottomOf(1)).isWithin(TOLERANCE).of(113f)
    }

    @Test
    fun pile_noneIsWhole_edgesAreAtTheBottom() {
        list(80f, 80f, 80f)
        assertThat(math.pile(bottom = 63f)).isEqualTo(0)
        assertThat(math.wholeBottom).isEqualTo(0f)
        assertThat(math.bottomOf(0)).isWithin(TOLERANCE).of(33f)
        assertThat(math.bottomOf(1)).isWithin(TOLERANCE).of(63f)
    }

    @Test
    fun add_afterClear_hasNothingOfTheLastPass() {
        list(80f, 80f, 80f, 80f)
        math.slide(bottom = 100f, slowsLast = true)
        list(80f, 80f, 80f, 80f)
        math.slide(bottom = 1000f, slowsLast = true)
        for (i in 0 until 4) assertIsInList(i, i * 88f)
    }

    @Test
    fun mask_growsWithWhatIsCovered() {
        assertThat(ColorOsPileMath.mask(0f)).isEqualTo(0f)
        assertThat(ColorOsPileMath.mask(0.5f)).isWithin(TOLERANCE).of(0.04f)
        assertThat(ColorOsPileMath.mask(1f)).isWithin(TOLERANCE).of(0.08f)
    }

    private companion object {
        const val TOLERANCE = 0.001f
    }
}
