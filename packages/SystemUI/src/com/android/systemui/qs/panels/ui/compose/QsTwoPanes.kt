/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.ParentDataModifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import com.android.systemui.grid.ui.compose.VerticalSpannedGrid
import com.android.systemui.res.R

/** What is visible of a panel without scrolling. */
@Stable
class QsViewport {
    /** The height that the rows can have without scrolling, in pixels, 0 until it is known. */
    internal var height by mutableIntStateOf(0)
}

/** Set in a panel that fits its rows to the height that is visible. */
val LocalQsViewport = staticCompositionLocalOf<QsViewport?> { null }

/** Set in the panel that takes the whole width of a phone in landscape, null in any other. */
val LocalQsPanes = staticCompositionLocalOf<QsViewport?> { null }

/**
 * The side of the panel that has its buttons below each other, in one half of a phone in landscape.
 * Null where they are in a row above the tiles, and in two panes, which place them on their own.
 */
val LocalQsSideToolbar = staticCompositionLocalOf<Alignment.Horizontal?> { null }

/**
 * The width of the half of a phone in landscape that the panel is in, set in the editor of that
 * panel, which has the other half too. Null in any other editor.
 */
val LocalQsEditHalfWidth = staticCompositionLocalOf<Dp?> { null }

/** Set right inside of [QsTwoPanes] for a grid of tiles: the gap above its first row. */
val LocalQsPaneRowGap = staticCompositionLocalOf<Dp?> { null }

/** The width that the panel has in portrait, or would have on one side of the screen. */
val QsPortraitPanelWidth: Dp
    @Composable
    @ReadOnlyComposable
    get() =
        minOf(
            LocalConfiguration.current.smallestScreenWidthDp.dp,
            dimensionResource(R.dimen.overlay_panel_width),
        )

/**
 * Goes around what scrolls in the panel, for what is in it to know how much is visible.
 *
 * @param padding the height that is taken by something else in what scrolls
 */
