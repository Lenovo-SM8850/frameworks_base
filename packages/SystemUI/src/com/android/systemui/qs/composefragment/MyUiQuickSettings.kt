/*
 * Copyright (C) 2026 The PenguinOS Project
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

package com.android.systemui.qs.composefragment

import android.content.res.Configuration
import android.service.quicksettings.Tile
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Arrangement.spacedBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.settingslib.volume.domain.interactor.AudioVolumeInteractor
import com.android.systemui.brightness.ui.viewmodel.BrightnessSliderViewModel
import com.android.systemui.media.remedia.ui.compose.MediaUiBehavior
import com.android.systemui.media.remedia.ui.viewmodel.MediaViewModel
import com.android.systemui.common.ui.compose.PagerDots
import com.android.systemui.qs.panels.domain.interactor.QSPaginatedRowsInteractor
import com.android.systemui.qs.panels.ui.compose.TileListener
import com.android.systemui.qs.panels.ui.compose.infinitegrid.SmallTileContent
import com.android.systemui.qs.panels.ui.compose.VerticalBrightnessSlider
import com.android.systemui.qs.panels.ui.compose.VerticalVolumeSlider
import com.android.systemui.qs.panels.ui.viewmodel.TileViewModel
import com.android.systemui.qs.shared.style.glassPress
import com.android.systemui.qs.shared.style.glassRim

internal val LocalMyUiInteractive = compositionLocalOf { true }
private val LocalMyUiScale = compositionLocalOf { 1f }

@Composable
private fun Modifier.myUiClickable(onClick: () -> Unit, onLongClick: () -> Unit): Modifier =
    if (LocalMyUiInteractive.current) {
        combinedClickable(onClick = onClick, onLongClick = onLongClick)
    } else {
        this
    }

private val CardSpecs = listOf("internet", "wifi", "cell", "bt")

/** The tiles of the connectivity card: the first three of [CardSpecs] that are present. */
internal fun myUiPinnedSpecs(present: List<String>): Set<String> =
    CardSpecs.filter { it in present }.take(3).toSet()

internal const val MyUiTileAspect = 1f

internal const val MyUiGridRows = 3
/** Measured from the MyUI 6 grid; equals 18 dp on a 412 dp phone. */
internal const val MyUiGapRatio = 0.22f
private const val MyUiDefaultColumns = 4
private const val MyUiMinColumns = 3
private const val MYUI_UNMEASURED_PX = -1
private val MyUiPagerDotsHeight = 6.dp

// 412 dp phone with 16 dp horizontal margins gives 81.5 dp tiles; keep phones at 1x and cap
// large-screen growth so icons and labels stay balanced inside stretched tiles.
private val MyUiBaselineTileWidth = 82.dp
private const val MyUiMaxContentScale = 1.5f

private val CardCorner = 22.dp
private val CardVerticalPadding = 6.dp
private val CardRowIcon = 40.dp
private val CardRowGlyph = 22.dp
private val CardRowHorizontalPadding = 12.dp
private val CardRowVerticalPadding = 6.dp
private val CardRowSpacing = 12.dp
private val TileCorner = 22.dp
private val TilePadding = 8.dp
private val TileContentSpacing = 8.dp
private val TileGlyph = 26.dp

private data class MyUiGridMetrics(val tileWidth: Dp, val gap: Dp)

private fun myUiGridMetrics(width: Dp, columns: Int): MyUiGridMetrics {
    val safeColumns = columns.coerceAtLeast(1)
    val tileWidth =
        if (width.value.isFinite() && width > 0.dp) {
            width / (safeColumns + (safeColumns - 1) * MyUiGapRatio)
        } else {
            0.dp
        }
    return MyUiGridMetrics(tileWidth = tileWidth, gap = tileWidth * MyUiGapRatio)
}

private fun myUiContentScale(tileWidth: Dp): Float =
    (if (tileWidth.value.isFinite()) tileWidth.value / MyUiBaselineTileWidth.value else 1f)
        .coerceIn(1f, MyUiMaxContentScale)

private fun TextStyle.scaled(factor: Float): TextStyle =
    if (factor == 1f) {
        this
    } else {
        copy(
            fontSize = if (fontSize.isSpecified) fontSize * factor else fontSize,
            lineHeight = if (lineHeight.isSpecified) lineHeight * factor else lineHeight,
        )
    }

