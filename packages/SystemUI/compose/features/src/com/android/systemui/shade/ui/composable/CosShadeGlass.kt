/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.shade.ui.composable

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import com.android.compose.animation.scene.ContentKey
import com.android.compose.animation.scene.SceneTransitionLayoutState
import com.android.internal.graphics.drawable.BackgroundBlurDrawable
import com.android.systemui.qs.shared.style.LiquidGlassShade
import com.android.systemui.qs.shared.style.LocalGlassBlurAlpha
import com.android.systemui.qs.shared.style.ShadeLaunchFade
import com.android.systemui.qs.shared.style.glassBlurRegion
import com.android.systemui.qs.shared.style.liquidGlassEnabled
import com.android.systemui.qs.shared.style.rememberColorOsShade
import com.android.systemui.qs.shared.style.rememberCosShadeGlass
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.rememberShadeBlur
import com.android.systemui.shade.ui.ShadeColors

private val Shades =
    setOf<ContentKey>(
        Scenes.Shade,
        Scenes.QuickSettings,
        Overlays.NotificationsShade,
        Overlays.QuickSettingsShade,
    )

/**
 * The glass of the ColorOS shade: one blur region of the panel material behind the whole shade, the
 * notifications and Quick Settings alike, so both sides of Dual Shade share it. The backgrounds of
 * the shade are clear over it.
 */
@Composable
fun CosShadeGlass(state: SceneTransitionLayoutState, isSplitShade: Boolean) {
    if (!rememberCosShadeGlass()) return
    // Liquid Glass has dark glass in both themes, the ColorOS panel follows the theme.
    val isColorOs = rememberColorOsShade()
    val isLight = isColorOs && !isSystemInDarkTheme()
    val visibility = rememberGlassVisibility(state, isColorOs, isSplitShade)
    CompositionLocalProvider(LocalGlassBlurAlpha provides visibility) {
        Spacer(
            Modifier.fillMaxSize()
                .glassBlurRegion(
                    RectangleShape,
                    material =
                        if (isLight) BackgroundBlurDrawable.MATERIAL_PANEL_LIGHT
                        else BackgroundBlurDrawable.MATERIAL_PANEL_DARK,
                    // A full radius at a low alpha leaves a blurred ghost over the app.
                    fadeRadius = true,
                    keepWhenFaded = isColorOs,
                )
                .drawBehind {
                    if (isLight) drawRect(LightVeil, alpha = visibility() * ShadeLaunchFade.alpha)
                }
        )
    }
}

/**
 * Fades out what a scene draws over the whole screen while the glass is shown. The glass is below
 * the scenes, so a scrim that a scene has for the wallpaper would darken the glass as well.
 */
@Composable
fun Modifier.hiddenByCosShadeGlass(state: SceneTransitionLayoutState): Modifier {
    if (!rememberCosShadeGlass()) return this
    val visibility = rememberGlassVisibility(state, rememberColorOsShade(), isSplitShade = false)
    return graphicsLayer { alpha = 1f - visibility() }
}

@Composable
private fun rememberGlassVisibility(
    state: SceneTransitionLayoutState,
    isColorOs: Boolean,
    isSplitShade: Boolean,
): () -> Float =
    remember(state, isColorOs, isSplitShade) {
        val blurAt: (Float) -> Float =
            if (isColorOs) {
                { shown -> LiquidGlassShade.colorOsBlurFraction(shown, isSplitShade) }
            } else {
                ::leadingBlur
            }
        val visibility = { shadeVisibility(state, blurAt) }
        visibility
    }

/**
 * Reports whether the background that the shade puts behind the navigation bar is light, so that the
 * buttons stay visible on it, or null while the shade is closed. Beside the panels of Dual Shade the
 * screen is still there: only the full screen glass or a dark scrim changes what is behind the bar.
 */
@Composable
fun ShadeNavigationBarAppearance(
    state: SceneTransitionLayoutState,
    isDualShade: Boolean,
    onChanged: (Boolean?) -> Unit,
) {
    val isColorOs = rememberColorOsShade()
    val isGlass = rememberCosShadeGlass()
    val isLiquidGlass = liquidGlassEnabled()
    val isBlurred = rememberShadeBlur()
    val isDarkTheme = isSystemInDarkTheme()
    val isFlat = ShadeColors.isNothingFlatPanel(LocalContext.current)
    val isCovered = !isDualShade || isGlass
    // The same colors as the text of the shade: Liquid Glass is dark in both themes, without blur
    // the shade has its solid panel.
    val isLight = !isDarkTheme && (isFlat || isColorOs || !isLiquidGlass || !isBlurred)
    val isShown by remember(state) { derivedStateOf { shadeVisibility(state) { it } > 0.5f } }
    val scrim = ShadeColors.shadePanelScrimBehind(LocalContext.current)
    val isScrimDark =
        ColorUtils.calculateLuminance(ColorUtils.compositeColors(scrim, android.graphics.Color.WHITE)) <
            DARK_SCRIM_LUMINANCE
    val appearance =
        when {
            !isShown -> null
            isCovered -> isLight
            // Without blur there is no scrim.
            isBlurred && isScrimDark -> false
            else -> null
        }
    val currentOnChanged by rememberUpdatedState(onChanged)
    LaunchedEffect(appearance) { currentOnChanged(appearance) }
    DisposableEffect(Unit) { onDispose { currentOnChanged(null) } }
}

private fun shadeVisibility(
    state: SceneTransitionLayoutState,
    blurAt: (Float) -> Float,
): Float {
    val transition = state.currentTransition
    val from = transition != null && transition.fromContent in Shades
    val to = transition != null && transition.toContent in Shades
    return when {
        from && to -> 1f
        to -> blurAt(transition!!.progress)
        from -> blurAt(1f - transition!!.progress)
        state.transitionState.currentScene in Shades ||
            state.transitionState.currentOverlays.any { it in Shades } -> 1f
        else -> 0f
    }
}

/**
 * Without the ColorOS shade the glass is mostly there early in the pull, so the panel unfolds over
 * blur rather than over the sharp screen; closing, it stays until the panel has nearly gone.
 */
private fun leadingBlur(shown: Float): Float =
    LinearOutSlowInEasing.transform((shown / BLUR_LEAD).coerceIn(0f, 1f))

private const val BLUR_LEAD = 0.35f

/** Below this a white app under the scrim is too dark for the dark buttons that it asks for. */
private const val DARK_SCRIM_LUMINANCE = 0.25

/** Lifts the light glass, so that dark text reads over a dark wallpaper too. */
private val LightVeil = Color(0x59F0F2F7)
