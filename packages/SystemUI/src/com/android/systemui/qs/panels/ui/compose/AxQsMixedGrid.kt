/*
 * Copyright 2025-2026 AxionOS
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.qs.panels.ui.compose

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height as layoutHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.compose.animation.scene.BaseContentScope
import com.android.compose.animation.scene.ContentScope
import com.android.compose.animation.scene.ElementKey
import com.android.compose.modifiers.thenIf
import com.android.systemui.brightness.ui.viewmodel.BrightnessSliderViewModel
import com.android.systemui.haptics.msdl.qs.TileHapticsViewModel
import com.android.systemui.media.remedia.ui.viewmodel.MediaViewModel
import com.android.systemui.qs.panels.shared.model.AxMediaSurface
import com.android.systemui.qs.panels.shared.model.AxQsControl
import com.android.systemui.qs.panels.shared.model.AxQsGridItem
import com.android.systemui.qs.panels.shared.model.AxQsGridLayout
import com.android.systemui.qs.panels.shared.model.AxQsGridPosition
import com.android.systemui.qs.panels.shared.model.AxQsGridSection
import com.android.systemui.qs.panels.shared.model.AxQsGridValue
import com.android.systemui.qs.panels.shared.model.AxQsLayout
import com.android.systemui.qs.panels.shared.model.AxQsSpan
import com.android.systemui.qs.panels.shared.model.AxQsVerticalSliderStyle
import com.android.systemui.qs.panels.shared.model.BRIGHTNESS_CONTROL_IDS
import com.android.systemui.qs.panels.shared.model.BrightnessSliderPosition
import com.android.systemui.qs.panels.shared.model.CONNECTIVITY_TILE_SPECS
import com.android.systemui.qs.panels.shared.model.QsSliderPlacement
import com.android.systemui.qs.panels.shared.model.VOLUME_CONTROL_IDS
import com.android.systemui.qs.panels.ui.media.AxMediaPanel
import com.android.systemui.qs.panels.ui.media.nonQsGridMediaHeight
import com.android.systemui.qs.panels.ui.viewmodel.AxMediaViewModel
import com.android.systemui.qs.panels.ui.viewmodel.AxQsViewModel
import com.android.systemui.qs.panels.ui.viewmodel.DetailsViewModel
import com.android.systemui.qs.panels.ui.viewmodel.TileViewModel
import com.android.systemui.qs.panels.ui.viewmodel.toolbar.ToolbarViewModel
import com.android.systemui.qs.shared.style.GlassFade
import com.android.systemui.qs.shared.ui.QuickSettings.Elements
import com.android.systemui.qs.shared.ui.QuickSettings.Elements.toElementKey
import com.android.systemui.qs.tiles.ringer.RingerSliderTileContent
import com.android.systemui.res.R
import com.android.systemui.shade.rememberShadeBlur
import com.android.systemui.volume.panel.component.volume.slider.ui.viewmodel.AudioStreamSliderViewModel

/**
 * The tiles and controls of the modular panel in their grid. It is as high as its content, so that
 * whatever hosts it can scroll it together with what is around it.
 *
 * @param compact whether these are the rows above the notifications of the combined shade
 * @param inset the space that the host already leaves at each side
 * @param clock the time and date for the row above the tiles, null where the panel has none
 * @param headerButtons how much of the buttons of that row shows
 */
