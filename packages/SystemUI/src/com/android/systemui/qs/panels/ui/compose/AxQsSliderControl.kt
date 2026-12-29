/*
 * Copyright 2025-2026 AxionOS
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

@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.android.systemui.qs.panels.ui.compose

import androidx.compose.foundation.layout.aspectRatio
import com.android.systemui.brightness.ui.compose.DragOnly
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.Flow
import android.media.AudioManager
import android.view.MotionEvent
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.booleanResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.compose.PlatformSlider
import com.android.compose.PlatformSliderColors
import com.android.compose.PlatformSliderDefaults
import com.android.compose.gesture.gesturesDisabled
import com.android.compose.modifiers.sliderPercentage
import com.android.compose.ui.graphics.drawInOverlay
import com.android.systemui.brightness.domain.model.GammaBrightness
import com.android.systemui.brightness.ui.viewmodel.BrightnessSliderViewModel
import com.android.systemui.brightness.ui.viewmodel.Drag
import com.android.systemui.common.ui.compose.Icon as SystemUiIcon
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.cos.CosSpotLightMedium
import com.android.systemui.cos.cosSpotLight
import com.android.systemui.cos.cosStretch
import com.android.systemui.haptics.slider.SeekableSliderTrackerConfig
import com.android.systemui.haptics.slider.SliderHapticFeedbackConfig
import com.android.systemui.haptics.slider.compose.ui.SliderHapticsViewModel
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.qs.panels.shared.model.AxQsControl
import com.android.systemui.qs.panels.shared.model.AxQsSpan
import com.android.systemui.qs.panels.shared.model.AxQsVerticalSliderStyle
import com.android.systemui.qs.panels.shared.model.QsSliderShape
import com.android.systemui.qs.shared.style.GlassFade
import com.android.systemui.res.R
import com.android.systemui.util.policy.PolicyRestriction
import com.android.systemui.volume.dialog.sliders.ui.compose.SliderTrack
import com.android.systemui.volume.haptics.ui.VolumeHapticsConfigsProvider
import com.android.systemui.volume.panel.component.volume.slider.ui.viewmodel.AudioStreamSliderViewModel
import com.android.systemui.volume.panel.component.volume.slider.ui.viewmodel.SliderState
import com.android.systemui.volume.ui.compose.slider.SliderIcon
import kotlin.math.round
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

internal fun Modifier.axQsEntrance(progress: () -> Float): Modifier {
    return graphicsLayer {
        val entrance = progress().coerceIn(0f, 1f)
        alpha = ((entrance - 0.2f) / (1f - 0.2f)).coerceIn(0f, 1f)
        translationY = if (entrance == 0f) -100f else (1f - entrance) * -100f
    }
}

/** The alpha of a flat slider, which the glass around it does not get from its layer. */
private val LocalFlatSliderAlpha = staticCompositionLocalOf<MutableFloatState?> { null }

@Composable
private fun AxQsSliderControl(
    vertical: Boolean,
    modifier: Modifier = Modifier,
    interceptParentScroll: Boolean = true,
    mirrorInOverlay: Boolean = false,
    fillHeight: Boolean = false,
    entranceProgress: () -> Float = { 1f },
    limits: Flow<Boolean>? = null,
    content: @Composable (sliderHeight: Dp, vertical: Boolean) -> Unit,
) {
    val sliderAlpha = remember { mutableFloatStateOf(1f) }
    CompositionLocalProvider(LocalFlatSliderAlpha provides sliderAlpha) {
        // The other styles only have a rim there.
        val fades = fillHeight && ModularQsColors.palette.surfaceOffGlass != null
        GlassFade({ if (fades) sliderAlpha.floatValue else 1f }) {
            AxQsSliderSurface(
                vertical,
                modifier,
                interceptParentScroll,
                mirrorInOverlay,
                fillHeight,
                entranceProgress,
                limits,
                content,
            )
        }
    }
}

@Composable
private fun AxQsSliderSurface(
    vertical: Boolean,
    modifier: Modifier,
    interceptParentScroll: Boolean,
    mirrorInOverlay: Boolean,
    fillHeight: Boolean,
    entranceProgress: () -> Float,
    limits: Flow<Boolean>?,
    content: @Composable (sliderHeight: Dp, vertical: Boolean) -> Unit,
) {
    val mirrorModifier =
        if (mirrorInOverlay) {
            Modifier.drawInOverlay().axQsEntrance(entranceProgress)
        } else {
            Modifier
        }
    // The other slider styles draw a track that is smaller than the control.
    val surfaceModifier =
        if (fillHeight) Modifier.modularSurface(axQsSliderShape()) else Modifier
    val touchModifier =
        if (vertical && LocalModularQsLook.current.cosTouch) Modifier.cosStretch(limits)
        else Modifier
    Box(
        modifier = modifier.then(touchModifier).then(surfaceModifier).then(mirrorModifier),
        contentAlignment = Alignment.Center,
    ) {
        val view = LocalView.current
        val layoutDirection = LocalLayoutDirection.current
        val inputModifier =
            if (vertical) {
                Modifier.interceptParentScroll(interceptParentScroll, view)
            } else {
                Modifier
            }
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize().then(inputModifier),
            contentAlignment = Alignment.Center,
        ) {
            val sliderHeight =
                axQsSliderTrackHeight(
                    if (vertical) maxWidth else HorizontalSliderThumbHeight,
                    vertical,
                )
            val sliderLayoutDirection = if (vertical) LayoutDirection.Ltr else layoutDirection
            Box(
                // Not the size from above, which stays the final one while the slider moves from
                // one panel to the other and changes its size.
                modifier =
                    when {
                        vertical -> Modifier.turnedSlider()
                        fillHeight -> Modifier.fillMaxSize()
                        else ->
                            Modifier.fillMaxWidth().requiredHeight(HorizontalSliderThumbHeight)
                    },
                contentAlignment = Alignment.Center,
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides sliderLayoutDirection) {
                    content(sliderHeight, vertical)
                }
            }
        }
    }
}

