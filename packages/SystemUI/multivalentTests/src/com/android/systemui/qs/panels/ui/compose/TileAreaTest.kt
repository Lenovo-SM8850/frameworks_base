// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.ui.compose

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class TileAreaTest : SysuiTestCase() {

    /** Two rows of four tiles of 58px fit while it is closed, at a density of 1. */
    private fun metrics(count: Int) =
        TileAreaMetrics(
            width = 360f,
            closedHeight = 156f,
            count = count,
            columns = 4,
            tileSize = 58.dp,
            tileGap = 12.dp,
            density = Density(1f),
        )

    @Test
    fun empty_hasNoRowsAndDoesNotGrow() {
        val metrics = metrics(0)

        assertThat(metrics.rows).isEqualTo(0)
        assertThat(metrics.closedRows).isEqualTo(2)
        assertThat(metrics.closedCount).isEqualTo(0)
        assertThat(metrics.overflows).isFalse()
        assertThat(metrics.extraHeight).isWithin(TOLERANCE).of(0f)
    }

    @Test
    fun oneTile_growsForItsName() {
        val metrics = metrics(1)

        assertThat(metrics.rows).isEqualTo(1)
        assertThat(metrics.closedCount).isEqualTo(1)
        assertThat(metrics.overflows).isFalse()
        assertThat(metrics.extraHeight).isWithin(TOLERANCE).of(34f)
    }

    @Test
    fun exactlyFull_growsOnlyForTheNames() {
        val metrics = metrics(8)

        assertThat(metrics.rows).isEqualTo(2)
        assertThat(metrics.closedCount).isEqualTo(8)
        assertThat(metrics.overflows).isFalse()
        assertThat(metrics.extraHeight).isWithin(TOLERANCE).of(68f)
    }

    @Test
    fun overfull_growsForTheRowsAndTheNames() {
        val metrics = metrics(9)

        assertThat(metrics.rows).isEqualTo(3)
        assertThat(metrics.closedRows).isEqualTo(2)
        assertThat(metrics.closedCount).isEqualTo(8)
        assertThat(metrics.overflows).isTrue()
        assertThat(metrics.extraHeight).isWithin(TOLERANCE).of(172f)
    }

    @Test
    fun closed_showsOnlyTheFirstRows() {
        val metrics = metrics(9)

        assertThat(metrics.tile).isWithin(TOLERANCE).of(58f)
        assertThat(metrics.topOf(0, 0f)).isWithin(TOLERANCE).of(14f)
        assertThat(metrics.topOf(4, 0f)).isWithin(TOLERANCE).of(84f)
        assertThat(metrics.middleOf(0)).isWithin(TOLERANCE).of(51f)
        assertThat(metrics.middleOf(3)).isWithin(TOLERANCE).of(309f)
        assertThat(metrics.shownAt(4, 0f)).isWithin(TOLERANCE).of(1f)
        assertThat(metrics.shownAt(8, 0f)).isWithin(TOLERANCE).of(0f)
    }

    @Test
    fun open_showsAllRowsWithTheirNames() {
        val metrics = metrics(9)

        assertThat(metrics.topOf(4, 1f)).isWithin(TOLERANCE).of(118f)
        assertThat(metrics.topOf(8, 1f)).isWithin(TOLERANCE).of(222f)
        assertThat(metrics.shownAt(8, 1f)).isWithin(TOLERANCE).of(1f)
        // The room under the last name is the one above the first tile.
        assertThat(metrics.topOf(8, 1f) + metrics.tile + metrics.labelRoom + 14f)
            .isWithin(TOLERANCE)
            .of(metrics.closedHeight + metrics.extraHeight)
    }

    @Test
    fun rowShift_movesWhatIsBelowAndNotWhatIsBeside() {
        // An area in the rows 1 and 2 of the grid, which ends before row 3.
        val shifts = (0..4).map { row -> axQsGridShift(row, grownEndRow = 3, extra = 100) }

        assertThat(shifts).containsExactly(0, 0, 0, 100, 100).inOrder()
    }

    private companion object {
        const val TOLERANCE = 0.01f
    }
}
