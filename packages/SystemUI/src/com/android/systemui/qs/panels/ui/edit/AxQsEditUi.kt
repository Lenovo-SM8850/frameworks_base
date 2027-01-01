/*
 * Copyright (C) 2025-2026 AxionOS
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

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.android.systemui.qs.panels.ui.edit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.systemui.qs.panels.shared.model.AxQsControl
import com.android.systemui.qs.panels.shared.model.AxQsControlSpans
import com.android.systemui.qs.panels.shared.model.AxQsGridItem
import com.android.systemui.qs.panels.shared.model.AxQsGridLayout
import com.android.systemui.qs.panels.shared.model.AxQsGridPosition
import com.android.systemui.qs.panels.shared.model.AxQsGridSection
import com.android.systemui.qs.panels.shared.model.AxQsLayout
import com.android.systemui.qs.panels.shared.model.AxQsSpan
import com.android.systemui.qs.panels.shared.model.AxQsVerticalSliderStyle
import com.android.systemui.qs.panels.ui.compose.AxInteractiveTileContainer
import com.android.systemui.qs.panels.ui.compose.AxQsGridPanes
import com.android.systemui.qs.panels.ui.compose.AxQsPaneCells
import com.android.systemui.qs.panels.ui.compose.AxTileGridLabelText
import com.android.systemui.qs.panels.ui.compose.LocalModularQsLook
import com.android.systemui.qs.panels.ui.compose.AxQsGrid
import com.android.systemui.qs.panels.ui.compose.AxTileDefaults
import com.android.systemui.qs.panels.ui.compose.LocalQsEditHalfWidth
import com.android.systemui.qs.panels.ui.compose.LocalQsPanes
import com.android.systemui.qs.panels.ui.compose.LocalQsViewport
import com.android.systemui.qs.panels.ui.compose.LocalTileScale
import com.android.systemui.qs.panels.ui.compose.ModularQsColors
import com.android.systemui.qs.panels.ui.compose.ModularQsSideEditToolbar
import com.android.systemui.qs.panels.ui.compose.PagerDotsHeight
import com.android.systemui.qs.panels.ui.compose.PanelCornerMargin
import com.android.systemui.qs.panels.ui.compose.QsEdgeToolbarRow
import com.android.systemui.qs.panels.ui.compose.QsPaneSpacing
import com.android.systemui.qs.panels.ui.compose.QsSideToolbarSpace
import com.android.systemui.qs.panels.ui.compose.axQsControlShape
import com.android.systemui.qs.panels.ui.compose.axQsGridCellWidth
import com.android.systemui.qs.panels.ui.compose.axQsGridRowCount
import com.android.systemui.qs.panels.ui.compose.axQsHalfCells
import com.android.systemui.qs.panels.ui.compose.axQsItemsByRows
import com.android.systemui.qs.panels.ui.compose.axQsItemsInDisplayOrder
import com.android.systemui.qs.panels.ui.compose.axQsPageCells
import com.android.systemui.qs.panels.ui.compose.axQsPaneCells
import com.android.systemui.qs.panels.ui.compose.axQsWideCells
import com.android.systemui.qs.panels.ui.compose.axQsResizeHandle
import com.android.systemui.qs.panels.ui.compose.axQsSliderTrackHeight
import com.android.systemui.qs.panels.ui.compose.canFitAxQsGridItems
import com.android.systemui.qs.panels.ui.compose.fitAxQsGridItems
import com.android.systemui.qs.panels.ui.compose.inQsCell
import com.android.systemui.qs.panels.ui.compose.isLandscapeQsPanel
import com.android.systemui.qs.panels.ui.compose.localTileLabelHeight
import com.android.systemui.qs.panels.ui.compose.qsPages
import com.android.systemui.qs.panels.ui.compose.qsPaneCut
import com.android.systemui.qs.panels.ui.compose.qsPaneHeight
import com.android.systemui.qs.panels.ui.compose.qsViewport
import com.android.systemui.qs.panels.ui.compose.selection.TileState
import com.android.systemui.qs.panels.ui.compose.tileRowGap
import com.android.systemui.qs.panels.ui.compose.useAxQsCircleCells
import com.android.systemui.qs.panels.ui.media.nonQsGridMediaHeight
import com.android.systemui.qs.panels.ui.viewmodel.AxQsViewModel
import com.android.systemui.qs.panels.ui.viewmodel.EditModeViewModel
import com.android.systemui.qs.panels.ui.viewmodel.EditTileViewModel
import com.android.systemui.qs.ui.composable.QuickSettingsShade
import com.android.systemui.res.R
import kotlin.math.roundToInt

@Composable
private fun axString(resName: String, fallback: String): String {
    val context = LocalContext.current
    val id = remember(resName) { context.resources.getIdentifier(resName, "string", context.packageName) }
    return if (id != 0) stringResource(id) else fallback
}

private sealed interface AxEditGridValue {
    val section: AxQsGridSection

    data class Tile(
        val viewModel: EditTileViewModel,
        override val section: AxQsGridSection,
    ) : AxEditGridValue

    data class Control(
        val control: AxQsControl,
        override val section: AxQsGridSection,
    ) : AxEditGridValue
}

@Composable
fun AxQsEditUi(
    editModeViewModel: EditModeViewModel,
    axQsViewModel: AxQsViewModel,
    controlPreview:
        @Composable (AxQsControl, AxQsSpan, Int, AxQsVerticalSliderStyle) -> Unit,
    animateItemBounds: Boolean,
    onResetTiles: () -> Unit = {},
    isMediaIdle: () -> Boolean = { false },
    modifier: Modifier = Modifier,
) {
    val allTiles by editModeViewModel.tiles.collectAsStateWithLifecycle(initialValue = null)
    val scrollState = rememberScrollState()
    var resetEpoch by remember { mutableStateOf(0) }
    var showResetDialog by remember { mutableStateOf(false) }

    BackHandler { editModeViewModel.stopEditing() }

    if (showResetDialog) {
        val buttonColors =
            ButtonDefaults.textButtonColors(contentColor = ModularQsColors.accentOnPanel())
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text(stringResource(com.android.internal.R.string.reset)) },
            text = { Text("Reset all Quick Settings tiles to default layout?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onResetTiles()
                        axQsViewModel.resetLayout()
                        resetEpoch++
                        showResetDialog = false
                    },
                    colors = buttonColors,
                ) {
                    Text(stringResource(com.android.internal.R.string.reset))
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }, colors = buttonColors) {
                    Text(stringResource(android.R.string.cancel))
                }
            }
        )
    }

    val onReset = { showResetDialog = true }
    allTiles?.let { tiles ->
        key(resetEpoch) {
            AxEditableGrid(
                allTiles = tiles,
                editModeViewModel = editModeViewModel,
                axQsViewModel = axQsViewModel,
                controlPreview = controlPreview,
                isMediaIdle = isMediaIdle,
                layout = AxQsLayout.QS,
                scrollState = scrollState,
                animateItemBounds = animateItemBounds,
                onReset = onReset,
                modifier = modifier,
            )
        }
    }
}

/** The row above the grid, which the editor has where its buttons are not at the side. */
@Composable
private fun AxEditHeader(onReset: () -> Unit, onDone: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onReset, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(com.android.internal.R.string.reset))
                }
                Button(onClick = onDone, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.quick_settings_done))
                }
            }
        }

        AxEditHint()
    }
}

