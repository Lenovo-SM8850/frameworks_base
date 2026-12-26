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
class AxQsGridRowsTest : SysuiTestCase() {

    @Test
    fun rowsWithoutLabels_followEachOtherAtTheSpacing() {
        assertThat(rowTops(rows = 3, labelledRows = emptySet())).containsExactly(0, 110, 220)
            .inOrder()
    }

    @Test
    fun rowWithLabels_hasRoomForThemUnderItsCells() {
        assertThat(rowTops(rows = 4, labelledRows = setOf(1))).containsExactly(0, 110, 238, 348)
            .inOrder()
    }

    @Test
    fun noRows_haveNoTops() {
        assertThat(rowTops(rows = 0, labelledRows = emptySet())).isEmpty()
    }

    private fun rowTops(rows: Int, labelledRows: Set<Int>) =
        axQsRowTops(
            rows = rows,
            cellHeight = 100,
            spacing = 10,
            labelledRows = labelledRows,
            labelHeight = 24,
            labelSpacing = 4,
        )
}
