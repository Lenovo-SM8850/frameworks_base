/*
 * Copyright 2025-2026 AxionOS
 * Copyright (C) 2026 Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.viewmodel

import android.content.Context
import androidx.compose.runtime.getValue
import com.android.internal.logging.UiEventLogger
import com.android.systemui.lifecycle.ExclusiveActivatable
import com.android.systemui.lifecycle.Hydrator
import com.android.systemui.qs.QSEditEvent
import com.android.systemui.qs.QSHost
import com.android.systemui.qs.panels.data.repository.AxQsSettingsRepository
import com.android.systemui.qs.panels.domain.interactor.IconTilesInteractor
import com.android.systemui.qs.panels.domain.interactor.QSPaginatedRowsInteractor
import com.android.systemui.qs.panels.shared.model.AxQsControl
import com.android.systemui.qs.panels.shared.model.AxQsGridLayout
import com.android.systemui.qs.panels.shared.model.AxQsGridPosition
import com.android.systemui.qs.panels.shared.model.AxQsGridSection
import com.android.systemui.qs.panels.shared.model.AxQsLayout
import com.android.systemui.qs.panels.shared.model.AxQsSpan
import com.android.systemui.qs.panels.shared.model.AxQsVerticalSliderStyle
import com.android.systemui.qs.panels.shared.model.CONNECTIVITY_TILE_SPECS
import com.android.systemui.qs.panels.shared.model.ModularQsArrangement
import com.android.systemui.qs.panels.shared.model.ModularQsConfig
import com.android.systemui.qs.panels.shared.model.ModularQsStyle
import com.android.systemui.qs.panels.shared.model.NothingQsPalette
import com.android.systemui.qs.panels.shared.model.defaultColumns
import com.android.systemui.qs.panels.shared.model.modularQsAvailable
import com.android.systemui.qs.panels.shared.model.modularQsDefaultLayout
import com.android.systemui.qs.panels.shared.model.savedControls
import com.android.systemui.qs.panels.ui.edit.AxQsEditDraft
import com.android.systemui.qs.pipeline.data.repository.DefaultTilesRepository
import com.android.systemui.qs.pipeline.domain.interactor.CurrentTilesInteractor
import com.android.systemui.qs.pipeline.domain.interactor.MinimumTilesInteractor
import com.android.systemui.qs.pipeline.shared.TileSpec
import com.android.systemui.shade.ShadeDisplayAware
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject

/** The layout of the modular Quick Settings panel in one [style]. */
class AxQsViewModel
@AssistedInject
constructor(
    @Assisted val style: ModularQsStyle,
    private val repository: AxQsSettingsRepository,
    @ShadeDisplayAware private val context: Context,
    private val rowsInteractor: QSPaginatedRowsInteractor,
    private val currentTilesInteractor: CurrentTilesInteractor,
    private val minTilesInteractor: MinimumTilesInteractor,
    private val defaultTilesRepository: DefaultTilesRepository,
    private val iconTilesInteractor: IconTilesInteractor,
    private val uiEventLogger: UiEventLogger,
    val editModeViewModel: EditModeViewModel,
) : ExclusiveActivatable() {
    private val hydrator = Hydrator("AxQsViewModel")
    private val defaultTileIds = QSHost.getDefaultSpecs(context.resources)

    private val config: ModularQsConfig by
        hydrator.hydratedStateOf(
            traceName = "config",
            initialValue = repository.config.value,
            source = repository.config,
        )

    // What the editor changed. The panel only shows what is saved.
    private var draft: AxQsEditDraft?
        get() = editModeViewModel.modularDraft?.takeIf { it.style == style }
        set(value) {
            editModeViewModel.modularDraft = value
        }

    val hasDraft: Boolean
        get() = draft != null

    /** The layout as the editor has it. The functions that read the layout take it for one. */
    val editConfig: ModularQsConfig
        get() = draft?.config ?: config

    val nothingPalette: NothingQsPalette by
        hydrator.hydratedStateOf(
            traceName = "nothingPalette",
            initialValue = repository.nothingPalette.value,
            source = repository.nothingPalette,
        )

    val colorOsArtFill: Boolean by
        hydrator.hydratedStateOf(
            traceName = "colorOsArtFill",
            initialValue = repository.colorOsArtFill.value,
            source = repository.colorOsArtFill,
        )

    private val rows: Int by
        hydrator.hydratedStateOf(
            traceName = "rows",
            initialValue = rowsInteractor.rows.value,
            source = rowsInteractor.rows,
        )

    private val isRowsSet: Boolean by
        hydrator.hydratedStateOf(
            traceName = "isRowsSet",
            initialValue = rowsInteractor.isRowsSet.value,
            source = rowsInteractor.isRowsSet,
        )

    /** The rows of a tile page set in Settings, null while none are. */
    val storedRows: Int?
        get() = rows.takeIf { isRowsSet }

    suspend fun recordFitRows(rows: Int, isLandscape: Boolean) =
        rowsInteractor.recordFitRows(rows, isLandscape)

    /** Large screens keep the tile size, and have more columns to choose from. */
    val isLargeScreen: Boolean
        get() = context.resources.configuration.smallestScreenWidthDp >= 600

    fun columns(
        layout: AxQsGridLayout,
        isLandscape: Boolean,
        config: ModularQsConfig = this.config,
    ): Int {
        val saved =
            if (layout.section == AxQsGridSection.CONTROLS) config.controlColumns
            else config.tileColumns
        return (saved ?: style.defaultColumns(isLargeScreen, isLandscape))
            .coerceIn(columnRange(layout))
    }

    fun columnRange(layout: AxQsGridLayout): IntRange =
        when {
            isLargeScreen -> LARGE_SCREEN_COLUMNS
            layout.section == AxQsGridSection.CONTROLS -> 2..4
            else -> 3..5
        }

    fun showTileLabels(config: ModularQsConfig = this.config): Boolean =
        config.showTileLabels ?: style.showTileLabels

    fun setTileLabels(show: Boolean) = editLayout { it.copy(showTileLabels = show) }

    /** The default layout of the open panel, which [arrangement] and [tileIds] take. */
    fun defaultLayout(columns: Int, tiles: List<String>): ModularQsArrangement =
        modularQsDefaultLayout(style, columns, tiles)

    /**
     * The layout on a grid of [columns] control columns: the saved one, or else the default of the
     * style for [tiles]. The panel above the notifications of the combined shade shows the first
     * rows of the open one, unless that one was never changed: then it has the default the style
     * has for it.
     */
    fun arrangement(
        layout: AxQsLayout,
        columns: Int,
        tiles: List<String>,
        defaultLayout: ModularQsArrangement,
        config: ModularQsConfig = this.config,
    ): ModularQsArrangement {
        val saved = config.arrangement(columns)
        if (saved.savedControls(tiles) != null) return saved
        val default =
            if (layout == AxQsLayout.QQS) {
                val available = tiles.toSet() + AxQsControl.entries.map(AxQsControl::id)
                ModularQsArrangement(
                    controls = modularQsAvailable(style.compactControls, available)
                )
            } else {
                defaultLayout
            }
        return default.copy(tiles = saved.tiles)
    }

    /** The tiles of the tile grid, in order, for a grid of [columns] control columns. */
    fun tileIds(
        columns: Int,
        tiles: List<String>,
        defaultLayout: ModularQsArrangement,
        config: ModularQsConfig = this.config,
    ): List<String> {
        val available =
            tiles.toSet() +
                AxQsControl.entries.filter { it.canUseTileGrid }.map(AxQsControl::id)
        val saved = config.arrangement(columns)
        saved.tiles?.let { order ->
            return order.filter(available::contains)
        }
        // Everything that is not a control by default is a tile, also when only the tiles were
        // never changed.
        val controls =
            saved.savedControls(tiles)
                ?: (style.controls + defaultLayout.controls.orEmpty())
        val taken =
            if (AxQsControl.CONNECTIVITY.id in controls) controls + CONNECTIVITY_TILE_SPECS
            else controls
        return (tiles + defaultTileIds).distinct().filter { it in available && it !in taken }
    }

    fun span(id: String, default: AxQsSpan, arrangement: ModularQsArrangement): AxQsSpan =
        (style.spans + arrangement.spans)[id] ?: default

    /** Takes what the editor shows as the layout of [columns] control columns. */
    fun setArrangement(
        columns: Int,
        controls: List<String>,
        tiles: List<String>,
        spans: Map<String, AxQsSpan>,
        positions: Map<String, AxQsGridPosition>,
    ) = editLayout {
        val before = it.arrangement(columns)
        it.withArrangement(
            columns,
            ModularQsArrangement(
                controls = controls.distinct(),
                tiles = tiles.distinct(),
                spans = before.spans + spans,
                positions = positions,
            ),
        )
    }

    fun verticalSliderStyle(
        control: AxQsControl,
        config: ModularQsConfig = this.config,
    ): AxQsVerticalSliderStyle = config.sliderStyles[control] ?: style.sliderStyle

    fun setVerticalSliderStyle(control: AxQsControl, sliderStyle: AxQsVerticalSliderStyle) =
        editLayout {
            it.copy(sliderStyles = it.sliderStyles + (control to sliderStyle))
        }

    fun setColumns(layout: AxQsGridLayout, columns: Int) {
        val coerced = columns.coerceIn(columnRange(layout))
        editLayout {
            if (layout.section == AxQsGridSection.CONTROLS) it.copy(controlColumns = coerced)
            else it.copy(tileColumns = coerced)
        }
    }

    /** Starts editing from what is saved, unless this editing already has a draft. */
    fun startDraft() {
        val userId = currentTilesInteractor.userId.value
        if (draft?.userId == userId) return
        draft =
            AxQsEditDraft(
                style = style,
                userId = userId,
                startConfig = repository.config.value,
                startTiles = currentSpecs(),
            )
    }

    /** The tiles the editor shows, given the ones that are there now. */
    fun draftTiles(currentTiles: List<String>): List<String> =
        draft?.mergedTiles(currentTiles) ?: currentTiles

    fun addDraftTile(tileSpec: TileSpec) = editDraft { it.addTile(tileSpec.spec, currentSpecs()) }

    fun removeDraftTile(tileSpec: TileSpec) = editDraft { it.removeTile(tileSpec.spec) }

    /** Takes the draft back to the default layout and tiles of the current style. */
    fun resetLayout() {
        val defaultTiles =
            defaultTilesRepository.getDefaultTiles(
                currentTilesInteractor.isCurrentUserHeadlessSystemUser.value
            )
        editDraft { it.reset(defaultTiles.map(TileSpec::spec)) }
    }

    /** Saves the draft, and returns the tiles to set when those change too. */
    fun saveDraft(): List<TileSpec>? {
        val edited =
            draft?.takeIf { it.userId == currentTilesInteractor.userId.value } ?: return null
        if (edited.isReset) {
            uiEventLogger.log(QSEditEvent.QS_EDIT_RESET)
            iconTilesInteractor.resetToDefault()
        }
        if (edited.isReset || edited.config != edited.startConfig) {
            repository.update(style, edited.userId, edited::configToSave)
        }
        return edited
            .tilesToSave(currentSpecs(), minTilesInteractor.minNumberOfTiles)
            ?.map(TileSpec::create)
    }

    private fun currentSpecs(): List<String> =
        currentTilesInteractor.currentTilesSpecs.map(TileSpec::spec)

    private fun editDraft(change: (AxQsEditDraft) -> AxQsEditDraft) {
        draft?.let { draft = change(it) }
    }

    private fun editLayout(change: (ModularQsConfig) -> ModularQsConfig) = editDraft {
        it.copy(config = change(it.config))
    }

    override suspend fun onActivated(): Nothing = hydrator.activate()

    @AssistedFactory
    interface Factory {
        fun create(style: ModularQsStyle): AxQsViewModel
    }

    private companion object {
        val LARGE_SCREEN_COLUMNS = 4..8
    }
}