@Composable
private fun AxEditHint() {
    Text(
        text = axString("ax_qs_reorder_education", "Hold and drag to reorder controls and tiles"),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
    )
}

@Composable
private fun AxEditableGrid(
    allTiles: List<EditTileViewModel>,
    editModeViewModel: EditModeViewModel,
    axQsViewModel: AxQsViewModel,
    controlPreview:
        @Composable (AxQsControl, AxQsSpan, Int, AxQsVerticalSliderStyle) -> Unit,
    isMediaIdle: () -> Boolean,
    layout: AxQsLayout,
    scrollState: ScrollState,
    animateItemBounds: Boolean,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var viewportBounds by remember { mutableStateOf(Rect.Zero) }
    val currentTiles = allTiles.filter(EditTileViewModel::isCurrent)
    val landscape = isLandscapeQsPanel()
    val controlGridLayout = AxQsGridLayout.from(layout, AxQsGridSection.CONTROLS)
    val tileGridLayout = AxQsGridLayout.from(layout, AxQsGridSection.TILES)
    val controlColumns = axQsViewModel.columns(controlGridLayout)
    val tileColumns = axQsViewModel.columns(tileGridLayout)
    val pickerControlColumns = controlColumns
    val pickerTileColumns = tileColumns
    val verticalSliderStyle: (AxQsControl) -> AxQsVerticalSliderStyle = { control ->
        axQsViewModel.verticalSliderStyle(control)
    }
    val savedControlOrder = axQsViewModel.order(AxQsGridSection.CONTROLS)
    val savedTileOrder = axQsViewModel.order(AxQsGridSection.TILES)
    val savedSpans = axQsViewModel.spans()
    val savedControlPositions = axQsViewModel.controlPositions()
    val sourceItems =
        remember(
            currentTiles,
            layout,
            controlColumns,
            tileColumns,
            savedControlOrder,
            savedTileOrder,
            savedSpans,
            savedControlPositions,
        ) {
            buildEditItems(
                currentTiles = currentTiles,
                layout = layout,
                controlColumns = controlColumns,
                tileColumns = tileColumns,
                controlPositions = savedControlPositions,
                viewModel = axQsViewModel,
            )
        }
    // The panel folds a media card as wide as the grid while it has nothing to play.
    val foldedIds =
        sourceItems
            .filter {
                it.id == AxQsControl.MEDIA.id && it.span.columns >= controlColumns && isMediaIdle()
            }
            .mapTo(mutableSetOf()) { it.id }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var pendingControlOrder by remember { mutableStateOf<List<String>?>(null) }
    var pendingTileOrder by remember { mutableStateOf<List<String>?>(null) }
    var pendingSpans by remember { mutableStateOf<Map<String, AxQsSpan>>(emptyMap()) }
    val listState = remember { AxQsEditListState(sourceItems) }
    val hapticFeedback = LocalHapticFeedback.current
    val saveSpan: (String, AxQsSpan) -> Unit = { id, span ->
        pendingSpans = pendingSpans + (id to span)
        axQsViewModel.setSpan(id, span, controlColumns)
    }
    val saveOrders = {
        val positions = listState.positions()
        val controlOrder =
            listState.items.filter { it.section == AxQsGridSection.CONTROLS }.map { it.id }
        val tileOrder = listState.items.filter { it.section == AxQsGridSection.TILES }.map { it.id }
        val controlIds = controlOrder.toSet()
        listState.items
            .filter { it.section == AxQsGridSection.CONTROLS }
            .forEach { item ->
                if (savedSpans[item.id] != item.span && pendingSpans[item.id] != item.span) {
                    saveSpan(item.id, item.span)
                }
            }
        pendingControlOrder = controlOrder
        pendingTileOrder = tileOrder
        axQsViewModel.setOrder(controlOrder, AxQsGridSection.CONTROLS)
        axQsViewModel.setOrder(tileOrder, AxQsGridSection.TILES)
        axQsViewModel.setControlPositions(positions.filterKeys(controlIds::contains))
    }

    LaunchedEffect(
        sourceItems,
        listState.draggedId,
        pendingControlOrder,
        pendingTileOrder,
        savedControlOrder,
        savedTileOrder,
        pendingSpans,
        savedSpans,
    ) {
        if (pendingSpans.any { (id, span) -> savedSpans[id] != span }) {
            return@LaunchedEffect
        }
        if (pendingControlOrder != null && savedControlOrder != pendingControlOrder) {
            return@LaunchedEffect
        }
        if (pendingTileOrder != null && savedTileOrder != pendingTileOrder) {
            return@LaunchedEffect
        }
        pendingSpans = emptyMap()
        pendingControlOrder = null
        pendingTileOrder = null
        if (!listState.dragInProgress && listState.items != sourceItems) {
            listState.updateItems(sourceItems)
            selectedId = selectedId?.takeIf { id -> sourceItems.any { it.id == id } }
        }
    }

    val scale = LocalTileScale.current
    val rowHeight = AxTileDefaults.TileHeight * scale
    val spacing = AxTileDefaults.TileSpacing * scale
    val fitsLayout: (List<AxQsGridItem<AxEditGridValue>>) -> Boolean = { items ->
        val controls = items.filter { it.section == AxQsGridSection.CONTROLS }
        canFitAxQsGridItems(controls, controlColumns, null)
    }
    val fitsAfterControlRepack: (List<AxQsGridItem<AxEditGridValue>>) -> Boolean = { items ->
        fitsLayout(items) ||
            fitsLayout(
                items.map {
                    if (it.section == AxQsGridSection.CONTROLS) {
                        it.copy(position = null)
                    } else {
                        it
                    }
                }
            )
    }
    val transformSection:
        (AxQsGridItem<AxEditGridValue>, AxQsGridSection) -> AxQsGridItem<AxEditGridValue>? =
        { item, section ->
            val value = item.value
            val allowed =
                when (value) {
                    is AxEditGridValue.Tile -> true
                    is AxEditGridValue.Control ->
                        section == AxQsGridSection.CONTROLS || value.control.canUseTileGrid
                }
            if (!allowed) {
                null
            } else {
                val spans =
                    when {
                        section == AxQsGridSection.TILES ->
                            TileGridSpans
                        value is AxEditGridValue.Control -> value.control.spans(controlColumns)
                        else ->
                            AxQsControlSpans(
                                item.span.coerceForControlTile(controlColumns),
                                AxQsSpan.ControlTileMin,
                                AxQsSpan.controlTileMax(controlColumns),
                            )
                    }
                val moved =
                    item.copy(
                        span =
                            if (section == AxQsGridSection.TILES) {
                                AxQsSpan.TileDefault
                            } else if (value is AxEditGridValue.Control) {
                                value.control.coerceSpan(item.span, controlColumns)
                            } else {
                                item.span.coerceForControlTile(controlColumns)
                            },
                        minSpan = spans.min,
                        maxSpan = spans.max,
                        value = value.inSection(section),
                        position = null,
                    )
                val candidates = listState.items.filter { it.id != item.id } + moved
                moved.takeIf { fitsAfterControlRepack(candidates) }
            }
        }

    AxQsDragAutoScroll(listState, scrollState, viewportBounds)
    val deselect =
        Modifier.pointerInput(selectedId) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                if (waitForUpOrCancellation() != null) selectedId = null
            }
        }
    val gridSection: @Composable (AxQsGridSection, AxQsEditPanes?) -> Unit = { section, panes ->
        AxEditableGridSection(
            section = section,
            listState = listState,
            columns = if (section == AxQsGridSection.CONTROLS) controlColumns else tileColumns,
            maxRows = null,
            rowHeight = rowHeight,
            spacing = spacing,
            animateItemBounds = animateItemBounds && listState.dragInProgress,
            selectedId = selectedId,
            onSelected = { selectedId = it },
            onSave = saveOrders,
            onSaveSpan = saveSpan,
            onTransformSection = transformSection,
            controlPreview = controlPreview,
            verticalSliderStyle = verticalSliderStyle,
            hapticFeedback = hapticFeedback,
            deselect = deselect,
            panes = panes,
        )
    }
    val addGridItem: (AxAddItem) -> AxQsGridItem<AxEditGridValue>? = { addItem ->
        if (listState.items.any { it.id == addItem.id }) {
            null
        } else {
            val section =
                if (
                    addItem is AxAddItem.Control && !addItem.control.canUseTileGrid
                ) {
                    AxQsGridSection.CONTROLS
                } else {
                    AxQsGridSection.TILES
                }
            val columns =
                if (section == AxQsGridSection.CONTROLS) controlColumns else tileColumns
            addItem
                .toEditGridItem(columns, section)
                .takeIf { fitsAfterControlRepack(listState.items + it) }
        }
    }
    val canAddItem: (AxAddItem) -> Boolean = { addGridItem(it) != null }
    val halfWidth = LocalQsEditHalfWidth.current
    // The editor has both halves even if the panel has only one of them.
    val viewport = if (halfWidth != null) LocalQsViewport.current else LocalQsPanes.current
    val available: @Composable () -> Unit = {
        AxAvailableControls(
            allTiles = allTiles,
            currentIds = listState.items.mapTo(mutableSetOf()) { it.id },
            controlColumns = pickerControlColumns,
            tileColumns = pickerTileColumns,
            verticalSliderStyle = verticalSliderStyle,
            onVerticalSliderStyleChanged = { control, style ->
                axQsViewModel.setVerticalSliderStyle(control, style)
            },
            controlPreview = { control, span, style ->
                controlPreview(control, span, pickerControlColumns, style)
            },
            canAdd = canAddItem,
            onAdd = { addItem ->
                val item = addGridItem(addItem) ?: return@AxAvailableControls
                selectedId = null
                if (addItem is AxAddItem.Tile && !addItem.viewModel.isCurrent) {
                    editModeViewModel.addTile(addItem.viewModel.tileSpec)
                }
                listState.add(item)
                if (item.section == AxQsGridSection.CONTROLS) {
                    saveSpan(addItem.id, item.span)
                }
                saveOrders()
            },
            settings = {
                AxQsGridSettingsInline(
                    controlLayout = controlGridLayout,
                    tileLayout = tileGridLayout,
                    viewModel = axQsViewModel,
                )
            },
        )
    }
    val scroll =
        Modifier.onGloballyPositioned { viewportBounds = it.boundsInRoot() }
            .verticalScroll(scrollState)
    val buttons: @Composable () -> Unit = {
        ModularQsSideEditToolbar(onDone = editModeViewModel::stopEditing, onReset = onReset)
    }
    val showTileLabels = axQsViewModel.showTileLabels()
    when {
        viewport != null ->
            BoxWithConstraints(modifier.fillMaxSize()) {
                val panelWidth = maxWidth - PanelCornerMargin * 2
                val cells = axQsPaneCells(panelWidth, controlColumns, tileColumns)
                // The panel shows a player above the grid while the grid has none.
                val hasMediaAbove =
                    listState.items.none { it.id == AxQsControl.MEDIA.id } && !isMediaIdle()
                val mediaHeight = if (hasMediaAbove) nonQsGridMediaHeight else 0.dp
                val half =
                    halfWidth?.let {
                        axQsEditHalf(
                            halfWidth = it,
                            listState = listState,
                            controlColumns = controlColumns,
                            tileColumns = tileColumns,
                            availableHeight = viewport.height,
                            showTileLabels = showTileLabels,
                            foldedIds = foldedIds,
                            mediaHeight = mediaHeight,
                            pageRows = axQsViewModel.style.tileRows,
                        )
                    }
                val paneWidth =
                    if (half != null) {
                        minOf(half.paneWidth, cells.paneWidth).heldWhileDragging(listState)
                    } else {
                        axQsEditPaneWidth(
                            width = panelWidth,
                            cells = cells,
                            listState = listState,
                            controlColumns = controlColumns,
                            tileColumns = tileColumns,
                            availableHeight = viewport.height,
                            showTileLabels = showTileLabels,
                            foldedIds = foldedIds,
                            mediaHeight = mediaHeight,
                            pageRows = axQsViewModel.style.tileRows,
                        )
                    }
                val freeWidth = maxWidth - QsSideToolbarSpace - paneWidth * 2 - QsPaneSpacing
                // The pane beside the buttons is where the panel has its grid, if there is the room.
                val inset =
                    if (half != null && halfWidth != null) {
                        minOf((halfWidth - QsSideToolbarSpace - half.paneWidth) / 2, freeWidth)
                            .coerceAtLeast(0.dp)
                    } else {
                        null
                    }
                QsEdgeToolbarRow(buttons, inset = inset) {
                    Column(
                        Modifier.qsViewport(0.dp)
                            .then(scroll)
                            .width(paneWidth * 2 + QsPaneSpacing)
                    ) {
                        AxEditablePanes(
                            listState = listState,
                            controlColumns = controlColumns,
                            tileColumns = tileColumns,
                            paneWidth = paneWidth,
                            availableHeight = viewport.height,
                            showTileLabels = showTileLabels,
                            foldedIds = foldedIds,
                            mediaHeight = mediaHeight,
                            pageStarts = half?.pageStarts,
                            modifier =
                                deselect.axQsDropTarget(
                                    state = listState,
                                    sectionAt = listState::sectionAt,
                                    sectionOf = { it.section },
                                    transform = transformSection,
                                    onDrop = saveOrders,
                                ),
                            section = gridSection,
                        )
                        AxEditHint()
                        available()
                    }
                }
            }
        else ->
            Column(
                modifier =
                    modifier
                        .fillMaxSize()
                        .padding(horizontal = QuickSettingsShade.Dimensions.HorizontalPadding)
                        .then(scroll)
            ) {
                AxEditHeader(onReset = onReset, onDone = editModeViewModel::stopEditing)
                val controlSection: @Composable () -> Unit = {
                    AxEditTitledSection(axString("ax_qs_controls", "Controls")) {
                        gridSection(AxQsGridSection.CONTROLS, null)
                    }
                }
                val tileSection: @Composable () -> Unit = {
                    AxEditTitledSection(axString("qs_edit_tiles", "Tiles")) {
                        gridSection(AxQsGridSection.TILES, null)
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (landscape) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Box(Modifier.weight(1f)) { controlSection() }
                            Box(Modifier.weight(1f)) { tileSection() }
                        }
                    } else {
                        controlSection()
                        tileSection()
                    }
                    available()
                }
                Spacer(Modifier.height(32.dp))
            }
    }
}

