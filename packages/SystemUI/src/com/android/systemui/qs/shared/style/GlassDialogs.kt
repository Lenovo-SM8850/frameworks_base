/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.shared.style

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import com.android.compose.PlatformButtonTint
import com.android.internal.R as InternalR
import com.android.internal.graphics.drawable.BackgroundBlurDrawable
import com.android.systemui.animation.GhostedViewTransitionAnimatorController
import com.android.systemui.res.R
import java.util.WeakHashMap

/**
 * Liquid Glass for the stock SystemUI dialogs (Internet, Bluetooth, torch level, cast...): the
 * card becomes the blurred, tinted glass with a rim like the Quick Settings panels and its opaque
 * surface cards become glass tiles. The glass is light in the light theme and dark in the dark one,
 * so that the colors of the content fit it.
 */
object GlassDialogs {
    private const val DEFAULT_CORNER_DP = 28f
    private const val LIGHT_CONTROL = 0x14000000
    private val FOCUSED_BUTTON = R.color.global_actions_lite_button_background_focused
    /** Whether the glass of a dialog is the dark one, by the decor view of its window. */
    private val nightOf = WeakHashMap<View, Boolean>()

    /** Puts the glass behind [dialog] when [view] holds its standard rounded card background. */
    @JvmStatic
    fun apply(dialog: Dialog, view: View) {
        val window = dialog.window ?: return
        if (!LiquidGlass.isEnabled(dialog.context)) return
        val old = view.background ?: return
        if (findLayers(old)?.getDrawable(0) is GlassBlur) return
        val card = GhostedViewTransitionAnimatorController.findGradientDrawable(old) ?: return
        val density = view.resources.displayMetrics.density
        val radius = card.cornerRadius.takeIf { it > 0f } ?: (DEFAULT_CORNER_DP * density)
        val insets = Rect()
        old.getPadding(insets)
        // The context of the window has a changed theme before that of the dialog.
        val night =
            window.context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
        val tint =
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radius
                setColor(if (night) LiquidGlass.viewSurface() else lightCard())
            }
        val hasShadow = !night && !LiquidGlassShade.isDarkGlass(window.context)
        val rim = GlassRim(tint, density, hasShadow)
        val layers = LayerDrawable(arrayOf(GlassBlur(window, tint, isLight = !night), tint, rim))
        view.background = InsetDrawable(layers, insets.left, insets.top, insets.right, insets.bottom)
        val decor = window.decorView
        // The blur of the system for dialogs would be a second one and thin the tint out.
        decor.setTagInternal(InternalR.id.ax_dialog_blur_owned, true)
        val isNew = nightOf.put(decor, night) == null
        restyle(decor, night)
        if (isNew) {
            decor.viewTreeObserver.addOnGlobalLayoutListener {
                nightOf[decor]?.let { restyle(decor, it) }
            }
        }
    }

    /** The light glass, opaque enough to keep dark text readable over a dark background. */
    @JvmStatic
    fun lightCard(): Int =
        LiquidGlassTune.axTinted(LiquidGlassTune.color("dialog_light", 0xD9F5F5F8.toInt()))

    /** The card of the power menu, which lies on the blurred and dimmed screen already. */
    @JvmStatic
    fun powerMenuCard(context: Context): Int =
        if (isNight(context)) LiquidGlassTune.color("power_card", 0xCC2C2C30.toInt())
        else lightCard()

    /** Makes the circle of a power menu button glass, unless it has a color of its own. */
    @JvmStatic
    fun stylePowerMenuButton(item: View) {
        val icon = item.findViewById<View>(android.R.id.icon) ?: return
        if (!LiquidGlass.isEnabled(icon.context) || icon.backgroundTintList != null) return
        val color = if (isNight(icon.context)) LiquidGlassControl.toArgb() else LIGHT_CONTROL
        // A focused button keeps the color that shows it.
        icon.backgroundTintList =
            ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()),
                intArrayOf(icon.context.getColor(FOCUSED_BUTTON), color),
            )
    }

    /** Colors the list of more actions like the power menu, over which it opens without a blur. */
    @JvmStatic
    fun stylePowerMenuPopup(context: Context, background: Drawable?) {
        if (background == null || !LiquidGlass.isEnabled(context)) return
        background.mutate().setTint(powerMenuCard(context) or 0xFF000000.toInt())
    }

    /** The colors of [restyleButton] for composables. */
    fun buttonTint(night: Boolean) =
        PlatformButtonTint(
            primary = LiquidGlassAccent,
            onPrimary = ComposeColor.White,
            secondary = if (night) LiquidGlassControl else ComposeColor(LIGHT_CONTROL),
        )

    private fun isNight(context: Context) = context.resources.configuration.isNightModeActive

    /** The color of the tiles in a dialog. */
    fun tile(night: Boolean): Int =
        if (night) LiquidGlassTune.color("surface", 0x3AFFFFFF)
        else LiquidGlassTune.color("dialog_light_tile", 0x8CFFFFFF.toInt())

    private fun findLayers(drawable: Drawable): LayerDrawable? =
        when (drawable) {
            is LayerDrawable -> drawable
            is DrawableWrapper -> drawable.drawable?.let { findLayers(it) }
            else -> null
        }

    /** Turns the opaque surface backgrounds inside the dialog into glass tiles. */
    private fun restyle(view: View, night: Boolean) {
        val background = view.background
        if (view is Button && background != null) restyleButton(view, background, night)
        if (background != null && hasSurface(background, night)) {
            recolor(background.mutate(), tile(night), night)
            view.invalidate()
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) restyle(view.getChildAt(i), night)
        }
    }

    /** Fills the main button with the accent of the glass and the outlined ones with glass. */
    private fun restyleButton(button: Button, background: Drawable, night: Boolean) {
        val fill = findShape(background)?.color?.defaultColor ?: return
        val main = button.context.getColorStateList(R.color.qs_dialog_btn_filled_background)
        val isMain = fill == main.defaultColor
        if (!isMain && fill != Color.TRANSPARENT) return
        val shape = findShape(background.mutate()) ?: return
        if (isMain) {
            shape.color = withDisabled(LiquidGlassAccent.toArgb())
            button.setTextColor(withDisabled(Color.WHITE))
        } else {
            shape.setStroke(0, Color.TRANSPARENT)
            shape.setColor(if (night) LiquidGlassControl.toArgb() else LIGHT_CONTROL)
        }
        button.invalidate()
    }

    /** The shape that a button draws, which is not the mask of its ripple. */
    private fun findShape(drawable: Drawable): GradientDrawable? =
        when (drawable) {
            is GradientDrawable -> drawable
            is LayerDrawable ->
                (0 until drawable.numberOfLayers)
                    .filter { drawable.getId(it) != android.R.id.mask }
                    .firstNotNullOfOrNull { findShape(drawable.getDrawable(it)) }
            is DrawableWrapper -> drawable.drawable?.let { findShape(it) }
            else -> null
        }

    private fun withDisabled(color: Int) =
        ColorStateList(
            arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
            intArrayOf(ColorUtils.setAlphaComponent(color, 0x4D), color),
        )

    private fun hasSurface(drawable: Drawable, night: Boolean): Boolean =
        when (drawable) {
            is ColorDrawable -> isSurface(drawable.color, night)
            is GradientDrawable -> drawable.color?.defaultColor?.let { isSurface(it, night) } == true
            is LayerDrawable ->
                (0 until drawable.numberOfLayers).any {
                    drawable.getId(it) != android.R.id.mask &&
                        hasSurface(drawable.getDrawable(it), night)
                }
            is DrawableWrapper -> drawable.drawable?.let { hasSurface(it, night) } == true
            else -> false
        }

    private fun recolor(drawable: Drawable, surface: Int, night: Boolean) {
        when (drawable) {
            is ColorDrawable -> if (isSurface(drawable.color, night)) drawable.color = surface
            is GradientDrawable ->
                if (drawable.color?.defaultColor?.let { isSurface(it, night) } == true) {
                    drawable.setColor(surface)
                }
            is LayerDrawable ->
                for (i in 0 until drawable.numberOfLayers) {
                    // The mask of a ripple is not drawn, its opacity is the strength of the ripple.
                    if (drawable.getId(i) == android.R.id.mask) continue
                    recolor(drawable.getDrawable(i), surface, night)
                }
            is DrawableWrapper -> drawable.drawable?.let { recolor(it, surface, night) }
        }
    }

    /** An opaque, nearly neutral color as dark or light as the theme's surface containers. */
    private fun isSurface(color: Int, night: Boolean): Boolean {
        if (color ushr 24 != 0xFF) return false
        val r = (color shr 16) and 0xFF
        val g = (color shr 8) and 0xFF
        val b = color and 0xFF
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        return if (night) max < 0x60 && max - min < 0x28 else min > 0xD8 && max - min < 0x18
    }

    /** The compositor blur behind the card. */
    private class GlassBlur(
        private val window: Window,
        private val card: GradientDrawable,
        private val isLight: Boolean,
    ) : Drawable() {
        private var blur: BackgroundBlurDrawable? = null
        private var fade = 0xFF

        override fun draw(canvas: Canvas) {
            // The animation of a dialog draws this for the dialog too, which it hides this way.
            if (fade == 0) return
            val blurRadius =
                if (LiquidGlassShade.isDarkGlass(window.context)) {
                    LiquidGlassTune.f("cos_dialog_blur", 300.0f).toInt()
                } else {
                    LiquidGlassTune.f("dialog_blur", 62.0f).toInt()
                }
            if (blurRadius <= 0) return
            val root = window.peekDecorView()?.viewRootImpl ?: return
            val drawable = blur ?: root.createBackgroundBlurDrawable().also { blur = it }
            // The thin dark tint needs the dark glass below it to keep white text readable.
            drawable.setMaterial(
                if (isLight) LiquidGlassShade.tintedBlurMaterial(window.context)
                else BackgroundBlurDrawable.MATERIAL_NONE
            )
            drawable.setColor(0)
            drawable.setBlurRadius(blurRadius)
            drawable.setCornerRadius(card.cornerRadii?.get(0) ?: card.cornerRadius)
            drawable.alpha = fade
            drawable.bounds = bounds
            drawable.draw(canvas)
        }

        override fun setAlpha(alpha: Int) {
            fade = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {}

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private class GlassRim(
        private val card: GradientDrawable,
        private val density: Float,
        private val hasShadow: Boolean,
    ) : Drawable() {
        private val rect = RectF()
        private val radii = FloatArray(8)
        private var fade = 0xFF

        override fun draw(canvas: Canvas) {
            if (fade == 0) return
            rect.set(bounds)
            radii.fill(card.cornerRadii?.get(0) ?: card.cornerRadius)
            if (hasShadow) LiquidGlass.drawShadow(canvas, rect, radii[0], density)
            LiquidGlass.drawRim(canvas, rect, radii, density)
        }

        override fun setAlpha(alpha: Int) {
            fade = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {}

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