/** Fills the space with a horizontal slider that is turned to go up. */
private fun Modifier.turnedSlider(): Modifier =
    layout { measurable, constraints ->
            val width = constraints.maxWidth
            val height = constraints.maxHeight
            val placeable = measurable.measure(Constraints.fixed(height, width))
            layout(width, height) {
                placeable.place((width - placeable.width) / 2, (height - placeable.height) / 2)
            }
        }
        .rotate(-90f)

private fun Modifier.interceptParentScroll(enabled: Boolean, view: View): Modifier {
    if (!enabled) return this
    return pointerInput(view) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
            view.parent?.requestDisallowInterceptTouchEvent(true)
            try {
                var pressed = true
                while (pressed) {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                    pressed = event.changes.any { it.pressed }
                }
            } finally {
                view.parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
    }
}

@Composable
@ReadOnlyComposable
internal fun axQsControlShape(
    control: AxQsControl,
    span: AxQsSpan,
    verticalStyle: AxQsVerticalSliderStyle = AxQsVerticalSliderStyle.M3_EXPRESSIVE,
): Shape {
    val look = LocalModularQsLook.current
    return when {
        control == AxQsControl.RINGER || control == AxQsControl.DEVICES -> look.pillShape
        control == AxQsControl.MEDIA && span.rows == 1 -> look.pillShape
        control.isVerticalSlider ->
            when (axQsSliderStyle(verticalStyle)) {
                AxQsVerticalSliderStyle.M3_EXPRESSIVE -> VerticalSliderShape
                AxQsVerticalSliderStyle.PLATFORM -> CircleShape
                AxQsVerticalSliderStyle.FLAT -> axQsSliderShape()
            }
        control.isHorizontalSlider ->
            if (axQsSliderStyle(verticalStyle) == AxQsVerticalSliderStyle.FLAT) axQsSliderShape()
            else HorizontalSliderShape
        span == AxQsSpan.TileDefault && control != AxQsControl.MEDIA -> CircleShape
        else -> LocalModularQsLook.current.cardShape
    }
}

/** The style of a slider. Only a flat one can have a shape that is set. */
@Composable
@ReadOnlyComposable
private fun axQsSliderStyle(picked: AxQsVerticalSliderStyle): AxQsVerticalSliderStyle =
    if (LocalQsSliderSettings.current.shape == QsSliderShape.STYLE) picked
    else AxQsVerticalSliderStyle.FLAT

/** The shape of a flat slider: the one that is set, or else the one of the style. */
@Composable
@ReadOnlyComposable
private fun axQsSliderShape(): RoundedCornerShape =
    when (LocalQsSliderSettings.current.shape) {
        QsSliderShape.STYLE -> LocalModularQsLook.current.pillShape
        QsSliderShape.CIRCLE -> RoundedCornerShape(percent = 50)
        QsSliderShape.ROUNDED_SQUARE -> RoundedSquareSliderShape
        QsSliderShape.SQUARE -> SquareSliderShape
    }

private val RoundedSquareSliderShape = RoundedCornerShape(12.dp)
private val SquareSliderShape = RoundedCornerShape(0.dp)
private val HorizontalSliderCornerRadius = 12.dp
private val VerticalSliderShape = RoundedCornerShape(30)
private val HorizontalSliderShape = RoundedCornerShape(HorizontalSliderCornerRadius)
private val AxSliderTrackHeight = 64.dp
private val PlatformSliderFramePadding = 4.dp
private val AxSliderTrackInsideCornerRadius = 2.dp
private val AxSliderThumbWidth = 4.dp
private val AxSliderThumbTrackGap = 6.dp
private val AxSliderIconSize = 20.dp
private val FlatSliderIconSize = 24.dp
private val HorizontalSliderTrackHeight = 40.dp
private val HorizontalSliderThumbHeight = 52.dp
private val HorizontalSliderIconSize = 28.dp
private const val VERTICAL_SLIDER_CORNER_DIVISOR = 3.333f