@Composable
fun Modifier.qsViewport(padding: Dp): Modifier {
    val viewport = LocalQsViewport.current ?: return this
    return layout { measurable, constraints ->
        // Not the height while the panel opens, which would move rows from one pane to the other.
        if (isLookingAhead) {
            viewport.height = (constraints.maxHeight - padding.roundToPx()).coerceAtLeast(0)
        }
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
}

/**
 * Shows the rows of the panel in two panes next to each other, as if the column that they are in
 * portrait was cut in two. The first pane is filled as far as it is visible and the second one goes
 * on from there. What is too high for both is halved, so that scrolling shows the end of both.
 *
 * @param paneWidth the width of a pane, which can be less when there is no room for it twice
 * @param content the rows from top to bottom, each one a [QsPaneRow]
 */
@Composable
fun QsTwoPanes(paneWidth: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val panes = LocalQsPanes.current
    Layout(
        content = content,
        modifier = modifier.semantics { isTraversalGroup = true },
    ) { measurables, constraints ->
        val spacing = QsPaneSpacing.roundToPx()
        val width =
            paneWidth
                .roundToPx()
                .coerceAtMost((constraints.maxWidth - spacing) / 2)
                .coerceAtLeast(0)
        val rows = measurables.map { it.parentData as? QsPaneRowData }
        val placeables =
            measurables.mapIndexed { index, measurable ->
                val minWidth = if (rows[index] == null) 0 else width
                measurable.measure(Constraints(minWidth = minWidth, maxWidth = width))
            }
        val heights = placeables.map { it.height }
        val gaps = rows.map { it?.gap?.roundToPx() ?: 0 }
        val cutHeights = heights.mapIndexed { index, height -> rows[index]?.cutHeight ?: height }
        val cut = qsPaneCut(cutHeights, gaps, panes?.height ?: 0)
        rows.forEachIndexed { index, row -> row?.isInEndPane?.value = index >= cut }

        val used = width * 2 + spacing
        val fullWidth = constraints.constrainWidth(used)
        val start = (fullWidth - used) / 2
        val height =
            maxOf(
                qsPaneHeight(heights, gaps, 0 until cut),
                qsPaneHeight(heights, gaps, cut until heights.size),
            )
        layout(fullWidth, height) {
            placeables.forEachIndexed { index, placeable ->
                val isInEndPane = index >= cut
                val above = (if (isInEndPane) cut else 0)..index
                placeable.placeRelative(
                    x = if (isInEndPane) start + width + spacing else start,
                    y = qsPaneHeight(heights, gaps, above) - heights[index],
                )
            }
        }
    }
}

/**
 * Content that stays in one piece in [QsTwoPanes].
 *
 * @param gap the space above it, unless it is the first one in its pane
 * @param cutHeight the height in pixels to cut the panes by, for content that changes its own while
 *   it is shown and should not move rows from one pane to the other
 */
@Composable
fun QsPaneRow(
    gap: Dp,
    modifier: Modifier = Modifier,
    cutHeight: Int? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val isInEndPane = remember { mutableStateOf(false) }
    Column(
        modifier.then(QsPaneRowData(gap, cutHeight, isInEndPane)).semantics {
            // One pane is read after the other, instead of the rows across both.
            isTraversalGroup = true
            traversalIndex = if (isInEndPane.value) 1f else 0f
        }
    ) {
        CompositionLocalProvider(LocalQsPaneRowGap provides null) { content() }
    }
}

/**
 * Shows [toolbar] at the edge of a panel over the whole width and [content] in the middle of what
 * is left, so that the buttons take no more room than they need. The editor of a panel in one half
 * has them at the same edge as that panel.
 *
 * @param inset the space between the buttons and [content] instead, to have it where a panel does
 */
@Composable
fun QsEdgeToolbarRow(
    toolbar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    inset: Dp? = null,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(QsSideToolbarGap),
    ) {
        val isAtEnd = isEditedHalfAtEnd
        if (!isAtEnd) toolbar()
        val alignment =
            when {
                inset == null -> Alignment.CenterHorizontally
                isAtEnd -> Alignment.End
                else -> Alignment.Start
            }
        Row(
            modifier =
                Modifier.weight(1f)
                    .padding(
                        start = inset.takeIf { !isAtEnd } ?: 0.dp,
                        end = inset.takeIf { isAtEnd } ?: 0.dp,
                    ),
            horizontalArrangement = Arrangement.spacedBy(QsPaneSpacing, alignment),
            content = content,
        )
        if (isAtEnd) toolbar()
    }
}

/**
 * Shows [toolbar] beside [content] where there is a side for it. It takes
 * [QsSideToolbarSpace], which the panel is wider by, so that [content] keeps its width.
 *
 * @param padding the space at the sides of [content], which the buttons don't need at the edge
 */
@Composable
fun QsWithSideToolbar(
    toolbar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    padding: Dp = 0.dp,
    content: @Composable () -> Unit,
) {
    val side = LocalQsSideToolbar.current
    if (side == null) {
        content()
        return
    }
    val buttons: @Composable (Modifier) -> Unit = {
        Box(it.width(QsSideToolbarWidth), contentAlignment = Alignment.TopCenter) { toolbar() }
    }
    Row(modifier.fillMaxWidth()) {
        if (side == Alignment.Start) buttons(Modifier.padding(end = QsSideToolbarGap + padding))
        Box(Modifier.weight(1f)) { content() }
        if (side == Alignment.End) buttons(Modifier.padding(start = QsSideToolbarGap + padding))
    }
}

/** Whether the editor has both halves of a phone in landscape, for its parts to be side by side. */
val isQsEditorInHalves: Boolean
    @Composable
    @ReadOnlyComposable
    get() = LocalQsEditHalfWidth.current != null || LocalQsPanes.current != null

