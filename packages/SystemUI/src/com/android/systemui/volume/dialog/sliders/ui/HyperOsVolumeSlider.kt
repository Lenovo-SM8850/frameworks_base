/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.volume.dialog.sliders.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon as MaterialIcon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.systemui.common.ui.compose.Icon
import com.android.systemui.haptics.slider.SliderHapticFeedbackFilter
import com.android.systemui.haptics.slider.compose.ui.SliderHapticsViewModel
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.res.R
import com.android.systemui.volume.dialog.sliders.ui.viewmodel.VolumeDialogSliderViewModel
import com.android.systemui.volume.haptics.ui.VolumeHapticsConfigsProvider
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.launch

/**
 * A column of the HyperOS volume panel. It is dragged by how far the finger moves, and does not
 * jump to where it touches. Past its ends the column moves along a bit.
 */
@Composable
internal fun HyperOsVolumeSlider(
    viewModel: VolumeDialogSliderViewModel,
    hapticsViewModelFactory: SliderHapticsViewModel.Factory,
    isExpanded: Boolean,
    modifier: Modifier = Modifier,
) {
    val collected by viewModel.state.collectAsStateWithLifecycle(null)
    val state = collected ?: return
    val currentState by rememberUpdatedState(state)
    val range = state.valueRange
    val span = (range.endInclusive - range.start).coerceAtLeast(1f)
    val target = ((state.value - range.start) / span).coerceIn(0f, 1f)

    val scope = rememberCoroutineScope()
    val level = remember { Animatable(target) }
    val pull = remember { Animatable(0f) }
    var isDragged by remember { mutableStateOf(false) }
    LaunchedEffect(target, isDragged) { if (!isDragged) level.animateTo(target, LevelSpring) }

    val interactionSource = remember { MutableInteractionSource() }
    LaunchedEffect(interactionSource) {
        interactionSource.interactions.collect {
            when (it) {
                is DragInteraction.Start -> viewModel.onSliderDragStarted()
                is DragInteraction.Stop,
                is DragInteraction.Cancel -> viewModel.onSliderDragFinished()
            }
        }
    }
    val haptics =
        if (rememberVolumeHapticsEnabled()) {
            val configs =
                remember { VolumeHapticsConfigsProvider.continuousConfigs(SliderHapticFeedbackFilter()) }
            rememberViewModel(traceName = "HyperOsVolumeSliderHaptics", key = range) {
                hapticsViewModelFactory.create(
                    interactionSource,
                    range,
                    Orientation.Vertical,
                    configs.hapticFeedbackConfig,
                    configs.sliderTrackerConfig,
                )
            }
        } else {
            null
        }
    val currentHaptics by rememberUpdatedState(haptics)

    val dragModifier =
        Modifier.pointerInput(viewModel) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                viewModel.onTouchEvent(currentEvent)
                if (currentState.isDisabled) return@awaitEachGesture
                val slop = viewConfiguration.touchSlop
                var drag: DragInteraction.Start? = null
                var startLevel = 0f
                var startY = 0f
                var value = currentState.value
                var isCancelled = true
                try {
                    while (true) {
                        val event = awaitPointerEvent()
                        viewModel.onTouchEvent(event)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            isCancelled = false
                            break
                        }
                        val moved = change.position.y - down.position.y
                        if (drag == null) {
                            if (abs(moved) < slop) continue
                            // The column starts where it is, without the way to get here.
                            startLevel = level.value
                            startY = down.position.y + slop * sign(moved)
                            isDragged = true
                            drag = DragInteraction.Start().also { interactionSource.tryEmit(it) }
                        }
                        change.consume()
                        val dragged = startLevel + (startY - change.position.y) / size.height
                        val newLevel = dragged.coerceIn(0f, 1f)
                        val valueRange = currentState.valueRange
                        value =
                            valueRange.start +
                                newLevel * (valueRange.endInclusive - valueRange.start)
                        scope.launch { level.snapTo(newLevel) }
                        scope.launch { pull.animateTo(hyperOsVolumePull(dragged), DragSpring) }
                        currentHaptics?.addVelocityDataPoint(value)
                        currentHaptics?.onValueChange(value)
                        viewModel.setStreamVolume(value, true)
                    }
                } finally {
                    drag?.let {
                        interactionSource.tryEmit(
                            if (isCancelled) DragInteraction.Cancel(it)
                            else DragInteraction.Stop(it)
                        )
                        currentHaptics?.onValueChangeEnded()
                        viewModel.onSliderChangeFinished(value)
                        isDragged = false
                        scope.launch { pull.animateTo(0f, DragEndSpring) }
                    }
                }
            }
        }

    val track = colorResource(R.color.volume_panel_hyperos_track)
    val accent = colorResource(R.color.volume_panel_hyperos_accent)
    val height = dimensionResource(R.dimen.volume_panel_hyperos_column_height)
    val dotsLevel = 1f - dimensionResource(R.dimen.volume_panel_hyperos_more_height) / height / 2
    // Read from what is drawn, and only composed again when one of them changes.
    val isLit by remember { derivedStateOf { level.value >= LIT_LEVEL } }
    val areDotsCovered by remember(dotsLevel) { derivedStateOf { level.value >= dotsLevel } }

    Box(
        modifier
            .fillMaxSize()
            .then(dragModifier)
            .clearAndSetSemantics {
                contentDescription = state.label
                if (state.isDisabled) {
                    disabled()
                } else {
                    progressBarRangeInfo = ProgressBarRangeInfo(state.value, range)
                    setProgress { requested ->
                        val step = sign(requested - state.value)
                        viewModel.setStreamVolume(
                            (state.value + step).coerceIn(range.start, range.endInclusive),
                            true,
                        )
                        true
                    }
                }
            }
            .graphicsLayer {
                val part = pull.value * PULL_PART
                scaleX = 1f + part
                scaleY = 1f + part
                translationY = -size.height * part
                alpha = if (state.isDisabled) DISABLED_ALPHA else 1f
            }
            .clip(RoundedCornerShape(dimensionResource(R.dimen.volume_panel_hyperos_column_radius)))
            .drawBehind {
                // The collapsed column has the blurred background of the panel for a track.
                if (isExpanded) drawRect(track)
                val top = size.height * (1f - level.value)
                drawRect(Color.White, Offset(0f, top), Size(size.width, size.height - top))
            }
    ) {
        if (!isExpanded) {
            MaterialIcon(
                painter = painterResource(R.drawable.ic_volume_panel_oneui_more),
                contentDescription = null,
                tint = if (areDotsCovered) CoveredDots else OpenDots,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp).size(24.dp),
            )
        }
        Icon(
            icon = state.icon,
            tint = { if (isLit) accent else OffIcon },
            modifier =
                Modifier.align(Alignment.BottomCenter)
                    .padding(
                        bottom =
                            dimensionResource(
                                if (isExpanded) R.dimen.volume_panel_hyperos_icon_margin_expanded
                                else R.dimen.volume_panel_hyperos_icon_margin
                            )
                    )
                    .size(dimensionResource(R.dimen.volume_panel_hyperos_icon_size)),
        )
    }
}

/** How far a column is pulled at [level], negative below its start. It gets harder to pull. */
internal fun hyperOsVolumePull(level: Float): Float {
    val over =
        when {
            level > 1f -> level - 1f
            level < 0f -> level
            else -> return 0f
        }
    val part = (abs(over) / PULL_LIMIT).coerceAtMost(1f)
    return sign(over) * (part * part * part / 3f - part * part + part) * PULL_LIMIT
}

private const val PULL_LIMIT = 5f
private const val PULL_PART = .05f
private const val LIT_LEVEL = .12f
private const val DISABLED_ALPHA = .5f

private val OffIcon = Color(0xFF959595)
private val CoveredDots = Color(0x99000000)
private val OpenDots = Color(0x99FFFFFF)

private fun responseSpring(dampingRatio: Float, response: Float): SpringSpec<Float> =
    spring(dampingRatio, (2 * PI / response).let { it * it }.toFloat())

private val LevelSpring: SpringSpec<Float> =
    spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)
private val DragSpring = responseSpring(dampingRatio = .8f, response = .2f)
private val DragEndSpring = responseSpring(dampingRatio = 1f, response = .35f)