internal fun axQsSliderTrackHeight(availableHeight: Dp, vertical: Boolean): Dp {
    return if (vertical) {
        AxSliderTrackHeight * (availableHeight / AxTileDefaults.TileHeight)
    } else {
        HorizontalSliderTrackHeight
    }
}

@Composable
private fun AxQsSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: (() -> Unit)?,
    valueRange: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    interactionSource: MutableInteractionSource,
    sliderHeight: Dp,
    vertical: Boolean,
    verticalStyle: AxQsVerticalSliderStyle,
    trackBackgroundColor: Color = Color.Transparent,
    iconOnFill: Color = ModularQsColors.palette.sliderIconOnFill,
    iconOnTrack: Color = MaterialTheme.colorScheme.onSurface,
    /** The part of its height that the icon of a flat slider takes, null for a set size. */
    flatIconFraction: Float? = null,
    icon: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
) {
    val inactiveTrackColor = ModularQsColors.surfaceOffGlass()
    val sliderScale = if (vertical) sliderHeight / AxSliderTrackHeight else 1f
    val iconSize = if (vertical) AxSliderIconSize * sliderScale else HorizontalSliderIconSize
    val sliderStyle = axQsSliderStyle(verticalStyle)
    if (sliderStyle == AxQsVerticalSliderStyle.FLAT) {
        DragOnly(
            value = value,
            valueRange = valueRange,
            enabled = enabled,
            interactionSource = interactionSource,
            onValueChange = onValueChange,
            onValueChangeFinished = { onValueChangeFinished?.invoke() },
            modifier = modifier,
        ) {
            AxQsFlatSlider(
                value = value,
                onValueChange = onValueChange,
                onValueChangeFinished = onValueChangeFinished,
                valueRange = valueRange,
                enabled = enabled,
                interactionSource = interactionSource,
                iconOnFill = iconOnFill,
                iconOnTrack = iconOnTrack,
                // The glass behind the track is gone while only the slider is shown.
                trackColor =
                    if (
                        ModularQsColors.palette.surfaceOffGlass != null &&
                            trackBackgroundColor != Color.Transparent
                    ) {
                        trackBackgroundColor
                    } else {
                        ModularQsColors.sliderTrack()
                    },
                icon = {
                    val size =
                        flatIconFraction?.let { Modifier.fillMaxHeight(it).aspectRatio(1f) }
                            ?: Modifier.size(FlatSliderIconSize)
                    icon(size.rotate(if (vertical) 90f else 0f))
                },
            )
        }
        return
    }
    if (vertical && sliderStyle == AxQsVerticalSliderStyle.PLATFORM) {
        val platformTrackColor =
            if (trackBackgroundColor == Color.Transparent) {
                inactiveTrackColor
            } else {
                trackBackgroundColor
            }
        val framePadding = PlatformSliderFramePadding * sliderScale
        val frameHeight = AxTileDefaults.TileHeight * sliderScale
        val platformSliderHeight = (frameHeight - framePadding * 2).coerceAtLeast(0.dp)
        Box(
            modifier =
                modifier
                    .requiredHeight(frameHeight)
                    .clip(RoundedCornerShape(frameHeight / 2))
                    .background(platformTrackColor)
                    .padding(framePadding),
            contentAlignment = Alignment.Center,
        ) {
            DragOnly(
                value = value,
                valueRange = valueRange,
                enabled = enabled,
                interactionSource = interactionSource,
                onValueChange = onValueChange,
                onValueChangeFinished = { onValueChangeFinished?.invoke() },
                modifier = Modifier.fillMaxWidth(),
            ) {
                PlatformSlider(
                    value = value,
                    onValueChange = onValueChange,
                    onValueChangeFinished = onValueChangeFinished,
                    valueRange = valueRange,
                    enabled = enabled,
                    interactionSource = interactionSource,
                    colors =
                        PlatformSliderColors(
                            trackColor = platformTrackColor,
                            indicatorColor = MaterialTheme.colorScheme.primary,
                            iconColor = MaterialTheme.colorScheme.onPrimary,
                            labelColorOnIndicator = MaterialTheme.colorScheme.onPrimary,
                            labelColorOnTrack = MaterialTheme.colorScheme.onSurface,
                            disabledTrackColor = platformTrackColor.copy(alpha = 0.38f),
                            disabledIndicatorColor =
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.38f),
                            disabledIconColor =
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                            disabledLabelColor =
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                        ),
                    draggingCornersRadius =
                        PlatformSliderDefaults.DefaultPlatformSliderDraggingCornerRadius * sliderScale,
                    icon = { icon(Modifier.size(iconSize).rotate(90f)) },
                )
            }
        }
        return
    }
    val colors =
        SliderDefaults.colors(
            thumbColor = MaterialTheme.colorScheme.primary,
            activeTrackColor = MaterialTheme.colorScheme.primary,
            activeTickColor = MaterialTheme.colorScheme.onPrimary,
            inactiveTrackColor = inactiveTrackColor,
            inactiveTickColor = MaterialTheme.colorScheme.onSurface,
            disabledThumbColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
            disabledActiveTrackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.38f),
            disabledActiveTickColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.38f),
            disabledInactiveTrackColor = inactiveTrackColor.copy(alpha = 0.38f),
            disabledInactiveTickColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        )
    val thumbSize =
        if (vertical) {
            DpSize(
                width = AxSliderThumbWidth * sliderScale,
                height = AxTileDefaults.TileHeight * sliderScale,
            )
        } else {
            DpSize(width = AxSliderThumbWidth, height = HorizontalSliderThumbHeight)
        }
    val trackCornerSize =
        if (vertical) sliderHeight / VERTICAL_SLIDER_CORNER_DIVISOR
        else HorizontalSliderCornerRadius
    val trackShape = if (vertical) VerticalSliderShape else HorizontalSliderShape
    DragOnly(
        value = value,
        valueRange = valueRange,
        enabled = enabled,
        interactionSource = interactionSource,
        onValueChange = onValueChange,
        onValueChangeFinished = { onValueChangeFinished?.invoke() },
        modifier = modifier,
    ) {
        Slider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange,
            enabled = enabled,
            interactionSource = interactionSource,
            colors = colors,
            thumb = {
                SliderDefaults.Thumb(
                    interactionSource = interactionSource,
                    enabled = enabled,
                    colors = colors,
                    thumbSize = thumbSize,
                )
            },
            track = { sliderState ->
                SliderTrack(
                    sliderState = sliderState,
                    isEnabled = enabled,
                    colors = colors,
                    trackCornerSize = trackCornerSize,
                    trackInsideCornerSize = AxSliderTrackInsideCornerRadius,
                    thumbTrackGapSize = AxSliderThumbTrackGap,
                    trackSize = sliderHeight,
                    modifier = Modifier.background(trackBackgroundColor, trackShape),
                    activeTrackEndIcon = { iconsState ->
                        AxQsSliderIcon(
                            visible =
                                if (vertical) {
                                    iconsState.isActiveTrackEndIconVisible
                                } else {
                                    !iconsState.isInactiveTrackEndIconVisible
                                },
                            vertical = vertical,
                            size = iconSize,
                            icon = icon,
                        )
                    },
                    inactiveTrackEndIcon = { iconsState ->
                        AxQsSliderIcon(
                            visible =
                                if (vertical) {
                                    !iconsState.isActiveTrackEndIconVisible
                                } else {
                                    iconsState.isInactiveTrackEndIconVisible
                                },
                            vertical = vertical,
                            size = iconSize,
                            icon = icon,
                        )
                    },
                )
            },
        )
    }
}