@Composable
private fun AxEditTitledSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth(),
        )
        content()
    }
}

/** The place of a section in [AxEditablePanes]. */
private data class AxQsEditPanes(
    val grid: AxQsGridPanes,
    val rowHeight: Dp,
    val rowSpacing: Dp,
    /** The height of the names below the tiles, a part of [rowHeight]. */
    val labelHeight: Dp = 0.dp,
)

/** The lines where the panel ends before its next page. */
private val PageLineWidth = 1.dp
private const val PAGE_LINE_ALPHA = .3f

/** The first rows of the second pane, [Int.MAX_VALUE] where a section has none there. */
private data class AxQsEditCut(
    val controlRow: Int,
    val tileRow: Int,
    /** Where the panel in one half has its next pages, or what it has to be scrolled to. */
    val pageStarts: List<AxQsEditPageStart> = emptyList(),
)

private data class AxQsEditPageStart(val section: AxQsGridSection, val row: Int) {
    fun isAfter(cut: AxQsEditCut): Boolean =
        if (section == AxQsGridSection.CONTROLS) row > cut.controlRow
        else cut.controlRow != Int.MAX_VALUE || row > cut.tileRow
}

/**
 * What the panel can be cut between, from top to bottom: the controls by their rows and then the
 * rows of the tiles. The heights and the gaps above are in pixels.
 *
 * @param mediaHeight the height of the player that the panel has above them, or 0
 * @property groups the rows of the editor in each of the pieces with controls
 */
