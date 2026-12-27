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

import android.content.res.Configuration
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.animateBounds
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.systemui.common.ui.compose.PagerDots
import com.android.systemui.qs.panels.shared.model.AxQsGridItem
import com.android.systemui.qs.panels.shared.model.AxQsGridPosition
import com.android.systemui.qs.panels.shared.model.AxQsSpan
import com.android.systemui.qs.shared.style.LocalGlassClipWindow
import kotlin.math.roundToInt

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun <T> AxQsGrid(
    items: List<AxQsGridItem<T>>,
    columns: Int,
    rowHeight: Dp,
    spacing: Dp,
    rowSpacing: Dp = spacing,
    modifier: Modifier = Modifier,
    maxRows: Int? = null,
    squareCells: Boolean = false,
    minimumRows: Int = 0,
    animateItemBounds: Boolean = false,
    staticItemId: String? = null,
    foldedIds: Set<String> = emptySet(),
    onItemBounds: (String, Rect) -> Unit = { _, _ -> },
    onCells: ((List<AxQsGridCell>) -> Unit)? = null,
    growth: AxQsGridGrowth? = null,
    labelled: (AxQsGridItem<T>) -> Boolean = { false },
    labelSpacing: Dp = rowSpacing,
    label: @Composable (AxQsGridItem<T>) -> Unit = {},
    content: @Composable (AxQsGridItem<T>) -> Unit,
) {
    require(columns > 0)
    val itemSnapshot = items.toList()
    val packed =
        remember(itemSnapshot, columns, maxRows) { packItems(itemSnapshot, columns, maxRows) }
    val placements =
        remember(packed, columns, foldedIds) { foldAxQsPlacements(packed, columns, foldedIds) }
    val foldedRows = axQsPlacementRows(packed) - axQsPlacementRows(placements)
    // Only an item of one cell has its label under it.
    val labelledPlacements =
        placements.filter { it.item.span == AxQsSpan.TileDefault && labelled(it.item) }
    val labelledIds = labelledPlacements.mapTo(mutableSetOf()) { it.item.id }
    val labelledRows = labelledPlacements.mapTo(mutableSetOf()) { it.row }
    val labelHeight = LocalModularQsLook.current.localTileLabelHeight()
    val shownFoldedRows =
        animateFloatAsState(
            foldedRows.toFloat(),
            spring(stiffness = Spring.StiffnessMediumLow),
            label = "AxQsGridFold",
        )
    LookaheadScope {
        val lookaheadScope = this
        Layout(
            content = {
                placements.forEach { placement ->
                    key(placement.item.id) {
                        val itemModifier =
                            if (animateItemBounds && placement.item.id != staticItemId) {
                                Modifier.animateBounds(lookaheadScope)
                            } else {
                                Modifier
                            }
                        // The same tree with and without a label, so that a resize keeps the item.
                        Column(itemModifier.fillMaxSize()) {
                            Box(Modifier.fillMaxWidth().weight(1f)) { content(placement.item) }
                            if (placement.item.id in labelledIds) {
                                Box(
                                    Modifier.fillMaxWidth().height(labelHeight),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    label(placement.item)
                                }
                            }
                        }
                    }
                }
            },
            modifier = modifier,
        ) { measurables, constraints ->
            val width = constraints.maxWidth
            val horizontalSpacingPx = spacing.roundToPx()
            val verticalSpacingPx = rowSpacing.roundToPx()
            val availableWidth = (width - horizontalSpacingPx * (columns - 1)).coerceAtLeast(0)
            val rowHeightPx = if (squareCells) availableWidth / columns else rowHeight.roundToPx()

            fun columnStart(column: Int): Int {
                return availableWidth * column / columns + horizontalSpacingPx * column
            }

            val grown = growth?.let { g -> placements.firstOrNull { it.item.id == g.id } }
            val grownEndRow = grown?.let { it.row + it.item.span.rows } ?: Int.MAX_VALUE
            val extra = growth?.extraPx?.invoke() ?: 0

            val labelHeightPx = labelHeight.roundToPx()
            val rows =
                maxOf(placements.maxOfOrNull { it.row + it.item.span.rows } ?: 0, minimumRows)
            val rowTops =
                axQsRowTops(
                    rows = rows,
                    cellHeight = rowHeightPx,
                    spacing = verticalSpacingPx,
                    labelledRows = labelledRows,
                    labelHeight = labelHeightPx,
                    labelSpacing = labelSpacing.roundToPx(),
                )

            fun rowTop(row: Int): Int = rowTops[row] + axQsGridShift(row, grownEndRow, extra)

            val placeables =
                measurables.mapIndexed { index, measurable ->
                    val placement = placements[index]
                    val start = columnStart(placement.column)
                    val end =
                        columnStart(placement.column + placement.item.span.columns) -
                            horizontalSpacingPx
                    val itemWidth = (end - start).coerceAtLeast(0)
                    val itemHeight =
                        rowHeightPx * placement.item.span.rows +
                            verticalSpacingPx * (placement.item.span.rows - 1) +
                            (if (placement.item.id in labelledIds) labelHeightPx else 0) +
                            (if (placement === grown) extra else 0)
                    val top = rowTop(placement.row)
                    onItemBounds(
                        placement.item.id,
                        Rect(
                            left = start.toFloat(),
                            top = top.toFloat(),
                            right = (start + itemWidth).toFloat(),
                            bottom = (top + itemHeight).toFloat(),
                        ),
                    )
                    measurable.measure(Constraints.fixed(itemWidth, itemHeight))
                }
            onCells?.invoke(
                buildList {
                    repeat(rows) { row ->
                        repeat(columns) { column ->
                            val left = columnStart(column)
                            val top = rowTops[row]
                            add(
                                AxQsGridCell(
                                    position = AxQsGridPosition(column, row),
                                    bounds =
                                        Rect(
                                            left = left.toFloat(),
                                            top = top.toFloat(),
                                            right =
                                                (columnStart(column + 1) - horizontalSpacingPx)
                                                    .toFloat(),
                                            bottom = (top + rowHeightPx).toFloat(),
                                        ),
                                )
                            )
                        }
                    }
                }
            )
            val rowsHeight =
                if (rows == 0) {
                    0
                } else {
                    rowTops[rows - 1] +
                        rowHeightPx +
                        if (rows - 1 in labelledRows) labelHeightPx else 0
                }
            // What grew, and what it moved down, may end below the rows.
            val bottom =
                placeables.indices.maxOfOrNull {
                    rowTop(placements[it].row) + placeables[it].height
                }
            // The height follows the rows that fold or come back, and so does what is below.
            val foldSlack =
                (foldedRows - shownFoldedRows.value) * (rowHeightPx + verticalSpacingPx)
            val height =
                (maxOf(rowsHeight, bottom ?: 0) + foldSlack.roundToInt())
                    .coerceIn(constraints.minHeight, constraints.maxHeight)

            layout(width, height) {
                placeables.forEachIndexed { index, placeable ->
                    val placement = placements[index]
                    placeable.placeRelative(
                        x = columnStart(placement.column),
                        y = rowTop(placement.row),
                    )
                }
            }
        }
    }
}

