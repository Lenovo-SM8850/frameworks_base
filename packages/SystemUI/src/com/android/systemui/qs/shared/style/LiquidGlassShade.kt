/*
 * SPDX-FileCopyrightText: Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.shared.style

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import android.view.ContextThemeWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.android.compose.theme.PlatformTheme
import com.android.internal.graphics.drawable.BackgroundBlurDrawable
import com.android.systemui.cos.CosFeature
import com.android.systemui.cos.CosFeatures
import com.android.systemui.cos.rememberCosFeature
import com.android.systemui.shade.rememberShadeBlur
import com.android.systemui.shade.ui.ShadeColors

/**
 * What Synkaeon adds to [LiquidGlass]: the shade colors stay with ShadeColors and its
 * shade_color_style, and the ColorOS QS panel only picks the card material, so neither is a
 * Liquid Glass switch of its own.
 */
object LiquidGlassShade {
    private const val QS_PANEL_STYLE = "qs_panel_style"
    private const val QS_PANEL_STYLE_COLOROS = 2

    private var colorOsPanelState: State<Boolean>? = null

    /**
     * Whether the ColorOS QS panel is picked. It only picks the ColorOS card material, and keeps
     * the dual tone shade off.
     */
    @JvmStatic
    fun colorOsPanel(context: Context): State<Boolean> =
        colorOsPanelState
            ?: synchronized(this) {
                colorOsPanelState
                    ?: run {
                        val resolver = context.applicationContext.contentResolver
                        val read = {
                            Settings.System.getIntForUser(
                                resolver,
                                QS_PANEL_STYLE,
                                0,
                                UserHandle.USER_CURRENT,
                            ) == QS_PANEL_STYLE_COLOROS
                        }
                        val value = mutableStateOf(read())
                        resolver.registerContentObserver(
                            Settings.System.getUriFor(QS_PANEL_STYLE),
                            false,
                            object : ContentObserver(Handler(Looper.getMainLooper())) {
                                override fun onChange(selfChange: Boolean) {
                                    value.value = read()
                                }
                            },
                            UserHandle.USER_ALL,
                        )
                        LiquidGlassUser.onSwitch { value.value = read() }
                        value.also { colorOsPanelState = it }
                    }
            }

    /**
     * Whether the ColorOS shade is up: the ColorOS panel with the Shade part of the COS
     * experience. It owns the whole shade, its glass behind it and the ColorOS material of its
     * cards, whether or not Liquid Glass is on.
     */
    @JvmStatic
    fun isColorOsShade(context: Context): Boolean =
        colorOsPanel(context).value && CosFeatures.isOn(context, CosFeature.Shade)

    /**
     * How much of the ColorOS shade backdrop, its blur and glass, is there for an expansion from 0
     * to 1: full at a third of it in the split shade and below 2% of that none, and between 15% and
     * 60% of it otherwise.
     */
    @JvmStatic
    fun colorOsBlurFraction(expansion: Float, isSplitShade: Boolean): Float {
        if (isSplitShade) {
            val fraction = (expansion / 0.33f).coerceIn(0f, 1f)
            return if (fraction < 0.02f) 0f else fraction
        }
        return ((expansion - 0.15f) / 0.45f).coerceIn(0f, 1f)
    }

    /** Whether Liquid Glass styles the shade: it is on, and the ColorOS shade is not up. */
    @JvmStatic
    fun ownsShade(context: Context): Boolean =
        LiquidGlass.isEnabled(context) && !isColorOsShade(context)

    /**
     * Whether the shade cards take the ColorOS glass: the ColorOS shade, or Liquid Glass with the
     * Shade part of the COS experience.
     */
    @JvmStatic
    fun isCosStyle(context: Context): Boolean =
        isColorOsShade(context) ||
            (LiquidGlass.isEnabled(context) && CosFeatures.isOn(context, CosFeature.Shade))

    /**
     * Whether the glass is dark in the light theme too, with light content on it. The glass of
     * ColorOS is, the one of iOS follows the theme.
     */
    @JvmStatic
    fun isDarkGlass(context: Context): Boolean =
        isCosStyle(context) ||
            (LiquidGlass.isEnabled(context) && LiquidGlass.cosStyle(context).value)

    /**
     * The context to resolve the colors of what lies on glass from: [context] itself, or one with
     * the dark theme for [isDarkGlass]. It keeps the theme and the window of [context].
     */
    @JvmStatic
    fun glassContext(context: Context): Context =
        if (isDarkGlass(context)) darkContext(context) else context

    /** [context] with the dark theme. */
    @JvmStatic
    fun darkContext(context: Context): Context {
        val isNight = context.resources.configuration.isNightModeActive
        return if (isNight) context else keptDarkContext(context)
    }

