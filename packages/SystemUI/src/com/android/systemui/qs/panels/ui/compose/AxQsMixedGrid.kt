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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height as layoutHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.compose.animation.scene.BaseContentScope
import com.android.compose.animation.scene.ContentScope
import com.android.compose.animation.scene.ElementKey
import com.android.systemui.brightness.ui.viewmodel.BrightnessSliderViewModel
import com.android.systemui.media.remedia.ui.viewmodel.MediaViewModel
import com.android.systemui.haptics.msdl.qs.TileHapticsViewModel
import com.android.systemui.qs.panels.shared.model.AxMediaSurface
import com.android.systemui.qs.panels.shared.model.AxQsControl
import com.android.systemui.qs.panels.shared.model.AxQsGridItem
import com.android.systemui.qs.panels.shared.model.AxQsGridLayout
import com.android.systemui.qs.panels.shared.model.AxQsGridSection
import com.android.systemui.qs.panels.shared.model.AxQsGridValue
import com.android.systemui.qs.panels.shared.model.AxQsLayout
import com.android.systemui.qs.panels.shared.model.AxQsSpan
import com.android.systemui.qs.panels.shared.model.AxQsVerticalSliderStyle
import com.android.systemui.qs.panels.shared.model.CONNECTIVITY_TILE_SPECS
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
import com.android.systemui.volume.panel.component.volume.slider.ui.viewmodel.AudioStreamSliderViewModel