@Composable
internal fun ContentScope.AxQsMixedGrid(
    tiles: List<TileViewModel>,
    toolbarViewModel: ToolbarViewModel,
    axQsViewModel: AxQsViewModel,
    mediaViewModel: AxMediaViewModel,
    mediaViewModelFactory: MediaViewModel.Factory,
    tileHapticsViewModelFactory: TileHapticsViewModel.Factory,
    detailsViewModel: DetailsViewModel,
    brightnessSliderViewModel: BrightnessSliderViewModel,
    volumeSliderViewModel: AudioStreamSliderViewModel,
    compact: Boolean,
    listening: () -> Boolean,
    inset: Dp,
    clock: (@Composable (Modifier) -> Unit)? = null,
    headerButtons: () -> Float = { 1f },
    modifier: Modifier = Modifier,
) {
    val values = LinkedHashMap<String, AxQsGridValue>()
    tiles.forEach { tile -> values[tile.spec.spec] = AxQsGridValue.Tile(tile) }
    AxQsControl.entries.forEach { control -> values[control.id] = AxQsGridValue.Control(control) }
    val layout = if (compact) AxQsLayout.QQS else AxQsLayout.QS
    val controlColumns =
        axQsViewModel.columns(AxQsGridLayout.from(layout, AxQsGridSection.CONTROLS))
    val tileColumns = axQsViewModel.columns(AxQsGridLayout.from(layout, AxQsGridSection.TILES))
    val showTileLabels = axQsViewModel.showTileLabels()
    val tileSpecs = tiles.map { it.spec.spec }
    val tileArea = rememberTileAreaState(controlColumns, listening())
    val defaultLayout =
        remember(axQsViewModel, controlColumns, tileSpecs) {
            axQsViewModel.defaultLayout(controlColumns, tileSpecs)
        }
    val arrangement =
        axQsViewModel.arrangement(layout, controlColumns, tileSpecs, defaultLayout)
    val controlPositions = arrangement.positions
    val maxRows = if (compact) COMPACT_ROWS else null
    val sliderSettings = LocalQsSliderSettings.current
    val placement = sliderSettings.placement(axQsViewModel.style, compact)
    val savedControlIds = arrangement.controls.orEmpty().filter(values::containsKey)

    fun controlItem(id: String, position: AxQsGridPosition?): AxQsGridItem<AxQsGridValue> =
        when (val value = values.getValue(id)) {
            is AxQsGridValue.Tile ->
                AxQsGridItem(
                    id = id,
                    span =
                        axQsViewModel
                            .span(id, AxQsSpan.TileDefault, arrangement)
                            .coerceForControlTile(controlColumns),
                    minSpan = AxQsSpan.ControlTileMin,
                    maxSpan = AxQsSpan.controlTileMax(controlColumns),
                    value = value,
                    position = position,
                )
            is AxQsGridValue.Control -> {
                val spans = value.control.spans(controlColumns)
                AxQsGridItem(
                    id = id,
                    span =
                        value.control.coerceSpan(
                            axQsViewModel.span(id, spans.default, arrangement),
                            controlColumns,
                        ),
                    minSpan = spans.min,
                    maxSpan = spans.max,
                    value = value,
                    position = position,
                )
            }
        }

    val savedItems =
        fitAxQsGridItems(
            savedControlIds.map { controlItem(it, controlPositions[it]) },
            controlColumns,
            maxRows,
        )
    val hiddenByPlacement = placement.hiddenControls(sliderSettings.ringer)
    // The combined shade has a media card of its own below the collapsed panel, so the media goes
    // from its rows, and does not move up into them either.
    val hidesMedia =
        compact &&
            AxQsControl.MEDIA.id in savedControlIds &&
            (savedItems.any { it.id == AxQsControl.MEDIA.id } ||
                savedControlIds.any(hiddenByPlacement::contains))
    val hiddenIds =
        if (hidesMedia) hiddenByPlacement + AxQsControl.MEDIA.id else hiddenByPlacement
    val controlItems: List<AxQsGridItem<AxQsGridValue>> =
        if (savedControlIds.none(hiddenIds::contains)) {
            savedItems
        } else {
            // The others move up in reading order, and tiles take the cells that stay free.
            val kept =
                fitAxQsGridItems(
                    savedControlIds
                        .filterNot(hiddenIds::contains)
                        .sortedWith(
                            compareBy<String> { controlPositions[it]?.row ?: Int.MAX_VALUE }
                                .thenBy { controlPositions[it]?.column ?: Int.MAX_VALUE }
                        )
                        .map { controlItem(it, null) },
                    controlColumns,
                    maxRows,
                )
            val keptIds = kept.map { it.id }
            val keptRows = axQsGridRowCount(kept, controlColumns, maxRows)
            val rows =
                if (hidesMedia) {
                    maxOf(keptRows, axQsGridRowCount(savedItems, controlColumns, maxRows))
                } else {
                    keptRows
                }
            val free =
                rows * controlColumns -
                    kept.sumOf { it.span.columns * it.span.rows }
            val fill =
                axQsViewModel
                    .tileIds(controlColumns, tileSpecs, defaultLayout)
                    .filter { it !in keptIds && it in tileSpecs }
                    .take(free)
                    .map {
                        AxQsGridItem(
                            id = it,
                            span = AxQsSpan.TileDefault,
                            minSpan = AxQsSpan.ControlTileMin,
                            maxSpan = AxQsSpan.controlTileMax(controlColumns),
                            value = values.getValue(it),
                        )
                    }
            fitAxQsGridItems(kept + fill, controlColumns, maxRows)
        }
    // The wide layout can have more in the rows above the notifications.
    val wideItems =
        if (compact && !axQsViewModel.isLargeScreen) {
            fitAxQsWideCompactItems(
                savedControlIds
                    .filterNot(hiddenIds::contains)
                    .map { controlItem(it, controlPositions[it]) },
                controlColumns,
            )
        } else {
            controlItems
        }
    val controlIds = controlItems.map { it.id }
    val wideIds = wideItems.map { it.id }
    // Around the grid are the sliders that the settings ask for and the layout does not have there,
    // and in the collapsed panel those that its few rows do not have.
    fun slimPlacement(gridIds: List<String>): QsSliderPlacement {
        fun isSlim(shown: Boolean, ids: List<String>): Boolean =
            shown && gridIds.none(ids::contains) && (compact || !placement.isStyleDefault)
        return placement.copy(
            brightness = isSlim(placement.brightness, BRIGHTNESS_CONTROL_IDS),
            volume = isSlim(placement.volume, VOLUME_CONTROL_IDS),
        )
    }
    val hasTilesCard = AxQsControl.TILES.id in controlIds
    fun tileItemsFor(gridIds: List<String>): List<AxQsGridItem<AxQsGridValue>> =
        axQsViewModel
            .tileIds(controlColumns, tileSpecs, defaultLayout)
            .filterNot(gridIds.toSet()::contains)
            .filterNot(hiddenIds::contains)
            .takeIf { !compact || AxQsControl.TILES.id in gridIds }
            .orEmpty()
            .map { id ->
                AxQsGridItem<AxQsGridValue>(
                    id = id,
                    span = AxQsSpan.TileDefault,
                    minSpan = AxQsSpan.TileDefault,
                    maxSpan = AxQsSpan.TileDefault,
                    value = values.getValue(id),
                )
            }
    val tileItems = tileItemsFor(controlIds)
    val wideTileItems = tileItemsFor(wideIds)
    val connectivityTiles =
        tiles
            .filter { it.spec.spec in CONNECTIVITY_TILE_SPECS }
            .sortedBy { CONNECTIVITY_TILE_SPECS.indexOf(it.spec.spec) }
            .take(3)
            .takeIf { AxQsControl.CONNECTIVITY.id in controlIds + wideIds }
            .orEmpty()
    val bluetoothTile = tiles.firstOrNull { it.spec.spec == BLUETOOTH_TILE_SPEC }
    // The area of the tiles card listens for its tiles itself.
    val gridItems = controlItems + wideItems + tileItems.takeUnless { hasTilesCard }.orEmpty()
    val visibleTiles =
        (gridItems.mapNotNull { (it.value as? AxQsGridValue.Tile)?.viewModel } + connectivityTiles)
            .distinct()

    val tileContent: @Composable (AxQsGridItem<AxQsGridValue>) -> Unit = { item ->
        (item.value as? AxQsGridValue.Tile)?.let { value ->
            AxQsTileElement(
                tile = value.viewModel,
                span = item.span,
                listening = listening,
                detailsViewModel = detailsViewModel.takeUnless { compact },
                tileHapticsViewModelFactory = tileHapticsViewModelFactory,
            )
        }
    }
    @Composable
    fun ItemContent(
        item: AxQsGridItem<AxQsGridValue>,
        areaMetrics: TileAreaMetrics?,
        areaItems: List<AxQsGridItem<AxQsGridValue>> = tileItems,
    ) {
        when (val value = item.value) {
            is AxQsGridValue.Tile -> tileContent(item)
            is AxQsGridValue.Control -> {
                val key = CONTROL_ELEMENTS.getValue(value.control)
                AxQsElement(key, Modifier.fillMaxSize()) {
                    AxLiveControl(
                        control = value.control,
                        span = item.span,
                        mediaViewModel = mediaViewModel,
                        mediaViewModelFactory = mediaViewModelFactory,
                        brightnessSliderViewModel = brightnessSliderViewModel,
                        volumeSliderViewModel = volumeSliderViewModel,
                        verticalSliderStyle =
                            axQsViewModel.verticalSliderStyle(value.control),
                        connectivityTiles = connectivityTiles,
                        onDevicesClick = { bluetoothTile?.mainClick(null) },
                        tilesCard = {
                            areaMetrics?.let {
                                TileArea(
                                    items = areaItems,
                                    state = tileArea,
                                    metrics = it,
                                    openable = !compact,
                                    listening = listening,
                                    content = { ItemContent(it, null) },
                                )
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }

    @Composable
    fun SlimSliders(gridIds: List<String>, position: BrightnessSliderPosition, width: Dp) {
        AxQsSlimSliders(
            position = position,
            placement = slimPlacement(gridIds),
            width = width,
            axQsViewModel = axQsViewModel,
            brightnessSliderViewModel = brightnessSliderViewModel,
            volumeSliderViewModel = volumeSliderViewModel,
            collapsed = compact,
        )
    }

    // A media card as wide as the grid takes one row while it has nothing to play.
    val mediaIdle by
        remember(mediaViewModel) {
            derivedStateOf { !mediaViewModel.hasVisibleSessions(AxMediaSurface.CONTROL) }
        }
    val foldable =
        controlItems.any {
            it.id == AxQsControl.MEDIA.id && it.span.columns >= controlColumns && it.span.rows > 1
        }
    val foldedIds = if (foldable && mediaIdle) setOf(AxQsControl.MEDIA.id) else emptySet()
    // The editor shows the saved sizes, so it keeps the rows that fit beside those.
    val recordFitRows: suspend (Int, Boolean) -> Unit =
        if (foldedIds.isEmpty()) axQsViewModel::recordFitRows else { _, _ -> }

    val look = LocalModularQsLook.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (!axQsViewModel.isLargeScreen && maxWidth + inset * 2 >= WideMinWidth) {
            // The time and date take a row above the grid, with the buttons.
            val hasHeader = look.toolbar == ModularQsToolbarLook.CLOCK && clock != null
            if (compact) {
                AxQsWideCompactGrid(
                    width = maxWidth,
                    items = wideItems,
                    controlColumns = controlColumns,
                    tileCount = wideTileItems.size,
                    sliders = { position, width -> SlimSliders(wideIds, position, width) },
                    content = { item, metrics -> ItemContent(item, metrics, wideTileItems) },
                )
            } else {
                AxQsWideGrid(
                    header =
                        if (hasHeader) {
                            {
                                ModularQsHeader(
                                    toolbarViewModel,
                                    clock,
                                    headerButtons,
                                    Modifier.fillMaxWidth(),
                                )
                            }
                        } else {
                            null
                        },
                    width = maxWidth,
                    controlItems = controlItems,
                    controlColumns = controlColumns,
                    tileItems = tileItems.takeUnless { hasTilesCard }.orEmpty(),
                    tileCount = tileItems.size,
                    tileColumns = tileColumns,
                    tileRows = axQsViewModel.style.tileRows,
                    showTileLabels = showTileLabels,
                    listening = listening,
                    sliders = { position, width -> SlimSliders(controlIds, position, width) },
                    foldedIds = foldedIds,
                    animateItemBounds = foldable && !tileArea.isRevealing,
                    toolbar = { ModularQsSideToolbar(toolbarViewModel) },
                    media = {
                        if (
                            AxQsControl.MEDIA.id !in controlIds &&
                                listening() &&
                                mediaViewModel.hasVisibleSessions(AxMediaSurface.CONTROL)
                        ) {
                            AxMediaPanel(
                                viewModel = mediaViewModel,
                                span = AxQsSpan(controlColumns, 2),
                                mediaViewModelFactory = mediaViewModelFactory,
                                modifier =
                                    Modifier.fillMaxWidth().layoutHeight(nonQsGridMediaHeight),
                            )
                        }
                    },
                    growth = tileArea::growth,
                    content = { item, metrics -> ItemContent(item, metrics) },
                )
            }
            return@BoxWithConstraints
        }
        val widths = axQsGridWidths(axQsViewModel, inset, controlColumns, tileColumns)
        val spacing = widths.spacing
        val controlWidth = widths.control
        val tileWidth = widths.tile
        val circleCells =
            useAxQsCircleCells(
                gridWidth = tileWidth,
                tileColumns = tileColumns,
                spacing = spacing,
                allowCircles = controlColumns == tileColumns,
            )
        val rowHeight =
            if (circleCells) {
                axQsGridCellWidth(controlWidth, controlColumns, spacing) / look.cellAspect
            } else {
                widths.tileSize
            }
        val areaMetrics =
            controlItems
                .firstOrNull { it.id == AxQsControl.TILES.id }
                ?.let {
                    rememberTileAreaMetrics(
                        span = it.span,
                        count = tileItems.size,
                        cellWidth = axQsGridCellWidth(controlWidth, controlColumns, spacing),
                        rowHeight = rowHeight,
                        spacing = spacing,
                    )
                }
        // A style with the label inside the tile needs no room under it.
        val labelControlTiles = showTileLabels && !compact && !look.labelInTile
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(spacing),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!compact) {
                ModularQsHeader(
                    viewModel = toolbarViewModel,
                    clock = clock,
                    others = headerButtons,
                    modifier = Modifier.width(max(controlWidth, tileWidth)),
                )
                // The media control in the grid takes over when it was added to it.
                if (
                    AxQsControl.MEDIA.id !in controlIds &&
                        listening() &&
                        mediaViewModel.hasVisibleSessions(AxMediaSurface.CONTROL)
                ) {
                    AxMediaPanel(
                        viewModel = mediaViewModel,
                        span = AxQsSpan(controlColumns, 2),
                        mediaViewModelFactory = mediaViewModelFactory,
                        modifier = Modifier.width(controlWidth).layoutHeight(nonQsGridMediaHeight),
                    )
                }
            }
            SlimSliders(controlIds, BrightnessSliderPosition.TOP, controlWidth)
            val controls: @Composable () -> Unit = {
                AxQsGrid(
                    items = controlItems,
                    columns = controlColumns,
                    rowHeight = rowHeight,
                    spacing = spacing,
                    modifier = Modifier.width(controlWidth),
                    // The area moves what is below it with the finger, without an animation.
                    animateItemBounds = foldable && !tileArea.isRevealing,
                    foldedIds = foldedIds,
                    growth = areaMetrics?.takeUnless { compact }?.let(tileArea::growth),
                    labelled = { labelControlTiles && it.value is AxQsGridValue.Tile },
                    labelSpacing = look.labelRowGap ?: spacing,
                    label = { item ->
                        (item.value as? AxQsGridValue.Tile)?.let {
                            AxTileGridLabel(it.viewModel, item.span, listening)
                        }
                    },
                    content = {
                        val control = (it.value as? AxQsGridValue.Control)?.control
                        Box(Modifier.inQsCell(it.span, control)) { ItemContent(it, areaMetrics) }
                    },
                )
            }
            if (tileItems.isNotEmpty() && !hasTilesCard) {
                AxQsTileGrid(
                    items = tileItems,
                    columns = tileColumns,
                    rows = axQsViewModel.style.tileRows,
                    spacing = spacing,
                    showLabels = showTileLabels,
                    circleCells = circleCells,
                    width = tileWidth,
                    pageWidth = max(controlWidth, tileWidth),
                    listening = listening(),
                    lead = controls.takeIf { controlItems.isNotEmpty() },
                    fit = LocalQsGridFit.current.takeUnless { compact },
                    storedRows = axQsViewModel.storedRows,
                    onRowsFit = recordFitRows,
                    content = { Box(Modifier.inQsCell(it.span)) { ItemContent(it, null) } },
                    label = { item ->
                        (item.value as? AxQsGridValue.Tile)?.let {
                            AxTileGridLabel(it.viewModel, item.span, listening)
                        }
                    },
                )
            } else if (controlItems.isNotEmpty()) {
                controls()
            }
            SlimSliders(controlIds, BrightnessSliderPosition.BOTTOM, controlWidth)
        }
    }

    val tilesListening = listening()
    DisposableEffect(visibleTiles, tilesListening) {
        val token = Any()
        if (tilesListening) {
            visibleTiles.forEach { it.startListening(token) }
        }
        onDispose {
            if (tilesListening) {
                visibleTiles.forEach { it.stopListening(token) }
            }
        }
    }
}

internal data class AxQsGridWidths(
    val sidePadding: Dp,
    val spacing: Dp,
    val tileSize: Dp,
    val control: Dp,
    val tile: Dp,
)

/** The widths of the grids of a panel. */
@Composable
internal fun BoxWithConstraintsScope.axQsGridWidths(
    axQsViewModel: AxQsViewModel,
    inset: Dp,
    controlColumns: Int,
    tileColumns: Int,
): AxQsGridWidths {
    val look = LocalModularQsLook.current
    val sidePadding =
        ((maxWidth + inset * 2) * look.sidePaddingFraction - inset).coerceAtLeast(0.dp)
    val gridWidth = (maxWidth - sidePadding * 2).coerceAtLeast(0.dp)
    val spacing = AxTileDefaults.TileSpacing * LocalTileScale.current
    val tileSize = AxTileDefaults.TileHeight * LocalTileScale.current
    return AxQsGridWidths(sidePadding, spacing, tileSize, control = gridWidth, tile = gridWidth)
}

/** A part of the panel that is the same element in both panels of the combined shade. */
@Composable
internal fun ContentScope.AxQsElement(
    key: ElementKey,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    Element(key, modifier) { GlassFade({ glassAlpha(key) }) { content() } }
}

/**
 * The alpha of the glass of the element [key]. An element that is not placed yet in the content that
 * a transition shows is not drawn, and neither is its glass. One in the content that the transition
 * leaves is still on screen in the first frame, before it has an alpha.
 */
fun BaseContentScope.glassAlpha(key: ElementKey): Float =
    key.currentAlpha()
        ?: if (layoutState.currentTransition.let { it == null || it.fromContent == contentKey }) 1f
        else 0f

/** A tile, which moves from its place in one panel to its place in the other. */
@Composable
internal fun ContentScope.AxQsTileElement(
    tile: TileViewModel,
    span: AxQsSpan,
    listening: () -> Boolean,
    detailsViewModel: DetailsViewModel?,
    tileHapticsViewModelFactory: TileHapticsViewModel.Factory,
    modifier: Modifier = Modifier.fillMaxSize(),
) {
    AxQsElement(tile.spec.toElementKey(enableRevealEffect = false), modifier) {
        AxLiveTile(
            tile = tile,
            span = span,
            listening = listening,
            detailsViewModel = detailsViewModel,
            tileHapticsViewModelFactory = tileHapticsViewModelFactory,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/**
 * The open panel in landscape: the controls and the tiles next to each other with cells as large as
 * in portrait, instead of a portrait grid stretched to the width of the screen.
 */
@Composable
private fun AxQsWideGrid(
    header: (@Composable () -> Unit)?,
    width: Dp,
    controlItems: List<AxQsGridItem<AxQsGridValue>>,
    controlColumns: Int,
    tileItems: List<AxQsGridItem<AxQsGridValue>>,
    tileCount: Int,
    tileColumns: Int,
    tileRows: Int?,
    showTileLabels: Boolean,
    listening: () -> Boolean,
    sliders: @Composable (BrightnessSliderPosition, Dp) -> Unit,
    foldedIds: Set<String>,
    animateItemBounds: Boolean,
    toolbar: @Composable () -> Unit,
    media: @Composable () -> Unit,
    growth: (TileAreaMetrics) -> AxQsGridGrowth,
    content: @Composable (AxQsGridItem<AxQsGridValue>, TileAreaMetrics?) -> Unit,
) {
    val spacing = AxTileDefaults.TileSpacing * LocalTileScale.current
    val orderedItems = axQsItemsInDisplayOrder(controlItems, controlColumns)
    val (cardItems, otherItems) = orderedItems.partition { it.id == AxQsControl.TILES.id }
    val sideControls = if (cardItems.isEmpty()) controlItems else otherItems
    val sideBySide =
        sideControls.isNotEmpty() &&
            (cardItems.isNotEmpty() || tileItems.isNotEmpty()) &&
            axQsGridRowCount(sideControls, controlColumns, null) <= WIDE_MAX_ROWS
    // The controls that don't fit next to the tiles take the whole width above them instead.
    val columns = if (sideBySide) controlColumns else controlColumns * 2
    val otherColumns =
        when {
            !sideBySide -> 0
            cardItems.isNotEmpty() -> controlColumns
            else -> tileColumns
        }
    val toolbarWidth = if (header == null) ModularQsSideToolbarWidth + PaneSpacing else 0.dp
    val gap = if (sideBySide) PaneSpacing else 0.dp
    val cellWidth =
        wideCellWidth(
            width = width - toolbarWidth - gap,
            columns = columns + otherColumns,
            spacings = columns - 1 + (otherColumns - 1).coerceAtLeast(0),
            spacing = spacing,
        )
    val rowHeight = cellWidth / LocalModularQsLook.current.cellAspect
    val columnsWidth = cellWidth * columns + spacing * (columns - 1)
    val otherWidth = cellWidth * otherColumns + spacing * (otherColumns - 1)
    val areaMetrics = cardItems.tileAreaMetrics(tileCount, cellWidth, rowHeight, spacing)
    val controls: @Composable (List<AxQsGridItem<AxQsGridValue>>) -> Unit = { items ->
        AxQsGrid(
            items = items,
            columns = columns,
            rowHeight = rowHeight,
            spacing = spacing,
            modifier = Modifier.fillMaxWidth(),
            animateItemBounds = animateItemBounds,
            foldedIds = foldedIds,
            growth = areaMetrics?.let(growth),
            content = { content(it, areaMetrics) },
        )
    }
    val tiles: @Composable (Int, (@Composable () -> Unit)?) -> Unit = { columnCount, lead ->
        AxQsTileGrid(
            items = tileItems,
            columns = columnCount,
            rows = tileRows,
            spacing = spacing,
            showLabels = showTileLabels,
            circleCells = true,
            width = if (sideBySide) otherWidth else columnsWidth,
            listening = listening(),
            lead = lead,
            content = { content(it, null) },
            label = { item ->
                (item.value as? AxQsGridValue.Tile)?.let {
                    AxTileGridLabel(it.viewModel, item.span, listening)
                }
            },
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(spacing)) {
        header?.invoke()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PaneSpacing, Alignment.CenterHorizontally),
        ) {
            if (header == null) toolbar()
            Column(
                modifier = Modifier.width(columnsWidth),
                verticalArrangement = Arrangement.spacedBy(spacing),
            ) {
                media()
                sliders(BrightnessSliderPosition.TOP, columnsWidth)
                if (sideBySide) {
                    controls(sideControls)
                } else if (tileItems.isEmpty()) {
                    if (orderedItems.isNotEmpty()) controls(orderedItems)
                } else {
                    // The controls are a part of the first page here too.
                    val lead: @Composable () -> Unit = { controls(orderedItems) }
                    tiles(tileColumns * 2, lead.takeIf { orderedItems.isNotEmpty() })
                }
                sliders(BrightnessSliderPosition.BOTTOM, columnsWidth)
            }
            if (sideBySide) {
                Box(Modifier.width(otherWidth)) {
                    if (cardItems.isNotEmpty()) controls(cardItems) else tiles(tileColumns, null)
                }
            }
        }
    }
}

/** The [controlItems] that fit above the notifications in landscape, with their positions. */
private fun fitAxQsWideCompactItems(
    controlItems: List<AxQsGridItem<AxQsGridValue>>,
    controlColumns: Int,
): List<AxQsGridItem<AxQsGridValue>> {
    val orderedItems = axQsItemsInDisplayOrder(controlItems, controlColumns)
    val isSingleRow = orderedItems.all { it.span.rows == 1 }
    val columns =
        if (!isSingleRow && canFitAxQsGridItems(orderedItems, controlColumns, COMPACT_ROWS)) {
            controlColumns
        } else {
            controlColumns * 2
        }
    return fitAxQsGridItems(orderedItems, columns, if (isSingleRow) 1 else COMPACT_ROWS)
}

/** The rows above the notifications in landscape: a single one, unless something is higher. */
@Composable
private fun AxQsWideCompactGrid(
    width: Dp,
    items: List<AxQsGridItem<AxQsGridValue>>,
    controlColumns: Int,
    tileCount: Int,
    sliders: @Composable (BrightnessSliderPosition, Dp) -> Unit,
    content: @Composable (AxQsGridItem<AxQsGridValue>, TileAreaMetrics?) -> Unit,
) {
    val spacing = AxTileDefaults.TileSpacing * LocalTileScale.current
    val columns =
        items.maxOfOrNull { (it.position?.column ?: 0) + it.span.columns } ?: (controlColumns * 2)
    val cellWidth = wideCellWidth(width, columns, columns - 1, spacing)
    val rowHeight = cellWidth / LocalModularQsLook.current.cellAspect
    val gridWidth = cellWidth * columns + spacing * (columns - 1)
    val areaMetrics = items.tileAreaMetrics(tileCount, cellWidth, rowHeight, spacing)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(spacing),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        sliders(BrightnessSliderPosition.TOP, gridWidth)
        if (items.isNotEmpty()) {
            AxQsGrid(
                items = items,
                columns = columns,
                rowHeight = rowHeight,
                spacing = spacing,
                modifier = Modifier.width(gridWidth),
                content = { content(it, areaMetrics) },
            )
        }
        sliders(BrightnessSliderPosition.BOTTOM, gridWidth)
    }
}

/** The sizes for the area of the tiles card, null where the card is not among these. */
@Composable
private fun List<AxQsGridItem<AxQsGridValue>>.tileAreaMetrics(
    count: Int,
    cellWidth: Dp,
    rowHeight: Dp,
    spacing: Dp,
): TileAreaMetrics? =
    firstOrNull { it.id == AxQsControl.TILES.id }
        ?.let { rememberTileAreaMetrics(it.span, count, cellWidth, rowHeight, spacing) }

/** The width of a cell in landscape, at most that of a cell in portrait. */
@Composable
private fun wideCellWidth(width: Dp, columns: Int, spacings: Int, spacing: Dp): Dp =
    ((width - spacing * spacings) / columns).coerceIn(
        0.dp,
        AxTileDefaults.TileHeight * LocalTileScale.current,
    )

@Composable
private fun ContentScope.AxLiveTile(
    tile: TileViewModel,
    span: AxQsSpan,
    listening: () -> Boolean,
    detailsViewModel: DetailsViewModel?,
    tileHapticsViewModelFactory: TileHapticsViewModel.Factory,
    modifier: Modifier = Modifier,
) {
    val coroutineScope = rememberCoroutineScope()
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val shapeOverride =
            when {
                span.rows == 1 -> LocalModularQsLook.current.pillShape
                else -> LocalModularQsLook.current.cardShape
            }
        this@AxLiveTile.AxTile(
            tile = tile,
            iconOnly = span.columns == 1,
            span = span,
            fillHeight = true,
            compactIconSize = LocalModularQsLook.current.tileIconSize(minOf(maxWidth, maxHeight)),
            tileShapeOverride = shapeOverride,
            squishiness = { 1f },
            coroutineScope = coroutineScope,
            bounceableInfo = null,
            tileHapticsViewModelFactory = tileHapticsViewModelFactory,
            interactionSource = null,
            modifier = Modifier.fillMaxSize(),
            isVisible = listening,
            detailsViewModel = detailsViewModel,
        )
    }
}

@Composable
private fun AxLiveControl(
    control: AxQsControl,
    span: AxQsSpan,
    mediaViewModel: AxMediaViewModel,
    mediaViewModelFactory: MediaViewModel.Factory,
    brightnessSliderViewModel: BrightnessSliderViewModel,
    volumeSliderViewModel: AudioStreamSliderViewModel,
    verticalSliderStyle: AxQsVerticalSliderStyle,
    connectivityTiles: List<TileViewModel>,
    onDevicesClick: () -> Unit,
    tilesCard: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier, contentAlignment = Alignment.Center) {
        when (control) {
            AxQsControl.BRIGHTNESS,
            AxQsControl.BRIGHTNESS_HORIZONTAL ->
                AxQsBrightnessControl(
                    vertical = control.isVerticalSlider,
                    verticalStyle = verticalSliderStyle,
                    viewModel = brightnessSliderViewModel,
                    // The panel of the scenes has no entrance of its own.
                    entranceProgress = { 1f },
                    modifier = Modifier.fillMaxSize(),
                )
            AxQsControl.VOLUME,
            AxQsControl.VOLUME_HORIZONTAL ->
                AxQsVolumeControl(
                    vertical = control.isVerticalSlider,
                    verticalStyle = verticalSliderStyle,
                    viewModel = volumeSliderViewModel,
                    modifier = Modifier.fillMaxSize(),
                )
            AxQsControl.AUTO_BRIGHTNESS ->
                AxQsBrightnessButton(
                    viewModel = brightnessSliderViewModel,
                    modifier = Modifier.fillMaxSize(),
                )
            AxQsControl.VOLUME_MUTE ->
                AxQsVolumeMuteButton(
                    viewModel = volumeSliderViewModel,
                    modifier = Modifier.fillMaxSize(),
                )
            AxQsControl.DARK_MODE -> AxQsDarkModeButton(modifier = Modifier.fillMaxSize())
            AxQsControl.SOUND_MODE -> AxQsSoundModeButton(modifier = Modifier.fillMaxSize())
            AxQsControl.CONNECTIVITY ->
                ModularConnectivityCard(connectivityTiles, Modifier.fillMaxSize())
            AxQsControl.DEVICES ->
                ModularDevicesPill(
                    onDevicesClick,
                    Modifier.fillMaxSize(),
                    iconOnly = span.columns == 1,
                )
            AxQsControl.TILES -> tilesCard()
            AxQsControl.RINGER ->
                if (span.columns == 1) {
                    AxQsRingerButton(modifier = Modifier.fillMaxSize())
                } else {
                    RingerSliderTileContent(
                        shape = axQsControlShape(AxQsControl.RINGER, span),
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            AxQsControl.MEDIA ->
                AxMediaPanel(
                    viewModel = mediaViewModel,
                    span = span,
                    mediaViewModelFactory = mediaViewModelFactory,
                    modifier =
                        Modifier.fillMaxSize().modularSurface(axQsControlShape(control, span)),
                    showPlaceholder = true,
                )
        }
    }
}

/** The lines that names of tiles get. Chinese names fit on one. */
@Composable
internal fun ModularQsLook.localTileLabelLines(): Int =
    if (LocalConfiguration.current.locales[0].language == "zh") 1 else tileLabelLines

@Composable
private fun AxTileGridLabel(tile: TileViewModel, span: AxQsSpan, isVisible: () -> Boolean) {
    val look = LocalModularQsLook.current
    val lines = look.localTileLabelLines()
    val state by tile.state.collectAsStateWithLifecycle(initialValue = tile.currentState)
    val hasOptions = recordsAtOnce(tile.spec.spec, span)
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .thenIf(hasOptions) {
                    Modifier.pointerInput(tile) { detectTapGestures { tile.mainClick(null) } }
                }
                // Names of one and of two lines start at the same height.
                .thenIf(look.tileLabelLines > 1) { Modifier.fillMaxHeight().padding(top = TileLabelTopPadding)
                },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = if (look.tileLabelLines > 1) Alignment.Top else Alignment.CenterVertically,
    ) {
        Text(
            text = state.label?.toString().orEmpty(),
            color = ModularQsColors.onPanel(),
            style =
                MaterialTheme.typography.labelSmall
                    .copy(shadow = tileLabelShadow())
                    .merge(look.tileLabelStyle),
            maxLines = lines,
            overflow = if (lines > 1) TextOverflow.Ellipsis else TextOverflow.Clip,
            textAlign = TextAlign.Center,
            modifier =
                Modifier.weight(1f, fill = !hasOptions)
                    .then(if (lines == 1) Modifier.tileMarquee(isVisible()) else Modifier),
        )
        if (hasOptions) {
            Icon(
                painter = painterResource(R.drawable.ic_expand_more_rounded),
                contentDescription = null,
                tint = ModularQsColors.onPanel(),
                modifier = Modifier.padding(start = 1.dp).size(12.dp),
            )
        }
    }
}

/** Labels sit directly on the backdrop, outside the glass that separates the glyphs. */
@Composable
private fun tileLabelShadow(): Shadow? {
    val shadeBlur = rememberShadeBlur()
    if (!LocalModularQsLook.current.tileLabelShadow || !shadeBlur) {
        return MaterialTheme.typography.labelSmall.shadow
    }
    val lightText = ModularQsColors.onPanel().luminance() > 0.5f
    val radius = with(LocalDensity.current) { 1.5.dp.toPx() }
    return remember(lightText, radius) {
        Shadow(if (lightText) Color(0x66000000) else Color(0x80FFFFFF), blurRadius = radius)
    }
}

private const val COMPACT_ROWS = 2

/** From this width on, the full screen shade of a phone is laid out for landscape. */
private val WideMinWidth = 600.dp
private const val WIDE_MAX_ROWS = 4
private val PaneSpacing = 20.dp

internal val CONTROL_ELEMENTS =
    AxQsControl.entries.associateWith { control ->
        Elements.modularControlKey(control.id)
    }