    /**
     * [context] with the dark theme, also when the theme changes later: for what holds on to its
     * context, as views and dialogs do.
     */
    @JvmStatic
    fun keptDarkContext(context: Context): Context {
        val uiMode = context.resources.configuration.uiMode
        // Only the theme, so that every other change of the configuration still gets through.
        val override = Configuration()
        override.uiMode =
            (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
        return ContextThemeWrapper(context, context.themeResId).apply {
            applyOverrideConfiguration(override)
        }
    }

    /**
     * The material of a blur that lies under a color of its own. In the style of ColorOS the
     * default one is glass with a dark tint and a rim, which would come on top of that color.
     */
    @JvmStatic
    fun tintedBlurMaterial(context: Context): Int =
        if (LiquidGlass.cosStyle(context).value) BackgroundBlurDrawable.MATERIAL_PLAIN
        else BackgroundBlurDrawable.MATERIAL_NONE

    /** The context for the content of a dialog, whose card is glass while Liquid Glass is on. */
    @JvmStatic
    fun dialogContext(context: Context): Context =
        if (LiquidGlass.isEnabled(context) && isDarkGlass(context)) keptDarkContext(context)
        else context

    /** Dual tone shade: Liquid Glass, the switch on, off under the ColorOS panel. */
    @JvmStatic
    fun isDualToneShade(context: Context): Boolean =
        LiquidGlass.isEnabled(context) &&
            LiquidGlass.dualTone(context).value &&
            !colorOsPanel(context).value
}

/** [LiquidGlassShade.isDarkGlass] for composables. */
@Composable
fun rememberDarkGlass(): Boolean {
    // Read them all on every composition: skipping one behind && or || moves the slots of the rest.
    val cosShade = rememberCosFeature(CosFeature.Shade)
    val colorOsShade = rememberColorOsShade()
    val liquidGlass = liquidGlassEnabled()
    val cosStyle = liquidGlassCosStyle()
    return colorOsShade || (liquidGlass && (cosShade || cosStyle))
}

/**
 * The full blur radius in pixels of the shade behind Liquid Glass that follows the theme, before
 * the user's blur strength, or null for any other shade. It is well below the radius of other
 * windows, or nothing would be left of what the glass bends.
 */
@Composable
fun rememberGlassShadeBlurRadius(): Float? {
    // Read them all on every composition: skipping one behind && or || moves the slots of the rest.
    val isDarkGlass = rememberDarkGlass()
    val liquidGlass = liquidGlassEnabled()
    LiquidGlassTune.generation.value
    val radius = LiquidGlassTune.f("shade_blur_dp", 13.3f) * LocalDensity.current.density
    return radius.takeIf { liquidGlass && !isDarkGlass }
}

/** Gives [content] the dark theme while it lies on glass that is dark in both themes. */
@Composable
fun GlassTheme(onGlass: Boolean = true, content: @Composable () -> Unit) {
    val isDarkGlass = rememberDarkGlass()
    if (!onGlass || !isDarkGlass) {
        content()
        return
    }
    // In the dark theme as well: a change of the theme would recreate the content otherwise.
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val dark = remember(context, configuration) { LiquidGlassShade.keptDarkContext(context) }
    val darkConfiguration =
        remember(configuration) {
            Configuration(configuration).apply {
                uiMode =
                    (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                        Configuration.UI_MODE_NIGHT_YES
            }
        }
    CompositionLocalProvider(
        LocalContext provides dark,
        LocalConfiguration provides darkConfiguration,
    ) {
        PlatformTheme(isDarkTheme = true, content = content)
    }
}

/**
 * Whether the dark theme is on, for the controls that show or switch it. isSystemInDarkTheme() is
 * about the content around, which [GlassTheme] keeps dark.
 */
@Composable
fun rememberSystemDarkTheme(): Boolean {
    val context = LocalContext.current.applicationContext
    var isDark by
        remember(context) { mutableStateOf(context.resources.configuration.isNightModeActive) }
    DisposableEffect(context) {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(receiverContext: Context, intent: Intent) {
                    // The resources of the app can still have the last theme here.
                    isDark = ActivityManager.getService().configuration.isNightModeActive
                }
            }
        context.registerReceiver(
            receiver,
            IntentFilter(Intent.ACTION_CONFIGURATION_CHANGED),
            Context.RECEIVER_NOT_EXPORTED,
        )
        isDark = context.resources.configuration.isNightModeActive
        onDispose { context.unregisterReceiver(receiver) }
    }
    return isDark
}

/** [LiquidGlassShade.isColorOsShade] for composables. */
@Composable
fun rememberColorOsShade(): Boolean {
    val context = LocalContext.current
    return rememberCosFeature(CosFeature.Shade) && LiquidGlassShade.colorOsPanel(context).value
}

/**
 * Whether the ColorOS glass is behind the whole shade, see [LiquidGlassShade.isCosStyle]. With the
 * shade blur off, or under the flat Nothing panel, the shade has its solid panels instead.
 */
@Composable
fun rememberCosShadeGlass(): Boolean {
    // Read them all on every composition: skipping one behind && or || moves the slots of the rest.
    val cosShade = rememberCosFeature(CosFeature.Shade)
    val shadeBlur = rememberShadeBlur()
    val colorOsShade = rememberColorOsShade()
    val liquidGlass = liquidGlassEnabled()
    val isFlat = ShadeColors.isNothingFlatPanel(LocalContext.current)
    return cosShade && shadeBlur && !isFlat && (colorOsShade || liquidGlass)
}
