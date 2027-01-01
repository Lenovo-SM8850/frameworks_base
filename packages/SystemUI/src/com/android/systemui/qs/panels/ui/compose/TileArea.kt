// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.ui.compose

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastForEachIndexed
import androidx.compose.ui.util.fastMap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.compose.gesture.NestedDraggable
import com.android.compose.gesture.nestedDraggable
import com.android.systemui.qs.panels.shared.model.AxQsControl
import com.android.systemui.qs.panels.shared.model.AxQsGridItem
import com.android.systemui.qs.panels.shared.model.AxQsGridValue
import com.android.systemui.qs.panels.shared.model.AxQsSpan
import com.android.systemui.qs.panels.ui.viewmodel.TileViewModel
import com.android.systemui.qs.shared.style.GlassFade
import com.android.systemui.res.R
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * Where the tiles of the area of [AxQsControl.TILES] go, in pixels. The area is [closedHeight] high
 * while it is closed and grows by [extraHeight] for the rows that do not fit then and for the names
 * under all of its tiles. `open` is how far it is open, from 0 to 1.
 */
internal class TileAreaMetrics(
    width: Float,
    val closedHeight: Float,
    val count: Int,
    val columns: Int,
    tileSize: Dp,
    tileGap: Dp,
    density: Density,
) {
    private val gap = with(density) { tileGap.toPx() }
    private val side = with(density) { TileAreaSide.toPx() }
    private val span = (width - side * 2).coerceAtLeast(0f)
    val labelWidth = span / columns

    /** The size of a tile where only the width limits it, with room left to the next one. */
    private val widest =
        with(density) { minOf(tileSize.toPx(), labelWidth - 4.dp.toPx()) }.coerceAtLeast(1f)

    val rows = (count + columns - 1) / columns
    val closedRows =
        ((closedHeight - with(density) { TileAreaEdge.toPx() } * 2 + gap) / (widest + gap))
            .toInt()
            .coerceAtLeast(1)

    /** Whether there are tiles that do not show while the area is closed. */
    val overflows = rows > closedRows
    val closedCount = minOf(count, closedRows * columns)

    /** The room above and below the tiles. The bar goes in the one below. */
    private val edge =
        with(density) { if (overflows) TileAreaBarEdge.toPx() else TileAreaEdge.toPx() }
    val tile =
        minOf(widest, (closedHeight - edge * 2 - gap * (closedRows - 1)) / closedRows)
            .coerceAtLeast(1f)

    /** The room between a tile and its name, and the one for the name with it. */
    val labelGap = ceil(with(density) { TileAreaLabelGap.toPx() })
    val labelRoom =
        labelGap + ceil(with(density) { TileAreaLabelLine.toPx() }) * TILE_AREA_LABEL_LINES

    private val pitch = tile + gap
    private val top = (closedHeight - tile * closedRows - gap * (closedRows - 1)) / 2
    /** The bottom of the tiles that show while the area is closed. */
    private val closedEnd = top + pitch * closedRows - gap

    val extraHeight = (rows - closedRows).coerceAtLeast(0) * pitch + rows * labelRoom
    val openHeight = closedHeight + extraHeight

    fun topOf(index: Int, open: Float): Float =
        top + index / columns * (pitch + labelRoom * open)

    /** The distance of the middle of a tile from the start edge. */
    fun middleOf(index: Int): Float = side + span * (index % columns + 0.5f) / columns

    /** How much of a tile shows. */
    fun shownAt(index: Int, open: Float): Float {
        if (index / columns < closedRows) return 1f
        return ((closedEnd + extraHeight * open - topOf(index, open)) / tile).coerceIn(0f, 1f)
    }
}

@Stable
internal class TileAreaState(initialOpen: Float = 0f) {
    /** How far the area is open, from 0 to 1. */
    val open = Animatable(initialOpen).apply { updateBounds(0f, 1f) }

