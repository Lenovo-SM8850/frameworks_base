/*
 * SPDX-FileCopyrightText: Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.shared.style

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SliderColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import com.android.compose.theme.LocalAndroidColorScheme
import com.android.systemui.common.shared.colors.SystemUISliderColors
import com.android.systemui.cos.CosFeature
import com.android.systemui.cos.CosFeatures
import com.android.systemui.gradient.GradientColors
import com.android.systemui.qs.panels.shared.model.LocalQsGlass
import com.android.systemui.qs.panels.shared.model.LocalQsGlassTune
import com.android.systemui.qs.panels.ui.compose.glassy
import com.android.systemui.qs.panels.ui.compose.infinitegrid.glassButtonColors
import com.android.systemui.qs.panels.ui.compose.infinitegrid.glassButtonFill
import com.android.systemui.qs.panels.ui.compose.qsSliderStyle
import com.android.systemui.qs.panels.ui.compose.qsStyleSliderColors
import com.android.systemui.res.R
import com.android.systemui.shade.rememberShadeBlur
import com.android.systemui.shade.ui.ShadeColors
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

private val LocalShadeGlass = compositionLocalOf { false }

private val LocalColorOsShade = compositionLocalOf { false }

/** Whether the content sits on the glass of the ColorOS shade, see [ColorOsPanelGlass]. */
val colorOsGlassOn: Boolean
    @Composable
    @ReadOnlyComposable
    get() = LocalColorOsShade.current && ColorOsPanelGlass.isPresent

/** Whether the content sits on the Liquid Glass shade, see [ShadeGlass]. */
val shadeGlassOn: Boolean
    @Composable @ReadOnlyComposable get() = LocalShadeGlass.current

object ShadeGlassState {
    /** Emits whether Liquid Glass is on, now and whenever it or its look changes. */
    @JvmStatic
    fun changes(context: Context): Flow<Boolean> {
        val enabled = LiquidGlass.enabled(context)
        val cosStyle = LiquidGlass.cosStyle(context)
        // The look of the glass counts as a change too.
        val looks = snapshotFlow {
            Triple(enabled.value, LiquidGlassTune.generation.value, cosStyle.value)
        }
        return combine(looks, CosFeatures.state(context, CosFeature.Shade)) { look, _ ->
            look.first
        }
    }
}

/**
 * Puts [content] on the glass of the shade while the shade can blur. The glass of ColorOS is dark
 * in both themes, see [GlassTheme], and the one of iOS follows the theme, see [shadeGlassSurface].
 * The glass of the tiles is a blur region of the window, which follows neither the alpha nor the
 * clip of the content: [alpha] and [clipBottom] hand it both.
 */
@Composable
fun ShadeGlass(
    blurSupported: Boolean,
    alpha: () -> Float = { 1f },
    clipBottom: () -> Float = { Float.POSITIVE_INFINITY },
    content: @Composable () -> Unit,
) {
    val isFlat = ShadeColors.isNothingFlatPanel(LocalContext.current)
    val liquidGlass = liquidGlassEnabled()
    val colorOsShade = rememberColorOsShade()
    val shadeBlur = rememberShadeBlur()
    val onGlass = blurSupported && !isFlat
    GlassTheme(onGlass) {
        if (!onGlass || (!liquidGlass && !colorOsShade)) {
            content()
        } else {
            CompositionLocalProvider(
                // The ColorOS shade has its own glass.
                LocalShadeGlass provides !colorOsShade,
                LocalColorOsShade provides (colorOsShade && shadeBlur),
                LocalGlassClipBottom provides clipBottom,
            ) {
                GlassFade(alpha, content)
            }
        }
    }
}

/**
 * Whether the shade has a light background, from outside of its [ShadeGlass].
 *
 * @param blurSupported whether the shade can blur, which it is opaque and follows the theme without
 */
@Composable
fun rememberShadeBackgroundLight(blurSupported: Boolean): Boolean {
    // Read them all on every composition: skipping one behind && or || moves the slots of the rest.
    val isDarkTheme = rememberSystemDarkTheme()
    val isDarkGlass = rememberDarkGlass()
    val shadeBlur = rememberShadeBlur()
    val isFlat = ShadeColors.isNothingFlatPanel(LocalContext.current)
    return !isDarkTheme && !(isDarkGlass && shadeBlur && blurSupported && !isFlat)
}

/** Whether the theme around is the light one, whose glass is light with dark content on it. */
val isLightGlass: Boolean
    @Composable
    @ReadOnlyComposable
    get() = MaterialTheme.colorScheme.surface.luminance() >= .5f