/** A capsule without a thumb: the fill ends in a flat edge where the finger is. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AxQsFlatSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: (() -> Unit)?,
    valueRange: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    interactionSource: MutableInteractionSource,
    iconOnFill: Color,
    iconOnTrack: Color,
    trackColor: Color,
    icon: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fillColor = ModularQsColors.sliderFill()
    val look = LocalModularQsLook.current
    val shape = axQsSliderShape()
    val sliderShape = LocalQsSliderSettings.current.shape
    val roundFill =
        look.roundSliderFill &&
            (sliderShape == QsSliderShape.STYLE || sliderShape == QsSliderShape.CIRCLE)
    val light =
        if (look.cosTouch && enabled) Modifier.cosSpotLight(shape, CosSpotLightMedium) else Modifier
    val range = valueRange.endInclusive - valueRange.start
    val fraction =
        if (range > 0f) ((value - valueRange.start) / range).coerceIn(0f, 1f) else 0f
    val sliderAlpha = if (enabled) 1f else 0.38f
    val glassAlpha = LocalFlatSliderAlpha.current
    SideEffect { glassAlpha?.floatValue = sliderAlpha }
    // Drawn here and not as the track of the slider, which leaves a gap at both ends of it.
    BoxWithConstraints(
        contentAlignment = Alignment.CenterStart,
        modifier =
            modifier
                .fillMaxSize()
                .graphicsLayer { alpha = sliderAlpha }
                .clip(shape)
                .then(light)
                .background(trackColor)
                .drawBehind {
                    val isRtl = layoutDirection == LayoutDirection.Rtl
                    val width = size.width * fraction
                    if (roundFill && width > 0f) {
                        // Never narrower than a circle, so that its ends stay round.
                        val round = maxOf(width, minOf(size.height, size.width))
                        drawRoundRect(
                            fillColor,
                            Offset(if (isRtl) size.width - round else 0f, 0f),
                            Size(round, size.height),
                            CornerRadius(size.height / 2),
                        )
                    } else {
                        val left = if (isRtl) size.width - width else 0f
                        drawRect(fillColor, Offset(left, 0f), Size(width, size.height))
                    }
                },
    ) {
        val iconCenter = maxHeight / 2
        val fill = maxWidth * fraction
        // The round fill is never narrower than the circle that the icon is in.
        val isOnFill = if (roundFill) fill > 0.dp else fill >= iconCenter
        val tint = if (isOnFill) iconOnFill else iconOnTrack
        CompositionLocalProvider(LocalContentColor provides tint) {
            Box(
                // By the height at layout, as the one from above stays that of one panel while the
                // slider moves to the other. It can be lower than its icon then.
                Modifier.layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                    val start = ((constraints.maxHeight - placeable.height) / 2).coerceAtLeast(0)
                    layout(start + placeable.width, placeable.height) {
                        placeable.placeRelative(start, 0)
                    }
                }
            ) {
                icon()
            }
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange,
            enabled = enabled,
            interactionSource = interactionSource,
            modifier = Modifier.fillMaxSize(),
            thumb = { Spacer(Modifier.width(0.dp).fillMaxHeight()) },
            track = { Spacer(Modifier.fillMaxSize()) },
        )
    }
}

@Composable
private fun AxQsSliderIcon(
    visible: Boolean,
    vertical: Boolean,
    size: Dp,
    icon: @Composable (Modifier) -> Unit,
) {
    SliderIcon(
        isVisible = visible,
        icon = { icon(Modifier.size(size).rotate(if (vertical) 90f else 0f)) },
    )
}

@Composable
internal fun AxQsSliderPreview(
    control: AxQsControl,
    verticalStyle: AxQsVerticalSliderStyle,
    brightnessViewModel: BrightnessSliderViewModel,
    volumeViewModel: AudioStreamSliderViewModel? = null,
    modifier: Modifier = Modifier,
) {
    AxQsSliderControl(
        vertical = control.isVerticalSlider,
        modifier = modifier,
        interceptParentScroll = false,
        fillHeight = axQsSliderStyle(verticalStyle) == AxQsVerticalSliderStyle.FLAT,
    ) { sliderHeight, vertical ->
        Box(Modifier.fillMaxSize().gesturesDisabled().clearAndSetSemantics {}) {
            when (control) {
                AxQsControl.BRIGHTNESS,
                AxQsControl.BRIGHTNESS_HORIZONTAL ->
                    AxBrightnessSlider(
                        viewModel = brightnessViewModel,
                        sliderHeight = sliderHeight,
                        vertical = vertical,
                        verticalStyle = verticalStyle,
                        interactive = false,
                        modifier = Modifier.fillMaxSize(),
                    )
                AxQsControl.VOLUME,
                AxQsControl.VOLUME_HORIZONTAL ->
                    if (volumeViewModel != null) {
                        AxVolumeSlider(
                            viewModel = volumeViewModel,
                            interactive = false,
                            sliderHeight = sliderHeight,
                            vertical = vertical,
                            verticalStyle = verticalStyle,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                else -> Unit
            }
        }
    }
}

@Composable
internal fun AxQsBrightnessControl(
    vertical: Boolean,
    verticalStyle: AxQsVerticalSliderStyle,
    viewModel: BrightnessSliderViewModel,
    entranceProgress: () -> Float,
    modifier: Modifier = Modifier,
) {
    var dragging by remember(vertical) { mutableStateOf(false) }
    val mirrorInOverlay = dragging && viewModel.showMirror
    AxQsSliderControl(
        vertical = vertical,
        mirrorInOverlay = mirrorInOverlay,
        entranceProgress = entranceProgress,
        modifier = modifier,
        fillHeight = axQsSliderStyle(verticalStyle) == AxQsVerticalSliderStyle.FLAT,
    ) { sliderHeight, verticalSlider ->
        AxBrightnessSlider(
            viewModel = viewModel,
            onDraggingChanged = { dragging = it },
            sliderHeight = sliderHeight,
            vertical = verticalSlider,
            verticalStyle = verticalStyle,
            mirrorInOverlay = mirrorInOverlay,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun AxBrightnessSlider(
    viewModel: BrightnessSliderViewModel,
    sliderHeight: Dp,
    vertical: Boolean,
    verticalStyle: AxQsVerticalSliderStyle,
    interactive: Boolean = true,
    mirrorInOverlay: Boolean = false,
    onDraggingChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val gamma = viewModel.currentBrightness.value
    if (gamma == BrightnessSliderViewModel.initialValue.value) return

    var value by remember(gamma) { mutableIntStateOf(gamma) }
    val animatedValue by
        animateFloatAsState(targetValue = value.toFloat(), label = "AxBrightnessSliderValue")
    val valueRange =
        viewModel.minBrightness.value.toFloat()..viewModel.maxBrightness.value.toFloat()
    val interactionSource = remember { MutableInteractionSource() }
    val sliderSettings = LocalQsSliderSettings.current
    val hapticsViewModel: SliderHapticsViewModel? =
        if (sliderSettings.haptics) {
            rememberViewModel(traceName = "AxBrightnessSliderHaptics") {
                viewModel.hapticsViewModelFactory.create(
                    interactionSource,
                    valueRange,
                    Orientation.Horizontal,
                    SliderHapticFeedbackConfig(maxVelocityToScale = 1f),
                    SeekableSliderTrackerConfig(),
                )
            }
        } else {
            null
        }
    val restriction by
        viewModel.policyRestriction.collectAsStateWithLifecycle(
            initialValue = PolicyRestriction.NoRestriction
        )
    val restricted = restriction as? PolicyRestriction.Restricted
    val enabled = restricted == null
    val overriddenByApp by viewModel.brightnessOverriddenByWindow.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    val contentDescription = stringResource(R.string.accessibility_brightness)
    val mirrorBackgroundColor = ModularQsColors.surfaceOffGlass()
    var dragging by remember { mutableStateOf(false) }
    val details = LocalStyledPanelDetails.current
    val autoAvailable =
        remember(context) {
            context.resources.getBoolean(
                com.android.internal.R.bool.config_automatic_brightness_available
            )
        }
    // A tap on the icon switches automatic brightness, but not on the mirror or in the editor.
    val iconSwitch = remember { AxQsSliderIconSwitch() }
    val iconTappable by
        rememberUpdatedState(
            interactive &&
                enabled &&
                autoAvailable &&
                sliderSettings.autoSwitch &&
                !mirrorInOverlay
        )
    val autoProgress =
        animateFloatAsState(
            targetValue = if (viewModel.autoMode) 1f else 0f,
            label = "AxBrightnessSliderAuto",
        )
    val palette = ModularQsColors.palette
    fun iconColor(color: Color) =
        palette.autoBrightnessIcon?.let { lerp(color, it, autoProgress.value) } ?: color
    val currentDragging by rememberUpdatedState(dragging)
    val currentOnDraggingChanged by rememberUpdatedState(onDraggingChanged)
    val inputModifier =
        if (interactive) {
            Modifier
                .semantics(mergeDescendants = true) {
                    text = AnnotatedString(contentDescription)
                    details?.let { panel ->
                        onLongClick {
                            panel.onBrightness()
                            true
                        }
                    }
                }
                .then(details?.let { Modifier.sliderLongPress(it.onBrightness) } ?: Modifier)
                .then(iconSwitch.sliderModifier({ iconTappable }, viewModel::onIconClick))
                .sliderPercentage {
                    (value - valueRange.start) / (valueRange.endInclusive - valueRange.start)
                }
                .pointerInteropFilter {
                    if (
                        it.actionMasked == MotionEvent.ACTION_UP ||
                            it.actionMasked == MotionEvent.ACTION_CANCEL
                    ) {
                        viewModel.emitBrightnessTouchForFalsing()
                    }
                    false
                }
                .then(
                    if (restricted != null) {
                        Modifier.clickable(interactionSource = null, indication = null) {
                            viewModel.showPolicyRestrictionDialog(restricted)
                        }
                    } else {
                        Modifier
                    }
                )
        } else {
            Modifier
        }

    DisposableEffect(viewModel) {
        onDispose {
            if (currentDragging) {
                viewModel.setIsDragging(false)
                currentOnDraggingChanged(false)
            }
        }
    }

    LaunchedEffect(interactionSource, overriddenByApp) {
        interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start && overriddenByApp) {
                viewModel.showToast(context, com.android.internal.R.string.brightness_unable_adjust_msg)
            }
        }
    }

    AxQsSlider(
        value = animatedValue,
        onValueChange = { newValue ->
            if (interactive && enabled && !overriddenByApp) {
                hapticsViewModel?.onValueChange(newValue)
                value = newValue.toInt()
                if (!dragging) {
                    dragging = true
                    viewModel.setIsDragging(true)
                    onDraggingChanged(true)
                }
                coroutineScope.launch { viewModel.onDrag(Drag.Dragging(GammaBrightness(value))) }
            }
        },
        onValueChangeFinished = {
            if (interactive && enabled && !overriddenByApp) {
                hapticsViewModel?.onValueChangeEnded()
                coroutineScope.launch { viewModel.onDrag(Drag.Stopped(GammaBrightness(value))) }
            }
            if (dragging) {
                dragging = false
                viewModel.setIsDragging(false)
                onDraggingChanged(false)
            }
        },
        valueRange = valueRange,
        enabled = enabled,
        interactionSource = interactionSource,
        sliderHeight = sliderHeight,
        vertical = vertical,
        verticalStyle = verticalStyle,
        trackBackgroundColor = if (mirrorInOverlay) mirrorBackgroundColor else Color.Transparent,
        iconOnFill = iconColor(palette.sliderIconOnFill),
        iconOnTrack = iconColor(MaterialTheme.colorScheme.onSurface),
        icon = { iconModifier ->
            val lookIcon = LocalModularQsLook.current.brightnessIcon
            val switchModifier =
                if (iconTappable) {
                    iconSwitch.iconModifier(
                        label = stringResource(R.string.quick_settings_autobrightness_label),
                        checked = viewModel.autoMode,
                        onToggle = viewModel::onIconClick,
                    )
                } else {
                    Modifier
                }
            if (lookIcon != null) {
                Icon(
                    painter = painterResource(lookIcon),
                    contentDescription = null,
                    modifier =
                        iconModifier.then(switchModifier).axBrightnessAutoMark {
                            autoProgress.value
                        },
                )
            } else {
                AxBrightnessGlyph(
                    level = { sliderGlyphLevel(animatedValue, valueRange) },
                    auto = { autoProgress.value },
                    modifier = iconModifier.then(switchModifier),
                )
            }
        },
        modifier =
            modifier
                .fillMaxWidth()
                .sysuiResTag("ax_brightness_slider")
                .then(inputModifier),
    )
}

/**
 * A button at the end of a flat brightness slider that opens what a long press on the slider opens.
 */
