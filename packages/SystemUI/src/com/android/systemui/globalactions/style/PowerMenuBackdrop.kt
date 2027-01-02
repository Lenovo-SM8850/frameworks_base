/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.globalactions.style

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.UserHandle
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import com.android.internal.graphics.drawable.BackgroundBlurDrawable
import com.android.systemui.qs.shared.style.LiquidGlassShade
import com.android.systemui.res.R
import com.android.systemui.statusbar.BlurUtils
import java.util.function.Consumer

/**
 * The blur and the dark layer behind the power menu. Without blur, like while the battery saver is
 * on, the layer alone hides what is behind. Only the opacity of the blur changes, as each new
 * radius would be one more blur for the frame.
 */
internal class PowerMenuBackdrop(
    context: Context,
    private val blurUtils: BlurUtils,
    private val blurredDim: Float,
    private val plainDim: Float,
) : View(context) {
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val dim = ColorDrawable(Color.BLACK)
    private val blurSettingListener = Consumer<Boolean> { updateBlur() }
    private val isBlurWanted =
        Settings.System.getIntForUser(
            context.contentResolver,
            Settings.System.DIALOG_BLUR_ENABLED,
            1,
            UserHandle.USER_CURRENT,
        ) != 0
    private var blur: BackgroundBlurDrawable? = null
    private var amount = 0f

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        foreground = dim
        applyAmount()
    }

    /** From 0 for nothing to 1. */
    fun setAmount(amount: Float) {
        this.amount = amount
        applyAmount()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateBlur()
        // It is called at once as well, and whenever the battery saver turns the blur on or off.
        windowManager?.addCrossWindowBlurEnabledListener(context.mainExecutor, blurSettingListener)
    }

    override fun onDetachedFromWindow() {
        windowManager?.removeCrossWindowBlurEnabledListener(blurSettingListener)
        background = null
        blur = null
        super.onDetachedFromWindow()
    }

    private fun updateBlur() {
        if (!isAttachedToWindow) return
        val isOn = isBlurWanted && blurUtils.supportsBlursOnWindows()
        if (isOn == (blur != null)) return
        blur =
            if (isOn) {
                viewRootImpl?.createBackgroundBlurDrawable()?.apply {
                    setMaterial(LiquidGlassShade.tintedBlurMaterial(context))
                    setBlurRadius(
                        resources.getDimensionPixelSize(R.dimen.global_actions_blur_radius)
                    )
                }
            } else {
                null
            }
        background = blur
        applyAmount()
    }

    private fun applyAmount() {
        val blur = blur
        blur?.alpha = (255 * amount).toInt()
        dim.alpha = (255 * amount * if (blur != null) blurredDim else plainDim).toInt()
    }
}
