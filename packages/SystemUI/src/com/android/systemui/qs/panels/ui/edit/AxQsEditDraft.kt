// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.ui.edit

import com.android.systemui.qs.panels.shared.model.ModularQsConfig
import com.android.systemui.qs.panels.shared.model.ModularQsStyle

/**
 * The changes made in the editor of the modular panel, which only Done saves.
 *
 * Others can change the layout and the tiles while the editor is open, so what Done saves is worked
 * out from the state the editor started with, the draft and the state there is then.
 */
data class AxQsEditDraft(
    /** The style whose layout is edited. */
    val style: ModularQsStyle,
    val userId: Int,
    val startConfig: ModularQsConfig,
    val startTiles: List<String>,
    val config: ModularQsConfig = startConfig,
    val tiles: List<String> = startTiles,
    val isReset: Boolean = false,
    /** The tiles the editor added, which removing them takes back. */
    val added: Set<String> = emptySet(),
) {
    /** Adds a tile, also one that was removed elsewhere while editing. */
    fun addTile(spec: String, currentTiles: List<String>): AxQsEditDraft =
        when {
            spec !in currentTiles ->
                copy(
                    startTiles = startTiles - spec,
                    tiles = tiles - spec + spec,
                    added = added + spec,
                )
            spec !in tiles -> copy(tiles = tiles + spec, added = added + spec)
            else -> this
        }

    /** Takes back an added tile. Any other one only leaves the panel, and stays a tile. */
    fun removeTile(spec: String): AxQsEditDraft =
        if (spec in added) copy(tiles = tiles - spec, added = added - spec) else this

    fun reset(defaultTiles: List<String>): AxQsEditDraft =
        copy(config = ModularQsConfig(), tiles = defaultTiles, isReset = true, added = emptySet())

    /**
     * The tiles with the changes of the draft applied to [currentTiles]. A tile removed elsewhere
     * stays removed, and one added elsewhere stays.
     */
    fun mergedTiles(currentTiles: List<String>): List<String> {
        if (tiles == startTiles) return currentTiles
        val before = startTiles.toSet()
        val now = currentTiles.toSet()
        // Only Reset removes or moves tiles.
        if (!isReset) return currentTiles + tiles.filter { it !in before && it !in now }
        return tiles.filter { it !in before || it in now } +
            currentTiles.filter { it !in before && it !in tiles }
    }

    /** The tiles to set on Done, null to leave them alone, as when fewer than [minimum] remain. */
    fun tilesToSave(currentTiles: List<String>, minimum: Int): List<String>? =
        mergedTiles(currentTiles).takeIf { it != currentTiles && it.size >= minimum }

    /** The layout to save over [saved]. */
    fun configToSave(saved: ModularQsConfig): ModularQsConfig {
        if (isReset) return config
        return ModularQsConfig(
            controls = merge(startConfig.controls, config.controls, saved.controls),
            tiles = merge(startConfig.tiles, config.tiles, saved.tiles),
            spans = mergeEntries(startConfig.spans, config.spans, saved.spans),
            // The positions depend on each other, so they are taken as a whole.
            positions = merge(startConfig.positions, config.positions, saved.positions),
            sliderStyles =
                mergeEntries(startConfig.sliderStyles, config.sliderStyles, saved.sliderStyles),
            controlColumns =
                merge(startConfig.controlColumns, config.controlColumns, saved.controlColumns),
            tileColumns = merge(startConfig.tileColumns, config.tileColumns, saved.tileColumns),
            showTileLabels =
                merge(startConfig.showTileLabels, config.showTileLabels, saved.showTileLabels),
            arrangements =
                mergeEntries(startConfig.arrangements, config.arrangements, saved.arrangements),
        )
    }

    private fun <T> merge(start: T, draft: T, saved: T): T = if (draft == start) saved else draft

    private fun <K, V : Any> mergeEntries(
        start: Map<K, V>,
        draft: Map<K, V>,
        saved: Map<K, V>,
    ): Map<K, V> = buildMap {
        (saved.keys + draft.keys).forEach { key ->
            merge(start[key], draft[key], saved[key])?.let { put(key, it) }
        }
    }
}