/** The surface of a tile, card or button on the glass of the shade. */
val shadeGlassSurface: Color
    @Composable
    @ReadOnlyComposable
    get() = if (isLightGlass) Color.White.copy(alpha = .55f) else LiquidGlassSurface

/** What lies on a [shadeGlassSurface] or shows an empty part: icon circles and slider tracks. */
val shadeGlassControl: Color
    @Composable
    @ReadOnlyComposable
    get() = if (isLightGlass) Color.Black.copy(alpha = .08f) else LiquidGlassControl

/** Fades the glass in [content] by [alpha], which is read while drawing. */
@Composable
fun GlassFade(alpha: () -> Float, content: @Composable () -> Unit) {
    val outer = LocalGlassBlurAlpha.current
    val current by rememberUpdatedState(alpha)
    val fade = remember(outer) { { outer() * current() } }
    CompositionLocalProvider(LocalGlassBlurAlpha provides fade, content = content)
}

/** Ends the glass in [content] at [bottom] in the window, which is read while drawing. */
@Composable
fun GlassClip(bottom: () -> Float, content: @Composable () -> Unit) {
    val outer = LocalGlassClipBottom.current
    val current by rememberUpdatedState(bottom)
    val clip = remember(outer) { { minOf(outer(), current()) } }
    CompositionLocalProvider(LocalGlassClipBottom provides clip, content = content)
}

/** The tint behind the notifications on the glass: none, or a faint one with the dual tone shade. */
@Composable
fun shadeNotificationTint(): Color {
    val context = LocalContext.current
    if (!LiquidGlass.dualTone(context).value) return Color.Transparent
    return colorResource(R.color.notification_scrim_base)
        .copy(alpha = LiquidGlassTune.f("dual_tone", 0.12f).coerceIn(0f, 1f))
}

/**
 * The slider colors in the shade; [accent] colors the icon of the iOS look. A slider with a
 * [gradient] has no iOS look, as that one is white.
 */
@Composable
fun shadeSliderColors(accent: Color, gradient: GradientColors? = null): SliderColors {
    if (gradient == null) {
        // The Remix looks color the slider themselves.
        qsStyleSliderColors(qsSliderStyle(), onPanel = true)?.let {
            return it.glassy(LocalQsGlass.current, LocalQsGlassTune.current)
        }
    }
    val colors = SystemUISliderColors.Defaults
    return when {
        !shadeGlassOn -> colors
        liquidGlassIosSliders && gradient == null -> colors.iosGlass(accent)
        else -> colors.copy(inactiveTrackColor = shadeGlassControl)
    }
}

/**
 * The blur, the lit rim and the gradient or outline of a button next to a shade slider with
 * [shape], as the tiles have them on the glass. It goes below the [shadeButtonColor].
 */
@Composable
fun Modifier.shadeButtonGlass(
    shape: Shape,
    active: Boolean,
    hasGradient: Boolean = false,
): Modifier =
    when {
        !shadeGlassOn -> this
        active && hasGradient -> glassRim(shape)
        else -> glassRim(shape).glassButtonFill(active, shape)
    }

/**
 * The background of a button next to a shade slider.
 *
 * @param hasGradient whether the button has a gradient over its background while it is [active]
 */
@Composable
fun shadeButtonColor(active: Boolean, hasGradient: Boolean = false): Color {
    if (!active || !hasGradient) {
        glassButtonColors(active)?.let {
            return it.first
        }
    }
    return when {
        !active && shadeGlassOn -> if (isLightGlass) shadeGlassSurface else LiquidGlassControl
        !active -> LocalAndroidColorScheme.current.surfaceEffect1
        // White would not stand out from the buttons that are off on light glass.
        shadeGlassOn && liquidGlassIosSliders && !isLightGlass -> Color.White
        else -> MaterialTheme.colorScheme.primary
    }
}

/** The icon of a button next to a shade slider, see [shadeButtonColor]. */
@Composable
fun shadeButtonIconColor(active: Boolean, hasGradient: Boolean = false): Color {
    if (!active || !hasGradient) {
        glassButtonColors(active)?.let {
            return it.second
        }
    }
    return when {
        !active -> MaterialTheme.colorScheme.onSurface
        shadeGlassOn && liquidGlassIosSliders && !isLightGlass -> Color.Black
        else -> MaterialTheme.colorScheme.onPrimary
    }
}
