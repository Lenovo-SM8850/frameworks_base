// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.ui.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import com.android.compose.animation.scene.ContentScope
import com.android.systemui.haptics.msdl.qs.TileHapticsViewModel
import com.android.systemui.qs.panels.shared.model.AxQsControl
import com.android.systemui.qs.panels.shared.model.AxQsGridLayout
import com.android.systemui.qs.panels.shared.model.AxQsGridPosition
import com.android.systemui.qs.panels.shared.model.AxQsGridSection
import com.android.systemui.qs.panels.shared.model.AxQsLayout
import com.android.systemui.qs.panels.shared.model.AxQsSpan
import com.android.systemui.qs.panels.shared.model.BrightnessSliderPosition
import com.android.systemui.qs.panels.shared.model.CONNECTIVITY_TILE_SPECS
import com.android.systemui.qs.panels.ui.viewmodel.AxQsViewModel
import com.android.systemui.qs.panels.ui.viewmodel.TileViewModel
import com.android.systemui.qs.panels.ui.viewmodel.toolbar.ToolbarViewModel

/**
 * The panel above the notifications of the combined shade in the styles with a collapsed panel: the
 * header of the open panel, one row of its tiles without names and slim sliders. All of
 * them are the elements of the open panel, so they move there as the shade opens.
 *
 * @param inset the space that the host already leaves at each side
 * @param sliders the sliders above or below the tiles, with a width
 * @param openProgress how far the way to the open panel is
 */
@Composable
internal fun ContentScope.AxQsCollapsedPanel(
    tiles: List<TileViewModel>,
    toolbarViewModel: ToolbarViewModel,
    axQsViewModel: AxQsViewModel,
    tileHapticsViewModelFactory: TileHapticsViewModel.Factory,
    listening: () -> Boolean,
    inset: Dp,
    clock: @Composable (Modifier) -> Unit,
    sliders: @Composable (BrightnessSliderPosition, Dp) -> Unit,
    openProgress: () -> Float,
    modifier: Modifier = Modifier,
) {
    // The open panel, so that an edited layout is followed.
    val layout = AxQsLayout.QS
    val controlColumns =
        axQsViewModel.columns(AxQsGridLayout.from(layout, AxQsGridSection.CONTROLS))
    val tileColumns = axQsViewModel.columns(AxQsGridLayout.from(layout, AxQsGridSection.TILES))
    val tilesBySpec = tiles.associateBy { it.spec.spec }
    val tileSpecs = tiles.map { it.spec.spec }
    val defaultLayout =
        remember(axQsViewModel, controlColumns, tileSpecs) {
            axQsViewModel.defaultLayout(controlColumns, tileSpecs)
        }
    val arrangement =
        axQsViewModel.arrangement(layout, controlColumns, tileSpecs, defaultLayout)
    val controlIds = arrangement.controls.orEmpty()
    val orderedTiles =
        axQsCollapsedOrder(
                controlIds,
                arrangement.positions,
                axQsViewModel.tileIds(controlColumns, tileSpecs, defaultLayout),
                tileSpecs,
            )
            .mapNotNull(tilesBySpec::get)
    val tileSize = LocalModularQsLook.current.cardTileSize

    // As far under the header above as the open panel is.
    BoxWithConstraints(modifier.fillMaxWidth().padding(top = CollapsedTopPadding)) {
        val widths = axQsGridWidths(axQsViewModel, inset, controlColumns, tileColumns)
        val columns = axQsCollapsedColumns(widths.control, tileSize)
        val shownTiles = orderedTiles.take(columns)
        TileListener(shownTiles, listening)
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = widths.sidePadding),
            verticalArrangement = Arrangement.spacedBy(widths.spacing),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ModularQsHeader(
                viewModel = toolbarViewModel,
                clock = clock,
                others = openProgress,
                modifier = Modifier.width(max(widths.control, widths.tile)),
            )
            sliders(BrightnessSliderPosition.TOP, widths.control)
            Row(
                modifier = Modifier.width(widths.control),
                horizontalArrangement =
                    Arrangement.spacedBy(
                        if (columns > 1) {
                            (widths.control - tileSize * columns) / (columns - 1)
                        } else {
                            0.dp
                        }
                    ),
            ) {
                shownTiles.forEach { tile ->
                    key(tile.spec.spec) {
                        AxQsTileElement(
                            tile = tile,
                            span = AxQsSpan.TileDefault,
                            listening = listening,
                            detailsViewModel = null,
                            tileHapticsViewModelFactory = tileHapticsViewModelFactory,
                            modifier = Modifier.size(tileSize),
                        )
                    }
                }
            }
            sliders(BrightnessSliderPosition.BOTTOM, widths.control)
        }
    }
}

/**
 * The tiles of the collapsed panel in order: those of the control grid in reading order, then those
 * of the tile section.
 *
 * @param positions where the editor put the controls, the others follow in the order they are in
 */
internal fun axQsCollapsedOrder(
    controlIds: List<String>,
    positions: Map<String, AxQsGridPosition>,
    areaIds: List<String>,
    tileSpecs: List<String>,
): List<String> {
    // The connectivity card stands for the tiles in its rows.
    val connectivity = CONNECTIVITY_TILE_SPECS.filter(tileSpecs::contains).take(3)
    return controlIds
        .sortedWith(
            compareBy<String> { positions[it]?.row ?: Int.MAX_VALUE }
                .thenBy { positions[it]?.column ?: Int.MAX_VALUE }
        )
        .flatMap { if (it == AxQsControl.CONNECTIVITY.id) connectivity else listOf(it) }
        .plus(areaIds)
        .filter(tileSpecs::contains)
        .distinct()
}

/** How many tiles of [tileSize] fit in a row that is [width] wide. */
internal fun axQsCollapsedColumns(width: Dp, tileSize: Dp): Int =
    ((width + CollapsedTileGap) / (tileSize + CollapsedTileGap)).toInt().coerceAtLeast(1)

/** The least room between two tiles of the collapsed panel. */
private val CollapsedTileGap = 6.dp
private val CollapsedTopPadding = 16.dp
