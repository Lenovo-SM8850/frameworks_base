// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.shared.model

/** The two names of the network tile, of which the panel shows one. */
private val NetworkSpecs = listOf("wifi", "internet")
private const val BLUETOOTH_SPEC = "bt"

/** The columns of a grid before the user picks a number. */
const val MODULAR_QS_DEFAULT_COLUMNS = 4

/** The ones of [ids] that are in [available], with only the first of the network tiles. */
fun modularQsAvailable(ids: List<String>, available: Set<String>): List<String> {
    val network = NetworkSpecs.firstOrNull { it in ids && it in available }
    return ids.filter { it in available && (it !in NetworkSpecs || it == network) }
}

/**
 * The saved controls to show, null for the default ones: none were saved, or nothing of what was is
 * there any more. A list that was saved empty stays empty.
 */
fun ModularQsArrangement.savedControls(tiles: List<String>): List<String>? {
    val available = tiles.toSet() + AxQsControl.entries.map(AxQsControl::id)
    return controls?.takeIf { it.isEmpty() || it.any(available::contains) }
}

/**
 * The controls of [style] on a grid of [columns] while the user has no layout of their own. [tiles]
 * are the tiles there are. The ones that are not controls of the style fill what is left of the
 * first row.
 */
fun modularQsDefaultLayout(
    style: ModularQsStyle,
    columns: Int,
    tiles: List<String>,
): ModularQsArrangement {
    val controls =
        modularQsAvailable(style.controls, tiles.toSet() + AxQsControl.entries.map { it.id })
    val onCard =
        if (AxQsControl.CONNECTIVITY.id in controls) CONNECTIVITY_TILE_SPECS else emptyList()
    val spare =
        tiles.filterNot { it in controls || it in NetworkSpecs || it in onCard }.iterator()
    val grid = DefaultGrid(columns)
    if (style == ModularQsStyle.ONE_UI && columns >= MODULAR_QS_DEFAULT_COLUMNS) {
        grid.oneUi(controls, spare)
    } else {
        controls.forEach { grid.add(it, style.defaultSpan(it, columns)) }
    }
    grid.fill(spare, rows = 1)
    return grid.arrangement()
}

private fun ModularQsStyle.defaultSpan(id: String, columns: Int): AxQsSpan {
    val control = AxQsControl.entries.firstOrNull { it.id == id }
    val span = spans[id] ?: control?.defaultSpan ?: AxQsSpan.TileDefault
    val fitted = control?.coerceSpan(span, columns) ?: span.coerceForControlTile(columns)
    return fitted.copy(columns = fitted.columns.coerceAtMost(columns))
}

/**
 * One UI: the connection tiles, the area, the two sliders with a button at their end and the media
 * card.
 */
private fun DefaultGrid.oneUi(controls: List<String>, spare: Iterator<String>) {
    val pill = AxQsSpan.TileWideDefault
    var column = 0
    controls
        .filter { it in NetworkSpecs || it == BLUETOOTH_SPEC }
        .forEach {
            put(it, pill, column, 0)
            column += pill.columns
        }
    fill(spare, rows = 1)
    add(AxQsControl.TILES.id, AxQsSpan(columns, 2))

    val top = rows
    val slider = AxQsSpan(columns - 1, 1)
    put(AxQsControl.BRIGHTNESS_HORIZONTAL.id, slider, 0, top)
    put(AxQsControl.DARK_MODE.id, AxQsSpan.TileDefault, columns - 1, top)
    put(AxQsControl.VOLUME_HORIZONTAL.id, slider, 0, top + 1)
    put(AxQsControl.SOUND_MODE.id, AxQsSpan.TileDefault, columns - 1, top + 1)
    put(AxQsControl.MEDIA.id, AxQsSpan(columns, 2), 0, top + 2)
}

/** A grid of [columns] that a default layout is put on. */
private class DefaultGrid(val columns: Int) {
    private val spans = mutableMapOf<String, AxQsSpan>()
    private val positions = mutableMapOf<String, AxQsGridPosition>()
    private val taken = mutableSetOf<AxQsGridPosition>()

    /** The rows that something is in. */
    val rows: Int
        get() = taken.maxOfOrNull { it.row + 1 } ?: 0

    fun put(id: String, span: AxQsSpan, column: Int, row: Int) {
        spans[id] = span
        positions[id] = AxQsGridPosition(column, row)
        taken += cells(span, column, row)
    }

    /** Puts [id], which is no wider than the grid, at the first free place in reading order. */
    fun add(id: String, span: AxQsSpan) {
        var row = 0
        while (true) {
            for (column in 0..columns - span.columns) {
                if (isFree(span, column, row)) return put(id, span, column, row)
            }
            row++
        }
    }

    /** Gives the free cells of the first [rows] rows to [tiles], one each. */
    fun fill(tiles: Iterator<String>, rows: Int) {
        for (row in 0 until rows) {
            for (column in 0 until columns) {
                if (!tiles.hasNext()) return
                if (isFree(AxQsSpan.TileDefault, column, row)) {
                    put(tiles.next(), AxQsSpan.TileDefault, column, row)
                }
            }
        }
    }

    fun arrangement(): ModularQsArrangement =
        ModularQsArrangement(
            controls =
                positions.entries
                    .sortedWith(compareBy({ it.value.row }, { it.value.column }))
                    .map { it.key },
            spans = spans.toMap(),
            positions = positions.toMap(),
        )

    private fun isFree(span: AxQsSpan, column: Int, row: Int): Boolean =
        cells(span, column, row).none { it in taken }

    private fun cells(span: AxQsSpan, column: Int, row: Int): List<AxQsGridPosition> =
        List(span.columns * span.rows) {
            AxQsGridPosition(column + it % span.columns, row + it / span.columns)
        }
}
