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

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.animateBounds
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.android.systemui.common.ui.compose.PagerDots
import com.android.systemui.qs.panels.shared.model.AxQsGridItem
import com.android.systemui.qs.panels.shared.model.AxQsGridPosition
import com.android.systemui.qs.panels.shared.model.AxQsSpan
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
    panes: AxQsGridPanes? = null,
    content: @Composable (AxQsGridItem<T>) -> Unit,
) {
    require(columns > 0)
    val itemSnapshot = items.toList()
    val packed =
        remember(itemSnapshot, columns, maxRows) { packItems(itemSnapshot, columns, maxRows) }
    val placements =
        remember(packed, columns, foldedIds) { foldAxQsPlacements(packed, columns, foldedIds) }
    val foldedRows = axQsPlacementRows(packed) - axQsPlacementRows(placements)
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
                        Box(itemModifier.fillMaxSize()) { content(placement.item) }
                    }
                }
            },
            modifier = modifier,
        ) { measurables, constraints ->
            val width = constraints.maxWidth
            val gridWidth = panes?.width?.roundToPx() ?: width
            val horizontalSpacingPx = spacing.roundToPx()
            val verticalSpacingPx = rowSpacing.roundToPx()
            val availableWidth = (gridWidth - horizontalSpacingPx * (columns - 1)).coerceAtLeast(0)
            val rowHeightPx = if (squareCells) availableWidth / columns else rowHeight.roundToPx()

            // Where it is drawn, for what is dragged over it.
            fun bounds(start: Int, top: Int, itemWidth: Int, itemHeight: Int): Rect {
                val left =
                    if (layoutDirection == LayoutDirection.Rtl) width - start - itemWidth else start
                return Rect(
                    left = left.toFloat(),
                    top = top.toFloat(),
                    right = (left + itemWidth).toFloat(),
                    bottom = (top + itemHeight).toFloat(),
                )
            }

            fun columnStart(column: Int): Int {
                return availableWidth * column / columns + horizontalSpacingPx * column
            }

            val grown = growth?.let { g -> placements.firstOrNull { it.item.id == g.id } }
            val grownEndRow = grown?.let { it.row + it.item.span.rows } ?: Int.MAX_VALUE
            val extra = if (grown != null) growth.extraPx() else 0

            fun isInEndPane(row: Int): Boolean = panes != null && row >= panes.cutRow

            fun paneStart(row: Int): Int = if (isInEndPane(row)) width - gridWidth else 0

            fun rowTop(row: Int): Int {
                val top =
                    when {
                        panes == null -> row * (rowHeightPx + verticalSpacingPx)
                        isInEndPane(row) ->
                            panes.endTop +
                                (row - panes.cutRow) * (rowHeightPx + verticalSpacingPx) +
                                panes.spacedRows.count { it <= row } * panes.extraSpace
                        else -> panes.startTop + row * (rowHeightPx + verticalSpacingPx)
                    }
                return top + axQsGridShift(row, grownEndRow, extra)
            }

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
                            if (placement === grown) extra else 0
                    val left = paneStart(placement.row) + start
                    val top = rowTop(placement.row)
                    onItemBounds(
                        placement.item.id,
                        bounds(left, top, itemWidth, itemHeight),
                    )
                    measurable.measure(Constraints.fixed(itemWidth, itemHeight))
                }
            val rows =
                maxOf(placements.maxOfOrNull { it.row + it.item.span.rows } ?: 0, minimumRows)
            onCells?.invoke(
                buildList {
                    repeat(rows) { row ->
                        repeat(columns) { column ->
                            val left = paneStart(row) + columnStart(column)
                            val top =
                                if (panes == null) row * (rowHeightPx + verticalSpacingPx)
                                else rowTop(row)
                            add(
                                AxQsGridCell(
                                    position = AxQsGridPosition(column, row),
                                    bounds =
                                        bounds(
                                            start = left,
                                            top = top,
                                            itemWidth =
                                                columnStart(column + 1) -
                                                    horizontalSpacingPx -
                                                    columnStart(column),
                                            itemHeight = rowHeightPx,
                                        ),
                                    isInEndPane = isInEndPane(row),
                                )
                            )
                        }
                    }
                }
            )
            val rowsHeight =
                if (panes == null) {
                    rowHeightPx * rows + verticalSpacingPx * (rows - 1).coerceAtLeast(0)
                } else {
                    (0 until rows).maxOfOrNull { rowTop(it) + rowHeightPx } ?: 0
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
                        x = paneStart(placement.row) + columnStart(placement.column),
                        y = rowTop(placement.row),
                    )
                }
            }
        }
    }
}

