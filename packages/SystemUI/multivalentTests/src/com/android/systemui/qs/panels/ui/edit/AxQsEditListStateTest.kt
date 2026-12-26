// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.ui.edit

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.qs.panels.shared.model.AxQsGridItem
import com.android.systemui.qs.panels.shared.model.AxQsGridPosition
import com.android.systemui.qs.panels.shared.model.AxQsGridSection
import com.android.systemui.qs.panels.shared.model.AxQsSpan
import com.android.systemui.qs.panels.ui.compose.AxQsGridCell
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class AxQsEditListStateTest : SysuiTestCase() {

    private val cells =
        (0 until 2).flatMap { row ->
            (0 until COLUMNS).map { column ->
                AxQsGridCell(AxQsGridPosition(column, row), bounds(column, row))
            }
        }

    @Test
    fun moveBy_swapsThePlacesOfTwoOfOneSize() {
        val state = state(item("a", 1, 0), item("b", 1, 1))

        assertThat(state.moveBy("a", 1, COLUMNS) { AxQsGridSection.CONTROLS }).isTrue()

        assertThat(state.items.map { it.id }).containsExactly("b", "a").inOrder()
        assertThat(state.positions())
            .containsExactly("a", AxQsGridPosition(1, 0), "b", AxQsGridPosition(0, 0))
    }

    @Test
    fun moveBy_placesAgainWhenTheSizesDiffer() {
        val state = state(item("a", 2, 0), item("b", 1, 2))

        assertThat(state.moveBy("b", -1, COLUMNS) { AxQsGridSection.CONTROLS }).isTrue()

        assertThat(state.positions())
            .containsExactly("b", AxQsGridPosition(0, 0), "a", AxQsGridPosition(1, 0))
    }

    @Test
    fun moveBy_keepsTheNewOrderWhereTheSmallerOneWouldMoveBack() {
        val state = state(item("x", 3, 0), item("b", 1, 3), item("a", 2, 0, row = 1))

        assertThat(state.moveBy("a", -1, COLUMNS) { AxQsGridSection.CONTROLS }).isTrue()

        assertThat(state.positions())
            .containsExactly(
                "x",
                AxQsGridPosition(0, 0),
                "a",
                AxQsGridPosition(0, 1),
                "b",
                AxQsGridPosition(2, 1),
            )
    }

    @Test
    fun moveBy_stopsAtTheEnds() {
        val state = state(item("a", 1, 0), item("b", 1, 1))

        assertThat(state.moveBy("a", -1, COLUMNS) { AxQsGridSection.CONTROLS }).isFalse()
        assertThat(state.moveBy("b", 1, COLUMNS) { AxQsGridSection.CONTROLS }).isFalse()
    }

    /** A list that was laid out with its items at their places. */
    private fun state(vararg items: AxQsGridItem<Unit>): AxQsEditListState<Unit> {
        val state = AxQsEditListState(items.toList())
        state.updateGridOrigin(AxQsGridSection.CONTROLS, Offset.Zero)
        state.updateGridCells(AxQsGridSection.CONTROLS, cells)
        items.forEach {
            val position = checkNotNull(it.position)
            state.updateItemBounds(
                it.id,
                AxQsGridSection.CONTROLS,
                bounds(position.column, position.row),
            )
        }
        return state
    }

    private fun item(id: String, columns: Int, column: Int, row: Int = 0): AxQsGridItem<Unit> {
        val span = AxQsSpan(columns, 1)
        return AxQsGridItem(id, span, span, span, Unit, AxQsGridPosition(column, row))
    }

    private fun bounds(column: Int, row: Int) =
        Rect(Offset(column * 100f, row * 100f), Offset((column + 1) * 100f, (row + 1) * 100f))

    private companion object {
        const val COLUMNS = 4
    }
}
