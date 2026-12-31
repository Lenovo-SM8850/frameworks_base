// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.ui.compose

import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.qs.panels.shared.model.AxQsControl
import com.android.systemui.qs.panels.shared.model.AxQsGridPosition
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class AxQsCollapsedPanelTest : SysuiTestCase() {

    private val tiles = listOf("wifi", "bt", "flashlight", "rotation")

    @Test
    fun order_tilesOfTheControlGridComeFirst() {
        val order =
            axQsCollapsedOrder(
                controlIds = listOf("bt", AxQsControl.TILES.id, "wifi"),
                positions = emptyMap(),
                areaIds = listOf("rotation", "flashlight"),
                tileSpecs = tiles,
            )

        assertThat(order).containsExactly("bt", "wifi", "rotation", "flashlight").inOrder()
    }

    @Test
    fun order_editedControlGridIsReadByRows() {
        val order =
            axQsCollapsedOrder(
                controlIds = listOf("wifi", "bt", "flashlight", "rotation"),
                positions =
                    mapOf(
                        "wifi" to AxQsGridPosition(column = 0, row = 1),
                        "bt" to AxQsGridPosition(column = 2, row = 0),
                        "flashlight" to AxQsGridPosition(column = 0, row = 0),
                    ),
                areaIds = emptyList(),
                tileSpecs = tiles,
            )

        assertThat(order).containsExactly("flashlight", "bt", "wifi", "rotation").inOrder()
    }

    @Test
    fun order_connectivityCardStandsForItsTiles_andNoTileComesTwice() {
        val order =
            axQsCollapsedOrder(
                controlIds = listOf("flashlight", AxQsControl.CONNECTIVITY.id),
                positions = emptyMap(),
                areaIds = listOf("bt", "rotation", "gone"),
                tileSpecs = tiles,
            )

        assertThat(order).containsExactly("flashlight", "wifi", "bt", "rotation").inOrder()
    }

    @Test
    fun columns_asManyAsFitWithRoomBetween() {
        assertThat(axQsCollapsedColumns(width = 378.dp, tileSize = 58.dp, gap = 6.dp)).isEqualTo(6)
        assertThat(axQsCollapsedColumns(width = 377.dp, tileSize = 58.dp, gap = 6.dp)).isEqualTo(5)
    }

    @Test
    fun columns_atLeastOne() {
        assertThat(axQsCollapsedColumns(width = 0.dp, tileSize = 58.dp, gap = 6.dp)).isEqualTo(1)
    }
}