data class AxQsGridCell(
    val position: AxQsGridPosition,
    val bounds: Rect,
    val isInEndPane: Boolean = false,
)

/**
 * Cuts a grid in two panes of [width] at the start and the end of what it has for them. No item can
 * reach over the cut.
 *
 * @param cutRow the first row of the second pane
 * @param startTop where the rows of the first pane start, in pixels
 * @param endTop where the rows of the second pane start, in pixels
 * @param spacedRows rows of the second pane with [extraSpace] more pixels above them
 */
data class AxQsGridPanes(
    val width: Dp,
    val cutRow: Int,
    val startTop: Int,
    val endTop: Int,
    val spacedRows: List<Int> = emptyList(),
    val extraSpace: Int = 0,
)

/**
 * Makes the item [id] higher than its rows by [extraPx], which is read while measuring. What starts
 * below that item moves down with it, and what is beside it stays.
 */
class AxQsGridGrowth(val id: String, val extraPx: () -> Int)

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
    foldedIds: Set<String> = emptySet(),
): Int =
    axQsPlacementRows(
        foldAxQsPlacements(packItems(items, columns, maxRows), columns, foldedIds)
    )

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

/** The items by the rows that no item reaches out of, each group with its own positions. */
fun <T> axQsItemsByRows(items: List<AxQsGridItem<T>>, columns: Int): List<List<AxQsGridItem<T>>> {
    val placements = packItems(items, columns, maxRows = null)
    return qsRowGroups(placements.map { it.row until it.row + it.item.span.rows }).map { rows ->
        placements
            .filter { it.row in rows }
            .map { it.item.copy(position = AxQsGridPosition(it.column, it.row - rows.first)) }
    }
}

/** The tiles that are not controls, in pages of [rows] rows, or all at once without it. */
@Composable
fun <T> AxQsTileGrid(
    items: List<AxQsGridItem<T>>,
    columns: Int,
    rows: Int?,
    spacing: Dp,
    showLabels: Boolean,
    circleCells: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable (AxQsGridItem<T>) -> Unit,
    label: @Composable (AxQsGridItem<T>) -> Unit = {},
) {
    val look = LocalModularQsLook.current
    val pages =
        remember(items, columns, rows) {
            if (rows == null) listOf(items) else items.chunked(columns * rows)
        }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val tileHeight =
            if (circleCells) axQsGridCellWidth(maxWidth, columns, spacing) / look.cellAspect
            else AxTileDefaults.TileHeight * LocalTileScale.current
        val rowSpacing = look.tileRowGap(spacing, showLabels)
        val labelHeight = look.localTileLabelHeight()
        val page: @Composable (List<AxQsGridItem<T>>) -> Unit = { pageItems ->
            AxQsGrid(
                items = pageItems,
                columns = columns,
                rowHeight = tileHeight + if (showLabels) labelHeight else 0.dp,
                spacing = spacing,
                rowSpacing = rowSpacing,
                modifier = Modifier.fillMaxWidth(),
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
        if (pages.size <= 1) {
            page(items)
        } else {
            val pagerState = rememberPagerState { pages.size }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                HorizontalPager(
                    state = pagerState,
                    pageSpacing = spacing,
                    beyondViewportPageCount = 1,
                    verticalAlignment = Alignment.Top,
                ) { index ->
                    pages.getOrNull(index)?.let { page(it) }
                }
                PagerDots(
                    pagerState = pagerState,
                    activeColor = ModularQsColors.onPanel(),
                    nonActiveColor = ModularQsColors.onPanel().copy(alpha = 0.3f),
                    showArrows = false,
                    roundDots = look.roundPageDots,
                    modifier = Modifier.padding(top = 12.dp),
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

val AX_TILE_MAX_SIZE = 100.dp