private class AxQsEditPieces(
    val groups: List<Int>,
    heights: List<Int>,
    gaps: List<Int>,
    mediaHeight: Int,
) {
    val size = heights.size
    private val tileRows = size - groups.size
    private val above = if (mediaHeight > 0) 1 else 0
    private val heights = List(above) { mediaHeight } + heights
    private val gaps = List(above) { 0 } + gaps

    /** The rows of a page of tiles if all controls are above it, null if they don't fit. */
    fun fittingTileRows(pageRows: Int, available: Int, dots: Int): Int? =
        (1..pageRows).lastOrNull { rows ->
            val shown = 0 until above + groups.size + minOf(rows, tileRows)
            val dotsBelow = if (rows < tileRows) dots else 0
            qsPaneHeight(heights, gaps, shown) + dotsBelow <= available
        }

    /** The first piece of each page after the first one, if each has [rows] rows of tiles. */
    fun tilePageStarts(rows: Int): List<Int> = (groups.size + rows until size step rows).toList()

    /** The first piece of each page after the first one, if the pages have the controls too. */
    fun pageStarts(available: Int): List<Int> =
        qsPages(heights, gaps, available).drop(1).map { it.first - above }

    /** The first piece of the second pane of a panel in two of them. */
    fun paneCut(available: Int): Int {
        // The panel has the controls next to the tiles when both are short enough.
        val controls = 0 until above + groups.size
        val isSideBySide =
            tileRows > 0 &&
                groups.isNotEmpty() &&
                qsPaneHeight(heights, gaps, controls) <= available &&
                qsPaneHeight(heights, gaps, controls.last + 1 until heights.size) <= available
        return if (isSideBySide) groups.size
        else (qsPaneCut(heights, gaps, available) - above).coerceAtLeast(0)
    }
}

/** The pieces of the panel with the cells that the editor has. */
@Composable
private fun axQsEditPieces(
    controls: List<AxQsGridItem<AxEditGridValue>>,
    controlColumns: Int,
    tileRows: Int,
    rowHeight: Dp,
    tileHeight: Dp,
    showTileLabels: Boolean,
    foldedIds: Set<String>,
    mediaHeight: Dp,
): AxQsEditPieces {
    val look = LocalModularQsLook.current
    val spacing = AxTileDefaults.TileSpacing * LocalTileScale.current
    val labelHeight = if (showTileLabels) look.localTileLabelHeight() else 0.dp
    val tileRowSpacing = look.tileRowGap(spacing, showTileLabels)
    // The panel has these tiles in the card.
    val hasCard = controls.any { it.id == AxQsControl.TILES.id }
    val paneTileRows = if (hasCard) 0 else tileRows
    val rowGroups = axQsItemsByRows(controls, controlColumns)
    return with(LocalDensity.current) {
        val rowPx = rowHeight.roundToPx()
        val gapPx = spacing.roundToPx()
        // A folded card is open here, but cuts the grid where the panel has the cut.
        val controlHeights =
            rowGroups.map {
                val rows = axQsGridRowCount(it, controlColumns, null, foldedIds)
                (rowPx * rows + gapPx * (rows - 1)).coerceAtLeast(0)
            }
        val tileRowPx = (tileHeight + labelHeight).roundToPx()
        val heights = controlHeights + List(paneTileRows) { tileRowPx }
        AxQsEditPieces(
            groups = rowGroups.map { axQsGridRowCount(it, controlColumns, null) },
            heights = heights,
            gaps =
                List(heights.size) {
                    if (it > rowGroups.size) tileRowSpacing.roundToPx() else gapPx
                },
            mediaHeight = mediaHeight.roundToPx(),
        )
    }
}

/**
 * The panel in one half, for the editor that has both of them.
 *
 * @property paneWidth the width of its grid
 * @property pageStarts the first piece of each of its pages after the first one. A panel without
 *   pages scrolls, and has only the first piece that is not visible without it.
 */
private class AxQsEditHalf(val paneWidth: Dp, val pageStarts: List<Int>)

/** Sizes and cuts the grid as the panel does that is [halfWidth] wide. */
@Composable
private fun axQsEditHalf(
    halfWidth: Dp,
    listState: AxQsEditListState<AxEditGridValue>,
    controlColumns: Int,
    tileColumns: Int,
    availableHeight: Int,
    showTileLabels: Boolean,
    foldedIds: Set<String>,
    mediaHeight: Dp,
    pageRows: Int?,
): AxQsEditHalf {
    val look = LocalModularQsLook.current
    val spacing = AxTileDefaults.TileSpacing * LocalTileScale.current
    val controls = listState.items.filter { it.section == AxQsGridSection.CONTROLS }
    val tiles = listState.items.filter { it.section == AxQsGridSection.TILES }
    val tileRows = axQsGridRowCount(tiles, tileColumns, null)
    val pieces: @Composable (AxQsPaneCells) -> AxQsEditPieces = {
        axQsEditPieces(
            controls = controls,
            controlColumns = controlColumns,
            tileRows = tileRows,
            rowHeight = it.rowHeight,
            // The panel has the tiles of smaller pages as high as their width needs.
            tileHeight =
                if (it.circleCells) {
                    axQsGridCellWidth(it.paneWidth, tileColumns, spacing) / look.cellAspect
                } else {
                    it.rowHeight
                },
            showTileLabels = showTileLabels,
            foldedIds = foldedIds,
            mediaHeight = mediaHeight,
        )
    }
    val cells = axQsHalfCells(halfWidth, controlColumns, tileColumns)
    val cellPieces = pieces(cells)
    val pageCells = axQsPageCells(cells, controlColumns, availableHeight)
    val pagePieces = pieces(pageCells)
    val (dots, spaceBelow) =
        with(LocalDensity.current) {
            PagerDotsHeight.roundToPx() to
                QuickSettingsShade.Dimensions.VerticalPadding.roundToPx()
        }
    val hasTiles = cellPieces.size > cellPieces.groups.size
    return when {
        availableHeight <= 0 -> AxQsEditHalf(cells.paneWidth, emptyList())
        pageRows == null || !hasTiles ->
            // What scrolls is visible in the space below the panel too.
            AxQsEditHalf(
                cells.paneWidth,
                cellPieces.pageStarts(availableHeight + spaceBelow).take(1),
            )
        else -> {
            val rows = cellPieces.fittingTileRows(pageRows, availableHeight, dots)
            if (rows != null) AxQsEditHalf(cells.paneWidth, cellPieces.tilePageStarts(rows))
            else AxQsEditHalf(pageCells.paneWidth, pagePieces.pageStarts(availableHeight - dots))
        }
    }
}

