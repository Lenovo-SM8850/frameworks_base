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

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Vibrator
import android.service.quicksettings.Tile
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement.spacedBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.Icon as MaterialIcon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastMap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import com.android.compose.animation.scene.ContentScope
import com.android.systemui.brightness.domain.model.GammaBrightness
import com.android.systemui.brightness.ui.viewmodel.BrightnessSliderViewModel
import com.android.systemui.brightness.ui.viewmodel.Drag
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.grid.ui.compose.VerticalSpannedGrid
import com.android.systemui.media.remedia.ui.compose.MediaUiBehavior
import com.android.systemui.media.remedia.ui.viewmodel.MediaViewModel
import com.android.systemui.qs.composefragment.ui.GridAnchor
import com.android.systemui.qs.panels.ui.compose.TileListener
import com.android.systemui.qs.panels.ui.compose.qsTileColumnSpacing
import com.android.systemui.qs.panels.ui.compose.qsTileRowSpacing
import com.android.systemui.qs.panels.ui.compose.infinitegrid.CommonTileDefaults
import com.android.systemui.qs.panels.ui.compose.infinitegrid.SmallTileContent
import com.android.systemui.qs.panels.ui.compose.infinitegrid.rememberQSPanelStyle
import com.android.systemui.qs.panels.ui.compose.infinitegrid.verticalSquish
import com.android.systemui.qs.panels.ui.viewmodel.QuickQuickSettingsViewModel
import com.android.systemui.qs.panels.ui.viewmodel.TileViewModel
import com.android.systemui.qs.shared.style.LiquidGlassControl
import com.android.systemui.qs.shared.style.LocalGlassBlurAlpha
import com.android.systemui.qs.shared.style.glassPress
import com.android.systemui.qs.shared.style.glassRim
import com.android.systemui.qs.shared.style.liquidGlassOn
import com.android.systemui.qs.shared.ui.QuickSettings.Elements.toElementKey
import com.android.systemui.res.R
import com.android.systemui.util.policy.PolicyRestriction
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

val OneUiGap = 12.dp
private val OneUiPillHeight = 80.dp
private val OneUiPillCorner = 40.dp
private val OneUiCardCorner = 36.dp
private val OneUiToggleSize = 58.dp
internal val OneUiSliderHeight = 72.dp
private val OneUiDiscInPill = 52.dp
private val OneUiQqsDiscInset = 8.dp
private const val OneUiToggleColumns = 4
private const val OneUiToggleRows = 2

private val WifiSpecs = listOf("wifi", "internet")
private const val BluetoothSpec = "bt"
private const val DarkModeSpec = "dark"

/**
 * The specs of the round toggles card: every tile but the three the panel places by themselves,
 * Wi-Fi, Bluetooth and dark mode, and the large tiles, which are drawn as pills.
 */
internal fun oneUiToggleSpecs(present: List<String>, largeSpecs: Set<String>): List<String> {
    val placed = oneUiPinnedSpecs(present)
    return present.filter { it !in placed && it !in largeSpecs }
}

/** The tiles the panel places by themselves: Wi-Fi, Bluetooth and dark mode. */
internal fun oneUiPinnedSpecs(present: List<String>): Set<String> = buildSet {
    WifiSpecs.firstOrNull { it in present }?.let(::add)
    if (BluetoothSpec in present) add(BluetoothSpec)
    if (DarkModeSpec in present) add(DarkModeSpec)
}

@Composable
@ReadOnlyComposable
private fun oneUiOff(): Color =
    if (liquidGlassOn) LiquidGlassControl else Color.Black.copy(alpha = 0.18f)

@Composable
private fun Modifier.oneUiCard(corner: Dp = OneUiCardCorner): Modifier =
    clip(RoundedCornerShape(corner)).background(glassSurface()).glassRim(RoundedCornerShape(corner))

@Composable
private fun ListenTo(tiles: List<TileViewModel>) {
    var listening by remember { mutableStateOf(false) }
    LifecycleStartEffect(Unit) {
        listening = true
        onStopOrDispose { listening = false }
    }
    TileListener(tiles) { listening }
}