data class AxQsGridCell(val position: AxQsGridPosition, val bounds: Rect)

/**
 * Makes the item [id] higher than its rows by [extraPx], which is read while measuring. What starts
 * below that item moves down with it, and what is beside it stays.
 */
class AxQsGridGrowth(val id: String, val extraPx: () -> Int)

/**
 * The top of each of [rows] rows of cells, in pixels. A row of [labelledRows] is higher by the
 * [labelHeight] under its cells, and [labelSpacing] instead of [spacing] follows it.
 */
internal fun axQsRowTops(
    rows: Int,
    cellHeight: Int,
    spacing: Int,
    labelledRows: Set<Int>,
    labelHeight: Int,
    labelSpacing: Int,
): List<Int> {
    var top = 0
    return List(rows) { row ->
        top.also {
            top +=
                cellHeight +
                    if (row in labelledRows) labelHeight + labelSpacing else spacing
        }
    }
}

/** How far the items of [row] move down for an item that ends before [grownEndRow]. */
internal fun axQsGridShift(row: Int, grownEndRow: Int, extra: Int): Int =
    if (row >= grownEndRow) extra else 0

/** The width of a cell, 0 when the gaps alone don't fit [gridWidth]. */
fun axQsGridCellWidth(gridWidth: Dp, columns: Int, spacing: Dp): Dp =
    ((gridWidth - spacing * (columns - 1)) / columns).coerceAtLeast(0.dp)

