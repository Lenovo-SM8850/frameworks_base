/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.shared.style

import android.content.Context
import android.content.res.Configuration
import android.database.ContentObserver
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.fonts.FontStyle
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import android.util.TypedValue
import android.widget.TextView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.internal.graphics.drawable.AxBlurCustomization
import com.android.internal.widget.EmphasizedNotificationButton
import com.android.systemui.cos.CosFeature
import com.android.systemui.res.R
import com.android.systemui.shade.ShadeBlur
import com.android.systemui.shade.ui.ShadeColors
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.abs
import kotlin.math.roundToInt

/** The look of notifications on Liquid Glass: their cards, heads-ups and text. */
object NotificationGlass {
    /** Blur behind a heads-up, percent of the default. */
    private const val BLUR = "liquid_glass_notif_blur"
    /** Moves the cards towards black (-100) or white (100). */
    private const val TINT = "liquid_glass_notif_tint"
    private const val STYLE = "liquid_glass_style"
    private const val HEADER_SIZE = "liquid_glass_notif_header_size"
    private const val HEADER_WEIGHT = "liquid_glass_notif_header_weight"
    private const val TITLE_WEIGHT = "liquid_glass_notif_title_weight"

    private const val DEFAULT_WEIGHT = 650

    private const val COS_HEADS_UP_BLUR_DP = 14f
    private const val ACTION_FILL_DARK = 0x2EFFFFFF
    private const val ACTION_FILL_LIGHT = 0x14000000
    private const val APPLY_DELAY_MS = 200L
    /** The blur tint reaches the glass through its own listener first. */
    private const val AX_TINT_DELAY_MS = 400L

    fun interface Listener {
        /** Called on the main thread once the look has changed and rests. */
        fun onLookChanged(textChanged: Boolean)
    }

    private val handler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<Listener>()
    private var observing = false
    private var textChanged = false
    private var appContext: Context? = null
    /** Whether the cards were dark in the light theme too when the listeners were last called. */
    private var wasDarkGlass = false
    /** Whether the actions were filled for glass then. */
    private var hadGlassActions = false
    private val notify = Runnable {
        val context = appContext ?: return@Runnable
        val isDarkGlass = hasDarkGlass(context)
        // The content keeps the colors it was inflated with. In the dark theme they are the same.
        val hasGlassActions = hasGlassActions(context)
        val text =
            textChanged ||
                (isDarkGlass != wasDarkGlass && !isNight(context)) ||
                hasGlassActions != hadGlassActions
        wasDarkGlass = isDarkGlass
        hadGlassActions = hasGlassActions
        textChanged = false
        listeners.forEach { it.onLookChanged(text) }
    }

    /** Whether the shade can blur now, without which its panels are opaque. */
    private var shadeBlurs by mutableStateOf(false)