@Composable
fun OneUiQuickSettingsPanel(
    tiles: List<TileViewModel>,
    largeTileSpecs: Set<String>,
    brightness: @Composable () -> Unit,
    mediaViewModelFactory: MediaViewModel.Factory,
    mediaBehavior: MediaUiBehavior,
    showMedia: Boolean,
    resume: Runnable?,
    onOutput: () -> Unit,
    modifier: Modifier = Modifier,
    interactive: Boolean = true,
) {
    val bySpec = remember(tiles) { tiles.associateBy { it.spec.spec } }
    val wifi = WifiSpecs.firstNotNullOfOrNull { bySpec[it] }
    val bluetooth = bySpec[BluetoothSpec]
    val darkMode = bySpec[DarkModeSpec]
    val placed = remember(wifi, bluetooth, darkMode) { setOfNotNull(wifi, bluetooth, darkMode) }
    val rest = remember(tiles, placed) { tiles.filterNot { it in placed } }
    val toggles = remember(rest, largeTileSpecs) { rest.filterNot { it.spec.spec in largeTileSpecs } }
    val pills = remember(rest, largeTileSpecs) { rest.filter { it.spec.spec in largeTileSpecs } }
    ListenTo(tiles)

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = spacedBy(OneUiGap)) {
        if (wifi != null || bluetooth != null) {
            Row(horizontalArrangement = spacedBy(OneUiGap)) {
                listOfNotNull(wifi, bluetooth).forEach {
                    OneUiPill(it, Modifier.weight(1f).height(OneUiPillHeight))
                }
                if (wifi == null || bluetooth == null) Box(Modifier.weight(1f))
            }
        }
        if (toggles.isNotEmpty()) OneUiTogglesCard(toggles, interactive = interactive)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = spacedBy(OneUiGap)) {
            Box(Modifier.weight(1f).height(OneUiSliderHeight)) { brightness() }
            darkMode?.let { OneUiRoundControl(it, OneUiSliderHeight) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = spacedBy(OneUiGap)) {
            OneUiMediaVolumeSlider(Modifier.weight(1f).height(OneUiSliderHeight))
            OneUiSoundModeButton(OneUiSliderHeight)
        }
        if (showMedia) {
            OneUiMediaCard(
                mediaViewModelFactory,
                mediaBehavior,
                interactive = interactive,
                empty = { OneUiIdleMedia(resume, onOutput, interactive) },
            )
        } else {
            OneUiIdleMedia(resume, onOutput, interactive)
        }
        pills.chunked(2).forEach { row ->
            Row(horizontalArrangement = spacedBy(OneUiGap)) {
                row.forEach { OneUiPill(it, Modifier.weight(1f).height(OneUiPillHeight)) }
                if (row.size == 1) Box(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun OneUiPill(
    tile: TileViewModel,
    modifier: Modifier = Modifier,
    discSize: Dp = OneUiDiscInPill,
) {
    val (uiState, icon) = rememberTileState(tile)
    val active = uiState.visualState == Tile.STATE_ACTIVE
    Row(
        modifier =
            modifier
                .glassPress()
                .oneUiCard(OneUiPillCorner)
                .combinedClickable(
                    onClick = { tile.primaryAction(uiState) },
                    onLongClick = { tile.detailsOrSettings(uiState) },
                )
                .padding(start = 12.dp, end = 16.dp),
        horizontalArrangement = spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OneUiDisc(icon, active, discSize)
        Column(Modifier.weight(1f)) {
            Text(
                text = uiState.label,
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (uiState.secondaryLabel.isNotBlank()) {
                Text(
                    text = uiState.secondaryLabel,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun OneUiDisc(icon: Icon, active: Boolean, size: Dp) {
    val background by
        animateColorAsState(
            if (active) Color.White else oneUiOff(),
            label = "OneUiDisc",
        )
    Box(
        modifier =
            Modifier.size(size)
                .clip(CircleShape)
                .background(background)
                .glassRim(CircleShape, if (active) 0.7f else 1f),
        contentAlignment = Alignment.Center,
    ) {
        SmallTileContent(
            iconProvider = { icon },
            color = if (active) Color(0xFF1C1B1F) else Color.White,
            size = { size * 0.46f },
        )
    }
}

@Composable
private fun OneUiTogglesCard(
    tiles: List<TileViewModel>,
    modifier: Modifier = Modifier,
    interactive: Boolean = true,
) {
    val totalRows = (tiles.size + OneUiToggleColumns - 1) / OneUiToggleColumns
    val height = LocalConfiguration.current.screenHeightDp.dp
    val limit = ((height - 280.dp) / (OneUiToggleSize + 12.dp)).toInt()
    val expandedRows = minOf(totalRows, limit.coerceIn(OneUiToggleRows + 1, 5))
    val canExpand = expandedRows > OneUiToggleRows
    var expanded by remember(canExpand) { mutableStateOf(false) }
    var anchor by remember { mutableIntStateOf(0) }
    val rows = if (expanded) expandedRows else OneUiToggleRows
    val toggleSize = OneUiToggleSize
    ListenTo(tiles)
    val perPage = OneUiToggleColumns * rows
    val pages = remember(tiles, perPage) { tiles.chunked(perPage).ifEmpty { listOf(emptyList()) } }
    val pagerState =
        key(rows) {
            rememberPagerState(initialPage = (anchor / perPage).coerceAtMost(pages.lastIndex)) {
                pages.size
            }
        }
    Box(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier =
            Modifier.fillMaxWidth()
                .oneUiCard()
                .animateContentSize()
                .padding(top = 14.dp, bottom = if (canExpand) 0.dp else 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = spacedBy(8.dp),
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = interactive,
                modifier = Modifier.fillMaxWidth(),
            ) { page ->
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                    verticalArrangement = spacedBy(12.dp),
                ) {
                    pages[page].chunked(OneUiToggleColumns).let { chunks ->
                        chunks + List(rows - chunks.size) { emptyList() }
                    }.forEach { row ->
                        Row(modifier = Modifier.fillMaxWidth().height(toggleSize)) {
                            row.forEach { tile ->
                                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                    OneUiToggle(tile, toggleSize, interactive)
                                }
                            }
                            repeat(OneUiToggleColumns - row.size) { Box(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            if (pages.size > 1) {
                Row(horizontalArrangement = spacedBy(4.dp)) {
                    repeat(pages.size) { index ->
                        val current = index == pagerState.currentPage
                        Box(
                            Modifier.width(if (current) 20.dp else 6.dp)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(
                                    MaterialTheme.colorScheme.onSurface.copy(
                                        alpha = if (current) 0.6f else 0.25f,
                                    ),
                                ),
                        )
                    }
                }
            }
            if (canExpand) {
                val action =
                    stringResource(
                        if (expanded) {
                            R.string.accessibility_collapse_group
                        } else {
                            R.string.accessibility_expand_group
                        },
                    )
                Box(
                    modifier =
                    Modifier.size(88.dp, 48.dp)
                        .clip(CircleShape)
                        .semantics { contentDescription = action }
                        .clickable(enabled = interactive, role = Role.Button) {
                            if (anchor / perPage != pagerState.currentPage || anchor >= tiles.size) {
                                anchor = pagerState.currentPage * perPage
                            }
                            expanded = !expanded
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    val tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                    val bend by animateFloatAsState(if (expanded) -1f else 1f, label = "handle")
                    Canvas(Modifier.size(32.dp, 10.dp)) {
                        val tip = center.copy(y = center.y + bend * 2.dp.toPx())
                        val y = center.y - bend * 2.dp.toPx()
                        drawLine(tint, Offset(0f, y), tip, 3.dp.toPx(), StrokeCap.Round)
                        drawLine(tint, tip, Offset(size.width, y), 3.dp.toPx(), StrokeCap.Round)
                    }
                }
            }
        }
        if (tiles.isEmpty()) {
            Text(
                text = stringResource(R.string.oneui_toggles_empty),
                color = Color.White.copy(alpha = 0.75f),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 24.dp),
            )
        }
    }
}

@Composable
private fun OneUiToggle(tile: TileViewModel, size: Dp, interactive: Boolean) {
    val (uiState, icon) = rememberTileState(tile)
    Box(
        modifier =
            Modifier.size(size)
                .glassPress()
                .clip(CircleShape)
                .then(
                    if (interactive) {
                        Modifier.combinedClickable(
                            onClick = { tile.primaryAction(uiState) },
                            onLongClick = { tile.detailsOrSettings(uiState) },
                        )
                    } else {
                        Modifier
                    }
                ),
        contentAlignment = Alignment.Center,
    ) {
        OneUiDisc(icon, uiState.visualState == Tile.STATE_ACTIVE, size)
    }
}

@Composable
private fun OneUiRoundControl(tile: TileViewModel, size: Dp) {
    val (uiState, icon) = rememberTileState(tile)
    Box(
        modifier =
            Modifier.size(size)
                .glassPress()
                .clip(CircleShape)
                .combinedClickable(
                    onClick = { tile.primaryAction(uiState) },
                    onLongClick = { tile.detailsOrSettings(uiState) },
                ),
        contentAlignment = Alignment.Center,
    ) {
        OneUiDisc(icon, uiState.visualState == Tile.STATE_ACTIVE, size)
    }
}

private class AudioState(val volume: Int, val max: Int, val ringerMode: Int)

@Composable
private fun rememberAudioState(): Pair<AudioManager, AudioState> {
    val context = LocalContext.current
    val audioManager = remember(context) { context.getSystemService(AudioManager::class.java) }
    fun read() =
        AudioState(
            audioManager.getStreamVolume(AudioManager.STREAM_MUSIC),
            audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1),
            audioManager.ringerModeInternal,
        )
    var state by remember { mutableStateOf(read()) }
    DisposableEffect(context, audioManager) {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    state = read()
                }
            }
        context.registerReceiver(
            receiver,
            IntentFilter().apply {
                addAction(AudioManager.VOLUME_CHANGED_ACTION)
                addAction(AudioManager.INTERNAL_RINGER_MODE_CHANGED_ACTION)
            },
            Context.RECEIVER_NOT_EXPORTED,
        )
        onDispose { context.unregisterReceiver(receiver) }
    }
    return audioManager to state
}

/**
 * The One UI slider: a pill with a white fill from the start and its glyph on the fill, used by
 * both the brightness and the media volume rows so the two look the same.
 */
@Composable
private fun OneUiSlider(
    fraction: Float,
    brightness: Boolean,
    onChange: (Float) -> Unit,
    onStop: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onBlocked: (() -> Unit)? = null,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    fun at(x: Float, width: Int): Float {
        val position = (x / width.coerceAtLeast(1)).coerceIn(0f, 1f)
        return if (rtl) 1f - position else position
    }
    // The gesture detectors outlive a recomposition, so they read the latest state through these.
    val currentFraction by rememberUpdatedState(fraction)
    val currentOnChange by rememberUpdatedState(onChange)
    val currentOnStop by rememberUpdatedState(onStop)
    val currentOnBlocked by rememberUpdatedState(onBlocked)
    Box(
        modifier =
        modifier
            .clip(RoundedCornerShape(OneUiPillCorner))
            .background(oneUiOff())
            .glassRim(RoundedCornerShape(OneUiPillCorner))
            .pointerInput(rtl) {
                detectTapGestures {
                    val blocked = currentOnBlocked
                    if (blocked != null) {
                        blocked()
                    } else {
                        val f = at(it.x, size.width)
                        currentOnChange(f)
                        currentOnStop(f)
                    }
                }
            }
            .pointerInput(rtl) {
                var last = 0f
                detectHorizontalDragGestures(
                    onDragStart = { last = currentFraction },
                    onDragEnd = { if (currentOnBlocked == null) currentOnStop(last) },
                    onDragCancel = { if (currentOnBlocked == null) currentOnStop(last) },
                ) { change, _ ->
                    if (currentOnBlocked == null) {
                        last = at(change.position.x, size.width)
                        currentOnChange(last)
                    }
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier.fillMaxHeight()
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .clip(RoundedCornerShape(OneUiPillCorner))
                .background(Color.White),
        )
        OneUiSliderIcon(fraction.coerceIn(0f, 1f), brightness, rtl)
    }
}

@Composable
private fun OneUiSliderIcon(fraction: Float, brightness: Boolean, rtl: Boolean) {
    val muted = fraction == 0f
    val note =
        rememberVectorPainter(
            if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.Rounded.MusicNote,
        )
    val waves by
        animateFloatAsState(
            when {
                brightness || muted -> 0f
                fraction < 0.33f -> 0f
                fraction < 0.67f -> 1f
                else -> 2f
            },
            label = "volumeWaves",
        )
    val mask = remember { Path() }
    Canvas(Modifier.fillMaxSize()) {
        val fill = fraction * size.width
        val left = if (rtl) size.width - fill else 0f
        val radius = minOf(fill, size.height) / 2
        mask.reset()
        if (fill > 0f) {
            mask.addRoundRect(
                RoundRect(left, 0f, left + fill, size.height, CornerRadius(radius, radius)),
            )
        }
        val x = if (rtl) size.width - 37.dp.toPx() else 37.dp.toPx()
        val origin = Offset(x, center.y)
        val dark = Color(0xFF1C1B1F)
        // Split the ink at the fill, including when the boundary runs through the glyph.
        repeat(2) { pass ->
            val filled = pass == 1
            val tint = if (filled) dark else Color.White
            clipPath(mask, if (filled) ClipOp.Intersect else ClipOp.Difference) {
                if (brightness) {
                    drawCircle(tint, (4.5f + fraction).dp.toPx(), origin)
                    repeat(8) { ray ->
                        rotate(ray * 45f, origin) {
                            drawLine(
                                tint,
                                origin + Offset(8.dp.toPx(), 0f),
                                origin + Offset((9f + 3f * fraction).dp.toPx(), 0f),
                                2.dp.toPx(),
                                StrokeCap.Round,
                            )
                        }
                    }
                } else {
                    val side = 26.dp.toPx()
                    val offset = if (muted) 0f else 3.dp.toPx()
                    translate(x - side / 2 - offset, center.y - side / 2) {
                        with(note) {
                            draw(Size(side, side), colorFilter = ColorFilter.tint(tint))
                        }
                    }
                    if (!muted) {
                        repeat(2) { index ->
                            val radius = (9 + index * 4).dp.toPx()
                            drawArc(
                                tint.copy(alpha = (waves - index).coerceIn(0f, 1f)),
                                -38f,
                                76f,
                                false,
                                origin - Offset(radius, radius),
                                Size(radius * 2, radius * 2),
                                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The brightness row, drawn as the same pill as the media volume row under it. */
@Composable
internal fun OneUiBrightnessSlider(
    viewModel: BrightnessSliderViewModel,
    modifier: Modifier = Modifier,
) {
    val gamma = viewModel.currentBrightness.value
    val min = viewModel.minBrightness.value
    val max = viewModel.maxBrightness.value
    val restriction by
        viewModel.policyRestriction.collectAsStateWithLifecycle(
            initialValue = PolicyRestriction.NoRestriction
        )
    val scope = rememberCoroutineScope()
    var dragging by remember { mutableStateOf<Float?>(null) }
    // Hold an empty track until the first real value.
    val fraction =
        dragging
            ?: if (gamma == BrightnessSliderViewModel.initialValue.value) 0f
            else (gamma - min).toFloat() / (max - min).coerceAtLeast(1)
    fun gammaAt(f: Float) = GammaBrightness((min + f * (max - min)).roundToInt())

    OneUiSlider(
        fraction = fraction,
        brightness = true,
        modifier = modifier,
        onChange = { f ->
            dragging = f
            scope.launch { viewModel.onDrag(Drag.Dragging(gammaAt(f))) }
        },
        onStop = { f ->
            dragging = null
            scope.launch { viewModel.onDrag(Drag.Stopped(gammaAt(f))) }
        },
        onBlocked =
            (restriction as? PolicyRestriction.Restricted)?.let {
                { viewModel.showPolicyRestrictionDialog(it) }
            },
    )
}

@Composable
private fun OneUiMediaVolumeSlider(modifier: Modifier = Modifier) {
    val (audioManager, audio) = rememberAudioState()
    var dragged by remember { mutableIntStateOf(-1) }
    val volume = if (dragged >= 0) dragged else audio.volume
    fun setTo(f: Float) {
        val target = (f * audio.max).roundToInt()
        dragged = target
        if (target != audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)) {
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        }
    }
    OneUiSlider(
        fraction = volume.toFloat() / audio.max,
        brightness = false,
        modifier = modifier,
        onChange = ::setTo,
        onStop = { dragged = -1 },
    )
}

@Composable
private fun OneUiSoundModeButton(size: Dp) {
    val (audioManager, audio) = rememberAudioState()
    val context = LocalContext.current
    val canVibrate =
        remember(context) { context.getSystemService(Vibrator::class.java)?.hasVibrator() == true }
    val (glyph, active) =
        when (audio.ringerMode) {
            AudioManager.RINGER_MODE_VIBRATE -> Icons.Rounded.Vibration to true
            AudioManager.RINGER_MODE_SILENT -> Icons.Rounded.NotificationsOff to true
            else -> Icons.AutoMirrored.Rounded.VolumeUp to false
        }
    Box(
        modifier =
            Modifier.size(size)
                .clip(CircleShape)
                .background(if (active) Color.White else oneUiOff())
                .clickable {
                    audioManager.ringerModeInternal =
                        when (audio.ringerMode) {
                            AudioManager.RINGER_MODE_NORMAL ->
                                if (canVibrate) AudioManager.RINGER_MODE_VIBRATE
                                else AudioManager.RINGER_MODE_SILENT
                            AudioManager.RINGER_MODE_VIBRATE -> AudioManager.RINGER_MODE_SILENT
                            else -> AudioManager.RINGER_MODE_NORMAL
                        }
                },
        contentAlignment = Alignment.Center,
    ) {
        MaterialIcon(
            imageVector = glyph,
            contentDescription = null,
            tint = if (active) Color(0xFF1C1B1F) else Color.White,
            modifier = Modifier.size(size * 0.42f),
        )
    }
}

@Composable
private fun OneUiIdleMedia(resume: Runnable?, onOutput: () -> Unit, interactive: Boolean) {
    val play = stringResource(R.string.oneui_play_music)
    Row(
        modifier =
        Modifier.fillMaxWidth()
            .height(OneUiPillHeight)
            .oneUiCard(OneUiPillCorner)
            .padding(start = 12.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier =
            Modifier.weight(1f)
                .fillMaxHeight()
                .clip(CircleShape)
                .clickable(enabled = interactive && resume != null, role = Role.Button) {
                    resume?.run()
                }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = spacedBy(14.dp),
        ) {
            MaterialIcon(
                painter =
                painterResource(
                    if (resume == null) {
                        R.drawable.ic_music_note
                    } else {
                        R.drawable.ic_coloros_media_play
                    },
                ),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(24.dp),
            )
            Text(
                text = play,
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        MaterialIcon(
            painter = painterResource(R.drawable.ic_media_home_devices),
            contentDescription = stringResource(R.string.controls_media_output_chip),
            tint = MaterialTheme.colorScheme.onSurface,
            modifier =
            Modifier.size(48.dp)
                .clip(CircleShape)
                .background(oneUiOff())
                .clickable(enabled = interactive, role = Role.Button, onClick = onOutput)
                .padding(12.dp),
        )
    }
}

/**
 * Collapsed Quick Settings tiles for One UI when Liquid Glass is on, using the same glass pill and
 * disc surfaces as the expanded panel while keeping the QQS grid and fade-out transition.
 */
@Composable
internal fun ContentScope.OneUiQuickQuickSettings(
    viewModel: QuickQuickSettingsViewModel,
    listening: () -> Boolean,
    modifier: Modifier = Modifier,
) {
    val columns = viewModel.columns
    val sizedTiles = viewModel.tileViewModels
    val tiles = sizedTiles.fastMap { it.tile }
    val squishiness by viewModel.squishinessViewModel.squishiness.collectAsStateWithLifecycle()
    val classicStyle = rememberQSPanelStyle()
    val tileHeight = CommonTileDefaults.TileHeight
    val discSize = minOf(OneUiDiscInPill, tileHeight - OneUiQqsDiscInset * 2)

    Box(modifier = modifier) {
        GridAnchor()

        val spans by remember(sizedTiles) { derivedStateOf { sizedTiles.fastMap { it.width } } }
        VerticalSpannedGrid(
            columns = columns,
            columnSpacing = qsTileColumnSpacing(columns),
            rowSpacing = qsTileRowSpacing(columns, classicStyle),
            spans = spans,
            modifier = Modifier.sysuiResTag("qqs_tile_layout"),
            verticalAlignment = Alignment.CenterVertically,
            keys = { sizedTiles[it].tile.spec },
        ) { spanIndex, _, _, _ ->
            val sized = sizedTiles[spanIndex]
            val key = sized.tile.spec.toElementKey()
            val outerGlass = LocalGlassBlurAlpha.current
            val glass =
                remember(outerGlass, key) {
                    {
                        val sceneAlpha =
                            if (layoutState.currentTransition == null) {
                                if (layoutState.currentScene == SceneKeys.QuickQuickSettings) 1f
                                else 0f
                            } else {
                                key.currentAlpha() ?: 0f
                            }
                        outerGlass() * sceneAlpha
                    }
                }
            Element(key, Modifier) {
                CompositionLocalProvider(LocalGlassBlurAlpha provides glass) {
                    val tileModifier =
                        Modifier.fillMaxWidth()
                            .height(tileHeight)
                            .verticalSquish { squishiness }
                    if (classicStyle || sized.isIcon) {
                        Box(tileModifier, contentAlignment = Alignment.Center) {
                            OneUiToggle(sized.tile, tileHeight, interactive = listening())
                        }
                    } else {
                        OneUiPill(sized.tile, tileModifier, discSize = discSize)
                    }
                }
            }
        }
    }

    TileListener(tiles, listening)
}
