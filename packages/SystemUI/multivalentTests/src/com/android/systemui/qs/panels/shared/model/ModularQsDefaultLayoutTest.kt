// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.shared.model

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class ModularQsDefaultLayoutTest : SysuiTestCase() {

    private val tiles =
        listOf("wifi", "internet", "bt", "cell", "dnd", "flashlight", "rotation", "airplane") +
            List(20) { "tile$it" }

    @Test
    fun everyLayout_staysInTheGridWithoutOverlaps() = forEachLayout { name, columns, layout ->
        val cells = layout.cells()

        assertWithMessage(name).that(cells).containsNoDuplicates()
        assertWithMessage(name).that(cells.maxOf { it.column }).isLessThan(columns)
        assertWithMessage(name)
            .that(layout.positions.keys)
            .containsExactlyElementsIn(layout.controls)
    }

    @Test
    fun everyLayout_fillsTheFirstRowWhileTilesAreLeft() = forEachLayout { name, columns, layout ->
        assertWithMessage(name).that(layout.cells().count { it.row == 0 }).isEqualTo(columns)
    }

    @Test
    fun oneUi_hasTheConnectionTilesAndTheSlidersOverTheMediaCard() {
        val layout = modularQsDefaultLayout(ModularQsStyle.ONE_UI, 4, tiles)

        assertThat(layout.controls!!.take(3))
            .containsExactly("wifi", "bt", AxQsControl.TILES.id)
            .inOrder()
        assertThat(layout.spans["wifi"]).isEqualTo(AxQsSpan(2, 1))
        assertThat(layout.positions[AxQsControl.BRIGHTNESS_HORIZONTAL.id])
            .isEqualTo(AxQsGridPosition(0, 3))
        assertThat(layout.positions[AxQsControl.MEDIA.id]).isEqualTo(AxQsGridPosition(0, 5))
    }

    private fun forEachLayout(check: (String, Int, ModularQsArrangement) -> Unit) {
        ModularQsStyle.entries.forEach { style ->
            val columns = MODULAR_QS_DEFAULT_COLUMNS
            check(style.name, columns, modularQsDefaultLayout(style, columns, tiles))
        }
    }

    @Test
    fun savedControls_areTheDefaultOnesWhenNoneOfThemAreLeft() {
        val tiles = listOf("wifi", "dnd")

        assertThat(ModularQsArrangement().savedControls(tiles)).isNull()
        assertThat(ModularQsArrangement(controls = listOf("gone")).savedControls(tiles)).isNull()
        assertThat(ModularQsArrangement(controls = emptyList()).savedControls(tiles)).isEmpty()
        assertThat(ModularQsArrangement(controls = listOf("gone", "dnd")).savedControls(tiles))
            .containsExactly("gone", "dnd")
            .inOrder()
        assertThat(
                ModularQsArrangement(controls = listOf(AxQsControl.MEDIA.id))
                    .savedControls(emptyList())
            )
            .containsExactly(AxQsControl.MEDIA.id)
    }

    private fun ModularQsArrangement.cells(): List<AxQsGridPosition> =
        controls!!.flatMap { id ->
            val position = positions.getValue(id)
            val span = spans.getValue(id)
            List(span.columns * span.rows) {
                AxQsGridPosition(
                    position.column + it % span.columns,
                    position.row + it / span.columns,
                )
            }
        }
}
