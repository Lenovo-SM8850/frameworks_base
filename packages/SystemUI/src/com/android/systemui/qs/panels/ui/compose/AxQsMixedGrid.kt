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
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height as layoutHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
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
import com.android.systemui.common.ui.compose.PagerDots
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
import kotlin.math.roundToInt

/**
 * The tiles and controls of the modular panel in their grid. It is as high as its content, so that
 * whatever hosts it can scroll it together with what is around it.
 *
 * @param compact whether these are the rows above the notifications of the combined shade
 * @param inset the space that the host already leaves at each side
 * @param smallCells whether to limit the size of the cells, for a host with little height
 * @param clock the time and date for the row above the tiles, null where the panel has none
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
    clock: (@Composable (Modifier) -> Unit)? = null,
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
    val tileArea = rememberTileAreaState(controlColumns, listening())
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
    // The area of the tiles card listens for its tiles itself.
    // The wide layout can have more controls in the rows above the notifications.
    val gridItems = allControlItems + tileItems.takeUnless { hasTilesCard }.orEmpty()
    val visibleTiles =
        (gridItems.mapNotNull { (it.value as? AxQsGridValue.Tile)?.viewModel } + connectivityTiles)
            .distinct()

    val tileContent: @Composable (AxQsGridItem<AxQsGridValue>) -> Unit = { item ->
        (item.value as? AxQsGridValue.Tile)?.let { value ->
            // The same element in both panels of the combined shade, so that a tile moves from its
            // place in one to its place in the other.
            AxQsTileElement(
                key = value.viewModel.spec.toElementKey(enableRevealEffect = false),
                tile = value.viewModel,
                span = item.span,
                listening = listening,
                detailsViewModel = detailsViewModel.takeUnless { compact },
                tileHapticsViewModelFactory = tileHapticsViewModelFactory,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
    @Composable
    fun CellContent(item: AxQsGridItem<AxQsGridValue>, area: TileAreaPlace?) {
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
                                area?.let {
                                    TileArea(
                                        items = tileItems,
                                        state = it.state,
                                        metrics = it.metrics,
                                        openable = it.openable,
                                        listening = listening,
                                        content = { tile -> CellContent(tile, null) },
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }

    // Every layout gives its items the place in their cells that the editor shows.
    val itemContent: @Composable (AxQsGridItem<AxQsGridValue>, TileAreaPlace?) -> Unit =
        { item, area ->
            val control = (item.value as? AxQsGridValue.Control)?.control
            Box(Modifier.inQsCell(item.span, control)) { CellContent(item, area) }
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
    // The area moves what is below it with the finger, without an animation.
    val animateItemBounds = foldable && !tileArea.isRevealing

    val look = LocalModularQsLook.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val isInPanes = LocalQsPanes.current != null
        if (isInPanes || maxWidth + inset * 2 >= WideMinWidth) {
            if (compact) {
                AxQsWideCompactGrid(
                    width = maxWidth,
                    controlItems = allControlItems,
                    controlColumns = controlColumns,
                    tileCount = tileItems.size,
                    tileArea = tileArea,
                    content = itemContent,
                )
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
                    tileCount = tileItems.size,
                    tileArea = tileArea,
                    tileColumns = tileColumns,
                    maxTileRows = axQsViewModel.style.tileRows,
                    showTileLabels = showTileLabels,
                    foldedIds = foldedIds,
                    animateItemBounds = animateItemBounds,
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
            axQsSidePadding(inset).coerceAtLeast((maxWidth - maxGridWidth) / 2)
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
        val area =
            controlItems
                .tileAreaMetrics(
                    count = tileItems.size,
                    cellWidth = axQsGridCellWidth(gridWidth, controlColumns, spacing),
                    rowHeight = rowHeight,
                    spacing = spacing,
                )
                ?.let { TileAreaPlace(it, tileArea, openable = !compact) }
        // The media control in the grid takes over when it was added to it.
        val hasMediaAbove =
            !compact &&
                AxQsControl.MEDIA.id !in controlIds &&
                listening() &&
                mediaViewModel.hasVisibleSessions(AxMediaSurface.CONTROL)
        val media: @Composable () -> Unit = {
            if (hasMediaAbove) {
                AxMediaPanel(
                    viewModel = mediaViewModel,
                    span = AxQsSpan(controlColumns, 2),
                    mediaViewModelFactory = mediaViewModelFactory,
                    modifier = Modifier.fillMaxWidth().layoutHeight(nonQsGridMediaHeight),
                )
            }
        }
        var tileRows = axQsViewModel.style.tileRows
        var headerHeight by remember { mutableIntStateOf(0) }
        val hasHeader = !compact && LocalQsSideToolbar.current == null
        val viewportHeight = LocalQsViewport.current?.height ?: 0
        val styleTileRows = tileRows
        // A style that has its tiles in pages fits them to the height, where others scroll.
        if (
            styleTileRows != null &&
                viewportHeight > 0 &&
                !compact &&
                !hasTilesCard &&
                tileItems.isNotEmpty()
        ) {
            val cells = AxQsPaneCells(gridWidth, circleCells, rowHeight)
            val pieces: @Composable (AxQsPaneCells, Int?) -> AxQsPanePieces = { itsCells, rows ->
                axQsPanePieces(
                    cells = itsCells,
                    controlItems = controlItems,
                    controlColumns = controlColumns,
                    tileItems = tileItems,
                    tileColumns = tileColumns,
                    tileRows = rows,
                    showTileLabels = showTileLabels,
                    foldedIds = foldedIds,
                    mediaHeight = if (hasMediaAbove) nonQsGridMediaHeight else 0.dp,
                )
            }
            val available =
                if (hasHeader) {
                    viewportHeight -
                        headerHeight -
                        with(LocalDensity.current) { spacing.roundToPx() }
                } else {
                    viewportHeight
                }
            val fittingRows =
                (1..styleTileRows)
                    .map { it to pieces(cells, it) }
                    .lastOrNull { (_, it) ->
                        qsPaneHeight(it.heights, it.gaps, it.heights.indices) <= available
                    }
                    ?.first
            if (fittingRows == null) {
                val pageCells = axQsPageCells(cells, controlColumns, available)
                Column(
                    modifier =
                        Modifier.fillMaxWidth()
                            .padding(horizontal = (maxWidth - pageCells.paneWidth) / 2),
                    verticalArrangement = Arrangement.spacedBy(spacing),
                ) {
                    if (hasHeader) {
                        Box(Modifier.reportHeight { headerHeight = it }) {
                            ModularQsHeader(toolbarViewModel, clock)
                        }
                    }
                    AxQsColumnPages(
                        pieces = pieces(pageCells, null),
                        availableHeight = available,
                        cells = pageCells,
                        controlItems = controlItems,
                        controlColumns = controlColumns,
                        tileItems = tileItems,
                        tileColumns = tileColumns,
                        showTileLabels = showTileLabels,
                        foldedIds = foldedIds,
                        animateItemBounds = animateItemBounds,
                        media = media,
                        content = { itemContent(it, null) },
                    )
                }
                return@BoxWithConstraints
            }
            tileRows = fittingRows
        }
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = sidePadding),
            verticalArrangement = Arrangement.spacedBy(spacing),
        ) {
            if (hasHeader) {
                Box(Modifier.reportHeight { headerHeight = it }) {
                    ModularQsHeader(toolbarViewModel, clock)
                }
            }
            if (!compact) media()
            if (controlItems.isNotEmpty()) {
                AxQsGrid(
                    items = controlItems,
                    columns = controlColumns,
                    rowHeight = rowHeight,
                    spacing = spacing,
                    modifier = Modifier.fillMaxWidth(),
                    animateItemBounds = animateItemBounds,
                    foldedIds = foldedIds,
                    growth = area?.growth,
                    content = { itemContent(it, area) },
                )
            }
            if (tileItems.isNotEmpty() && !hasTilesCard) {
                AxQsTileGrid(
                    items = tileItems,
                    columns = tileColumns,
                    rows = tileRows,
                    spacing = spacing,
                    showLabels = showTileLabels,
                    circleCells = circleCells,
                    modifier = Modifier.fillMaxWidth(),
                    content = { itemContent(it, null) },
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

/** Tells [onHeight] how high the content is when nothing is animated. */
private fun Modifier.reportHeight(onHeight: (Int) -> Unit): Modifier =
    layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        if (isLookingAhead) onHeight(placeable.height)
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }

/** The space at each side of the grid, beside the [inset] that the host already leaves there. */
@Composable
internal fun BoxWithConstraintsScope.axQsSidePadding(inset: Dp): Dp =
    ((maxWidth + inset * 2) * LocalModularQsLook.current.sidePaddingFraction - inset)
        .coerceAtLeast(0.dp)

/** A tile as the element [key]. */
@Composable
internal fun ContentScope.AxQsTileElement(
    key: ElementKey,
    tile: TileViewModel,
    span: AxQsSpan,
    listening: () -> Boolean,
    detailsViewModel: DetailsViewModel?,
    tileHapticsViewModelFactory: TileHapticsViewModel.Factory,
    modifier: Modifier = Modifier,
) {
    Element(key, modifier) {
        GlassFade({ glassAlpha(key) }) {
            this@AxQsTileElement.AxLiveTile(
                tile = tile,
                span = span,
                listening = listening,
                detailsViewModel = detailsViewModel,
                tileHapticsViewModelFactory = tileHapticsViewModelFactory,
                modifier = Modifier.fillMaxSize(),
            )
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
 * in portrait, instead of a portrait grid stretched to the width of the screen. On a phone,
 * [axQsWideCells] has their size, and whether the grid is cut between two rows instead. There the
 * tiles card is open for good where the panel has the height for all of it.
 * The pages of a style that has its tiles in pages get fewer rows if [maxTileRows] are too high.
 */
@Composable
private fun AxQsWideGrid(
    width: Dp,
    controlItems: List<AxQsGridItem<AxQsGridValue>>,
    controlColumns: Int,
    tileItems: List<AxQsGridItem<AxQsGridValue>>,
    tileCount: Int,
    tileArea: TileAreaState,
    tileColumns: Int,
    maxTileRows: Int?,
    showTileLabels: Boolean,
    foldedIds: Set<String>,
    animateItemBounds: Boolean,
    toolbar: @Composable () -> Unit,
    mediaHeight: Dp,
    media: @Composable () -> Unit,
    content: @Composable (AxQsGridItem<AxQsGridValue>, TileAreaPlace?) -> Unit,
) {
    val spacing = AxTileDefaults.TileSpacing * LocalTileScale.current
    val openArea = remember { TileAreaState(initialOpen = 1f) }
    // Only the panel of a phone is cut into panes, the half of Split Shade keeps the arrangement.
    val panes = LocalQsPanes.current
    val wideCells =
        panes?.let {
            axQsWideCells(
                width = width,
                controlItems = controlItems,
                controlColumns = controlColumns,
                tileItems = tileItems,
                tileCount = tileCount,
                tileColumns = tileColumns,
                maxTileRows = maxTileRows,
                showTileLabels = showTileLabels,
                foldedIds = foldedIds,
                mediaHeight = mediaHeight,
                availableHeight = it.height,
            )
        }
    if (panes != null && wideCells?.isCut == true) {
        AxQsPanesGrid(
            width = width,
            availableHeight = panes.height,
            controlItems = controlItems,
            controlColumns = controlColumns,
            tileItems = tileItems,
            tileCount = tileCount,
            tileArea = tileArea,
            openArea = openArea,
            tileColumns = tileColumns,
            tileRows = wideCells.tileRows,
            showTileLabels = showTileLabels,
            foldedIds = foldedIds,
            animateItemBounds = animateItemBounds,
            toolbar = toolbar,
            mediaHeight = mediaHeight,
            media = media,
            content = content,
        )
        return
    }
    val orderedItems = axQsItemsInDisplayOrder(controlItems, controlColumns)
    val (sideControls, cardItems) = axQsWideSides(controlItems, controlColumns)
    val sideBySide = fitsAxQsWideSides(sideControls, cardItems, tileItems, controlColumns)
    // The controls that don't fit next to the tiles take the whole width above them instead.
    val columns = if (sideBySide) controlColumns else controlColumns * 2
    val otherColumns =
        when {
            !sideBySide -> 0
            cardItems.isNotEmpty() -> controlColumns
            else -> tileColumns
        }
    val gap = if (sideBySide) PaneSpacing else 0.dp
    val cellWidth =
        wideCells?.cellWidth
            ?: wideCellWidth(
                width = width - QsSideToolbarSpace - gap,
                columns = columns + otherColumns,
                spacings = columns - 1 + (otherColumns - 1).coerceAtLeast(0),
                spacing = spacing,
            )
    val rowHeight = cellWidth / LocalModularQsLook.current.cellAspect
    val areaMetrics = cardItems.tileAreaMetrics(tileCount, cellWidth, rowHeight, spacing)
    val viewportHeight = LocalQsViewport.current?.height ?: 0
    val tileRows =
        when {
            wideCells != null -> wideCells.tileRows
            !sideBySide || viewportHeight == 0 -> maxTileRows
            else ->
                axQsWideTileRows(
                    tileItems,
                    tileColumns,
                    maxTileRows,
                    rowHeight,
                    showTileLabels,
                    viewportHeight,
                )
        }
    // Next to the controls the card has a column of its own.
    val area =
        areaMetrics?.let {
            val isOpen = sideBySide && panes != null && it.openHeight.roundToInt() <= panes.height
            TileAreaPlace(it, if (isOpen) openArea else tileArea, openable = !isOpen)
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
            growth = area?.growth,
            content = { content(it, area) },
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
            content = { content(it, null) },
            label = { item ->
                (item.value as? AxQsGridValue.Tile)?.let {
                    AxTileGridLabel(it.viewModel)
                }
            },
        )
    }
    QsEdgeToolbarRow(toolbar) {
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
    availableHeight: Int,
    controlItems: List<AxQsGridItem<AxQsGridValue>>,
    controlColumns: Int,
    tileItems: List<AxQsGridItem<AxQsGridValue>>,
    tileCount: Int,
    tileArea: TileAreaState,
    openArea: TileAreaState,
    tileColumns: Int,
    tileRows: Int?,
    showTileLabels: Boolean,
    foldedIds: Set<String>,
    animateItemBounds: Boolean,
    toolbar: @Composable () -> Unit,
    mediaHeight: Dp,
    media: @Composable () -> Unit,
    content: @Composable (AxQsGridItem<AxQsGridValue>, TileAreaPlace?) -> Unit,
) {
    val look = LocalModularQsLook.current
    val spacing = AxTileDefaults.TileSpacing * LocalTileScale.current
    val cells = axQsPaneCells(width, controlColumns, tileColumns)
    val (paneWidth, circleCells, rowHeight) = cells
    val controlGroups = axQsItemsByRows(controlItems, controlColumns)
    val pieces =
        axQsPanePieces(
            cells = cells,
            controlItems = controlItems,
            controlColumns = controlColumns,
            tileItems = tileItems,
            tileColumns = tileColumns,
            tileRows = tileRows,
            showTileLabels = showTileLabels,
            foldedIds = foldedIds,
            mediaHeight = mediaHeight,
        )
    // The media player is the first piece.
    val cardPiece =
        1 + controlGroups.indexOfFirst { items -> items.any { it.id == AxQsControl.TILES.id } }
    val area =
        controlItems
            .tileAreaMetrics(
                count = tileCount,
                cellWidth = axQsGridCellWidth(paneWidth, controlColumns, spacing),
                rowHeight = rowHeight,
                spacing = spacing,
            )
            ?.let {
                val isOpen =
                    qsPanesFitExtra(
                        heights = pieces.heights,
                        gaps = pieces.gaps,
                        index = cardPiece,
                        extra = it.extraHeight.roundToInt(),
                        available = availableHeight,
                    )
                TileAreaPlace(it, if (isOpen) openArea else tileArea, openable = !isOpen)
            }
    // The tiles of a single page are cut as well. More of them are in a pager, which is one piece.
    val hasPages = tileRows != null && tileItems.size > tileColumns * tileRows
    val tilePieces = if (hasPages) listOf(tileItems) else tileItems.chunked(tileColumns)
    QsEdgeToolbarRow(toolbar) {
        QsTwoPanes(paneWidth) {
            QsPaneRow(gap = spacing) { media() }
            controlGroups.forEachIndexed { index, items ->
                // The rows keep their panes while the area opens.
                val closedHeight =
                    pieces.heights[index + 1].takeIf {
                        area?.openable == true && index + 1 == cardPiece
                    }
                key(items.first().id) {
                    QsPaneRow(gap = spacing, cutHeight = closedHeight) {
                        AxQsGrid(
                            items = items,
                            columns = controlColumns,
                            rowHeight = rowHeight,
                            spacing = spacing,
                            modifier = Modifier.fillMaxWidth(),
                            animateItemBounds = animateItemBounds,
                            foldedIds = foldedIds,
                            growth = area?.growth,
                            content = { content(it, area) },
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
                            content = { content(it, null) },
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

/** The controls above the tiles as in portrait, cut between two rows into pages. */
@Composable
private fun AxQsColumnPages(
    pieces: AxQsPanePieces,
    availableHeight: Int,
    cells: AxQsPaneCells,
    controlItems: List<AxQsGridItem<AxQsGridValue>>,
    controlColumns: Int,
    tileItems: List<AxQsGridItem<AxQsGridValue>>,
    tileColumns: Int,
    showTileLabels: Boolean,
    foldedIds: Set<String>,
    animateItemBounds: Boolean,
    media: @Composable () -> Unit,
    content: @Composable (AxQsGridItem<AxQsGridValue>) -> Unit,
) {
    val spacing = AxTileDefaults.TileSpacing * LocalTileScale.current
    val density = LocalDensity.current
    val controlGroups = axQsItemsByRows(controlItems, controlColumns)
    val tileGroups = tileItems.chunked(tileColumns)
    val pages =
        qsPages(
            pieces.heights,
            pieces.gaps,
            availableHeight - with(density) { PagerDotsHeight.roundToPx() },
        )
    // As high as the highest page, so that the dots stay in place.
    val pageHeight =
        with(density) { pages.maxOf { qsPaneHeight(pieces.heights, pieces.gaps, it) }.toDp() }
    val pagerState = rememberPagerState { pages.size }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.layoutHeight(pageHeight),
            pageSpacing = spacing,
            beyondViewportPageCount = 1,
            verticalAlignment = Alignment.Top,
        ) { index ->
            val page = pages.getOrNull(index) ?: IntRange.EMPTY
            val shown = page.filter { pieces.heights[it] > 0 }
            Column(Modifier.fillMaxWidth()) {
                shown.forEachIndexed { position, piece ->
                    val gap =
                        if (position == 0) 0.dp
                        else with(density) { pieces.gaps[piece].toDp() }
                    // The media player is the first piece, then the controls and the tiles.
                    val controls = controlGroups.getOrNull(piece - 1)
                    val tiles = tileGroups.getOrNull(piece - 1 - controlGroups.size)
                    Box(Modifier.fillMaxWidth().padding(top = gap)) {
                        when {
                            controls != null ->
                                AxQsGrid(
                                    items = controls,
                                    columns = controlColumns,
                                    rowHeight = cells.rowHeight,
                                    spacing = spacing,
                                    modifier = Modifier.fillMaxWidth(),
                                    animateItemBounds = animateItemBounds,
                                    foldedIds = foldedIds,
                                    content = { content(it) },
                                )
                            tiles != null ->
                                AxQsTileGrid(
                                    items = tiles,
                                    columns = tileColumns,
                                    rows = null,
                                    spacing = spacing,
                                    showLabels = showTileLabels,
                                    circleCells = cells.circleCells,
                                    modifier = Modifier.fillMaxWidth(),
                                    content = { content(it) },
                                    label = { item ->
                                        (item.value as? AxQsGridValue.Tile)?.let {
                                            AxTileGridLabel(it.viewModel)
                                        }
                                    },
                                )
                            else -> media()
                        }
                    }
                }
            }
        }
        PagerDots(
            pagerState = pagerState,
            activeColor = ModularQsColors.onPanel(),
            nonActiveColor = ModularQsColors.onPanel().copy(alpha = 0.3f),
            showArrows = false,
            modifier = Modifier.padding(top = 12.dp),
        )
    }
}

/**
 * How the open panel has its grid over the whole width of a phone in landscape.
 *
 * @property isCut whether it is the grid of portrait, cut between two rows, with the cells of
 *   [axQsPaneCells]. The controls are next to the tiles otherwise, with cells of [cellWidth].
 * @property tileRows the rows of a page of tiles, null for a style without pages
 */
internal class AxQsWideCells(val isCut: Boolean, val cellWidth: Dp, val tileRows: Int?)

/**
 * The grid is cut if the controls or the tiles are missing or the controls have too many rows, or if
 * one side is higher than [availableHeight] and only the cut shows everything without scrolling. The
 * cells next to each other are as large as the height has room for, but not larger than in portrait.
 *
 * @param tileItems the tiles that are not in a card
 * @param tileCount the number of tiles, in a card or not
 */
@Composable
internal fun <T> axQsWideCells(
    width: Dp,
    controlItems: List<AxQsGridItem<T>>,
    controlColumns: Int,
    tileItems: List<AxQsGridItem<T>>,
    tileCount: Int,
    tileColumns: Int,
    maxTileRows: Int?,
    showTileLabels: Boolean,
    foldedIds: Set<String>,
    mediaHeight: Dp,
    availableHeight: Int,
): AxQsWideCells {
    val look = LocalModularQsLook.current
    val density = LocalDensity.current
    val spacing = AxTileDefaults.TileSpacing * LocalTileScale.current
    val cells = axQsPaneCells(width, controlColumns, tileColumns)
    val portraitCell = axQsGridCellWidth(cells.paneWidth, controlColumns, spacing)
    val (sideControls, cardItems) = axQsWideSides(controlItems, controlColumns)
    val otherColumns = if (cardItems.isNotEmpty()) controlColumns else tileColumns
    val smallestCell =
        wideCellWidth(
                width = width - QsSideToolbarSpace - PaneSpacing,
                columns = controlColumns + otherColumns,
                spacings = controlColumns + otherColumns - 2,
                spacing = spacing,
            )
            .let { if (cells.circleCells) minOf(it, portraitCell) else it }
    val rowHeight = smallestCell / look.cellAspect
    val fittingPanes =
        (if (maxTileRows == null) listOf(null) else (1..maxTileRows).toList())
            .map { rows ->
                rows to
                    axQsPanePieces(
                        cells = cells,
                        controlItems = controlItems,
                        controlColumns = controlColumns,
                        tileItems = tileItems,
                        tileColumns = tileColumns,
                        tileRows = rows,
                        showTileLabels = showTileLabels,
                        foldedIds = foldedIds,
                        mediaHeight = mediaHeight,
                    )
            }
            .lastOrNull { (_, it) -> qsPanesFit(it.heights, it.gaps, availableHeight) }
    val cut =
        AxQsWideCells(
            isCut = true,
            cellWidth = portraitCell,
            tileRows = if (fittingPanes != null) fittingPanes.first else maxTileRows,
        )
    if (!fitsAxQsWideSides(sideControls, cardItems, tileItems, controlColumns)) return cut

    val tileRows =
        if (availableHeight == 0) maxTileRows
        else
            axQsWideTileRows(
                tileItems,
                tileColumns,
                maxTileRows,
                rowHeight,
                showTileLabels,
                availableHeight,
            )
    val controlRows = axQsGridRowCount(sideControls, controlColumns, null, foldedIds)
    val otherRows =
        if (cardItems.isNotEmpty()) {
            axQsGridRowCount(cardItems, controlColumns, null, foldedIds)
        } else {
            val rows = tileItems.chunked(tileColumns).size
            if (tileRows != null) minOf(rows, tileRows) else rows
        }
    val tilesHeight =
        axQsTilesHeight(tileItems, tileColumns, tileRows, rowHeight, showTileLabels)
    return with(density) {
        val rowPx = rowHeight.roundToPx()
        val gap = spacing.roundToPx()
        val controlsHeight =
            rowPx * controlRows +
                gap * (controlRows - 1) +
                if (mediaHeight > 0.dp) mediaHeight.roundToPx() + gap else 0
        val otherHeight =
            if (cardItems.isNotEmpty()) rowPx * otherRows + gap * (otherRows - 1) else tilesHeight
        val height = maxOf(controlsHeight, otherHeight)
        if (height > availableHeight && fittingPanes != null) return@with cut

        fun isCardOpenWith(cell: Dp): Boolean =
            cardItems.all {
                val metrics =
                    tileAreaMetrics(
                        it.span,
                        tileCount,
                        cell,
                        cell / look.cellAspect,
                        spacing,
                        look,
                        density,
                    )
                metrics.openHeight.roundToInt() <= availableHeight
            }
        // Each row gets the same share of the height that is left on the side with less of it.
        val share =
            minOf(
                (availableHeight - controlsHeight) / controlRows.coerceAtLeast(1),
                (availableHeight - otherHeight) / otherRows.coerceAtLeast(1),
            )
        val isCardOpen = isCardOpenWith(smallestCell)
        val cellWidth =
            if (!cells.circleCells) {
                smallestCell
            } else {
                (share downTo 1)
                    .asSequence()
                    // Below the row, as the width and then the height of a tile are rounded up.
                    .map { minOf(((rowPx + it - 1) * look.cellAspect).toDp(), portraitCell) }
                    // A card that is open for good has to stay so.
                    .firstOrNull { !isCardOpen || isCardOpenWith(it) }
                    ?.coerceAtLeast(smallestCell) ?: smallestCell
            }
        AxQsWideCells(isCut = false, cellWidth = cellWidth, tileRows = tileRows)
    }
}

/** The controls that are next to the tiles in landscape, and the tiles card if there is one. */
private fun <T> axQsWideSides(
    controlItems: List<AxQsGridItem<T>>,
    controlColumns: Int,
): Pair<List<AxQsGridItem<T>>, List<AxQsGridItem<T>>> {
    val (cardItems, otherItems) =
        axQsItemsInDisplayOrder(controlItems, controlColumns).partition {
            it.id == AxQsControl.TILES.id
        }
    return (if (cardItems.isEmpty()) controlItems else otherItems) to cardItems
}

/** Whether there is something for both sides, with few enough rows of controls. */
private fun <T> fitsAxQsWideSides(
    sideControls: List<AxQsGridItem<T>>,
    cardItems: List<AxQsGridItem<T>>,
    tileItems: List<AxQsGridItem<T>>,
    controlColumns: Int,
): Boolean =
    sideControls.isNotEmpty() &&
        (cardItems.isNotEmpty() || tileItems.isNotEmpty()) &&
        axQsGridRowCount(sideControls, controlColumns, null) <= WIDE_MAX_ROWS

/** The rows of a page of tiles that are [available] pixels high, null for a style without pages. */
@Composable
private fun axQsWideTileRows(
    tileItems: List<AxQsGridItem<*>>,
    tileColumns: Int,
    maxTileRows: Int?,
    tileHeight: Dp,
    showTileLabels: Boolean,
    available: Int,
): Int? {
    if (maxTileRows == null) return null
    val heights =
        (1..maxTileRows).map {
            axQsTilesHeight(tileItems, tileColumns, it, tileHeight, showTileLabels)
        }
    return heights.indexOfLast { it <= available }.coerceAtLeast(0) + 1
}

/** The height of the tiles below each other in pixels, or of a pager with pages of [tileRows]. */
@Composable
private fun axQsTilesHeight(
    tileItems: List<AxQsGridItem<*>>,
    tileColumns: Int,
    tileRows: Int?,
    tileHeight: Dp,
    showTileLabels: Boolean,
): Int {
    val pieces = axQsTilePieces(tileItems, tileColumns, tileRows, tileHeight, showTileLabels)
    val heights = pieces.map { it.first }
    return qsPaneHeight(heights, pieces.map { it.second }, heights.indices)
}

internal data class AxQsPaneCells(val paneWidth: Dp, val circleCells: Boolean, val rowHeight: Dp)

/** The width of a pane of [AxQsPanesGrid] and the cells in it, when [width] is for both. */
@Composable
internal fun axQsPaneCells(width: Dp, controlColumns: Int, tileColumns: Int): AxQsPaneCells {
    val look = LocalModularQsLook.current
    val paneWidth =
        minOf(
                QsPortraitPanelWidth * (1f - look.sidePaddingFraction * 2),
                (width - QsSideToolbarSpace - PaneSpacing) / 2,
            )
            .coerceAtLeast(0.dp)
    return axQsCells(paneWidth, controlColumns, tileColumns)
}

/** The cells that the panel has in one half of a phone in landscape, which is [width] wide. */
@Composable
internal fun axQsHalfCells(width: Dp, controlColumns: Int, tileColumns: Int): AxQsPaneCells {
    val sides = LocalModularQsLook.current.sidePaddingFraction * 2
    return axQsCells((width - QsSideToolbarSpace) * (1f - sides), controlColumns, tileColumns)
}

@Composable
private fun axQsCells(paneWidth: Dp, controlColumns: Int, tileColumns: Int): AxQsPaneCells {
    val spacing = AxTileDefaults.TileSpacing * LocalTileScale.current
    val circleCells =
        useAxQsCircleCells(
            gridWidth = paneWidth,
            tileColumns = tileColumns,
            spacing = spacing,
            allowCircles = controlColumns == tileColumns,
        )
    val rowHeight =
        if (circleCells)
            axQsGridCellWidth(paneWidth, controlColumns, spacing) /
                LocalModularQsLook.current.cellAspect
        else AxTileDefaults.TileHeight * LocalTileScale.current
    return AxQsPaneCells(paneWidth, circleCells, rowHeight)
}

/**
 * The cells of pages that are [available] pixels high with their dots: [cells], or a little smaller
 * ones if a page then has room for one more row.
 */
@Composable
internal fun axQsPageCells(cells: AxQsPaneCells, columns: Int, available: Int): AxQsPaneCells {
    if (!cells.circleCells) return cells
    val scale = LocalTileScale.current
    val spacing = AxTileDefaults.TileSpacing * scale
    val cellAspect = LocalModularQsLook.current.cellAspect
    return with(LocalDensity.current) {
        val gap = spacing.roundToPx()
        val pageHeight = available - PagerDotsHeight.roundToPx()
        val rowHeight = (pageHeight - gap * (MinPageRows - 1)) / MinPageRows
        // Below the row, as the width and then the height of a tile are rounded up.
        val cellWidth = ((rowHeight - 1f) * cellAspect).toDp()
        val width = cellWidth * columns + spacing * (columns - 1)
        val smallest = AxTileDefaults.TileHeight * scale * MinPageCellScale
        if (cellWidth >= smallest && width < cells.paneWidth) {
            AxQsPaneCells(width, true, rowHeight.toDp())
        } else {
            cells
        }
    }
}

/** The heights of the pieces of the grid and the gaps above them, in pixels. */
private class AxQsPanePieces(val heights: List<Int>, val gaps: List<Int>)

/**
 * The pieces that the grid can be cut between into panes or pages, from top to bottom: the media player, the
 * controls by their rows, with the tiles card closed, and the tiles.
 */
@Composable
private fun <T> axQsPanePieces(
    cells: AxQsPaneCells,
    controlItems: List<AxQsGridItem<T>>,
    controlColumns: Int,
    tileItems: List<AxQsGridItem<*>>,
    tileColumns: Int,
    tileRows: Int?,
    showTileLabels: Boolean,
    foldedIds: Set<String>,
    mediaHeight: Dp,
): AxQsPanePieces {
    val look = LocalModularQsLook.current
    val spacing = AxTileDefaults.TileSpacing * LocalTileScale.current
    val tileHeight =
        if (cells.circleCells) {
            axQsGridCellWidth(cells.paneWidth, tileColumns, spacing) / look.cellAspect
        } else {
            AxTileDefaults.TileHeight * LocalTileScale.current
        }
    val tilePieces = axQsTilePieces(tileItems, tileColumns, tileRows, tileHeight, showTileLabels)
    return with(LocalDensity.current) {
        // The same rounding as the grid.
        val controlHeights =
            axQsItemsByRows(controlItems, controlColumns).map { items ->
                val rows = axQsGridRowCount(items, controlColumns, null, foldedIds)
                cells.rowHeight.roundToPx() * rows + spacing.roundToPx() * (rows - 1)
            }
        AxQsPanePieces(
            heights =
                listOf(mediaHeight.roundToPx()) +
                    controlHeights +
                    tilePieces.map { it.first },
            gaps =
                List(1 + controlHeights.size) { spacing.roundToPx() } +
                    tilePieces.map { it.second },
        )
    }
}

/**
 * The rows of a grid of tiles from top to bottom, each as its height and the gap above it, in
 * pixels. A pager is one piece.
 */
@Composable
private fun axQsTilePieces(
    tileItems: List<AxQsGridItem<*>>,
    tileColumns: Int,
    tileRows: Int?,
    tileHeight: Dp,
    showTileLabels: Boolean,
): List<Pair<Int, Int>> {
    val look = LocalModularQsLook.current
    val spacing = AxTileDefaults.TileSpacing * LocalTileScale.current
    val labelHeight = look.localTileLabelHeight()
    // The same rounding as the grid.
    return with(LocalDensity.current) {
        val rowHeight = (tileHeight + if (showTileLabels) labelHeight else 0.dp).roundToPx()
        val rowGap = look.tileRowGap(spacing, showTileLabels).roundToPx()
        val gapAbove = spacing.roundToPx()
        if (tileRows != null && tileItems.size > tileColumns * tileRows) {
            val dots = PagerDotsHeight.roundToPx()
            listOf(rowHeight * tileRows + rowGap * (tileRows - 1) + dots to gapAbove)
        } else {
            List(tileItems.chunked(tileColumns).size) { row ->
                rowHeight to if (row == 0) gapAbove else rowGap
            }
        }
    }
}

/** The rows above the notifications in landscape: a single one, unless something is higher. */
@Composable
private fun AxQsWideCompactGrid(
    width: Dp,
    controlItems: List<AxQsGridItem<AxQsGridValue>>,
    controlColumns: Int,
    tileCount: Int,
    tileArea: TileAreaState,
    content: @Composable (AxQsGridItem<AxQsGridValue>, TileAreaPlace?) -> Unit,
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
    val rowHeight = cellWidth / LocalModularQsLook.current.cellAspect
    val area =
        items.tileAreaMetrics(tileCount, cellWidth, rowHeight, spacing)?.let {
            TileAreaPlace(it, tileArea, openable = false)
        }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        AxQsGrid(
            items = items,
            columns = columns,
            rowHeight = rowHeight,
            spacing = spacing,
            modifier = Modifier.width(cellWidth * columns + spacing * (columns - 1)),
            content = { content(it, area) },
        )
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

/** The width of a cell in landscape, at most that of a tile. */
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
                // Each stream has its own range, and a drag ends with the stream it is for.
                key(volumeSliderViewModel) {
                    AxQsVolumeControl(
                        vertical = control.isVerticalSlider,
                        verticalStyle = verticalSliderStyle,
                        viewModel = volumeSliderViewModel,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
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
    val state by tile.state.collectAsStateWithLifecycle(initialValue = tile.currentState)
    AxTileGridLabelText(state.label?.toString().orEmpty())
}

/** The name below a tile. */
@Composable
internal fun AxTileGridLabelText(text: String) {
    val look = LocalModularQsLook.current
    Text(
        text = text,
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
internal const val WIDE_MAX_ROWS = 4
private val PaneSpacing = QsPaneSpacing
internal val PanelCornerMargin = 8.dp
/** The dots under a pager of tiles, with the space above them. */
internal val PagerDotsHeight = 18.dp

/** The rows to have room for on a page of controls, which is the sliders below a row of tiles. */
private const val MinPageRows = 3
private const val MinPageCellScale = .85f

/** The largest cell in split shade, on a phone that is 420dp wide. */
private val SmallCellSize = 78.dp

private val CONTROL_ELEMENTS =
    AxQsControl.entries.associateWith { control ->
        if (control == AxQsControl.BRIGHTNESS) Elements.BrightnessSlider
        else Elements.modularControlKey(control.id)
    }