    /** Whether anything that the closed area hides can be seen. */
    val isRevealing by derivedStateOf { open.value > 0f || open.targetValue > 0f }

    /** Changes when a card that showed the area is gone. */
    var cardsGone by mutableIntStateOf(0)

    /** Ends what a card that is gone left between open and closed. */
    suspend fun settle() {
        open.animateTo(if (open.targetValue > 0.5f) 1f else 0f)
    }
}

/**
 * The area in a grid with these [metrics].
 *
 * @param openable whether the user opens and closes it, or it stays as [state] has it
 */
internal class TileAreaPlace(
    val metrics: TileAreaMetrics,
    val state: TileAreaState,
    val openable: Boolean,
) {
    /** Makes the area in the grid as much higher as it is open. */
    val growth =
        AxQsGridGrowth(AxQsControl.TILES.id) {
            (state.open.value * metrics.extraHeight).roundToInt()
        }
}

/** The area closes when the panel does, which ends [listening], and with other [columns]. */
@Composable
internal fun rememberTileAreaState(columns: Int, listening: Boolean): TileAreaState {
    val state = remember(columns) { TileAreaState() }
    LaunchedEffect(state, listening) { if (!listening) state.open.snapTo(0f) }
    LaunchedEffect(state, state.cardsGone) { state.settle() }
    return state
}

/** The metrics of an area with [count] tiles that takes [span] cells of the grid. */
@Composable
internal fun rememberTileAreaMetrics(
    span: AxQsSpan,
    count: Int,
    cellWidth: Dp,
    rowHeight: Dp,
    spacing: Dp,
): TileAreaMetrics {
    val look = LocalModularQsLook.current
    val density = LocalDensity.current
    return remember(span, count, cellWidth, rowHeight, spacing, look, density) {
        tileAreaMetrics(span, count, cellWidth, rowHeight, spacing, look, density)
    }
}

internal fun tileAreaMetrics(
    span: AxQsSpan,
    count: Int,
    cellWidth: Dp,
    rowHeight: Dp,
    spacing: Dp,
    look: ModularQsLook,
    density: Density,
): TileAreaMetrics =
    with(density) {
        TileAreaMetrics(
            width = (cellWidth * span.columns + spacing * (span.columns - 1)).toPx(),
            // The same rounding as the grid.
            closedHeight =
                (rowHeight.roundToPx() * span.rows + spacing.roundToPx() * (span.rows - 1))
                    .toFloat(),
            count = count,
            columns = look.cardTileColumns,
            tileSize = look.cardTileSize,
            tileGap = look.cardTileGap,
            density = density,
        )
    }

/**
 * A card with the first of [items]. A pull down on it opens it in place with all of them and their
 * names, and a pull up closes it, as does a tap on the bar at its bottom. Pulls it has no use for
 * go on to the panel around it. While its bottom is out of sight, a pull up scrolls to it instead.
 *
 * @param openable whether it opens at all
 */