    @JvmStatic
    fun addListener(context: Context, listener: Listener) {
        listeners.add(listener)
        if (observing) return
        observing = true
        appContext = context.applicationContext
        wasDarkGlass = hasDarkGlass(context)
        hadGlassActions = hasGlassActions(context)
        val axTint =
            listOf(
                    AxBlurCustomization.TINT_ENABLED,
                    AxBlurCustomization.TINT_MODE,
                    AxBlurCustomization.TINT_COLOR,
                    AxBlurCustomization.TINT_ALPHA,
                )
                .map { Settings.Global.getUriFor(it) }
        // These only change the background of a card, unless they turn dark glass on or off. The
        // rest needs its views again.
        val cards =
            listOf(BLUR, TINT, LiquidGlassTune.LOCK_BLUR, STYLE, ShadeBlur.KEY).map {
                Settings.Secure.getUriFor(it)
            } +
                axTint +
                // The ColorOS shade and the flat Nothing panel come and go with these.
                listOf(Settings.System.QS_PANEL_STYLE, Settings.System.QS_NOTHING_COLOR_STYLE)
                    .map { Settings.System.getUriFor(it) }
        val text =
            listOf(
                    "liquid_glass",
                    CosFeature.Shade.key,
                    CosFeature.ALL,
                    HEADER_SIZE,
                    HEADER_WEIGHT,
                    TITLE_WEIGHT,
                )
                .map { Settings.Secure.getUriFor(it) }
        val observer =
            object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean, uri: Uri?) {
                    changed(
                        text = uri !in cards,
                        delay = if (uri in axTint) AX_TINT_DELAY_MS else APPLY_DELAY_MS,
                    )
                }
            }
        for (uri in cards + text) {
            context.contentResolver.registerContentObserver(
                uri,
                false,
                observer,
                UserHandle.USER_ALL,
            )
        }
    }

    @JvmStatic
    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    @JvmStatic
    fun onShadeBlurChanged(blurs: Boolean) {
        if (shadeBlurs == blurs) return
        shadeBlurs = blurs
        changed(text = false, delay = 0L)
    }

    /** Every user has their own settings. */
    fun onUserSwitched() = changed(text = true, delay = APPLY_DELAY_MS)

    private fun changed(text: Boolean, delay: Long) {
        textChanged = textChanged || text
        // A slider writes on every step.
        handler.removeCallbacks(notify)
        handler.postDelayed(notify, delay)
    }

    /** Whether the cards can be glass: the shade blurs, and its panel is not the flat one. */
    @JvmStatic
    fun canBeGlass(context: Context): Boolean =
        shadeBlurs && !ShadeColors.isNothingFlatPanel(context)

    private fun hasGlassActions(context: Context): Boolean =
        isShadeOnGlass(context) && canBeGlass(context)

    private fun hasDarkGlass(context: Context): Boolean =
        canBeGlass(context) && LiquidGlassShade.isDarkGlass(context)

    /**
     * The context to resolve the colors of a card and its content from: [context] itself, or one
     * with the dark theme where the glass is dark in both themes. Creating that one is not cheap.
     */
    @JvmStatic
    fun cardContext(context: Context): Context =
        if (canBeGlass(context)) LiquidGlassShade.glassContext(context) else context

    /** Whether the notifications of the shade sit on glass. */
    @JvmStatic
    fun isShadeOnGlass(context: Context): Boolean =
        shadeBlurs &&
            (LiquidGlassShade.ownsShade(context) || LiquidGlassShade.isColorOsShade(context))

    /**
     * The fill of a see-through card, over the blur of the shade or, with [ownBlur], right over an
     * app or the wallpaper.
     */
    @JvmStatic
    fun surface(context: Context, ownBlur: Boolean): Int =
        surface(context, cardContext(context), ownBlur)

    /** The same with the [cardContext] at hand as [card]. */
    @JvmStatic
    fun surface(context: Context, card: Context, ownBlur: Boolean): Int {
        val fill =
            when {
                ownBlur -> LockscreenGlass.faceSurface(card, hasText = true)
                !isNight(card) -> LockscreenGlass.surface(card)
                LiquidGlassShade.isCosStyle(context) -> LiquidGlass.cosCardSurface()
                else -> LiquidGlass.viewSurface()
            }
        return tint(fill, get(context, TINT, 0).coerceIn(-100, 100) / 100f)
    }

    /** What the tint set for cards leaves of [surface] on a card whose material is the fill. */
    @JvmStatic
    fun materialTint(context: Context, surface: Int): Int {
        val amount = get(context, TINT, 0).coerceIn(-100, 100) / 100f
        if (amount == 0f) return surface and 0xFFFFFF
        val target = if (amount > 0f) 255 else 0
        return Color.argb((255 * abs(amount) * 0.35f).roundToInt(), target, target, target)
    }

    /** The material of the window blur behind a heads-up: the one of ColorOS, or plain glass. */
    @JvmStatic
    fun headsUpMaterial(context: Context, dark: Int, light: Int): Int =
        when {
            !LiquidGlassShade.isCosStyle(context) -> 0
            isNight(context) || hasDarkGlass(context) -> dark
            else -> light
        }

    /**
     * The fill over [headsUpMaterial], which frosts the card itself. Dark glass is made for the
     * apps of the dark theme. Over those of the light one its white text needs more behind it.
     */
    @JvmStatic
    fun headsUpFill(context: Context): Int =
        if (!isNight(context) && hasDarkGlass(context)) {
            LiquidGlassTune.color("headsup_light_fill", 0x80000000.toInt())
        } else {
            Color.TRANSPARENT
        }

    /** The radius of the window blur behind a heads-up, never 0 as that drops its glass. */
    @JvmStatic
    fun headsUpBlurRadius(context: Context, default: Int): Int {
        val radius =
            if (LiquidGlassShade.isCosStyle(context)) {
                COS_HEADS_UP_BLUR_DP * context.resources.displayMetrics.density
            } else {
                default.toFloat()
            }
        return (radius * get(context, BLUR, 100).coerceIn(0, 200) / 100f)
            .roundToInt()
            .coerceAtLeast(1)
    }

    /** Draws the app name of a header at the size and weight set for glass. */
    @JvmStatic
    fun styleAppName(text: TextView?) {
        if (text == null || !LiquidGlass.isEnabled(text.context)) return
        setWeight(text, get(text.context, HEADER_WEIGHT, DEFAULT_WEIGHT))
        // The view is updated in place, so scale the size it came with.
        val tag = R.id.notification_glass_text_size
        val size = text.getTag(tag) as? Float ?: text.textSize.also { text.setTag(tag, it) }
        val scale = get(text.context, HEADER_SIZE, 100).coerceIn(80, 130) / 100f
        text.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * scale)
    }

    /** Draws the title of a notification at the weight set for glass. */
    @JvmStatic
    fun styleTitle(text: TextView?) {
        if (text == null || !LiquidGlass.isEnabled(text.context)) return
        setWeight(text, get(text.context, TITLE_WEIGHT, DEFAULT_WEIGHT))
    }

    /** Fills an outlined action of a card on glass, whose border is made for an opaque one. */
    @JvmStatic
    fun styleAction(button: EmphasizedNotificationButton) {
        val context = button.context
        if (!hasGlassActions(context)) return
        val card = cardContext(context)
        val isDark = isNight(card)
        button.setFillOnGlass(
            if (isDark) ACTION_FILL_DARK else ACTION_FILL_LIGHT,
            card.getColor(com.android.internal.R.color.materialColorOnSurface),
            card.getColor(com.android.internal.R.color.materialColorOutlineVariant),
        )
    }

    private fun setWeight(text: TextView, value: Int) {
        val weight = value.coerceIn(100, 1000)
        val typeface = text.typeface
        // A variable font, such as Urbanist, sets the weight on its axis. Override the axis at
        // draw time: a variation instance of the typeface keeps the requested weight as its
        // style, and a fallback font without it, such as the CJK one, then gets synthetic bold
        // on top of the axis.
        text.paint.setFontVariationOverride("'wght' ${axisWeight(text, weight)}")
        // A new typeface instance also lays the text out again with the override.
        text.typeface = Typeface.create(typeface, weight, typeface?.isItalic == true)
    }

    /** The axis weight, adjusted for bold text as TextView adjusts its own settings. */
    private fun axisWeight(text: TextView, weight: Int): Int {
        val adjustment = text.resources.configuration.fontWeightAdjustment
        if (adjustment == Configuration.FONT_WEIGHT_ADJUSTMENT_UNDEFINED) return weight
        return (weight + adjustment)
            .coerceIn(FontStyle.FONT_WEIGHT_MIN, FontStyle.FONT_WEIGHT_MAX)
    }

    private fun isNight(context: Context): Boolean =
        context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES

    private fun get(context: Context, key: String, default: Int): Int =
        Settings.Secure.getIntForUser(
            context.contentResolver,
            key,
            default,
            UserHandle.USER_CURRENT,
        )

    private fun tint(color: Int, amount: Float): Int {
        if (amount == 0f) return color
        val target = if (amount > 0f) 255 else 0
        val t = abs(amount)
        fun mix(c: Int) = (c + (target - c) * t).roundToInt()
        val alpha = Color.alpha(color)
        return Color.argb(
            (alpha + (255 - alpha) * t * 0.35f).roundToInt(),
            mix(Color.red(color)),
            mix(Color.green(color)),
            mix(Color.blue(color)),
        )
    }
}
