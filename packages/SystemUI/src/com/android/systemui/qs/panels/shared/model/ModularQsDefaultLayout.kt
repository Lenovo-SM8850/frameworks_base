// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.shared.model

/** The two names of the network tile, of which the panel shows one. */
private val NetworkSpecs = listOf("wifi", "internet")
private const val BLUETOOTH_SPEC = "bt"

/** The columns from which One UI has its sliders beside the media card and not over it. */
private const val ONE_UI_WIDE_COLUMNS = 8

/** The columns of a grid of this style before the user picks a number. */
fun ModularQsStyle.defaultColumns(isLargeScreen: Boolean, isLandscape: Boolean): Int =
    when {
        this != ModularQsStyle.ONE_UI || !isLargeScreen -> 4
        isLandscape -> ONE_UI_WIDE_COLUMNS
        else -> 6
    }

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
    when {
        style == ModularQsStyle.ONE_UI && columns >= 4 -> grid.oneUi(controls, spare)
        style == ModularQsStyle.HARMONY && columns >= 6 -> grid.harmony(controls, spare)
        style == ModularQsStyle.MY_UI && columns > 4 -> grid.myUi(spare)
        else -> controls.forEach { grid.add(it, style.defaultSpan(it, columns)) }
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
 * card. On a wide grid the sliders are beside the media card and the area takes one row.
 */
private fun DefaultGrid.oneUi(controls: List<String>, spare: Iterator<String>) {
    val wide = columns >= ONE_UI_WIDE_COLUMNS
    val pill = AxQsSpan.TileWideDefault
    var column = 0
    controls
        .filter { it in NetworkSpecs || it == BLUETOOTH_SPEC }
        .forEach {
            put(it, pill, column, 0)
            column += pill.columns
        }
    // A wide grid has pills all the way across.
    if (wide) {
        while (column + pill.columns <= columns && spare.hasNext()) {
            put(spare.next(), pill, column, 0)
            column += pill.columns
        }
    }
    fill(spare, rows = 1)
    add(AxQsControl.TILES.id, AxQsSpan(columns, if (wide) 1 else 2))

    val top = rows
    val bar = if (wide) columns / 2 else columns
    val slider = AxQsSpan(bar - 1, 1)
    put(AxQsControl.BRIGHTNESS_HORIZONTAL.id, slider, 0, top)
    put(AxQsControl.DARK_MODE.id, AxQsSpan.TileDefault, bar - 1, top)
    put(AxQsControl.VOLUME_HORIZONTAL.id, slider, 0, top + 1)
    put(AxQsControl.SOUND_MODE.id, AxQsSpan.TileDefault, bar - 1, top + 1)
    if (wide) {
        put(AxQsControl.MEDIA.id, AxQsSpan(columns - bar, 2), bar, top)
    } else {
        put(AxQsControl.MEDIA.id, AxQsSpan(columns, 2), 0, top + 2)
    }
}

/**
 * Harmony: the media card beside the connection tiles, which keep two columns each, the two
 * sliders, the other wide tiles beside them where there is room, and the area.
 */
private fun DefaultGrid.harmony(controls: List<String>, spare: Iterator<String>) {
    val pill = AxQsSpan.TileWideDefault
    put(AxQsControl.MEDIA.id, AxQsSpan.MediaDefault, 0, 0)
    controls
        .filter { it in NetworkSpecs || it == BLUETOOTH_SPEC }
        .forEachIndexed { row, id -> put(id, pill, 2, row) }
    put(AxQsControl.BRIGHTNESS.id, AxQsControl.BRIGHTNESS.defaultSpan, 4, 0)
    put(AxQsControl.VOLUME.id, AxQsControl.VOLUME.defaultSpan, 5, 0)
    controls
        .filter { it == "dnd" || it == "flashlight" }
        .forEachIndexed { row, id ->
            if (columns >= 8) put(id, pill, 6, row) else add(id, pill)
        }
    fill(spare, rows)
    add(AxQsControl.TILES.id, AxQsSpan(columns, 2))
}

/**
 * MyUI: the connectivity card, tiles beside it, the two sliders at the end and the media card under
 * them.
 */
private fun DefaultGrid.myUi(spare: Iterator<String>) {
    put(AxQsControl.CONNECTIVITY.id, AxQsControl.CONNECTIVITY.defaultSpan, 0, 0)
    put(AxQsControl.VOLUME.id, AxQsControl.VOLUME.defaultSpan, columns - 2, 0)
    put(AxQsControl.BRIGHTNESS.id, AxQsControl.BRIGHTNESS.defaultSpan, columns - 1, 0)
    fill(spare, rows = 2)
    val media = if (columns >= 8) columns / 2 else columns
    put(AxQsControl.MEDIA.id, AxQsSpan(media, 1), 0, 2)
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