@Composable
fun MyUiConnectivityCard(tiles: List<TileViewModel>, modifier: Modifier = Modifier) {
    val bySpec = remember(tiles) { tiles.associateBy { it.spec.spec } }
    val rows = remember(bySpec) { CardSpecs.mapNotNull { bySpec[it] }.take(3) }
    if (rows.isEmpty()) return

    var listening by remember { mutableStateOf(false) }
    LifecycleStartEffect(Unit) {
        listening = true
        onStopOrDispose { listening = false }
    }
    TileListener(rows) { listening }

    val scale = LocalMyUiScale.current
    val cardShape = RoundedCornerShape(CardCorner * scale)
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .clip(cardShape)
                .background(glassSurface())
                .glassRim(cardShape)
                .padding(vertical = CardVerticalPadding * scale),
        verticalArrangement = Arrangement.SpaceEvenly,
    ) {
        rows.forEach { MyUiCardRow(it, scale) }
    }
}

@Composable
private fun MyUiCardRow(tile: TileViewModel, scale: Float) {
    val (uiState, icon) = rememberTileState(tile)
    val active = uiState.visualState == Tile.STATE_ACTIVE
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .myUiClickable(
                    onClick = { tile.primaryAction(uiState) },
                    onLongClick = { tile.detailsOrSettings(uiState) },
                )
                .padding(
                    horizontal = CardRowHorizontalPadding * scale,
                    vertical = CardRowVerticalPadding * scale,
                ),
        horizontalArrangement = spacedBy(CardRowSpacing * scale),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier.size(CardRowIcon * scale)
                    .clip(CircleShape)
                    .background(
                        if (active) MaterialTheme.colorScheme.inverseSurface
                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
                    ),
            contentAlignment = Alignment.Center,
        ) {
            SmallTileContent(
                iconProvider = { icon },
                color = if (active) activeContent() else MaterialTheme.colorScheme.onSurface,
                size = { CardRowGlyph * scale },
            )
        }
        Column {
            Text(
                text = uiState.label,
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.titleSmall.scaled(scale),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = uiState.secondaryLabel.ifBlank { if (active) "On" else "Off" },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall.scaled(scale),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun activeContent(): Color =
    colorResource(
        if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) {
            android.R.color.system_primary_light
        } else {
            android.R.color.system_primary_dark
        }
    )

@Composable
fun MyUiCardSpecs(tiles: List<TileViewModel>): Set<com.android.systemui.qs.pipeline.shared.TileSpec> {
    val bySpec = remember(tiles) { tiles.associateBy { it.spec.spec } }
    return remember(bySpec) { CardSpecs.mapNotNull { bySpec[it]?.spec }.take(3).toSet() }
}

@Composable
fun MyUiTile(tile: TileViewModel, modifier: Modifier = Modifier) {
    val (uiState, icon) = rememberTileState(tile)
    val active = uiState.visualState == Tile.STATE_ACTIVE
    val content = if (active) activeContent() else MaterialTheme.colorScheme.onSurface
    val scale = LocalMyUiScale.current
    val tileShape = RoundedCornerShape(TileCorner * scale)
    Column(
        modifier =
            modifier
                .aspectRatio(MyUiTileAspect)
                .glassPress()
                .clip(tileShape)
                .background(
                    if (active) MaterialTheme.colorScheme.inverseSurface else glassSurface()
                )
                .glassRim(tileShape)
                .myUiClickable(
                    onClick = { tile.primaryAction(uiState) },
                    onLongClick = { tile.detailsOrSettings(uiState) },
                )
                .padding(TilePadding * scale),
        verticalArrangement = spacedBy(TileContentSpacing * scale, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SmallTileContent(iconProvider = { icon }, color = content, size = { TileGlyph * scale })
        Text(
            text = uiState.label,
            color = content,
            style = MaterialTheme.typography.labelSmall.scaled(scale),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun MyUiTileGrid(
    tiles: List<TileViewModel>,
    columns: Int,
    gap: Dp = Dp.Unspecified,
    modifier: Modifier = Modifier,
    rows: Int = MyUiGridRows,
    availableHeightPx: Int = MYUI_UNMEASURED_PX,
    rowsInteractor: QSPaginatedRowsInteractor? = null,
) {
    if (tiles.isEmpty()) return
    var listening by remember { mutableStateOf(false) }
    LifecycleStartEffect(Unit) {
        listening = true
        onStopOrDispose { listening = false }
    }
    TileListener(tiles) { listening }

    val storedRows = rowsInteractor?.rows?.collectAsStateWithLifecycle()?.value ?: rows
    val isRowsSet = rowsInteractor?.isRowsSet?.collectAsStateWithLifecycle()?.value ?: false
    val isLandscape =
        LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val density = LocalDensity.current
    val safeColumns = columns.coerceAtLeast(1)

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val metrics = myUiGridMetrics(maxWidth, safeColumns)
        val effectiveGap = if (gap.isSpecified) gap else metrics.gap
        val tileWidth =
            if (gap.isSpecified) {
                (maxWidth - effectiveGap * (safeColumns - 1)) / safeColumns
            } else {
                metrics.tileWidth
            }
        val tileHeightPx = with(density) { (tileWidth / MyUiTileAspect).roundToPx() }
        val gapPx = with(density) { effectiveGap.roundToPx() }
        val pagerDotsHeightPx = with(density) { MyUiPagerDotsHeight.roundToPx() }
        val fittedRows =
            if (availableHeightPx >= 0 && tileHeightPx > 0) {
                val step = tileHeightPx + gapPx
                if (step > 0) {
                    val withoutDots = ((availableHeightPx + gapPx) / step).coerceAtLeast(1)
                    if (tiles.size <= safeColumns * withoutDots) {
                        withoutDots
                    } else {
                        ((availableHeightPx - pagerDotsHeightPx) / step).coerceAtLeast(1)
                    }
                } else {
                    0
                }
            } else {
                0
            }
        LaunchedEffect(rowsInteractor, fittedRows, isLandscape) {
            if (rowsInteractor != null && fittedRows > 0) {
                rowsInteractor.recordFitRows(fittedRows, isLandscape)
            }
        }
        val effectiveRows =
            when {
                fittedRows <= 0 -> rows.coerceAtLeast(1)
                isRowsSet -> minOf(storedRows, fittedRows).coerceAtLeast(1)
                else -> fittedRows
            }
        val pages =
            remember(tiles, safeColumns, effectiveRows) {
                tiles.chunked(safeColumns * effectiveRows)
            }
        CompositionLocalProvider(LocalMyUiScale provides myUiContentScale(tileWidth)) {
            if (pages.size == 1) {
                MyUiTilePage(pages[0], safeColumns, effectiveGap, effectiveRows)
            } else {
                val pagerState = rememberPagerState(0) { pages.size }
                LaunchedEffect(pagerState, listening) {
                    if (!listening) pagerState.scrollToPage(0)
                }
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = spacedBy(effectiveGap),
                ) {
                    HorizontalPager(state = pagerState, pageSpacing = effectiveGap) { page ->
                        MyUiTilePage(pages[page], safeColumns, effectiveGap, effectiveRows)
                    }
                    PagerDots(
                        pagerState = pagerState,
                        activeColor = MaterialTheme.colorScheme.onSurface,
                        nonActiveColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                }
            }
        }
    }
}

@Composable
private fun MyUiTilePage(
    tiles: List<TileViewModel>,
    columns: Int,
    gap: Dp,
    rows: Int,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = spacedBy(gap)) {
        val filled = tiles.chunked(columns)
        repeat(rows) { index ->
            val row = filled.getOrNull(index).orEmpty()
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = spacedBy(gap)) {
                row.forEach { tile -> MyUiTile(tile, Modifier.weight(1f)) }
                repeat(columns - row.size) {
                    Box(Modifier.weight(1f).aspectRatio(MyUiTileAspect))
                }
            }
        }
    }
}

internal val MyUiSliderCorner = 22.dp

/**
 * The top of the MyUI panel: the connectivity card with the volume and brightness sliders, and the
 * media card under them. The collapsed shade shows the same header. The two sliders take one grid
 * column each over the last two columns; the connectivity card spans the remaining columns.
 */
@Composable
internal fun MyUiHeader(
    tiles: List<TileViewModel>,
    brightnessViewModel: BrightnessSliderViewModel,
    audioVolumeInteractor: AudioVolumeInteractor,
    mediaViewModelFactory: MediaViewModel.Factory,
    mediaBehavior: MediaUiBehavior,
    showMedia: Boolean,
    modifier: Modifier = Modifier,
    interactive: Boolean = true,
    columns: Int = MyUiDefaultColumns,
) {
    val safeColumns = columns.coerceAtLeast(MyUiMinColumns)
    CompositionLocalProvider(LocalMyUiInteractive provides interactive) {
        BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
            val (tileWidth, gap) = myUiGridMetrics(maxWidth, safeColumns)
            val headerHeight = tileWidth / MyUiTileAspect * 2 + gap
            val scale = myUiContentScale(tileWidth)
            val sliderCorner = MyUiSliderCorner * scale
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = spacedBy(gap)) {
                CompositionLocalProvider(LocalMyUiScale provides scale) {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(headerHeight),
                        horizontalArrangement = spacedBy(gap),
                    ) {
                        Box(Modifier.weight(1f)) { MyUiConnectivityCard(tiles) }
                        VerticalVolumeSlider(
                            audioVolumeInteractor,
                            width = tileWidth,
                            corner = sliderCorner,
                            iconScale = scale,
                        )
                        VerticalBrightnessSlider(
                            brightnessViewModel,
                            width = tileWidth,
                            corner = sliderCorner,
                            iconScale = scale,
                        )
                    }
                }
                if (showMedia) {
                    MyUiMediaCard(
                        viewModelFactory = mediaViewModelFactory,
                        behavior = mediaBehavior,
                        interactive = interactive,
                    )
                }
            }
        }
    }
}