internal data class AxQsPlacement<T>(val item: AxQsGridItem<T>, val column: Int, val row: Int)

private fun <T> axQsPlacementRows(placements: List<AxQsPlacement<T>>): Int =
    placements.maxOfOrNull { it.row + it.item.span.rows } ?: 0

/**
 * Cuts the items of [foldedIds] that are as wide as the grid to one row, and moves what is below
 * them up. Only what is drawn changes, the items keep their saved sizes and positions.
 */
internal fun <T> foldAxQsPlacements(
    placements: List<AxQsPlacement<T>>,
    columns: Int,
    foldedIds: Set<String>,
): List<AxQsPlacement<T>> {
    val folded =
        placements.filter {
            it.item.id in foldedIds && it.item.span.columns >= columns && it.item.span.rows > 1
        }
    if (folded.isEmpty()) return placements
    return placements.map { placement ->
        val freed =
            folded
                .filter { it.row + it.item.span.rows <= placement.row }
                .sumOf { it.item.span.rows - 1 }
        val item = placement.item
        placement.copy(
            item =
                if (placement in folded) {
                    item.copy(span = AxQsSpan(item.span.columns, 1))
                } else {
                    item
                },
            row = placement.row - freed,
        )
    }
}

private fun <T> packItems(
    items: List<AxQsGridItem<T>>,
    columns: Int,
    maxRows: Int?,
): List<AxQsPlacement<T>> {
    val occupied = mutableListOf<BooleanArray>()
    val placements = mutableMapOf<String, AxQsPlacement<T>>()

    fun place(item: AxQsGridItem<T>, column: Int, row: Int): AxQsPlacement<T>? {
        val width = item.span.columns.coerceAtMost(columns)
        val height = item.span.rows
        if (column < 0 || column + width > columns || row < 0) return null
        if (maxRows != null && row + height > maxRows) return null
        val fits =
            (row until row + height).all { candidateRow ->
                (column until column + width).all { candidateColumn ->
                    occupied.getOrNull(candidateRow)?.get(candidateColumn) != true
                }
            }
        if (!fits) return null
        while (occupied.size < row + height) {
            occupied.add(BooleanArray(columns))
        }
        for (occupiedRow in row until row + height) {
            for (occupiedColumn in column until column + width) {
                occupied[occupiedRow][occupiedColumn] = true
            }
        }
        return AxQsPlacement(
            item = item.copy(span = AxQsSpan(width, height)),
            column = column,
            row = row,
        )
    }

    items.forEach { item ->
        item.position?.let { position ->
            place(item, position.column, position.row)?.let { placements[item.id] = it }
        }
    }
    items.forEach { item ->
        if (item.id in placements) return@forEach
        val width = item.span.columns.coerceAtMost(columns)
        var row = 0
        while (maxRows == null || row + item.span.rows <= maxRows) {
            val placement =
                (0..columns - width).firstNotNullOfOrNull { column -> place(item, column, row) }
            if (placement != null) {
                placements[item.id] = placement
                break
            }
            row++
        }
    }
    return items.mapNotNull { placements[it.id] }
}