/** Keeps the size of the cells while one of them is dragged. */
@Composable
private fun Dp.heldWhileDragging(listState: AxQsEditListState<AxEditGridValue>): Dp {
    val width = remember { arrayOfNulls<Dp>(1) }
    val result = width[0]?.takeIf { listState.dragInProgress } ?: this
    SideEffect { width[0] = result }
    return result
}

/**
 * The width of a pane with [cells], or less where the panel has the controls next to the tiles,
 * which limits the size of the cells.
 *
 * @param width the width that the panel has for both panes and the buttons
 */
@Composable
private fun axQsEditPaneWidth(
    width: Dp,
    cells: AxQsPaneCells,
    listState: AxQsEditListState<AxEditGridValue>,
    controlColumns: Int,
    tileColumns: Int,
    availableHeight: Int,
    showTileLabels: Boolean,
    foldedIds: Set<String>,
    mediaHeight: Dp,
    pageRows: Int?,
): Dp {
    val spacing = AxTileDefaults.TileSpacing * LocalTileScale.current
    val (controls, tiles) =
        listState.items.partition { it.section == AxQsGridSection.CONTROLS }
    val hasCard = controls.any { it.id == AxQsControl.TILES.id }
    val wideCells =
        axQsWideCells(
            width = width,
            controlItems = controls,
            controlColumns = controlColumns,
            tileItems = tiles.takeUnless { hasCard }.orEmpty(),
            tileCount = tiles.size,
            tileColumns = tileColumns,
            maxTileRows = pageRows,
            showTileLabels = showTileLabels,
            foldedIds = foldedIds,
            mediaHeight = mediaHeight,
            availableHeight = availableHeight,
        )
    val paneWidth =
        if (wideCells.isCut || controlColumns != tileColumns) cells.paneWidth
        else wideCells.cellWidth * controlColumns + spacing * (controlColumns - 1)
    return paneWidth.heldWhileDragging(listState)
}

/**
 * The controls and the tiles below them with the sizes and in the places that the panel has them
 * in, as one area to drag in.
 *
 * @param availableHeight the height that is visible of the panel
 * @param mediaHeight the height of the player that the panel has above the grid, or 0
 * @param pageStarts the [AxQsEditHalf.pageStarts] of a panel that has only the first pane. The
 *   second one then starts with what the panel has there, and lines show where that is.
 */
@Composable
private fun AxEditablePanes(
    listState: AxQsEditListState<AxEditGridValue>,
    controlColumns: Int,
    tileColumns: Int,
    paneWidth: Dp,
    availableHeight: Int,
    showTileLabels: Boolean,
    foldedIds: Set<String>,
    mediaHeight: Dp,
    pageStarts: List<Int>?,
    modifier: Modifier = Modifier,
    section: @Composable (AxQsGridSection, AxQsEditPanes?) -> Unit,
) {
    val look = LocalModularQsLook.current
    val scale = LocalTileScale.current
    val density = LocalDensity.current
    val spacing = AxTileDefaults.TileSpacing * scale
    val circleCells =
        useAxQsCircleCells(
            gridWidth = paneWidth,
            tileColumns = tileColumns,
            spacing = spacing,
            allowCircles = controlColumns == tileColumns,
        )
    // With circles both have the same columns.
    val rowHeight =
        if (circleCells) axQsGridCellWidth(paneWidth, tileColumns, spacing) / look.cellAspect
        else AxTileDefaults.TileHeight * scale
    val (rowPx, gapPx) = with(density) { rowHeight.roundToPx() to spacing.roundToPx() }
    fun height(rows: Int): Int = (rowPx * rows + gapPx * (rows - 1)).coerceAtLeast(0)
    val labelHeight = if (showTileLabels) look.localTileLabelHeight() else 0.dp
    val tileRowHeight = rowHeight + labelHeight
    val tileRowSpacing = look.tileRowGap(spacing, showTileLabels)
    val (tileRowPx, tileGapPx) =
        with(density) { tileRowHeight.roundToPx() to tileRowSpacing.roundToPx() }

    val dragging = listState.dragInProgress
    val controls = listState.items.filter { it.section == AxQsGridSection.CONTROLS }
    val tiles = listState.items.filter { it.section == AxQsGridSection.TILES }
    // Free rows to drop in.
    val controlRows = axQsGridRowCount(controls, controlColumns, null) + if (dragging) 1 else 0
    val tileRows =
        axQsGridRowCount(tiles, tileColumns, null).coerceAtLeast(if (dragging) 1 else 0)

    val pieces =
        axQsEditPieces(
            controls = controls,
            controlColumns = controlColumns,
            tileRows = tileRows,
            rowHeight = rowHeight,
            tileHeight = rowHeight,
            showTileLabels = showTileLabels,
            foldedIds = foldedIds,
            mediaHeight = mediaHeight,
        )
    val groups = pieces.groups
    val newCut =
        pageStarts.orEmpty().let { starts ->
            val index =
                when {
                    pageStarts == null -> pieces.paneCut(availableHeight)
                    else -> starts.firstOrNull() ?: pieces.size
                }
            val lines =
                starts.map {
                    if (it < groups.size) {
                        AxQsEditPageStart(AxQsGridSection.CONTROLS, groups.take(it).sum())
                    } else {
                        AxQsEditPageStart(AxQsGridSection.TILES, it - groups.size)
                    }
                }
            if (index < groups.size) AxQsEditCut(groups.take(index).sum(), 0, lines)
            else AxQsEditCut(Int.MAX_VALUE, index - groups.size, lines)
        }
    val lastCut = remember { arrayOfNulls<AxQsEditCut>(1) }
    // While dragging, rows only change their pane when an item would reach over the cut. The other
    // lines follow what is dragged.
    val cut =
        lastCut[0]
            ?.takeIf {
                dragging &&
                    (it.controlRow == Int.MAX_VALUE ||
                        it.controlRow in groups.runningFold(0, Int::plus))
            }
            ?.let { last ->
                val others = newCut.pageStarts.drop(1).filter { it.isAfter(last) }
                last.copy(pageStarts = last.pageStarts.take(1) + others)
            } ?: newCut
    SideEffect { lastCut[0] = cut }

    val startRows = minOf(cut.controlRow, controlRows)
    val endRows = controlRows - startRows
    fun below(rows: Int): Int = if (rows > 0) height(rows) + gapPx else 0
    // Names can end right above the next tiles, which leaves no room for a line.
    val lineSpace = (gapPx - tileGapPx).coerceAtLeast(0)
    val spacedRows =
        cut.pageStarts
            .drop(1)
            .filter { it.section == AxQsGridSection.TILES && it.row > cut.tileRow }
            .map { it.row }
    // In the middle of the gaps of the second pane.
    val lines =
        cut.pageStarts.drop(1).map {
            if (it.section == AxQsGridSection.CONTROLS) {
                below(it.row - startRows) - gapPx / 2f
            } else {
                val rows = it.row - cut.tileRow
                val space = spacedRows.count { row -> row <= it.row } * lineSpace
                val gap = if (rows > 0) tileGapPx + lineSpace else gapPx
                below(endRows) + (tileRowPx + tileGapPx) * rows + space - gap / 2f
            }
        }
    val hasDivider = cut.pageStarts.isNotEmpty()
    val lineColor = ModularQsColors.onPanel().copy(alpha = PAGE_LINE_ALPHA)
    Box(
        modifier.fillMaxWidth().drawBehind {
            if (!hasDivider) return@drawBehind
            val stroke = PageLineWidth.toPx()
            fun x(start: Float): Float =
                if (layoutDirection == LayoutDirection.Rtl) size.width - start else start
            val pane = paneWidth.toPx()
            val middle = x(pane + QsPaneSpacing.toPx() / 2)
            drawLine(lineColor, Offset(middle, 0f), Offset(middle, size.height), stroke)
            val from = x(pane + QsPaneSpacing.toPx())
            lines.forEach {
                drawLine(lineColor, Offset(from, it), Offset(x(size.width), it), stroke)
            }
        }
    ) {
        section(
            AxQsGridSection.CONTROLS,
            AxQsEditPanes(AxQsGridPanes(paneWidth, cut.controlRow, 0, 0), rowHeight, spacing),
        )
        section(
            AxQsGridSection.TILES,
            AxQsEditPanes(
                AxQsGridPanes(
                    width = paneWidth,
                    cutRow = cut.tileRow,
                    startTop = below(startRows),
                    endTop = below(endRows),
                    spacedRows = spacedRows,
                    extraSpace = lineSpace,
                ),
                tileRowHeight,
                tileRowSpacing,
                labelHeight,
            ),
        )
    }
}

