// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.ui.compose

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class QsTwoPanesTest : SysuiTestCase() {

    @Test
    fun shortControlsAndHighTiles_fitAfterTheCut() {
        val heights = listOf(100, 100, 100, 100)

        assertThat(qsPanesFit(heights, gaps = List(4) { 10 }, available = 250)).isTrue()
    }

    @Test
    fun rowHigherThanAvailable_doesNotFit() {
        val heights = listOf(100, 300, 100)

        assertThat(qsPanesFit(heights, gaps = List(3) { 10 }, available = 250)).isFalse()
    }

    @Test
    fun noRows_fit() {
        assertThat(qsPanesFit(emptyList(), emptyList(), available = 100)).isTrue()
    }

    @Test
    fun mediaWithoutHeight_addsNoGap() {
        val heights = listOf(0, 100, 100)

        assertThat(qsPanesFit(heights, gaps = List(3) { 10 }, available = 100)).isTrue()
    }

    @Test
    fun extraHeight_fitsWhereItsPaneHasTheRoom() {
        assertThat(fitsExtra(listOf(100, 100, 100), index = 2, extra = 150)).isTrue()
        assertThat(fitsExtra(listOf(100, 100, 100), index = 2, extra = 151)).isFalse()
    }

    @Test
    fun extraHeight_doesNotPushOtherRowsOutOfSight() {
        // The first pane has the room, but then the rows after it are too high for the second.
        assertThat(fitsExtra(listOf(100, 100, 200), index = 0, extra = 150)).isFalse()
    }

    @Test
    fun extraHeight_fitsBesideRowsThatScrollAnyway() {
        assertThat(fitsExtra(listOf(100, 400), index = 0, extra = 150)).isTrue()
        assertThat(fitsExtra(listOf(100, 400), index = 1, extra = 1)).isFalse()
    }

    private fun fitsExtra(heights: List<Int>, index: Int, extra: Int): Boolean =
        qsPanesFitExtra(heights, List(heights.size) { 10 }, index, extra, available = 250)
}