@Composable
internal fun TileArea(
    items: List<AxQsGridItem<AxQsGridValue>>,
    state: TileAreaState,
    metrics: TileAreaMetrics,
    openable: Boolean,
    listening: () -> Boolean,
    modifier: Modifier = Modifier,
    content: @Composable (AxQsGridItem<AxQsGridValue>) -> Unit,
) {
    val canOpen = openable && metrics.count > 0
    val scope = rememberCoroutineScope()
    DisposableEffect(state) { onDispose { state.cardsGone++ } }
    val currentMetrics by rememberUpdatedState(metrics)
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val flingVelocity = with(LocalDensity.current) { TileAreaFling.toPx() }
    val draggable =
        remember(state, scope, flingVelocity) {
            object : NestedDraggable {
                override fun shouldStartDrag(change: PointerInputChange): Boolean {
                    val amount = change.positionChange().y
                    return (amount > 0f && state.open.value < 1f) ||
                        (amount < 0f &&
                            state.open.value > 0f &&
                            coordinates?.isBottomVisible() != false)
                }

                override fun onDragStarted(
                    position: Offset,
                    sign: Float,
                    pointersDown: Int,
                    pointerType: PointerType?,
                ): NestedDraggable.Controller {
                    var at = state.open.value
                    return object : NestedDraggable.Controller {
                        override fun onDrag(delta: Float): Float {
                            val height = currentMetrics.extraHeight
                            val wanted = at + delta / height
                            at = wanted.coerceIn(0f, 1f)
                            val to = at
                            scope.launch { state.open.snapTo(to) }
                            return delta - (wanted - at) * height
                        }

                        override suspend fun onDragStopped(
                            velocity: Float,
                            awaitFling: suspend () -> Unit,
                        ): Float {
                            val opens =
                                if (abs(velocity) >= flingVelocity) velocity > 0f else at > 0.5f
                            // None for a card that is at the end the speed points to.
                            val used =
                                if (velocity > 0f && at >= 1f || velocity < 0f && at <= 0f) 0f
                                else velocity
                            scope.launch {
                                state.open.animateTo(
                                    if (opens) 1f else 0f,
                                    initialVelocity = used / currentMetrics.extraHeight,
                                )
                            }
                            return used
                        }
                    }
                }
            }
        }

    // Tiles that the closed area hides only listen while they can be seen.
    fun tilesOf(part: List<AxQsGridItem<AxQsGridValue>>): List<TileViewModel> =
        part.mapNotNull { (it.value as? AxQsGridValue.Tile)?.viewModel }
    TileListener(tilesOf(items.take(metrics.closedCount)), listening)
    key(state) {
        TileListener(tilesOf(items.drop(metrics.closedCount))) {
            listening() && state.isRevealing
        }
    }

    Box(
        modifier
            .fillMaxSize()
            .onPlaced { coordinates = it }
            .modularCard(LocalModularQsLook.current.cardShape)
            .nestedDraggable(
                draggable = draggable,
                orientation = Orientation.Vertical,
                enabled = canOpen,
                nestedDragsEnabled = false,
            )
    ) {
        TileAreaTiles(items, state, metrics, content)
        if (items.isEmpty()) {
            Text(
                text = stringResource(R.string.modular_qs_tiles_empty),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 24.dp),
            )
        }
        if (canOpen && metrics.overflows) {
            val opened by remember(state) { derivedStateOf { state.open.targetValue > 0.5f } }
            val name = stringResource(R.string.modular_qs_tiles)
            val description =
                stringResource(
                    if (opened) R.string.accessibility_quick_settings_power_menu_expanded
                    else R.string.accessibility_quick_settings_power_menu_collapsed
                )
            Box(
                Modifier.align(Alignment.BottomCenter)
                    .size(TileAreaBarTouchWidth, TileAreaBarTouchHeight)
                    .semantics {
                        contentDescription = name
                        stateDescription = description
                    }
                    .clickable(interactionSource = null, indication = null, role = Role.Button) {
                        scope.launch { state.open.animateTo(if (opened) 0f else 1f) }
                    }
            ) {
                Box(
                    Modifier.align(Alignment.BottomCenter)
                        .padding(bottom = 7.dp)
                        .size(30.dp, 3.dp)
                        .background(
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                            CircleShape,
                        )
                )
            }
        }
    }
}

/**
 * Lays the tiles out while the area opens. The rows that come in fade in at its bottom, as do the
 * names under the tiles. What the closed area hides is not composed while it is closed.
 */