/**
 * Shows what is edited in the half that the panel is in, where it stays in place, and [other] in
 * the one that is free. An editor of the panel over the whole width has both of them as wide.
 *
 * @param bar the buttons of the editor, which are at the edge of the screen and not between the
 *   halves. [content] is as wide as the one of the panel then.
 * @param padding the space at the sides that the panel has around its content
 */
@Composable
fun QsEditHalves(
    other: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    bar: (@Composable () -> Unit)? = null,
    padding: Dp = 0.dp,
    content: @Composable () -> Unit,
) {
    val halfWidth = LocalQsEditHalfWidth.current
    val isAtEnd = isEditedHalfAtEnd
    // The buttons need no space at the edge.
    val startPadding = if (bar != null && !isAtEnd) 0.dp else padding
    val endPadding = if (bar != null && isAtEnd) 0.dp else padding
    Row(
        modifier.fillMaxSize().padding(start = startPadding, end = endPadding),
        horizontalArrangement = Arrangement.spacedBy(QsPaneSpacing),
    ) {
        val free = Modifier.weight(1f)
        val edited =
            if (halfWidth != null) {
                val barSpace = if (bar != null) QsSideToolbarSpace else 0.dp
                Modifier.width(halfWidth - padding * 2 - barSpace)
            } else {
                free
            }
        if (isAtEnd) Box(free) { other() } else bar?.invoke()
        Box(edited) { content() }
        if (isAtEnd) bar?.invoke() else Box(free) { other() }
    }
}

/** Whether [QsEditHalves] has what is edited at the end, where the panel is that it edits. */
internal val isEditedHalfAtEnd: Boolean
    @Composable
    @ReadOnlyComposable
    get() =
        LocalQsEditHalfWidth.current != null && LocalQsSideToolbar.current == Alignment.End

/** A [VerticalSpannedGrid] that is cut between its rows when it is in [QsTwoPanes]. */
@Composable
internal fun QsTileRows(
    columns: Int,
    columnSpacing: Dp,
    rowSpacing: Dp,
    spans: List<Int>,
    keys: (spanIndex: Int) -> Any,
    modifier: Modifier = Modifier,
    composables:
        @Composable
        BoxScope.(spanIndex: Int, column: Int, isFirstInRow: Boolean, isLastInRow: Boolean) -> Unit,
) {
    val gap = LocalQsPaneRowGap.current
    if (gap == null) {
        VerticalSpannedGrid(
            columns = columns,
            columnSpacing = columnSpacing,
            rowSpacing = rowSpacing,
            spans = spans,
            modifier = modifier,
            keys = keys,
            composables = composables,
        )
        return
    }
    val rows = remember(columns, spans) { qsTileRows(spans, columns) }
    rows.forEachIndexed { row, tiles ->
        key(keys(tiles.first)) {
            QsPaneRow(gap = if (row == 0) gap else rowSpacing) {
                VerticalSpannedGrid(
                    columns = columns,
                    columnSpacing = columnSpacing,
                    rowSpacing = rowSpacing,
                    spans = spans.slice(tiles),
                    modifier = modifier,
                    keys = { keys(tiles.first + it) },
                ) { spanIndex, column, isFirstInRow, isLastInRow ->
                    composables(tiles.first + spanIndex, column, isFirstInRow, isLastInRow)
                }
            }
        }
    }
}

/** The indices of the tiles in each row, which a tile that doesn't fit in one starts anew. */
private fun qsTileRows(spans: List<Int>, columns: Int): List<IntRange> {
    val rows = mutableListOf<IntRange>()
    var first = 0
    var taken = 0
    spans.forEachIndexed { index, span ->
        if (taken + span > columns) {
            rows += first until index
            first = index
            taken = 0
        }
        taken += span
    }
    if (first < spans.size) rows += first until spans.size
    return rows
}