/**
 * The MyUI panel: the header, and the rest of the tiles in a grid of [columns] columns. With
 * [showHeader] false the header is drawn by the caller, as one that stays on screen while the
 * panel collapses, and only the tiles under it are drawn here.
 */
@Composable
internal fun MyUiQuickSettingsLayout(
    tiles: List<TileViewModel>,
    brightnessViewModel: BrightnessSliderViewModel,
    audioVolumeInteractor: AudioVolumeInteractor,
    mediaViewModelFactory: MediaViewModel.Factory,
    mediaBehavior: MediaUiBehavior,
    showMedia: Boolean,
    modifier: Modifier = Modifier,
    interactive: Boolean = true,
    showHeader: Boolean = true,
    columns: Int = MyUiDefaultColumns,
    availableHeightPx: Int = MYUI_UNMEASURED_PX,
    rowsInteractor: QSPaginatedRowsInteractor? = null,
) {
    val safeColumns = columns.coerceAtLeast(MyUiMinColumns)
    val density = LocalDensity.current
    var headerHeightPx by remember { mutableIntStateOf(MYUI_UNMEASURED_PX) }
    val cardSpecs = MyUiCardSpecs(tiles)
    val gridTiles = remember(tiles, cardSpecs) { tiles.filterNot { it.spec in cardSpecs } }
    CompositionLocalProvider(LocalMyUiInteractive provides interactive) {
        BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
            val (_, gap) = myUiGridMetrics(maxWidth, safeColumns)
            val gapPx = with(density) { gap.roundToPx() }
            val gridAvailableHeightPx =
                if (availableHeightPx < 0) {
                    MYUI_UNMEASURED_PX
                } else if (showHeader) {
                    if (headerHeightPx >= 0) {
                        (availableHeightPx - headerHeightPx - gapPx).coerceAtLeast(0)
                    } else {
                        MYUI_UNMEASURED_PX
                    }
                } else {
                    (availableHeightPx - gapPx).coerceAtLeast(0)
                }
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = spacedBy(gap)) {
                if (showHeader) {
                    MyUiHeader(
                        tiles = tiles,
                        brightnessViewModel = brightnessViewModel,
                        audioVolumeInteractor = audioVolumeInteractor,
                        mediaViewModelFactory = mediaViewModelFactory,
                        mediaBehavior = mediaBehavior,
                        showMedia = showMedia,
                        modifier = Modifier.onSizeChanged { headerHeightPx = it.height },
                        interactive = interactive,
                        columns = safeColumns,
                    )
                }
                MyUiTileGrid(
                    tiles = gridTiles,
                    columns = safeColumns,
                    modifier = Modifier.padding(top = if (showHeader) 0.dp else gap),
                    availableHeightPx = gridAvailableHeightPx,
                    rowsInteractor = rowsInteractor,
                )
            }
        }
    }
}