/**
 * The tiles and controls of the modular panel in their grid. It is as high as its content, so that
 * whatever hosts it can scroll it together with what is around it.
 *
 * @param compact whether these are the rows above the notifications of the combined shade
 * @param inset the space that the host already leaves at each side
 * @param smallCells whether to limit the size of the cells, for a host with little height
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
    modifier: Modifier = Modifier,
    smallCells: Boolean = false,
) {
    val values = LinkedHashMap<String, AxQsGridValue>()
    tiles.forEach { tile -> values[tile.spec.spec] = AxQsGridValue.Tile(tile) }
    AxQsControl.entries.forEach { control -> values[control.id] = AxQsGridValue.Control(control) }
    val layout = if (compact) AxQsLayout.QQS else AxQsLayout.QS
    val controlColumns =
        axQsViewModel.columns(AxQsGridLayout.from(layout, AxQsGridSection.CONTROLS))
    val tileColumns = axQsViewModel.columns(AxQsGridLayout.from(layout, AxQsGridSection.TILES))
    val showTileLabels = axQsViewModel.showTileLabels()
    val controlPositions = axQsViewModel.controlPositions()
    val tileSpecs = tiles.map { it.spec.spec }
    val controlIds =
        axQsViewModel.orderedIds(
            layout = layout,
            section = AxQsGridSection.CONTROLS,
            availableIds = values.keys.toList(),
            defaultIds = tileSpecs,
        )
    val hasTilesCard = AxQsControl.TILES.id in controlIds
    val tileIds =
        axQsViewModel
            .orderedIds(
                layout = AxQsLayout.QS,
                section = AxQsGridSection.TILES,
                availableIds =
                    tileSpecs +
                        AxQsControl.entries.filter { it.canUseTileGrid }.map(AxQsControl::id),
                defaultIds = tileSpecs,
            )
            .filterNot(controlIds.toSet()::contains)
            .takeIf { !compact || hasTilesCard }
            .orEmpty()
    val allControlItems: List<AxQsGridItem<AxQsGridValue>> =
        controlIds.map { id ->
            when (val value = values.getValue(id)) {
                is AxQsGridValue.Tile ->
                    AxQsGridItem<AxQsGridValue>(
                        id = id,
                        span =
                            axQsViewModel
                                .span(id, AxQsSpan.TileDefault)
                                .coerceForControlTile(controlColumns),
                        minSpan = AxQsSpan.ControlTileMin,
                        maxSpan = AxQsSpan.controlTileMax(controlColumns),
                        value = value,
                        position = controlPositions[id],
                    )
                is AxQsGridValue.Control -> {
                    val spans = value.control.spans(controlColumns)
                    AxQsGridItem<AxQsGridValue>(
                        id = id,
                        span =
                            value.control.coerceSpan(
                                axQsViewModel.span(id, spans.default),
                                controlColumns,
                            ),
                        minSpan = spans.min,
                        maxSpan = spans.max,
                        value = value,
                        position = controlPositions[id],
                    )
                }
            }
        }
    val controlItems =
        fitAxQsGridItems(allControlItems, controlColumns, if (compact) COMPACT_ROWS else null)
    val tileItems: List<AxQsGridItem<AxQsGridValue>> =
        tileIds.map { id ->
            AxQsGridItem<AxQsGridValue>(
                id = id,
                span = AxQsSpan.TileDefault,
                minSpan = AxQsSpan.TileDefault,
                maxSpan = AxQsSpan.TileDefault,
                value = values.getValue(id),
            )
        }
    val connectivityTiles =
        tiles
            .filter { it.spec.spec in CONNECTIVITY_TILE_SPECS }
            .sortedBy { CONNECTIVITY_TILE_SPECS.indexOf(it.spec.spec) }
            .take(3)
            .takeIf { AxQsControl.CONNECTIVITY.id in controlIds }
            .orEmpty()
    val bluetoothTile = tiles.firstOrNull { it.spec.spec == BLUETOOTH_TILE_SPEC }
    val visibleTiles =
        // The wide layout can have more in the rows above the notifications.
        ((allControlItems + tileItems).mapNotNull { (it.value as? AxQsGridValue.Tile)?.viewModel } +
                connectivityTiles)
            .distinct()

    val tileContent: @Composable (AxQsGridItem<AxQsGridValue>) -> Unit = { item ->
        (item.value as? AxQsGridValue.Tile)?.let { value ->
            // The same element in both panels of the combined shade, so that a tile moves from its
            // place in one to its place in the other.
            val key = value.viewModel.spec.toElementKey(enableRevealEffect = false)
            Element(key, Modifier.fillMaxSize()) {
                GlassFade({ glassAlpha(key) }) {
                    this@AxQsMixedGrid.AxLiveTile(
                        tile = value.viewModel,
                        item = item,
                        listening = listening,
                        detailsViewModel = detailsViewModel.takeUnless { compact },
                        tileHapticsViewModelFactory = tileHapticsViewModelFactory,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
    val cellContent: @Composable (AxQsGridItem<AxQsGridValue>) -> Unit = { item ->
        when (val value = item.value) {
            is AxQsGridValue.Tile -> tileContent(item)
            is AxQsGridValue.Control -> {
                val key = CONTROL_ELEMENTS.getValue(value.control)
                Element(key, Modifier.fillMaxSize()) {
                    GlassFade({ glassAlpha(key) }) {
                        AxLiveControl(
                            control = value.control,
                            span = item.span,
                            mediaViewModel = mediaViewModel,
                            mediaViewModelFactory = mediaViewModelFactory,
                            brightnessSliderViewModel = brightnessSliderViewModel,
                            volumeSliderViewModel = volumeSliderViewModel,
                            verticalSliderStyle = axQsViewModel.verticalSliderStyle(value.control),
                            connectivityTiles = connectivityTiles,
                            onDevicesClick = { bluetoothTile?.mainClick(null) },
                            tilesCard = {
                                ModularTilesCard(
                                    items = tileItems,
                                    maxTileSize =
                                        if (smallCells) SmallCardTileSize * LocalTileScale.current
                                        else Dp.Infinity,
                                    content = tileContent,
                                )
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }

    // Every layout gives its items the place in their cells that the editor shows.
    val itemContent: @Composable (AxQsGridItem<AxQsGridValue>) -> Unit = { item ->
        val control = (item.value as? AxQsGridValue.Control)?.control
        Box(Modifier.inQsCell(item.span, control)) { cellContent(item) }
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

    val look = LocalModularQsLook.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val isInPanes = LocalQsPanes.current != null
        if (isInPanes || maxWidth + inset * 2 >= WideMinWidth) {
            if (compact) {
                AxQsWideCompactGrid(maxWidth, allControlItems, controlColumns, itemContent)
            } else {
                // Controls that the media player is not one of get it above them.
                val hasMediaAbove =
                    AxQsControl.MEDIA.id !in controlIds &&
                        listening() &&
                        mediaViewModel.hasVisibleSessions(AxMediaSurface.CONTROL)
                AxQsWideGrid(
                    // The cells at the sides would reach into the round corners of the panel.
                    width = maxWidth - if (isInPanes) PanelCornerMargin * 2 else 0.dp,
                    controlItems = controlItems,
                    controlColumns = controlColumns,
                    tileItems = tileItems.takeUnless { hasTilesCard }.orEmpty(),
                    tileColumns = tileColumns,
                    tileRows = axQsViewModel.style.tileRows,
                    showTileLabels = showTileLabels,
                    foldedIds = foldedIds,
                    animateItemBounds = foldable,
                    toolbar = { ModularQsSideToolbar(toolbarViewModel) },
                    mediaHeight = if (hasMediaAbove) nonQsGridMediaHeight else 0.dp,
                    media = {
                        if (hasMediaAbove) {
                            AxMediaPanel(
                                viewModel = mediaViewModel,
                                span = AxQsSpan(controlColumns, 2),
                                mediaViewModelFactory = mediaViewModelFactory,
                                modifier =
                                    Modifier.fillMaxWidth().layoutHeight(nonQsGridMediaHeight),
                            )
                        }
                    },
                    content = itemContent,
                )
            }
            return@BoxWithConstraints
        }
        val spacing = AxTileDefaults.TileSpacing * LocalTileScale.current
        // With different columns for the tiles, the rows have a fixed height that is lower already.
        val maxGridWidth =
            if (smallCells && controlColumns == tileColumns) {
                SmallCellSize * LocalTileScale.current * controlColumns +
                    spacing * (controlColumns - 1)
            } else {
                maxWidth
            }
        val sidePadding =
            ((maxWidth + inset * 2) * look.sidePaddingFraction - inset)
                .coerceAtLeast((maxWidth - maxGridWidth) / 2)
                .coerceAtLeast(0.dp)
        val gridWidth = (maxWidth - sidePadding * 2).coerceAtLeast(0.dp)
        val circleCells =
            useAxQsCircleCells(
                gridWidth = gridWidth,
                tileColumns = tileColumns,
                spacing = spacing,
                allowCircles = controlColumns == tileColumns,
            )
        val rowHeight =
            if (circleCells) axQsGridCellWidth(gridWidth, controlColumns, spacing) / look.cellAspect
            else AxTileDefaults.TileHeight * LocalTileScale.current
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = sidePadding),
            verticalArrangement = Arrangement.spacedBy(spacing),
        ) {
            if (!compact) {
                ModularQsToolbar(toolbarViewModel)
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
                        modifier = Modifier.fillMaxWidth().layoutHeight(nonQsGridMediaHeight),
                    )
                }
            }
            if (controlItems.isNotEmpty()) {
                AxQsGrid(
                    items = controlItems,
                    columns = controlColumns,
                    rowHeight = rowHeight,
                    spacing = spacing,
                    modifier = Modifier.fillMaxWidth(),
                    animateItemBounds = foldable,
                    foldedIds = foldedIds,
                    content = itemContent,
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
                    modifier = Modifier.fillMaxWidth(),
                    content = itemContent,
                    label = { item ->
                        (item.value as? AxQsGridValue.Tile)?.let {
                            AxTileGridLabel(it.viewModel)
                        }
                    },
                )
            }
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

/**
 * The alpha of the glass of the element [key]. An element that is not placed yet in the content that
 * a transition shows is not drawn, and neither is its glass. One in the content that the transition
 * leaves is still on screen in the first frame, before it has an alpha.
 */
