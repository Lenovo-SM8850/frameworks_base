/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.toast

import android.animation.Animator
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.MarginLayoutParams
import android.view.animation.Interpolator
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.android.systemui.style.SystemStyle
import kotlin.math.roundToInt

/**
 * The look of a text toast in one of the system styles. ToastPresenter puts the blur of the dialogs
 * behind it, where that is on, and takes the corners from the background set here.
 *
 * All sizes are in dp, and the times in milliseconds. The times stay below the ones of the stock
 * toast, as the notification service waits for no longer than that.
 */
enum class ToastLook(
    private val corner: Int,
    /** The corner while the text has two lines, which is the most it has. */
    private val twoLineCorner: Int = corner,
    private val minHeight: Int,
    private val minWidth: Int = 0,
    private val padding: Int,
    private val paddingStartWithIcon: Int,
    private val textPadding: Int,
    private val iconSize: Int,
    private val elevation: Int,
    /** The distance from the bottom, or null for the stock one. */
    private val offset: Int?,
    private val landscapeOffset: Int?,
    private val lightFill: Long,
    private val darkFill: Long,
    private val lightText: Long,
    private val darkText: Long,
    /** The motion, or null for the stock one. */
    private val motion: Motion?,
) {
    COLOR_OS(
        corner = 24,
        twoLineCorner = 32,
        minHeight = 48,
        padding = 24,
        paddingStartWithIcon = 16,
        textPadding = 14,
        iconSize = 20,
        elevation = 2,
        offset = null,
        landscapeOffset = 40,
        lightFill = 0xFFFFFFFF,
        darkFill = 0xFF333333,
        lightText = 0xFF000000,
        darkText = 0xE6FFFFFF,
        // The one of AOSP, which ColorOS has too.
        motion = null,
    ),
    ONE_UI(
        corner = 22,
        minHeight = 44,
        padding = 21,
        paddingStartWithIcon = 16,
        textPadding = 12,
        iconSize = 24,
        elevation = 4,
        offset = null,
        landscapeOffset = null,
        // Dark in both themes.
        lightFill = 0xE647474A,
        darkFill = 0xE647474A,
        lightText = 0xFFFCFCFF,
        darkText = 0xFFFCFCFF,
        motion = Motion(scale = 0.85f, scaleIn = 300, scaleOut = 150, fadeIn = 150, fadeOut = 150),
    ),
    HYPER_OS(
        corner = 16,
        minHeight = 50,
        minWidth = 101,
        padding = 20,
        paddingStartWithIcon = 20,
        textPadding = 15,
        iconSize = 24,
        elevation = 4,
        offset = 92,
        landscapeOffset = null,
        lightFill = 0xFFFAFAFA,
        darkFill = 0xFF1C1C1F,
        lightText = 0xCC000000,
        darkText = 0xCCFFFFFF,
        motion = Motion(scale = 0.75f, scaleIn = 200, scaleOut = 150, fadeIn = 200, fadeOut = 150),
    );

    class Motion(
        val scale: Float,
        val scaleIn: Long,
        val scaleOut: Long,
        val fadeIn: Long,
        val fadeOut: Long,
    )

    /** Gives the views of R.layout.text_toast this look. */
    fun apply(toast: View, text: TextView, icon: ImageView) {
        val density = toast.resources.displayMetrics.density
        fun px(dp: Int) = (dp * density).roundToInt()
        val isNight =
            toast.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
        val background =
            GradientDrawable().apply {
                setColor((if (isNight) darkFill else lightFill).toInt())
                cornerRadius = corner * density
            }
        toast.background = background
        if (twoLineCorner != corner) {
            // The number of lines is only known once the text has its width.
            text.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                background.cornerRadius =
                    (if (text.lineCount > 1) twoLineCorner else corner) * density
            }
        }
        toast.elevation = elevation * density
        toast.minimumHeight = px(minHeight)
        toast.minimumWidth = px(minWidth)
        (toast as? LinearLayout)?.let { it.gravity = Gravity.CENTER }
        val hasIcon = icon.visibility != View.GONE
        val start = if (hasIcon) paddingStartWithIcon else padding
        toast.setPaddingRelative(px(start), 0, px(padding), 0)
        text.setTextColor((if (isNight) darkText else lightText).toInt())
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_SP)
        text.setPadding(text.paddingLeft, px(textPadding), text.paddingRight, px(textPadding))
        icon.layoutParams =
            icon.layoutParams.apply {
                width = px(iconSize)
                height = px(iconSize)
                (this as? MarginLayoutParams)?.let {
                    it.topMargin = 0
                    it.bottomMargin = 0
                }
            }
    }

    /** The distance from the edge of the screen in pixels, or [stock] for the stock one. */
    fun yOffset(context: Context, isLandscape: Boolean, gravity: Int, stock: Int): Int {
        // The distance is the one from the bottom, and a device can show its toasts elsewhere.
        if (gravity and Gravity.VERTICAL_GRAVITY_MASK != Gravity.BOTTOM) return stock
        val dp = (if (isLandscape) landscapeOffset else offset) ?: return stock
        return (dp * context.resources.displayMetrics.density).roundToInt()
    }

    /** How the toast comes, or null for the stock motion. */
    fun animateIn(toast: View): Animator? {
        val motion = motion ?: return null
        return animate(toast, motion.scale, 1f, motion.scaleIn, motion.fadeIn, EASE_OUT)
    }

    /** How the toast goes, or null for the stock motion. */
    fun animateOut(toast: View): Animator? {
        val motion = motion ?: return null
        return animate(toast, 1f, motion.scale, motion.scaleOut, motion.fadeOut, EASE_OUT)
    }

    private fun animate(
        toast: View,
        from: Float,
        to: Float,
        scaleTime: Long,
        fadeTime: Long,
        ease: Interpolator,
    ): Animator {
        val isIn = to == 1f
        val scales =
            listOf(View.SCALE_X, View.SCALE_Y).map { property ->
                ObjectAnimator.ofFloat(toast, property, from, to).apply {
                    duration = scaleTime
                    interpolator = ease
                }
            }
        val fade =
            ObjectAnimator.ofFloat(toast, View.ALPHA, if (isIn) 0f else 1f, if (isIn) 1f else 0f)
                .apply {
                    duration = fadeTime
                    interpolator = LinearInterpolator()
                }
        return AnimatorSet().apply { playTogether(scales + fade) }
    }

    companion object {
        private const val TEXT_SP = 14f
        private val EASE_OUT = PathInterpolator(0.2f, 0f, 0f, 1f)

        /** The look for the current user, or null for the stock one. */
        @JvmStatic
        fun of(context: Context): ToastLook? =
            when (SystemStyle.of(context, SystemStyle.Part.TOAST)) {
                SystemStyle.STOCK -> null
                SystemStyle.COLOR_OS -> COLOR_OS
                SystemStyle.ONE_UI -> ONE_UI
                SystemStyle.HYPER_OS -> HYPER_OS
            }
    }
}
