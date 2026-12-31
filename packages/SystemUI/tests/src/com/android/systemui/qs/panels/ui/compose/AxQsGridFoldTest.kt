// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.ui.compose

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.qs.panels.shared.model.AxQsGridItem
import com.android.systemui.qs.panels.shared.model.AxQsSpan
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class AxQsGridFoldTest : SysuiTestCase() {

    @Test
    fun fullWidthItem_takesOneRow_andWhatIsBelowMovesUp() {
        val placements =
            listOf(
                placement("above", columns = 4, rows = 1, row = 0),
                placement("media", columns = 4, rows = 3, row = 1),
                placement("below", columns = 2, rows = 1, row = 4),
            )

        val folded = foldAxQsPlacements(placements, columns = 4, foldedIds = setOf("media"))

        assertThat(folded.map { it.row }).containsExactly(0, 1, 2).inOrder()
        assertThat(folded.map { it.item.span.rows }).containsExactly(1, 1, 1).inOrder()
    }

    @Test
    fun narrowItem_keepsItsRows() {
        val placements =
            listOf(
                placement("media", columns = 2, rows = 2, row = 0),
                placement("below", columns = 2, rows = 1, row = 2),
            )

        assertThat(foldAxQsPlacements(placements, columns = 4, foldedIds = setOf("media")))
            .isEqualTo(placements)
    }

    @Test
    fun nothingToFold_keepsThePlacements() {
        val placements = listOf(placement("media", columns = 4, rows = 2, row = 0))

        assertThat(foldAxQsPlacements(placements, columns = 4, foldedIds = emptySet()))
            .isEqualTo(placements)
    }

    private fun placement(id: String, columns: Int, rows: Int, row: Int): AxQsPlacement<Unit> {
        val span = AxQsSpan(columns, rows)
        return AxQsPlacement(AxQsGridItem(id, span, span, span, Unit), column = 0, row = row)
    }
}
