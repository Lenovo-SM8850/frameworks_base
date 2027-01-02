/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.volume.dialog.sliders.ui

import android.os.SystemClock
import android.os.UserHandle
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.compose.modifiers.nativeBackgroundBlur
import com.android.compose.modifiers.thenIf
import com.android.systemui.common.ui.compose.Icon
import com.android.systemui.haptics.slider.SliderHapticFeedbackFilter
import com.android.systemui.haptics.slider.compose.ui.SliderHapticsViewModel
import com.android.systemui.res.R
import com.android.systemui.volume.VolumePanelStyle
import com.android.systemui.volume.dialog.sliders.ui.compose.SliderIconsState
import com.android.systemui.volume.dialog.sliders.ui.compose.SliderTrack
import com.android.systemui.volume.dialog.sliders.ui.viewmodel.VolumeDialogOverscrollViewModel
import com.android.systemui.volume.dialog.sliders.ui.viewmodel.VolumeDialogSliderViewModel
import com.android.systemui.volume.haptics.ui.VolumeHapticsConfigsProvider
import com.android.systemui.volume.ui.compose.slider.AccessibilityParams
import com.android.systemui.volume.ui.compose.slider.Haptics
import com.android.systemui.volume.ui.compose.slider.RelativeDrag
import com.android.systemui.volume.ui.compose.slider.Slider
import com.android.systemui.volume.ui.compose.slider.SliderIcon
import kotlin.math.abs
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import com.android.systemui.cos.rememberCosSliderLight
import com.android.systemui.qs.composefragment.cosGlass
import com.android.systemui.qs.composefragment.cosSliderFill
import lineageos.providers.LineageSettings

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VolumePanelSlider(
    viewModel: VolumeDialogSliderViewModel,
    overscrollViewModel: VolumeDialogOverscrollViewModel,
    hapticsViewModelFactory: SliderHapticsViewModel.Factory,
    isVolumeDialogVertical: Boolean,
    panelStyle: VolumePanelStyle = VolumePanelStyle.DEFAULT,
    showLabel: Boolean = false,
    isBlurred: Boolean = false,
    onLabel: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    dimensions: VolumeSliderDimensions =
        if (isVolumeDialogVertical) {
            VolumeSliderDimensions.Vertical
        } else {
            VolumeSliderDimensions.Horizontal
        },
) {
    val isPillStyle = panelStyle != VolumePanelStyle.DEFAULT
    val isOneUi = panelStyle == VolumePanelStyle.ONE_UI
    val isMyUi = panelStyle == VolumePanelStyle.MYUI
    val isCos = panelStyle == VolumePanelStyle.COLOR_OS
    val colors =
        when {
            // Their tracks are drawn here, not by the slider.
            isCos || isOneUi ->
                SliderDefaults.colors(
                    activeTrackColor = Color.Transparent,
                    inactiveTrackColor = Color.Transparent,
                    activeTickColor = Color.Transparent,
                    inactiveTickColor = Color.Transparent,
                    disabledActiveTrackColor = Color.Transparent,
                    disabledInactiveTrackColor = Color.Transparent,
                    disabledActiveTickColor = Color.Transparent,
                    disabledInactiveTickColor = Color.Transparent,
                )
            isMyUi -> {
                val active = colorResource(R.color.volume_panel_myui_track_active)
                val inactive = colorResource(R.color.volume_panel_myui_track_inactive)
                SliderDefaults.colors(
                    activeTrackColor = active,
                    inactiveTrackColor = inactive,
                    activeTickColor = active,
                    inactiveTickColor = inactive,
                    disabledActiveTrackColor = active,
                    disabledInactiveTrackColor = inactive,
                    disabledActiveTickColor = active,
                    disabledInactiveTickColor = inactive,
                )
            }
            isPillStyle -> {
                val active = colorResource(R.color.volume_panel_expandable_track_active)
                val inactive = colorResource(R.color.volume_panel_expandable_track_inactive)
                SliderDefaults.colors(
                    activeTrackColor = active,
                    inactiveTrackColor = inactive,
                    activeTickColor = active,
                    inactiveTickColor = inactive,
                    disabledActiveTrackColor = active,
                    disabledInactiveTrackColor = inactive,
                    disabledActiveTickColor = active,
                    disabledInactiveTickColor = inactive,
                )
            }
            isVolumeDialogVertical ->
                SliderDefaults.colors(
                    activeTickColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    disabledActiveTickColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    disabledInactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
            else ->
                SliderDefaults.colors(
                    activeTickColor = MaterialTheme.colorScheme.onPrimary,
                    inactiveTickColor = MaterialTheme.colorScheme.onSurface,
                    inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    disabledActiveTickColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    disabledInactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
        }
    val collectedSliderStateModel by viewModel.state.collectAsStateWithLifecycle(null)
    val sliderStateModel = collectedSliderStateModel ?: return
    val interactionSource = remember { MutableInteractionSource() }
    val isHapticsEnabled = rememberVolumeHapticsEnabled()

    val trackSize =
        when {
            isMyUi -> dimensionResource(R.dimen.volume_panel_myui_track_size)
            isOneUi -> dimensionResource(R.dimen.volume_panel_oneui_track_size)
            isPillStyle -> dimensionResource(R.dimen.volume_panel_expandable_track_size)
            else -> dimensions.trackSize
        }
    val trackCornerSize =
        when {
            isMyUi -> dimensionResource(R.dimen.volume_panel_myui_track_size) / 2
            isOneUi -> dimensionResource(R.dimen.volume_panel_oneui_track_corner_radius)
            isPillStyle -> dimensionResource(R.dimen.volume_panel_expandable_track_corner_radius)
            else -> 12.dp
        }
    val trackOutline =
        colorResource(
            if (isOneUi) R.color.volume_panel_oneui_track_outline
            else R.color.volume_panel_expandable_track_outline
        )
    // The pill is on the card with the others, or alone, where it blurs what is behind the panel.
    val hasOneUiBlur = isOneUi && isBlurred && !showLabel
    val oneUiTrack =
        colorResource(
            when {
                showLabel -> R.color.volume_panel_oneui_track_inactive
                hasOneUiBlur -> R.color.volume_panel_oneui_track_collapsed_blur
                else -> R.color.volume_panel_oneui_track_collapsed
            }
        )
    val oneUiFill =
        colorResource(
            if (hasOneUiBlur) R.color.volume_panel_oneui_track_active_blur
            else R.color.volume_panel_oneui_track_active
        )
    val iconSize =
        if (isOneUi) dimensionResource(R.dimen.volume_panel_oneui_icon_size)
        else dimensions.iconSize

    val bottomIcon: (@Composable BoxScope.(iconsState: SliderIconsState) -> Unit)? =
        if (isPillStyle && !isMyUi && !isCos) {
            val iconTint =
                if (isOneUi) {
                    colorResource(R.color.volume_panel_oneui_icon)
                } else {
                    val range = sliderStateModel.valueRange
                    val span = range.endInclusive - range.start
                    val fraction =
                        if (span <= 0f) 0f else (sliderStateModel.value - range.start) / span
                    val iconCoveredFraction =
                        dimensions.iconSize /
                            dimensionResource(R.dimen.volume_panel_expandable_slider_height)
                    if (fraction > iconCoveredFraction) {
                        colorResource(R.color.volume_panel_expandable_icon_on_active)
                    } else {
                        colorResource(R.color.volume_panel_expandable_icon_on_inactive)
                    }
                }
            {
                SliderIcon(
                    icon = {
                        Icon(
                            icon = sliderStateModel.icon,
                            tint = { iconTint },
                            modifier = Modifier.size(iconSize),
                        )
                    },
                    isVisible = true,
                )
            }
        } else {
            null
        }

    LaunchedEffect(interactionSource) {
        interactionSource.interactions.collect {
            when (it) {
                is DragInteraction.Start -> viewModel.onSliderDragStarted()
                is DragInteraction.Cancel -> viewModel.onSliderDragFinished()
                is DragInteraction.Stop -> viewModel.onSliderDragFinished()
            }
        }
    }

    // How far the finger is past the top of the bar of ColorOS, or below 0 past its bottom.
    var pastEnd by remember { mutableFloatStateOf(0f) }
    val cosDrag =
        remember(isCos) { if (isCos) RelativeDrag(COS_VOLUME_DRAG_RATIO) { pastEnd = it } else null }

    val slider: @Composable (Modifier) -> Unit = { sliderModifier ->
        Slider(
            value = sliderStateModel.value,
            valueRange = sliderStateModel.valueRange,
            onValueChanged = { value ->
                overscrollViewModel.setSlider(
                    value = value,
                    min = sliderStateModel.valueRange.start,
                    max = sliderStateModel.valueRange.endInclusive,
                )
                viewModel.setStreamVolume(value, true)
            },
            onValueChangeFinished = { viewModel.onSliderChangeFinished(it) },
            isEnabled = !sliderStateModel.isDisabled,
            isReverseDirection = true,
            isVertical = isVolumeDialogVertical,
            relativeDrag = cosDrag,
            colors = colors,
            interactionSource = interactionSource,
            haptics =
                if (!isHapticsEnabled) Haptics.Disabled
                else Haptics.Enabled(
                    hapticsViewModelFactory = hapticsViewModelFactory,
                    hapticConfigs =
                        VolumeHapticsConfigsProvider.continuousConfigs(
                            SliderHapticFeedbackFilter()
                        ),
                    orientation =
                        if (isVolumeDialogVertical) {
                            Orientation.Vertical
                        } else {
                            Orientation.Horizontal
                        },
                ),
            stepDistance = 1f,
            track = { sliderState ->
                SliderTrack(
                    sliderState,
                    colors = colors,
                    isEnabled = !sliderStateModel.isDisabled,
                    isVertical = isVolumeDialogVertical,
                    modifier =
                        if (isPillStyle) {
                            Modifier.clip(RoundedCornerShape(trackCornerSize))
                                .thenIf(isOneUi) {
                                    Modifier.oneUiTrack(
                                        level = { sliderState.coercedValueAsFraction },
                                        track = oneUiTrack,
                                        fill = oneUiFill,
                                    )
                                }
                                .thenIf(!isMyUi && !isCos) {
                                    Modifier.border(
                                        if (isOneUi && showLabel) 0.5.dp else 1.dp,
                                        trackOutline,
                                        RoundedCornerShape(trackCornerSize),
                                    )
                                }
                        } else {
                            Modifier
                        },
                    thumbTrackGapSize = if (isPillStyle) 0.dp else 6.dp,
                    trackCornerSize = trackCornerSize,
                    trackInsideCornerSize = if (isPillStyle) 0.dp else 2.dp,
                    activeTrackStartIcon = bottomIcon,
                    activeTrackEndIcon =
                        if (isPillStyle) {
                            null
                        } else {
                            { iconsState ->
                                SliderIcon(
                                    icon = {
                                        Icon(
                                            icon = sliderStateModel.icon,
                                            tint = null,
                                            modifier = Modifier.size(dimensions.iconSize),
                                        )
                                    },
                                    isVisible = !iconsState.isInactiveTrackEndIconVisible,
                                )
                            }
                        },
                    inactiveTrackEndIcon =
                        if (isPillStyle) {
                            null
                        } else {
                            { iconsState ->
                                SliderIcon(
                                    icon = {
                                        Icon(
                                            icon = sliderStateModel.icon,
                                            tint = null,
                                            modifier = Modifier.size(dimensions.iconSize),
                                        )
                                    },
                                    isVisible = iconsState.isInactiveTrackEndIconVisible,
                                )
                            }
                        },
                    trackSize = trackSize,
                )
            },
            thumb =
                if (isPillStyle) {
                    { _, _ -> }
                } else {
                    { sliderState, interactions ->
                        SliderDefaults.Thumb(
                            sliderState = sliderState,
                            interactionSource = interactions,
                            enabled = !sliderStateModel.isDisabled,
                            colors = colors,
                            thumbSize = DpSize(dimensions.thumbWidth, dimensions.thumbHeight),
                        )
                    }
                },
            accessibilityParams = AccessibilityParams(contentDescription = sliderStateModel.label),
            modifier =
                sliderModifier.pointerInput(Unit) {
                    coroutineScope {
                        val currentContext = currentCoroutineContext()
                        awaitPointerEventScope {
                            while (currentContext.isActive) {
                                viewModel.onTouchEvent(awaitPointerEvent())
                            }
                        }
                    }
                },
        )
    }

    if (isCos) {
        val range = sliderStateModel.valueRange
        val span = range.endInclusive - range.start
        val fraction =
            if (span <= 0f) 0f
            else ((sliderStateModel.value - range.start) / span).coerceIn(0f, 1f)
        val dragged by interactionSource.collectIsDraggedAsState()
        var touching by remember { mutableStateOf(false) }
        var slim by remember { mutableStateOf(false) }
        var nudge by remember { mutableStateOf(false) }
        val lastKeyChange = remember { longArrayOf(0L) }
        val lastTouch = remember { longArrayOf(0L) }
        // The slim bar is the collapsed panel's volume key feedback. A value change that is not
        // a touch, like the ringer mode moving the ring slider, must not slim an expanded one.
        LaunchedEffect(showLabel) {
            if (showLabel) {
                slim = false
                nudge = false
                lastKeyChange[0] = 0L
            }
        }
        LaunchedEffect(sliderStateModel.value) {
            val now = SystemClock.uptimeMillis()
            if (
                showLabel ||
                    touching ||
                    dragged ||
                    now - lastTouch[0] < COS_VOLUME_TOUCH_GRACE_MS
            ) {
                return@LaunchedEffect
            }
            val showing = now - lastKeyChange[0] < COS_VOLUME_SESSION_MS
            lastKeyChange[0] = now
            if (!showing) return@LaunchedEffect
            slim = true
            nudge = true
            delay(COS_VOLUME_NUDGE_MS)
            nudge = false
            delay(COS_VOLUME_SESSION_MS)
            slim = false
        }
        val barWidth by
            animateFloatAsState(
                if (slim) COS_VOLUME_SLIM_WIDTH else 1f,
                if (slim) spring(dampingRatio = 0.9f, stiffness = 320f)
                else spring(dampingRatio = 0.75f, stiffness = 250f),
                label = "cosVolumeSlim",
            )
        val onLeft =
            LineageSettings.Secure.getIntForUser(
                LocalContext.current.contentResolver,
                LineageSettings.Secure.VOLUME_PANEL_ON_LEFT,
                0,
                UserHandle.USER_CURRENT,
            ) == 1
        val width = dimensionResource(R.dimen.volume_panel_cos_slider_width)
        val edgeShift = width * ((1f - COS_VOLUME_SLIM_WIDTH) * 0.5f) * if (onLeft) -1f else 1f
        LaunchedEffect(slim) { CosVolumeSlim.slim.value = slim }
        val shift by
            animateDpAsState(
                when {
                    !slim -> 0.dp
                    nudge -> edgeShift * 0.6f
                    else -> edgeShift
                },
                spring(dampingRatio = 0.9f, stiffness = 320f),
                label = "cosVolumeNudge",
            )
        // A bar on its own grows from its top and moves away from the edge while it is held.
        val held = touching && !showLabel && !sliderStateModel.isDisabled
        val grown by
            animateFloatAsState(
                if (held) 1f else 0f,
                if (held) spring(dampingRatio = 0.8f, stiffness = 300f)
                else spring(dampingRatio = 0.75f, stiffness = 220f),
                label = "cosVolumeGrow",
            )
        DisposableEffect(held) {
            if (held) CosVolumeSlim.held.value = true
            onDispose { if (held) CosVolumeSlim.held.value = false }
        }
        val stretch by
            animateFloatAsState(
                pastEndStretch(pastEnd / LocalDensity.current.density),
                spring(dampingRatio = 0.65f, stiffness = 400f),
                label = "cosVolumeStretch",
            )
        val inward = COS_VOLUME_HELD_SHIFT * if (onLeft) 1f else -1f
        val shape = RoundedCornerShape(50)
        val track =
            colorResource(
                when {
                    showLabel -> R.color.volume_panel_cos_track_expanded
                    isBlurred -> R.color.volume_panel_cos_track_blur
                    else -> R.color.volume_panel_cos_track_fallback
                }
            )
        val fill =
            colorResource(
                if (isBlurred) R.color.volume_panel_cos_fill_blur
                else R.color.volume_panel_cos_fill_fallback
            )
        // The expanded panel has a blur of its own behind all of its sliders.
        val blurRadius = dimensionResource(R.dimen.volume_panel_cos_slider_blur_radius)
        var touchWidth by remember { mutableIntStateOf(0) }
        val light =
            rememberCosSliderLight(isBlurred && !sliderStateModel.isDisabled) { point ->
                val scale = heldScale(grown)
                val center =
                    touchWidth / 2f + shift.roundToPx() + inward.toPx() * grown
                val x = (point.x - center) / scale + size.width / 2f
                val y = point.y / scale
                point.copy(x = x.coerceIn(0f, size.width), y = y.coerceIn(0f, size.height))
            }
        Box(
            modifier
                .width(width)
                .onSizeChanged { touchWidth = it.width }
                .then(light.input)
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            touching = event.changes.any { it.pressed }
                            lastTouch[0] = SystemClock.uptimeMillis()
                            if (touching) {
                                slim = false
                                nudge = false
                            }
                        }
                    }
                }
        ) {
            Box(
                Modifier.align(Alignment.Center)
                    // The dialog is RTL when on the left, and offset() would flip our sign.
                    .absoluteOffset(x = shift)
                    .fillMaxHeight()
                    .width(width * barWidth)
                    .graphicsLayer {
                        val scale = heldScale(grown)
                        transformOrigin = TransformOrigin(0.5f, 0f)
                        scaleX = scale
                        scaleY = scale * (1f + abs(stretch).dp.toPx() / size.height)
                        translationX = inward.toPx() * grown
                        // Up past the top, where the bottom stays where it is.
                        translationY = -stretch.coerceAtLeast(0f).dp.toPx() * scale
                    }
                    .thenIf(isBlurred && !showLabel) {
                        Modifier.nativeBackgroundBlur(cornerRadius = width * barWidth / 2) {
                            blurRadius.roundToPx()
                        }
                    }
                    .cosGlass(shape, track)
                    .then(light.overlay)
                    .cosSliderFill(fraction, fill, isBlurred),
            ) {
                val iconMargin = dimensionResource(R.dimen.volume_panel_cos_slider_icon_margin)
                val covered =
                    dimensionResource(R.dimen.volume_panel_cos_slider_height) * fraction >
                        iconMargin + 12.dp
                Icon(
                    icon = sliderStateModel.icon,
                    tint = { if (covered) Color(0xB3000000) else Color(0xE6FFFFFF) },
                    modifier =
                        Modifier.align(Alignment.BottomCenter)
                            .padding(bottom = iconMargin)
                            .requiredSize(24.dp)
                            .graphicsLayer {
                                alpha =
                                    ((barWidth - COS_VOLUME_SLIM_WIDTH) / (1f - COS_VOLUME_SLIM_WIDTH))
                                        .coerceIn(0f, 1f)
                            },
                )
            }
            slider(Modifier.fillMaxSize())
        }
    } else if (isMyUi) {
        val iconTint = colorResource(R.color.volume_panel_myui_icon)
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier) {
            slider(Modifier.weight(1f))
            Icon(
                icon = sliderStateModel.icon,
                tint = { iconTint },
                modifier = Modifier.padding(top = 12.dp).size(dimensions.iconSize + 4.dp),
            )
        }
    } else if (isOneUi) {
        var touching by remember { mutableStateOf(false) }
        // The title of the card has the name of the stream that was touched last, at first the one
        // that the panel had before it was expanded.
        LaunchedEffect(touching, showLabel, sliderStateModel.label) {
            if (touching || !showLabel) onLabel(sliderStateModel.label)
        }
        // The pill grows under the finger.
        val scale by
            animateFloatAsState(
                when {
                    !touching -> 1f
                    showLabel -> ONE_UI_TOUCH_SCALE
                    else -> ONE_UI_TOUCH_SCALE_COLLAPSED
                },
                spring(dampingRatio = 1f, stiffness = 371f),
                label = "oneUiVolumeTouch",
            )
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                modifier.fillMaxSize().pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            touching = event.changes.any { it.pressed }
                        }
                    }
                },
        ) {
            val blurRadius =
                dimensionResource(R.dimen.volume_dialog_background_surface_blur_radius)
            slider(
                Modifier.width(trackSize)
                    .height(dimensionResource(R.dimen.volume_panel_oneui_slider_height))
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                    .thenIf(hasOneUiBlur) {
                        Modifier.nativeBackgroundBlur(cornerRadius = trackCornerSize) {
                            blurRadius.roundToPx()
                        }
                    }
            )
        }
    } else {
        slider(modifier)
    }
}