@Composable
private fun AxEditableGridSection(
    section: AxQsGridSection,
    listState: AxQsEditListState<AxEditGridValue>,
    columns: Int,
    maxRows: Int?,
    rowHeight: Dp,
    spacing: Dp,
    animateItemBounds: Boolean,
    selectedId: String?,
    onSelected: (String?) -> Unit,
    onSave: () -> Unit,
    onSaveSpan: (String, AxQsSpan) -> Unit,
    onTransformSection:
        (AxQsGridItem<AxEditGridValue>, AxQsGridSection) -> AxQsGridItem<AxEditGridValue>?,
    controlPreview:
        @Composable (AxQsControl, AxQsSpan, Int, AxQsVerticalSliderStyle) -> Unit,
    verticalSliderStyle: (AxQsControl) -> AxQsVerticalSliderStyle,
    hapticFeedback: HapticFeedback,
    deselect: Modifier,
    panes: AxQsEditPanes? = null,
) {
    val items = listState.items.filter { it.section == section }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // In panes it is the panel itself, without a frame that would move it.
        val isFramed = section == AxQsGridSection.CONTROLS && panes == null
        val gridPadding = if (isFramed) EditGridPadding else 0.dp
        val availableWidth =
            panes?.grid?.width ?: (maxWidth - gridPadding * 2).coerceAtLeast(0.dp)
        val cellWidth = axQsGridCellWidth(availableWidth, columns, spacing)
        val measuredRowHeight = panes?.rowHeight ?: rowHeight
        val circleCells =
            panes == null &&
                useAxQsCircleCells(
                    gridWidth = availableWidth,
                    tileColumns = columns,
                    spacing = spacing,
                    allowCircles = true,
                )
        val contentRows = axQsGridRowCount(items, columns, maxRows)
        val extraDropRow =
            if (
                section == AxQsGridSection.CONTROLS &&
                    listState.dragInProgress &&
                    (maxRows == null || contentRows < maxRows)
            ) {
                1
            } else {
                0
            }
        val visibleRows =
            (contentRows + extraDropRow).coerceAtLeast(
                if (panes == null || listState.dragInProgress) 1 else 0
            )
        val gridBorder =
            if (isFramed) {
                Modifier.border(
                    width = 2.dp,
                    color = ModularQsColors.accentOnPanel(),
                    shape = RoundedCornerShape(EditGridCornerRadius),
                )
            } else {
                Modifier
            }
        Column(
            modifier =
                Modifier.fillMaxWidth()
                    .then(gridBorder)
                    .then(
                        if (panes == null) {
                            deselect.axQsDropTarget(
                                state = listState,
                                sectionAt = { section },
                                maxRows = maxRows,
                                sectionOf = { it.section },
                                transform = onTransformSection,
                                onDrop = onSave,
                            )
                        } else {
                            Modifier
                        }
                    )
                    .padding(gridPadding)
        ) {
            var resizingItemId by remember { mutableStateOf<String?>(null) }
            AxQsGrid(
                items = items,
                columns = columns,
                rowHeight = measuredRowHeight,
                spacing = spacing,
                rowSpacing = panes?.rowSpacing ?: spacing,
                maxRows = maxRows,
                minimumRows = visibleRows,
                squareCells = circleCells,
                animateItemBounds = animateItemBounds,
                staticItemId = listState.draggedId ?: resizingItemId,
                onItemBounds = { id, bounds -> listState.updateItemBounds(id, section, bounds) },
                onCells = { cells ->
                    if (section == AxQsGridSection.CONTROLS) {
                        listState.updateGridCells(section, cells)
                    }
                    listState.updateGridArea(section, cells)
                },
                panes = panes?.grid,
                modifier =
                    Modifier.fillMaxWidth().onGloballyPositioned {
                        listState.updateGridOrigin(section, it.positionInRoot())
                    },
            ) { item ->
                val isSelected = selectedId == item.id
                var itemSize by remember(item.id) { mutableStateOf(IntSize.Zero) }
                val moveEarlierLabel = axString("ax_qs_move_earlier", "Move earlier")
                val moveLaterLabel = axString("ax_qs_move_later", "Move later")
                val moveItem: (Int) -> Boolean = { delta ->
                    listState
                        .moveBy(item.id, delta) { it.section }
                        .also { moved -> if (moved) onSave() }
                }
                val removeItem = {
                    listState.remove(item.id)
                    onSave()
                    onSelected(null)
                }
                val value = item.value
                val canResize: (AxQsSpan) -> Boolean = { span ->
                    val spanAllowed =
                        when (value) {
                            is AxEditGridValue.Control -> value.control.isSpanAllowed(span, columns)
                            is AxEditGridValue.Tile ->
                                section == AxQsGridSection.CONTROLS &&
                                    span == span.coerceForControlTile(columns)
                        }
                    spanAllowed &&
                        canFitAxQsGridItems(
                            listState.items
                                .filter { it.section == AxQsGridSection.CONTROLS }
                                .map { current ->
                                    if (current.id == item.id) {
                                        current.copy(span = span)
                                    } else {
                                        current
                                    }
                                },
                            columns,
                            maxRows,
                        )
                }
                val resizeItem: (AxQsSpan) -> Unit = { span ->
                    if (canResize(span)) listState.update(item.id) { it.copy(span = span) }
                }
                val canResizeAfterRepack: (AxQsSpan) -> Boolean = { span ->
                    canFitAxQsGridItems(
                        listState.items
                            .filter { it.section == AxQsGridSection.CONTROLS }
                            .map { current ->
                                current.copy(
                                    span = if (current.id == item.id) span else current.span,
                                    position = null,
                                )
                            },
                        columns,
                        maxRows,
                    )
                }
                val repackControls = {
                    listState.repack(
                        listState.items
                            .filter { it.section == AxQsGridSection.CONTROLS }
                            .mapTo(mutableSetOf()) { it.id }
                    )
                }
                val finishResize: (AxQsSpan) -> Unit = { span ->
                    if (canResize(span)) {
                        onSaveSpan(item.id, span)
                        onSave()
                    }
                }
                val resizable = section == AxQsGridSection.CONTROLS && item.minSpan != item.maxSpan
                val tileState =
                    if (isSelected && resizable) TileState.Selected else TileState.Removable
                val sliderControl =
                    (value as? AxEditGridValue.Control)?.control?.takeIf { it.isSlider }
                val verticalSlider = sliderControl?.isVerticalSlider == true
                val controlStyle =
                    (value as? AxEditGridValue.Control)?.control?.let(verticalSliderStyle)
                        ?: AxQsVerticalSliderStyle.M3_EXPRESSIVE
                val selectionShape =
                    when (value) {
                        is AxEditGridValue.Tile ->
                            if (item.span.rows > 1) {
                                LocalModularQsLook.current.cardShape
                            } else {
                                LocalModularQsLook.current.pillShape
                            }
                        is AxEditGridValue.Control ->
                            axQsControlShape(value.control, item.span, controlStyle)
                    }
                val selectionColor =
                    if (sliderControl != null) {
                        Color.White
                    } else {
                        ModularQsColors.accentOnPanel()
                    }
                val sliderSelectionPadding =
                    if (sliderControl != null) {
                        val availableThickness =
                            if (verticalSlider) cellWidth else measuredRowHeight
                        val trackHeight =
                            axQsSliderTrackHeight(availableThickness, verticalSlider)
                        ((availableThickness - trackHeight) / 2 - SliderSelectionGap)
                            .coerceAtLeast(0.dp)
                    } else {
                        0.dp
                    }
                val selectionHorizontalPadding =
                    if (verticalSlider) sliderSelectionPadding else 0.dp
                val selectionVerticalPadding =
                    if (verticalSlider) 0.dp else sliderSelectionPadding
                val resizeHandle =
                    if (resizable) {
                        Modifier.axQsResizeHandle(
                            id = item.id,
                            span = { listState.item(item.id)?.span ?: item.span },
                            itemSize = { itemSize },
                            spacing = spacing,
                            resolveSpan = { startSpan, columnDelta, rowDelta ->
                                when (value) {
                                    is AxEditGridValue.Control ->
                                        value.control.resizeSpan(
                                            startSpan = startSpan,
                                            columnDelta = columnDelta,
                                            rowDelta = rowDelta,
                                            columns = columns,
                                        )
                                    is AxEditGridValue.Tile ->
                                        AxQsSpan(
                                            columns =
                                                (startSpan.columns + columnDelta).coerceIn(
                                                    item.minSpan.columns,
                                                    item.maxSpan.columns,
                                                ),
                                            rows =
                                                (startSpan.rows + rowDelta).coerceIn(
                                                    item.minSpan.rows,
                                                    item.maxSpan.rows,
                                                ),
                                        )
                                }
                            },
                            canResize = canResize,
                            onResizeStarted = {
                                resizingItemId = item.id
                                listState.beginResize()
                            },
                            onResizeStopped = {
                                resizingItemId = null
                                listState.endResize()
                            },
                            onResize = resizeItem,
                            onResizeFinished = finishResize,
                        )
                    } else {
                        Modifier
                    }
                val removeDescription =
                    stringResource(R.string.accessibility_qs_edit_remove_tile_action)
                val resizeDescription =
                    stringResource(R.string.accessibility_qs_edit_toggle_tile_size_action)

                val currentSelectedId by rememberUpdatedState(selectedId)
                val labelHeight = panes?.labelHeight ?: 0.dp
                if (labelHeight > 0.dp && value is AxEditGridValue.Tile) {
                    Box(
                        Modifier.fillMaxSize()
                            .wrapContentHeight(Alignment.Bottom)
                            .height(labelHeight),
                        contentAlignment = Alignment.Center,
                    ) {
                        AxTileGridLabelText(value.viewModel.label.text)
                    }
                }
                Box(
                    modifier =
                        // The handle counts cells, not the smaller items in them.
                        Modifier.padding(bottom = labelHeight)
                            .onSizeChanged { itemSize = it }
                            .inQsCell(item.span, (value as? AxEditGridValue.Control)?.control)
                            .fillMaxSize()
                            .pointerInput(item.id) {
                                awaitEachGesture {
                                    awaitFirstDown(
                                        requireUnconsumed = false,
                                        pass = PointerEventPass.Initial,
                                    )
                                    if (currentSelectedId != null && currentSelectedId != item.id) {
                                        onSelected(null)
                                    }
                                }
                            }
                ) {
                    if (listState.draggedId == item.id) {
                        Box(
                            Modifier.fillMaxSize()
                                .padding(
                                    horizontal = selectionHorizontalPadding,
                                    vertical = selectionVerticalPadding,
                                )
                                .border(
                                    width = 3.dp,
                                    color = selectionColor,
                                    shape = selectionShape,
                                )
                        )
                    } else {
                        AxInteractiveTileContainer(
                            tileState = tileState,
                            resizeHandleModifier = resizeHandle,
                            selectionColor = selectionColor,
                            selectionShape = selectionShape,
                            selectionHorizontalPadding = selectionHorizontalPadding,
                            selectionVerticalPadding = selectionVerticalPadding,
                            resizable = resizable,
                            modifier = Modifier.fillMaxSize(),
                            onRemoveClick = removeItem,
                            onResizeClick = {
                                if (resizable) {
                                    listState.item(item.id)?.let { current ->
                                        val nextSpan =
                                            if (sliderControl != null) {
                                                sliderControl.nextSpan(current.span, columns)
                                            } else {
                                                val width =
                                                    if (
                                                        current.span.columns <
                                                            current.maxSpan.columns
                                                    ) {
                                                        current.span.columns + 1
                                                    } else {
                                                        current.minSpan.columns
                                                    }
                                                current.span.copy(columns = width)
                                            }
                                        if (nextSpan != current.span && canResize(nextSpan)) {
                                            resizeItem(nextSpan)
                                            finishResize(nextSpan)
                                        }
                                    }
                                }
                            },
                            removeContentDescription = removeDescription,
                            resizeContentDescription = resizeDescription,
                        ) {
                            Box(
                                modifier =
                                    Modifier.fillMaxSize()
                                        .then(
                                            if (sliderControl != null) {
                                                Modifier
                                            } else {
                                                Modifier.clip(selectionShape)
                                            }
                                        )
                                        .axQsDragSource(
                                            id = item.id,
                                            state = listState,
                                            onDragStart = {
                                                onSelected(item.id)
                                                hapticFeedback.performHapticFeedback(
                                                    HapticFeedbackType.LongPress
                                                )
                                            },
                                        )
                                        .clickable { onSelected(item.id) }
                                        .semantics {
                                            customActions =
                                                listOf(
                                                    CustomAccessibilityAction(moveEarlierLabel) {
                                                        moveItem(-1)
                                                    },
                                                    CustomAccessibilityAction(moveLaterLabel) {
                                                        moveItem(1)
                                                    },
                                                )
                                        }
                            ) {
                                when (value) {
                                    is AxEditGridValue.Tile ->
                                        AxQsEditTile(
                                            tile = value.viewModel,
                                            span = item.span,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    is AxEditGridValue.Control ->
                                        controlPreview(
                                            value.control,
                                            item.span,
                                            columns,
                                            controlStyle,
                                        )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AxQsGridSettingsInline(
    controlLayout: AxQsGridLayout,
    tileLayout: AxQsGridLayout,
    viewModel: AxQsViewModel,
) {
    val colorScheme =
        MaterialTheme.colorScheme.copy(
            surfaceBright = Color.Transparent,
            primary = ModularQsColors.accentOnPanel(),
            onPrimary = ModularQsColors.contentOnAccent(),
        )
    MaterialTheme(colorScheme = colorScheme) {
        PreferenceGroup {
            item {
                SwitchPreference(
                    title = axString("ax_qs_show_tile_labels", "Show tile labels"),
                    checked = viewModel.showTileLabels(),
                    onCheckedChange = { viewModel.setTileLabels(it) },
                )
            }
            item { GridColumnSliderInline(layout = controlLayout, viewModel = viewModel) }
            item { GridColumnSliderInline(layout = tileLayout, viewModel = viewModel) }
        }
    }
}

@Composable
private fun GridColumnSliderInline(layout: AxQsGridLayout, viewModel: AxQsViewModel) {
    val label =
        when (layout.section) {
            AxQsGridSection.CONTROLS -> axString("ax_qs_control_grid_columns", "Control columns")
            AxQsGridSection.TILES -> axString("ax_qs_tile_grid_columns", "Tile columns")
        }
    GridSizeSliderInline(
        label = label,
        savedValue = viewModel.columns(layout),
        range = viewModel.columnRange(layout),
        onValueChangeFinished = { viewModel.setColumns(layout, it) },
    )
}

@Composable
private fun GridSizeSliderInline(
    label: String,
    savedValue: Int,
    range: IntRange,
    onValueChangeFinished: (Int) -> Unit,
) {
    var sliderValue by remember(savedValue, range) { mutableFloatStateOf(savedValue.toFloat()) }
    val selectedValue = sliderValue.roundToInt().coerceIn(range.first, range.last)
    SliderPreference(
        title = label,
        summary = "",
        value = sliderValue,
        onValueChange = { sliderValue = it },
        onValueChangeFinished = { onValueChangeFinished(selectedValue) },
        valueRange = range.first.toFloat()..range.last.toFloat(),
        steps = (range.last - range.first - 1).coerceAtLeast(0),
        displayValue = selectedValue.toString(),
    )
}

private val AxQsGridItem<AxEditGridValue>.section: AxQsGridSection
    get() = value.section

private fun AxEditGridValue.inSection(section: AxQsGridSection): AxEditGridValue {
    return when (this) {
        is AxEditGridValue.Tile -> copy(section = section)
        is AxEditGridValue.Control -> copy(section = section)
    }
}

private fun AxAddItem.toEditGridItem(
    columns: Int,
    section: AxQsGridSection,
): AxQsGridItem<AxEditGridValue> {
    return when (this) {
        is AxAddItem.Tile -> {
            val controlGrid = section == AxQsGridSection.CONTROLS
            AxQsGridItem(
                id = id,
                span = AxQsSpan.TileDefault,
                minSpan = if (controlGrid) AxQsSpan.ControlTileMin else AxQsSpan.TileDefault,
                maxSpan =
                    if (controlGrid) {
                        AxQsSpan.controlTileMax(columns)
                    } else {
                        AxQsSpan.TileDefault
                    },
                value = AxEditGridValue.Tile(viewModel, section),
            )
        }
        is AxAddItem.Control -> {
            val spans =
                if (section == AxQsGridSection.TILES) {
                    TileGridSpans
                } else {
                    control.spans(columns)
                }
            AxQsGridItem(
                id = id,
                span = spans.default,
                minSpan = spans.min,
                maxSpan = spans.max,
                value = AxEditGridValue.Control(control, section),
            )
        }
    }
}

private fun buildEditItems(
    currentTiles: List<EditTileViewModel>,
    layout: AxQsLayout,
    controlColumns: Int,
    tileColumns: Int,
    controlPositions: Map<String, AxQsGridPosition>,
    viewModel: AxQsViewModel,
): List<AxQsGridItem<AxEditGridValue>> {
    val values = LinkedHashMap<String, AxEditGridValue>()
    currentTiles.forEach {
        values[it.tileSpec.spec] = AxEditGridValue.Tile(it, AxQsGridSection.TILES)
    }
    AxQsControl.entries.forEach { control ->
        values[control.id] = AxEditGridValue.Control(control, AxQsGridSection.CONTROLS)
    }
    val controlIds =
        viewModel.orderedIds(
            layout = layout,
            section = AxQsGridSection.CONTROLS,
            availableIds = values.keys.toList(),
            defaultIds = currentTiles.map { it.tileSpec.spec },
        )
    val tileIds =
        viewModel.orderedIds(
            layout = layout,
            section = AxQsGridSection.TILES,
            availableIds =
                currentTiles.map { it.tileSpec.spec } +
                    AxQsControl.entries.filter { it.canUseTileGrid }.map(AxQsControl::id),
            defaultIds = currentTiles.map { it.tileSpec.spec },
        ).filterNot(controlIds.toSet()::contains)
    val controlItems: List<AxQsGridItem<AxEditGridValue>> =
        controlIds.map { id ->
            when (val value = values.getValue(id)) {
                is AxEditGridValue.Tile ->
                    AxQsGridItem<AxEditGridValue>(
                        id = id,
                        span =
                            viewModel
                                .span(id, AxQsSpan.TileDefault)
                                .coerceForControlTile(controlColumns),
                        minSpan = AxQsSpan.ControlTileMin,
                        maxSpan = AxQsSpan.controlTileMax(controlColumns),
                        value = value.inSection(AxQsGridSection.CONTROLS),
                        position = controlPositions[id],
                    )
                is AxEditGridValue.Control -> {
                    val spans = value.control.spans(controlColumns)
                    AxQsGridItem<AxEditGridValue>(
                        id = id,
                        span =
                            viewModel.span(id, spans.default).let {
                                value.control.coerceSpan(it, controlColumns)
                            },
                        minSpan = spans.min,
                        maxSpan = spans.max,
                        value = value.inSection(AxQsGridSection.CONTROLS),
                        position = controlPositions[id],
                    )
                }
            }
        }
    val tileItems: List<AxQsGridItem<AxEditGridValue>> =
        tileIds.map { id ->
            AxQsGridItem<AxEditGridValue>(
                id = id,
                span = AxQsSpan.TileDefault,
                minSpan = AxQsSpan.TileDefault,
                maxSpan = AxQsSpan.TileDefault,
                value = values.getValue(id).inSection(AxQsGridSection.TILES),
            )
        }
    val fittedControls = fitAxQsGridItems<AxEditGridValue>(controlItems, controlColumns, null)
    return fittedControls + tileItems
}

private val SliderSelectionGap = 4.dp
private val EditGridCornerRadius = 28.dp
private val EditGridPadding = 10.dp
private val TileGridSpans =
    AxQsControlSpans(AxQsSpan.TileDefault, AxQsSpan.TileDefault, AxQsSpan.TileDefault)