/**
 * The [items] of the control grid, in reading order and with their places, after the one named [id]
 * changed places with the one [delta] away, null if there is none that way. Two of one size swap
 * their places. Otherwise the two and what follows them are placed again in the new order.
 */
internal fun <T> swapAxQsGridItems(
    items: List<AxQsGridItem<T>>,
    id: String,
    delta: Int,
    columns: Int,
): List<AxQsGridItem<T>>? {
    val placed =
        packItems(items, columns, null)
            .sortedWith(compareBy<AxQsPlacement<T>>({ it.row }, { it.column }))
            .map { it.item.copy(position = AxQsGridPosition(it.column, it.row)) }
    val from = placed.indexOfFirst { it.id == id }
    if (from < 0) return null
    val to = (from + delta).coerceIn(0, placed.lastIndex)
    if (from == to) return null
    val moved = placed.toMutableList()
    moved[from] = placed[to]
    moved[to] = placed[from]
    if (placed[from].span == placed[to].span) {
        moved[from] = placed[to].copy(position = placed[from].position)
        moved[to] = placed[from].copy(position = placed[to].position)
        return moved
    }
    // Each one at the first free place after the one before it, so that the order changes.
    val first = minOf(from, to)
    val result = moved.take(first).toMutableList()
    var cell = 0
    result.lastOrNull()?.position?.let { cell = it.row * columns + it.column + 1 }
    moved.drop(first).forEach { item ->
        fun isFree(column: Int, row: Int) =
            column + item.span.columns <= columns &&
                result.none {
                    val other = checkNotNull(it.position)
                    other.column < column + item.span.columns &&
                        column < other.column + it.span.columns &&
                        other.row < row + item.span.rows &&
                        row < other.row + it.span.rows
                }
        while (!isFree(cell % columns, cell / columns)) cell++
        result.add(item.copy(position = AxQsGridPosition(cell % columns, cell / columns)))
        cell++
    }
    return result
}

/**
 * The [items] that fit in [maxRows] rows. One that moved up to fit has its new place, or a grid
 * without the limit would put it back below the last row.
 */
fun <T> fitAxQsGridItems(
    items: List<AxQsGridItem<T>>,
    columns: Int,
    maxRows: Int?,
): List<AxQsGridItem<T>> =
    packItems(items, columns, maxRows).map {
        // With fewer rows, a saved position can be below the last one.
        if (maxRows == null) it.item
        else it.item.copy(position = AxQsGridPosition(it.column, it.row))
    }

fun <T> canFitAxQsGridItems(
    items: List<AxQsGridItem<T>>,
    columns: Int,
    maxRows: Int?,
): Boolean = packItems(items, columns, maxRows).size == items.size

fun <T> axQsGridRowCount(
    items: List<AxQsGridItem<T>>,
    columns: Int,
    maxRows: Int?,
): Int = packItems(items, columns, maxRows).maxOfOrNull { it.row + it.item.span.rows } ?: 0

/**
 * The items in the order they are seen in with [columns] columns. The positions are dropped, as they
 * are for that number of columns only.
 */
fun <T> axQsItemsInDisplayOrder(
    items: List<AxQsGridItem<T>>,
    columns: Int,
): List<AxQsGridItem<T>> =
    packItems(items, columns, maxRows = null)
        .sortedWith(compareBy({ it.row }, { it.column }))
        .map { it.item.copy(position = null) }

/**
 * The tiles that are not controls below the [lead], in pages of [rows] rows, or all at once without
 * it. The lead is a part of the first page, and the other pages are as high as that one.
 *
 * @param width the width of the tiles
 * @param pageWidth the width of a page. The grid itself is as wide as its space, which the pages
 *   move through.
 */