@Composable
internal fun AxQsSliderDetailsButton(
    viewModel: BrightnessSliderViewModel,
    modifier: Modifier = Modifier,
) {
    val details = LocalStyledPanelDetails.current ?: return
    val min = viewModel.minBrightness.value
    val max = viewModel.maxBrightness.value
    val fraction =
        (viewModel.currentBrightness.value - min).toFloat() / (max - min).coerceAtLeast(1)
    BoxWithConstraints(modifier) {
        // The icon has the color of what is under it, the fill or the track.
        val tint =
            if (maxWidth * fraction >= maxWidth - maxHeight / 2) {
                ModularQsColors.palette.sliderIconOnFill
            } else {
                MaterialTheme.colorScheme.onSurface
            }
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier.align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .aspectRatio(1f, matchHeightConstraintsFirst = true)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = details.onBrightness),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_more_vert),
                contentDescription =
                    stringResource(R.string.accessibility_long_click_tile_details),
                tint = tint,
                modifier = Modifier.size(FlatSliderIconSize),
            )
        }
    }
}

@Composable
internal fun AxQsVolumeControl(
    vertical: Boolean,
    verticalStyle: AxQsVerticalSliderStyle,
    viewModel: AudioStreamSliderViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.slider.collectAsStateWithLifecycle()
    val details = LocalStyledPanelDetails.current
    val context = LocalContext.current
    val audioManager = remember(context) { context.getSystemService(AudioManager::class.java) }
    val limits =
        remember(details, audioManager) {
            details?.mediaVolumeRequests?.mapNotNull {
                when (audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC)) {
                    audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) -> true
                    audioManager?.getStreamMinVolume(AudioManager.STREAM_MUSIC) -> false
                    else -> null
                }
            }
        }
    AxQsSliderControl(
        vertical = vertical,
        modifier = modifier,
        fillHeight = axQsSliderStyle(verticalStyle) == AxQsVerticalSliderStyle.FLAT,
        limits = limits,
    ) { sliderHeight, rotated ->
        AxVolumeSliderContent(
            state = state,
            viewModel = viewModel,
            sliderHeight = sliderHeight,
            vertical = rotated,
            verticalStyle = verticalStyle,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun AxVolumeSlider(
    viewModel: AudioStreamSliderViewModel,
    sliderHeight: Dp,
    vertical: Boolean,
    verticalStyle: AxQsVerticalSliderStyle,
    interactive: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.slider.collectAsStateWithLifecycle()
    AxVolumeSliderContent(
        state = state,
        viewModel = viewModel,
        sliderHeight = sliderHeight,
        vertical = vertical,
        verticalStyle = verticalStyle,
        interactive = interactive,
        modifier = modifier,
    )
}

@Composable
private fun AxVolumeSliderContent(
    state: SliderState,
    viewModel: AudioStreamSliderViewModel,
    sliderHeight: Dp,
    vertical: Boolean,
    verticalStyle: AxQsVerticalSliderStyle,
    interactive: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val value by axVolumeValueState(state)
    val interactionSource = remember { MutableInteractionSource() }
    val hapticsViewModel =
        axVolumeHapticsViewModel(
            value = value,
            state = state,
            interactionSource = interactionSource,
            factory =
                if (interactive && LocalQsSliderSettings.current.haptics) {
                    viewModel.getSliderHapticsViewModelFactory()
                } else {
                    null
                },
        )

    val details = LocalStyledPanelDetails.current
    val look = LocalModularQsLook.current
    val output =
        if (look.volumeOutputIcon) {
            rememberColorOSMediaOutput()
        } else {
            ColorOSMediaOutput.Other
        }
    val iconRes = state.icon?.resId
    // The call stream keeps its own icon, the ones of the panel style are for media.
    val call = iconRes == R.drawable.ic_call
    val muted =
        state !is SliderState.Empty &&
            (state.value <= state.valueRange.start || iconRes == R.drawable.ic_volume_off)
    // Other routes and audio sharing have icons of their own.
    val glyph =
        when {
            output != ColorOSMediaOutput.Other || look.volumeIcon != null -> null
            iconRes == R.drawable.ic_music_note -> AxVolumeGlyphShape.NOTE
            iconRes == R.drawable.ic_volume_on -> AxVolumeGlyphShape.SPEAKER
            iconRes == R.drawable.ic_volume_off ->
                if (booleanResource(R.bool.config_enableDesktopAudioUiCustomizations)) {
                    AxVolumeGlyphShape.SPEAKER
                } else {
                    AxVolumeGlyphShape.NOTE
                }
            else -> null
        }
    val waves =
        animateFloatAsState(
            if (muted) {
                0f
            } else {
                volumeGlyphWaves(sliderGlyphLevel(state.value, state.valueRange))
            },
            label = "AxVolumeSliderWaves",
        )
    val cross = animateFloatAsState(if (muted) 1f else 0f, label = "AxVolumeSliderCross")

    AxQsSlider(
        value = value,
        valueRange = state.valueRange,
        onValueChange = { newValue ->
            hapticsViewModel?.addVelocityDataPoint(newValue)
            if (interactive) viewModel.onValueChanged(state, newValue)
        },
        onValueChangeFinished = {
            hapticsViewModel?.onValueChangeEnded()
            if (interactive) viewModel.onValueChangeFinished()
        },
        enabled = state.isEnabled,
        interactionSource = interactionSource,
        sliderHeight = sliderHeight,
        vertical = vertical,
        verticalStyle = verticalStyle,
        iconOnFill = ModularQsColors.palette.volumeIconOnFill,
        flatIconFraction = look.volumeIconFraction,
        icon = { iconModifier ->
            val lookIcon =
                when (if (call) null else output) {
                    ColorOSMediaOutput.Wired ->
                        if (muted) {
                            R.drawable.ic_coloros_volume_headphones_mute
                        } else {
                            R.drawable.ic_coloros_volume_headphones
                        }
                    ColorOSMediaOutput.Bluetooth ->
                        if (muted) R.drawable.ic_volume_media_bt_mute
                        else R.drawable.ic_volume_media_bt
                    else -> if (muted) look.volumeMutedIcon else look.volumeIcon
                }
            val icon = state.icon
            if (glyph != null) {
                AxVolumeGlyph(
                    shape = glyph,
                    waves = { waves.value },
                    cross = { cross.value },
                    modifier = iconModifier,
                )
            } else if (lookIcon != null) {
                Icon(
                    painter = painterResource(lookIcon),
                    contentDescription = null,
                    modifier = iconModifier,
                )
            } else if (icon != null) {
                SystemUiIcon(icon = icon, modifier = iconModifier)
            } else {
                Icon(
                    painter = painterResource(R.drawable.ic_music_note),
                    contentDescription = null,
                    modifier = iconModifier,
                )
            }
        },
        modifier =
            modifier
                .sysuiResTag("ax_volume_slider")
                .then(
                    details
                        ?.takeIf { interactive }
                        ?.let { Modifier.sliderLongPress(it.onVolume) } ?: Modifier
                )
                .clearAndSetSemantics {
                if (interactive) {
                    details?.let { panel ->
                        onLongClick {
                            panel.onVolume()
                            true
                        }
                    }
                }
                if (state.isEnabled) {
                    contentDescription = state.a11yContentDescription
                    state.a11yStateDescription?.let { stateDescription = it }
                    progressBarRangeInfo = ProgressBarRangeInfo(state.value, state.valueRange)
                    if (interactive) {
                        setProgress { targetValue ->
                            val direction =
                                when {
                                    targetValue > value -> 1
                                    targetValue < value -> -1
                                    else -> 0
                                }
                            viewModel.onValueChanged(
                                state,
                                (value + direction * state.step).coerceIn(
                                    state.valueRange.start,
                                    state.valueRange.endInclusive,
                                ),
                            )
                            true
                        }
                    }
                } else {
                    disabled()
                    contentDescription =
                        state.disabledMessage?.let { "${state.label}, $it" } ?: state.label
                }
            },
    )
}

@Composable
private fun axVolumeValueState(state: SliderState): State<Float> {
    val value = remember { Animatable(state.value) }
    var previousState by remember { mutableStateOf<SliderState?>(null) }
    LaunchedEffect(state.value, state.isEnabled) {
        val previous = previousState
        previousState = state
        if (
            previous == null ||
                previous is SliderState.Empty ||
                previous.isEnabled != state.isEnabled
        ) {
            value.snapTo(state.value)
        } else {
            value.animateTo(state.value)
        }
    }
    return value.asState()
}

@Composable
private fun axVolumeHapticsViewModel(
    value: Float,
    state: SliderState,
    interactionSource: MutableInteractionSource,
    factory: SliderHapticsViewModel.Factory?,
): SliderHapticsViewModel? {
    return factory?.let {
        val configs =
            VolumeHapticsConfigsProvider.discreteConfigs(
                1f / (state.valueRange.endInclusive - state.valueRange.start),
                state.hapticFilter,
            )
        rememberViewModel(traceName = "AxVolumeSliderHaptics") {
                it.create(
                    interactionSource,
                    state.valueRange,
                    Orientation.Horizontal,
                    configs.hapticFeedbackConfig,
                    configs.sliderTrackerConfig,
                )
            }
            .also { hapticsViewModel ->
                var lastStep by remember { mutableFloatStateOf(round(value)) }
                LaunchedEffect(value) {
                    snapshotFlow { value }
                        .map { round(it) }
                        .filter { it != lastStep }
                        .distinctUntilChanged()
                        .collect { step ->
                            lastStep = step
                            hapticsViewModel.onValueChange(step)
                        }
                }
            }
    }
}