/**
 * The pill of One UI. Its fill has a round end, and is faint at the bottom until the volume is at
 * its maximum.
 */
private fun Modifier.oneUiTrack(level: () -> Float, track: Color, fill: Color): Modifier =
    drawBehind {
        drawRect(track)
        val fraction = level()
        if (fraction <= 0f) return@drawBehind
        val top = size.height * (1f - fraction)
        // Not lower than it is wide, so that a low level is a circle that goes out of the pill.
        val height = maxOf(size.height - top, size.width)
        val brush =
            if (fraction >= 1f) {
                SolidColor(fill)
            } else {
                Brush.verticalGradient(
                    listOf(fill, fill.copy(alpha = fill.alpha * .5f)),
                    startY = top,
                    endY = top + height,
                )
            }
        drawRoundRect(
            brush,
            Offset(0f, top),
            Size(size.width, height),
            CornerRadius(size.width / 2),
        )
    }

private const val ONE_UI_TOUCH_SCALE = 1.04f
private const val ONE_UI_TOUCH_SCALE_COLLAPSED = 1.07f
private const val COS_VOLUME_SLIM_WIDTH = 0.16f
private const val COS_VOLUME_NUDGE_MS = 300L
private const val COS_VOLUME_SESSION_MS = 3000L
private const val COS_VOLUME_TOUCH_GRACE_MS = 1000L
private const val COS_VOLUME_DRAG_RATIO = 0.8f

/** How much larger the bar is while it is held, and how far it is from its place then. */
internal const val COS_VOLUME_HELD_SCALE = 1.1f
internal val COS_VOLUME_HELD_SHIFT = 15.dp

/** The most that the bar is longer while the finger is past its top or its bottom, in dp. */
private const val COS_VOLUME_STRETCH_TOP = 6f
private const val COS_VOLUME_STRETCH_BOTTOM = 3f

private fun heldScale(grown: Float): Float = 1f + (COS_VOLUME_HELD_SCALE - 1f) * grown

/** What a finger that is [past] an end adds to the bar, less and less the further it goes. */
private fun pastEndStretch(past: Float): Float {
    val most = if (past > 0f) COS_VOLUME_STRETCH_TOP else COS_VOLUME_STRETCH_BOTTOM
    return most * past / (abs(past) + most * 6f)
}

/** What the bar of ColorOS does, for the button below it. */
object CosVolumeSlim {
    val slim = MutableStateFlow(false)
    val held = MutableStateFlow(false)
}