@Composable
fun <T> AxQsTileGrid(
    items: List<AxQsGridItem<T>>,
    columns: Int,
    rows: Int?,
    spacing: Dp,
    showLabels: Boolean,
    circleCells: Boolean,
    modifier: Modifier = Modifier,
    fit: QsGridFit? = null,
    storedRows: Int? = null,
    onRowsFit: suspend (rows: Int, isLandscape: Boolean) -> Unit = { _, _ -> },
    width: Dp,
    pageWidth: Dp = width,
    listening: Boolean = true,
    lead: (@Composable () -> Unit)? = null,
    content: @Composable (AxQsGridItem<T>) -> Unit,
    label: @Composable (AxQsGridItem<T>) -> Unit = {},
) {
    val look = LocalModularQsLook.current
    var dotsHeightPx by remember { mutableIntStateOf(0) }
    var leadHeightPx by remember { mutableIntStateOf(0) }
    BoxWithConstraints(
        modifier.fillMaxWidth().onSizeChanged { fit?.gridHeightPx = it.height },
        contentAlignment = Alignment.TopCenter,
    ) {
        val tileHeight =
            if (circleCells) axQsGridCellWidth(width, columns, spacing) / look.cellAspect
            else AxTileDefaults.TileHeight * LocalTileScale.current
        val rowSpacing = look.labelRowGap?.takeIf { showLabels } ?: spacing
        val labelHeight = look.localTileLabelHeight()
        val rowHeight = tileHeight + if (showLabels) labelHeight else 0.dp
        val density = LocalDensity.current
        // What the lead takes of the first page, null until it is measured.
        val leadPx =
            when {
                lead == null -> 0
                leadHeightPx > 0 -> leadHeightPx + with(density) { spacing.roundToPx() }
                else -> null
            }
        // Below a lead there can be no space for a row. The next pages have all tiles then.
        val minimumRows = if (lead == null) 1 else 0
        val isMeasured = leadPx != null && (fit?.availableHeightPx ?: 0) > 0
        val fittedRows =
            with(density) {
                val available =
                    if (leadPx == null) 0
                    else ((fit?.availableHeightPx ?: 0) - leadPx).coerceAtLeast(0)
                val height = rowHeight.roundToPx()
                val gap = rowSpacing.roundToPx()
                fun rowsIn(space: Int): Int {
                    val unpaged = fitGridRows(space, height, gap)
                    return if (unpaged > 0 && items.size > columns * unpaged) {
                        // The dots are only measured once there is a second page.
                        val dots =
                            if (dotsHeightPx > 0) dotsHeightPx
                            else DotsTopPadding.roundToPx() + DotSize.roundToPx()
                        fitGridRows(space - dots, height, gap).coerceAtLeast(minimumRows)
                    } else if (isMeasured) {
                        unpaged.coerceAtLeast(minimumRows)
                    } else {
                        unpaged
                    }
                }
                val fitted = rowsIn(available)
                if (fitted == 0 && isMeasured) {
                    rowsIn(available + (fit?.optionalHeightPx ?: 0)).coerceAtMost(1)
                } else {
                    fitted
                }
            }
        val isLandscape =
            LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
        LaunchedEffect(fittedRows, isLandscape) {
            if (fittedRows > 0) onRowsFit(fittedRows, isLandscape)
        }
        // A stored count below the rows that fit sets the rows. Otherwise a panel with pages fills
        // its height, and one that shows all tiles at once keeps doing so.
        val pageRows =
            when {
                !isMeasured -> storedRows ?: rows
                storedRows != null && storedRows < fittedRows -> storedRows
                rows != null -> fittedRows
                else -> null
            }
        val pageHeightPx =
            with(density) {
                pageRows?.let {
                    (leadPx ?: 0) + it * rowHeight.roundToPx() + (it - 1) * rowSpacing.roundToPx()
                }
            }
        val laterRows =
            with(density) {
                pageHeightPx?.let {
                    fitGridRows(it, rowHeight.roundToPx(), rowSpacing.roundToPx()).coerceAtLeast(1)
                }
            }
        val pages =
            remember(items, columns, pageRows, laterRows) {
                if (pageRows == null || laterRows == null) {
                    listOf(items)
                } else {
                    val first = columns * pageRows
                    listOf(items.take(first)) + items.drop(first).chunked(columns * laterRows)
                }
            }
        val tiles: @Composable (List<AxQsGridItem<T>>) -> Unit = { pageItems ->
            AxQsGrid(
                items = pageItems,
                columns = columns,
                rowHeight = rowHeight,
                spacing = spacing,
                rowSpacing = rowSpacing,
                modifier = Modifier.width(width),
            ) { item ->
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.fillMaxWidth().height(tileHeight),
                        contentAlignment = Alignment.Center,
                    ) {
                        content(item)
                    }
                    if (showLabels) {
                        Box(
                            modifier = Modifier.fillMaxWidth().height(labelHeight),
                            contentAlignment = Alignment.Center,
                        ) {
                            label(item)
                        }
                    }
                }
            }
        }
        val page: @Composable (Int) -> Unit = { index ->
            Column(
                verticalArrangement = Arrangement.spacedBy(spacing),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.width(pageWidth),
            ) {
                if (index == 0 && lead != null) {
                    Box(Modifier.onSizeChanged { leadHeightPx = it.height }) { lead() }
                }
                pages.getOrNull(index)?.let { tiles(it) }
            }
        }
        // A style with pages keeps its pager for a single one, so that the lead stays composed.
        if (rows == null && storedRows == null) {
            page(0)
        } else {
            val pagerState = rememberPagerState { pages.size }
            LaunchedEffect(listening) { if (!listening) pagerState.scrollToPage(0) }
            // Glass is cut to the bounds of its layouts at the top and bottom only.
            val pagerBounds = remember { arrayOfNulls<Rect>(1) }
            val glassClip: () -> Rect? =
                remember(pagerState) {
                    { pagerBounds[0].takeIf { pagerState.currentPageOffsetFraction != 0f } }
                }
            val sidePadding = ((maxWidth - pageWidth) / 2).coerceAtLeast(0.dp)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CompositionLocalProvider(LocalGlassClipWindow provides glassClip) {
                    HorizontalPager(
                        state = pagerState,
                        contentPadding = PaddingValues(horizontal = sidePadding),
                        pageSpacing = maxOf(spacing, sidePadding * 2),
                        beyondViewportPageCount = 1,
                        userScrollEnabled = pages.size > 1,
                        verticalAlignment = Alignment.Top,
                        modifier =
                            Modifier.heightIn(min = with(density) { (pageHeightPx ?: 0).toDp() })
                                .onPlaced { pagerBounds[0] = it.boundsInWindow() },
                    ) { index ->
                        CompositionLocalProvider(
                            LocalQsPageShown provides { pagerState.settledPage == index }
                        ) {
                            page(index)
                        }
                    }
                }
                if (pages.size > 1) PagerDots(
                    pagerState = pagerState,
                    activeColor = ModularQsColors.onPanel(),
                    nonActiveColor = ModularQsColors.onPanel().copy(alpha = 0.3f),
                    showArrows = false,
                    roundDots = look.roundPageDots,
                    dotSize = DotSize,
                    modifier =
                        Modifier.onSizeChanged { dotsHeightPx = it.height }
                            .padding(top = DotsTopPadding),
                )
            }
        }
    }
}

fun useAxQsCircleCells(
    gridWidth: Dp,
    tileColumns: Int,
    spacing: Dp,
    allowCircles: Boolean,
): Boolean =
    allowCircles &&
        axQsGridCellWidth(gridWidth, tileColumns, spacing) <= AX_TILE_MAX_SIZE

fun axQsTileIconSize(tileSize: Dp): Dp =
    AxTileDefaults.IconSize * (tileSize / AxTileDefaults.TileHeight).coerceAtLeast(1f)

val AX_TILE_MAX_SIZE = 100.dp

private val DotsTopPadding = 12.dp
private val DotSize = 6.dp