fun BaseContentScope.glassAlpha(key: ElementKey): Float =
    key.currentAlpha()
        ?: if (layoutState.currentTransition.let { it == null || it.fromContent == contentKey }) 1f
        else 0f

/**
 * The open panel in landscape: the controls and the tiles next to each other with cells as large as
 * in portrait, instead of a portrait grid stretched to the width of the screen. On a phone, the
 * grid is cut between two rows instead if one of them is missing or the controls have too many
 * rows, or if a column is higher than the panel and only the cut shows everything without
 * scrolling.
 */
@Composable
private fun AxQsWideGrid(
    width: Dp,
    controlItems: List<AxQsGridItem<AxQsGridValue>>,
    controlColumns: Int,
    tileItems: List<AxQsGridItem<AxQsGridValue>>,
    tileColumns: Int,
    tileRows: Int?,
    showTileLabels: Boolean,
    foldedIds: Set<String>,
    animateItemBounds: Boolean,
    toolbar: @Composable () -> Unit,
    mediaHeight: Dp,
    media: @Composable () -> Unit,
    content: @Composable (AxQsGridItem<AxQsGridValue>) -> Unit,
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
    val gaps = PaneSpacing + if (sideBySide) PaneSpacing else 0.dp
    val cellWidth =
        wideCellWidth(
            width = width - ModularQsSideToolbarWidth - gaps,
            columns = columns + otherColumns,
            spacings = columns - 1 + (otherColumns - 1).coerceAtLeast(0),
            spacing = spacing,
        )
    val rowHeight = cellWidth / LocalModularQsLook.current.cellAspect
    // Only the panel of a phone is cut into panes, the half of Split Shade keeps the arrangement.
    val panes = LocalQsPanes.current
    if (panes != null) {
        val isCut =
            !sideBySide ||
                run {
                    val rows = axQsGridRowCount(sideControls, controlColumns, null, foldedIds)
                    val sideHeight =
                        rowHeight * rows +
                            spacing * (rows - 1) +
                            if (mediaHeight > 0.dp) mediaHeight + spacing else 0.dp
                    val otherHeight =
                        if (cardItems.isNotEmpty()) {
                            val cardRows =
                                axQsGridRowCount(cardItems, controlColumns, null, foldedIds)
                            rowHeight * cardRows + spacing * (cardRows - 1)
                        } else {
                            axQsTilePieces(
                                    tileItems,
                                    tileColumns,
                                    tileRows,
                                    rowHeight,
                                    showTileLabels,
                                )
                                .foldIndexed(0.dp) { index, height, (piece, gap) ->
                                    height + piece + if (index > 0) gap else 0.dp
                                }
                        }
                    val higher = maxOf(sideHeight, otherHeight)
                    with(LocalDensity.current) { higher.roundToPx() } > panes.height &&
                        fitsAxQsPanes(
                            available = panes.height,
                            width = width,
                            controlItems = controlItems,
                            controlColumns = controlColumns,
                            tileItems = tileItems,
                            tileColumns = tileColumns,
                            tileRows = tileRows,
                            showTileLabels = showTileLabels,
                            foldedIds = foldedIds,
                            mediaHeight = mediaHeight,
                        )
                }
        if (isCut) {
            AxQsPanesGrid(
                width = width,
                controlItems = controlItems,
                controlColumns = controlColumns,
                tileItems = tileItems,
                tileColumns = tileColumns,
                tileRows = tileRows,
                showTileLabels = showTileLabels,
                foldedIds = foldedIds,
                animateItemBounds = animateItemBounds,
                toolbar = toolbar,
                media = media,
                content = content,
            )
            return
        }
    }
    val controls: @Composable (List<AxQsGridItem<AxQsGridValue>>) -> Unit = { items ->
        AxQsGrid(
            items = items,
            columns = columns,
            rowHeight = rowHeight,
            spacing = spacing,
            modifier = Modifier.fillMaxWidth(),
            animateItemBounds = animateItemBounds,
            foldedIds = foldedIds,
            content = content,
        )
    }
    val tiles: @Composable (Int) -> Unit = { columnCount ->
        AxQsTileGrid(
            items = tileItems,
            columns = columnCount,
            rows = tileRows,
            spacing = spacing,
            showLabels = showTileLabels,
            circleCells = true,
            modifier = Modifier.fillMaxWidth(),
            content = content,
            label = { item ->
                (item.value as? AxQsGridValue.Tile)?.let {
                    AxTileGridLabel(it.viewModel)
                }
            },
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(PaneSpacing, Alignment.CenterHorizontally),
    ) {
        toolbar()
        Column(
            modifier = Modifier.width(cellWidth * columns + spacing * (columns - 1)),
            verticalArrangement = Arrangement.spacedBy(spacing),
        ) {
            media()
            if (sideBySide) {
                controls(sideControls)
            } else {
                if (orderedItems.isNotEmpty()) controls(orderedItems)
                if (tileItems.isNotEmpty()) tiles(tileColumns * 2)
            }
        }
        if (sideBySide) {
            Box(Modifier.width(cellWidth * otherColumns + spacing * (otherColumns - 1))) {
                if (cardItems.isNotEmpty()) controls(cardItems) else tiles(tileColumns)
            }
        }
    }
}

/** The controls above the tiles as in portrait, cut between two rows into panes. */
@Composable
private fun AxQsPanesGrid(
    width: Dp,
    controlItems: List<AxQsGridItem<AxQsGridValue>>,
    controlColumns: Int,
    tileItems: List<AxQsGridItem<AxQsGridValue>>,
    tileColumns: Int,
    tileRows: Int?,
    showTileLabels: Boolean,
    foldedIds: Set<String>,
    animateItemBounds: Boolean,
    toolbar: @Composable () -> Unit,
    media: @Composable () -> Unit,
    content: @Composable (AxQsGridItem<AxQsGridValue>) -> Unit,
) {
    val look = LocalModularQsLook.current
    val spacing = AxTileDefaults.TileSpacing * LocalTileScale.current
    val (paneWidth, circleCells, rowHeight) = axQsPaneCells(width, controlColumns, tileColumns)
    // The tiles of a single page are cut as well. More of them are in a pager, which is one piece.
    val hasPages = tileRows != null && tileItems.size > tileColumns * tileRows
    val tilePieces = if (hasPages) listOf(tileItems) else tileItems.chunked(tileColumns)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(PaneSpacing, Alignment.CenterHorizontally),
    ) {
        toolbar()
        QsTwoPanes(paneWidth) {
            QsPaneRow(gap = spacing) { media() }
            axQsItemsByRows(controlItems, controlColumns).forEach { items ->
                key(items.first().id) {
                    QsPaneRow(gap = spacing) {
                        AxQsGrid(
                            items = items,
                            columns = controlColumns,
                            rowHeight = rowHeight,
                            spacing = spacing,
                            modifier = Modifier.fillMaxWidth(),
                            animateItemBounds = animateItemBounds,
                            foldedIds = foldedIds,
                            content = content,
                        )
                    }
                }
            }
            tilePieces.forEachIndexed { index, items ->
                val rowGap = look.tileRowGap(spacing, showTileLabels && index > 0)
                key(items.first().id) {
                    QsPaneRow(gap = rowGap) {
                        AxQsTileGrid(
                            items = items,
                            columns = tileColumns,
                            rows = tileRows,
                            spacing = spacing,
                            showLabels = showTileLabels,
                            circleCells = circleCells,
                            modifier = Modifier.fillMaxWidth(),
                            content = content,
                            label = { item ->
                                (item.value as? AxQsGridValue.Tile)?.let {
                                    AxTileGridLabel(it.viewModel)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

private data class AxQsPaneCells(val paneWidth: Dp, val circleCells: Boolean, val rowHeight: Dp)

/** The width of a pane of [AxQsPanesGrid] and the cells in it, when [width] is for both. */
@Composable
private fun axQsPaneCells(width: Dp, controlColumns: Int, tileColumns: Int): AxQsPaneCells {
    val look = LocalModularQsLook.current
    val spacing = AxTileDefaults.TileSpacing * LocalTileScale.current
    val paneWidth =
        minOf(
                QsPortraitPanelWidth * (1f - look.sidePaddingFraction * 2),
                (width - ModularQsSideToolbarWidth - PaneSpacing * 2) / 2,
            )
            .coerceAtLeast(0.dp)
    val circleCells =
        useAxQsCircleCells(
            gridWidth = paneWidth,
            tileColumns = tileColumns,
            spacing = spacing,
            allowCircles = controlColumns == tileColumns,
        )
    val rowHeight =
        if (circleCells) axQsGridCellWidth(paneWidth, controlColumns, spacing) / look.cellAspect
        else AxTileDefaults.TileHeight * LocalTileScale.current
    return AxQsPaneCells(paneWidth, circleCells, rowHeight)
}

/** Whether [AxQsPanesGrid] shows everything in [available] pixels of height, without scrolling. */
@Composable
private fun fitsAxQsPanes(
    available: Int,
    width: Dp,
    controlItems: List<AxQsGridItem<AxQsGridValue>>,
    controlColumns: Int,
    tileItems: List<AxQsGridItem<AxQsGridValue>>,
    tileColumns: Int,
    tileRows: Int?,
    showTileLabels: Boolean,
    foldedIds: Set<String>,
    mediaHeight: Dp,
): Boolean {
    val look = LocalModularQsLook.current
    val spacing = AxTileDefaults.TileSpacing * LocalTileScale.current
    val cells = axQsPaneCells(width, controlColumns, tileColumns)
    val tileHeight =
        if (cells.circleCells) {
            axQsGridCellWidth(cells.paneWidth, tileColumns, spacing) / look.cellAspect
        } else {
            AxTileDefaults.TileHeight * LocalTileScale.current
        }
    // The same pieces as in the panes grid, from top to bottom.
    val pieces = mutableListOf(mediaHeight to spacing)
    axQsItemsByRows(controlItems, controlColumns).forEach { items ->
        val rows = axQsGridRowCount(items, controlColumns, null, foldedIds)
        pieces += cells.rowHeight * rows + spacing * (rows - 1) to spacing
    }
    pieces += axQsTilePieces(tileItems, tileColumns, tileRows, tileHeight, showTileLabels)
    return with(LocalDensity.current) {
        qsPanesFit(
            heights = pieces.map { it.first.roundToPx() },
            gaps = pieces.map { it.second.roundToPx() },
            available = available,
        )
    }
}

/**
 * The rows of a grid of tiles from top to bottom, each as its height and the gap above it. A pager
 * is one piece.
 */
@Composable
private fun axQsTilePieces(
    tileItems: List<AxQsGridItem<AxQsGridValue>>,
    tileColumns: Int,
    tileRows: Int?,
    tileHeight: Dp,
    showTileLabels: Boolean,
): List<Pair<Dp, Dp>> {
    val look = LocalModularQsLook.current
    val spacing = AxTileDefaults.TileSpacing * LocalTileScale.current
    val labelHeight = look.localTileLabelHeight()
    val tileRowHeight = tileHeight + if (showTileLabels) labelHeight else 0.dp
    val tileRowGap = look.tileRowGap(spacing, showTileLabels)
    if (tileRows != null && tileItems.size > tileColumns * tileRows) {
        val height = tileRowHeight * tileRows + tileRowGap * (tileRows - 1) + PagerDotsHeight
        return listOf(height to spacing)
    }
    return List(tileItems.chunked(tileColumns).size) { row ->
        tileRowHeight to if (row == 0) spacing else tileRowGap
    }
}

/** The rows above the notifications in landscape: a single one, unless something is higher. */
@Composable
private fun AxQsWideCompactGrid(
    width: Dp,
    controlItems: List<AxQsGridItem<AxQsGridValue>>,
    controlColumns: Int,
    content: @Composable (AxQsGridItem<AxQsGridValue>) -> Unit,
) {
    val spacing = AxTileDefaults.TileSpacing * LocalTileScale.current
    val orderedItems = axQsItemsInDisplayOrder(controlItems, controlColumns)
    val isSingleRow = orderedItems.all { it.span.rows == 1 }
    val maxColumns =
        if (!isSingleRow && canFitAxQsGridItems(orderedItems, controlColumns, COMPACT_ROWS)) {
            controlColumns
        } else {
            controlColumns * 2
        }
    val items =
        fitAxQsGridItems(orderedItems, maxColumns, if (isSingleRow) 1 else COMPACT_ROWS)
    if (items.isEmpty()) return
    val columns = items.maxOf { (it.position?.column ?: 0) + it.span.columns }
    val cellWidth = wideCellWidth(width, columns, columns - 1, spacing)
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        AxQsGrid(
            items = items,
            columns = columns,
            rowHeight = cellWidth / LocalModularQsLook.current.cellAspect,
            spacing = spacing,
            modifier = Modifier.width(cellWidth * columns + spacing * (columns - 1)),
            content = content,
        )
    }
}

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
    item: AxQsGridItem<AxQsGridValue>,
    listening: () -> Boolean,
    detailsViewModel: DetailsViewModel?,
    tileHapticsViewModelFactory: TileHapticsViewModel.Factory,
    modifier: Modifier = Modifier,
) {
    val coroutineScope = rememberCoroutineScope()
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val shapeOverride =
            when {
                item.span.rows == 1 -> LocalModularQsLook.current.pillShape
                else -> LocalModularQsLook.current.cardShape
            }
        this@AxLiveTile.AxTile(
            tile = tile,
            iconOnly = item.span.columns == 1,
            span = item.span,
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
                ModularDevicesPill(onDevicesClick, Modifier.fillMaxSize())
            AxQsControl.TILES -> tilesCard()
            AxQsControl.RINGER ->
                RingerSliderTileContent(
                    shape = axQsControlShape(AxQsControl.RINGER, span),
                    modifier = Modifier.fillMaxSize(),
                )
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

@Composable
private fun AxTileGridLabel(tile: TileViewModel) {
    val look = LocalModularQsLook.current
    val state by tile.state.collectAsStateWithLifecycle(initialValue = tile.currentState)
    Text(
        text = state.label?.toString().orEmpty(),
        color = ModularQsColors.onPanel(),
        style = MaterialTheme.typography.labelSmall.merge(look.tileLabelStyle),
        maxLines = TILE_LABEL_LINES,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
        modifier =
            // Names of one and of two lines start at the same height.
            Modifier.fillMaxSize().padding(top = TileLabelTopPadding),
    )
}

private const val COMPACT_ROWS = 2

/** From this width on, the grid of the full screen shade is laid out for landscape. */
private val WideMinWidth = 600.dp
private const val WIDE_MAX_ROWS = 4
private val PaneSpacing = QsPaneSpacing
private val PanelCornerMargin = 8.dp
/** The dots under a pager of tiles, with the space above them. */
private val PagerDotsHeight = 18.dp

/** The largest cell in split shade, on a phone that is 420dp wide. */
private val SmallCellSize = 78.dp
/** The largest circle of the tiles card with these cells, so that two rows still fit in it. */
private val SmallCardTileSize = 52.dp

private val CONTROL_ELEMENTS =
    AxQsControl.entries.associateWith { control ->
        if (control == AxQsControl.BRIGHTNESS) Elements.BrightnessSlider
        else ElementKey("ModularQs-${control.id}")
    }