@Composable
private fun TileAreaTiles(
    items: List<AxQsGridItem<AxQsGridValue>>,
    state: TileAreaState,
    metrics: TileAreaMetrics,
    content: @Composable (AxQsGridItem<AxQsGridValue>) -> Unit,
) {
    val revealing = state.isRevealing
    val composed = if (revealing) items else items.take(metrics.closedCount)
    val labelGap = with(LocalDensity.current) { metrics.labelGap.toDp() }
    Layout(
        contents =
            listOf(
                {
                    composed.fastForEachIndexed { index, item ->
                        key(item.id) {
                            Box(propagateMinConstraints = true) {
                                if (index < metrics.closedCount) {
                                    content(item)
                                } else {
                                    val shown =
                                        remember(state, metrics, index) {
                                            { metrics.shownAt(index, state.open.value) }
                                        }
                                    GlassFade(shown) {
                                        Box(
                                            Modifier.graphicsLayer { alpha = shown() },
                                            propagateMinConstraints = true,
                                        ) {
                                            content(item)
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
                {
                    if (revealing) {
                        items.fastForEachIndexed { index, item ->
                            key(item.id) {
                                Box(
                                    Modifier.graphicsLayer {
                                        val open = state.open.value
                                        alpha =
                                            ((open - 0.4f) / 0.6f).coerceIn(0f, 1f) *
                                                metrics.shownAt(index, open)
                                    }
                                ) {
                                    (item.value as? AxQsGridValue.Tile)?.let {
                                        TileAreaLabel(it.viewModel, labelGap)
                                    }
                                }
                            }
                        }
                    }
                },
            ),
        modifier = Modifier.fillMaxSize(),
    ) { (tiles, labels), constraints ->
        val size = metrics.tile.roundToInt()
        val tilePlaceables = tiles.fastMap { it.measure(Constraints.fixed(size, size)) }
        val labelWidth = metrics.labelWidth.roundToInt()
        val labelHeight = metrics.labelRoom.roundToInt()
        val labelPlaceables =
            labels.fastMap { it.measure(Constraints.fixed(labelWidth, labelHeight)) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            val open = state.open.value
            tilePlaceables.fastForEachIndexed { index, placeable ->
                // A row that is hidden cannot be touched or focused either.
                if (metrics.shownAt(index, open) <= 0f) return@fastForEachIndexed
                val middle = metrics.middleOf(index)
                val top = metrics.topOf(index, open)
                placeable.placeRelative(
                    (middle - metrics.tile / 2).roundToInt(),
                    top.roundToInt(),
                )
                labelPlaceables
                    .getOrNull(index)
                    ?.placeRelative(
                        (middle - metrics.labelWidth / 2).roundToInt(),
                        (top + metrics.tile).roundToInt(),
                    )
            }
        }
    }
}

/** Whether what scrolls around the area shows its bottom. */
private fun LayoutCoordinates.isBottomVisible(): Boolean {
    if (!isAttached) return true
    val bottom = localToWindow(Offset(0f, size.height.toFloat())).y
    // Not to miss it by a rounded pixel.
    return boundsInWindow().bottom >= bottom - 1f
}

/** The name under a tile of the open area. */
@Composable
private fun TileAreaLabel(tile: TileViewModel, topPadding: Dp) {
    val state by tile.state.collectAsStateWithLifecycle(initialValue = tile.currentState)
    Text(
        // Lets a line end after a hyphen, not only after one more letter that fits.
        text = state.label?.toString().orEmpty().replace("-", "-\u200B"),
        color = MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.labelSmall,
        lineHeight = TileAreaLabelLine,
        textAlign = TextAlign.Center,
        maxLines = TILE_AREA_LABEL_LINES,
        overflow = TextOverflow.Ellipsis,
        modifier =
            Modifier.fillMaxWidth()
                .padding(start = 2.dp, end = 2.dp, top = topPadding)
                // The tile says it already.
                .clearAndSetSemantics {},
    )
}

private val TileAreaSide = 8.dp
/** The least room above and below the tiles, without the bar and with it. */
private val TileAreaEdge = 8.dp
private val TileAreaBarEdge = 14.dp
private val TileAreaLabelGap = 6.dp
private val TileAreaLabelLine = 14.sp
private const val TILE_AREA_LABEL_LINES = 2
private val TileAreaFling = 300.dp
private val TileAreaBarTouchWidth = 40.dp
private val TileAreaBarTouchHeight = 33.dp