private data class QsPaneRowData(
    val gap: Dp,
    val cutHeight: Int?,
    val isInEndPane: MutableState<Boolean>,
) : ParentDataModifier {
    override fun Density.modifyParentData(parentData: Any?): Any = this@QsPaneRowData
}

/** The height of [rows] in a pane. What is empty has no gap either. */
internal fun qsPaneHeight(heights: List<Int>, gaps: List<Int>, rows: IntRange): Int {
    var height = 0
    rows.forEach { row ->
        if (heights[row] > 0) height += heights[row] + if (height > 0) gaps[row] else 0
    }
    return height
}

/** The first row of the second pane when [available] is the height that is visible. */
internal fun qsPaneCut(heights: List<Int>, gaps: List<Int>, available: Int): Int {
    val cuts = heights.size downTo 1
    if (cuts.isEmpty()) return 0
    val filled = cuts.firstOrNull { qsPaneHeight(heights, gaps, 0 until it) <= available } ?: 1
    if (qsPaneHeight(heights, gaps, filled until heights.size) <= available) return filled
    return cuts.minBy {
        maxOf(
            qsPaneHeight(heights, gaps, 0 until it),
            qsPaneHeight(heights, gaps, it until heights.size),
        )
    }
}

/**
 * The rows of each page that is at most [available] high, as many as fit on one before the next. A
 * row that is higher has a page of its own.
 */
internal fun qsPages(heights: List<Int>, gaps: List<Int>, available: Int): List<IntRange> {
    val pages = mutableListOf<IntRange>()
    var first = 0
    for (row in heights.indices) {
        if (
            heights[row] > 0 &&
                qsPaneHeight(heights, gaps, first until row) > 0 &&
                qsPaneHeight(heights, gaps, first..row) > available
        ) {
            pages += first until row
            first = row
        }
    }
    if (first < heights.size) pages += first until heights.size
    return pages
}

/** Whether no pane is higher than [available] when rows of [heights] are cut in two panes. */
internal fun qsPanesFit(heights: List<Int>, gaps: List<Int>, available: Int): Boolean {
    val cut = qsPaneCut(heights, gaps, available)
    return qsPaneHeight(heights, gaps, 0 until cut) <= available &&
        qsPaneHeight(heights, gaps, cut until heights.size) <= available
}

/**
 * Whether row [index] can have [extra] more height for good: its pane then still shows all of it,
 * and nothing in the other pane has to be scrolled to that would not without it.
 */
internal fun qsPanesFitExtra(
    heights: List<Int>,
    gaps: List<Int>,
    index: Int,
    extra: Int,
    available: Int,
): Boolean {
    val extended =
        heights.mapIndexed { row, height -> if (row == index) height + extra else height }
    if (qsPanesFit(extended, gaps, available)) return true
    if (qsPanesFit(heights, gaps, available)) return false
    val cut = qsPaneCut(extended, gaps, available)
    val pane = if (index < cut) 0 until cut else cut until heights.size
    return qsPaneHeight(extended, gaps, pane) <= available
}

/**
 * The smallest groups of rows of a grid that no item reaches out of, from the rows of each item in
 * [items]. Rows without an item belong to the group below them.
 */
internal fun qsRowGroups(items: List<IntRange>): List<IntRange> {
    val groups = mutableListOf<IntRange>()
    var start = 0
    var end = -1
    items
        .sortedBy { it.first }
        .forEach { rows ->
            if (end >= start && rows.first > end) {
                groups += start..end
                start = end + 1
            }
            end = maxOf(end, rows.last)
        }
    if (end >= start) groups += start..end
    return groups
}

val QsPaneSpacing = 20.dp
internal val QsSideToolbarWidth = 48.dp

/** The content has space at its sides already. */
private val QsSideToolbarGap = 4.dp

/** What the buttons take beside the content, see [LocalQsSideToolbar]. */
val QsSideToolbarSpace = QsSideToolbarWidth + QsSideToolbarGap
