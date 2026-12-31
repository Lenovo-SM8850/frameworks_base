// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.ui.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.compose.animation.scene.ContentScope
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.systemui.brightness.ui.viewmodel.BrightnessSliderViewModel
import com.android.systemui.haptics.msdl.qs.TileHapticsViewModel
import com.android.systemui.qs.panels.shared.model.AxQsControl
import com.android.systemui.qs.panels.shared.model.AxQsGridPosition
import com.android.systemui.qs.panels.shared.model.AxQsGridSection
import com.android.systemui.qs.panels.shared.model.AxQsLayout
import com.android.systemui.qs.panels.shared.model.AxQsSpan
import com.android.systemui.qs.panels.shared.model.AxQsVerticalSliderStyle
import com.android.systemui.qs.panels.shared.model.CONNECTIVITY_TILE_SPECS
import com.android.systemui.qs.panels.ui.viewmodel.AxQsViewModel
import com.android.systemui.qs.panels.ui.viewmodel.TileViewModel
import com.android.systemui.qs.panels.ui.viewmodel.toolbar.ToolbarViewModel
import com.android.systemui.qs.shared.style.GlassFade
import com.android.systemui.qs.shared.ui.QuickSettings.Elements
import com.android.systemui.scene.shared.model.Scenes

/**
 * The panel above the notifications of the combined shade in the styles with a collapsed panel: the
 * header of the open panel, one row of its tiles without names and a slim brightness slider. The
 * header moves into the open panel as the shade opens, and the others fade over to it.
 *
 * @param showBrightness whether the settings show the brightness slider
 * @param onBrightnessDetails called for the button at the end of that slider
 * @param inset the space that the host already leaves at each side
 */
@Composable
internal fun ContentScope.AxQsCollapsedPanel(
    tiles: List<TileViewModel>,
    toolbarViewModel: ToolbarViewModel,
    axQsViewModel: AxQsViewModel,
    brightnessSliderViewModel: BrightnessSliderViewModel,
    tileHapticsViewModelFactory: TileHapticsViewModel.Factory,
    showBrightness: Boolean,
    onBrightnessDetails: () -> Unit,
    listening: () -> Boolean,
    inset: Dp,
    clock: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tilesBySpec = tiles.associateBy { it.spec.spec }
    val tileSpecs = tiles.map { it.spec.spec }
    // Of the open panel, so that an edited layout is followed.
    val controlIds =
        axQsViewModel.orderedIds(
            layout = AxQsLayout.QS,
            section = AxQsGridSection.CONTROLS,
            availableIds = tileSpecs + AxQsControl.entries.map(AxQsControl::id),
            defaultIds = tileSpecs,
        )
    val areaIds =
        axQsViewModel.orderedIds(
            layout = AxQsLayout.QS,
            section = AxQsGridSection.TILES,
            availableIds = tileSpecs,
            defaultIds = tileSpecs,
        )
    val orderedTiles =
        axQsCollapsedOrder(controlIds, axQsViewModel.controlPositions(), areaIds, tileSpecs)
            .mapNotNull(tilesBySpec::get)
    val tileSize = LocalModularQsLook.current.cardTileSize

    // As far under the header above as the open panel is.
    BoxWithConstraints(modifier.fillMaxWidth().padding(top = CollapsedTopPadding)) {
        val sidePadding = axQsSidePadding(inset)
        val width = (maxWidth - sidePadding * 2).coerceAtLeast(0.dp)
        val columns = axQsCollapsedColumns(width, tileSize, CollapsedTileGap)
        val shownTiles = orderedTiles.take(columns)
        TileListener(shownTiles, listening)
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = sidePadding),
            verticalArrangement =
                Arrangement.spacedBy(AxTileDefaults.TileSpacing * LocalTileScale.current),
        ) {
            ModularQsHeader(
                viewModel = toolbarViewModel,
                clock = clock,
                others = {
                    quickSettingsProgress(layoutState.currentTransition).coerceIn(0f, 1f)
                },
            )
            Row(
                horizontalArrangement =
                    Arrangement.spacedBy(
                        if (columns > 1) (width - tileSize * columns) / (columns - 1) else 0.dp
                    )
            ) {
                shownTiles.forEach { tile ->
                    key(tile.spec.spec) {
                        AxQsTileElement(
                            key = Elements.collapsedPanelKey(tile.spec.spec),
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
            if (showBrightness) {
                val key = Elements.collapsedPanelKey(AxQsControl.BRIGHTNESS_HORIZONTAL.id)
                Element(key, Modifier.fillMaxWidth().height(CollapsedSliderHeight)) {
                    GlassFade({ glassAlpha(key) }) {
                        Box {
                            AxQsBrightnessControl(
                                vertical = false,
                                verticalStyle = AxQsVerticalSliderStyle.FLAT,
                                viewModel = brightnessSliderViewModel,
                                entranceProgress = { 1f },
                                modifier = Modifier.fillMaxSize(),
                            )
                            AxQsSliderDetailsButton(
                                viewModel = brightnessSliderViewModel,
                                onClick = onBrightnessDetails,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** How far the way from the notifications to Quick Settings is, 0 without a way between them. */
private fun quickSettingsProgress(transition: TransitionState.Transition?): Float =
    when {
        transition?.isTransitioningBetween(Scenes.Shade, Scenes.QuickSettings) != true -> 0f
        transition.toContent == Scenes.QuickSettings -> transition.progress
        else -> 1f - transition.progress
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

/** How many tiles of [tileSize] with at least [gap] between them fit in a row of [width]. */
internal fun axQsCollapsedColumns(width: Dp, tileSize: Dp, gap: Dp): Int =
    ((width + gap) / (tileSize + gap)).toInt().coerceAtLeast(1)

/** The least room between two tiles. */
private val CollapsedTileGap = 14.dp
private val CollapsedTopPadding = 16.dp
private val CollapsedSliderHeight = 48.dp
