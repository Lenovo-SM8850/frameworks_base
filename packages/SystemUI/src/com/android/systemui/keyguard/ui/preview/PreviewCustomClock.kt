/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.keyguard.ui.preview

import android.annotation.SuppressLint
import android.app.WallpaperColors
import android.content.Context
import android.os.UserHandle
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.view.children
import androidx.lifecycle.Lifecycle
import com.android.internal.policy.SystemBarUtils
import com.android.systemui.clocks.ClockContrast
import com.android.systemui.clocks.ClockStyle
import com.android.systemui.clocks.ClockTone
import com.android.systemui.keyguard.shared.model.BurnInModel.Companion.MAX_LARGE_CLOCK_SCALE
import com.android.systemui.keyguard.shared.model.ClockSizeSetting
import com.android.systemui.keyguard.ui.viewmodel.KeyguardPreviewClockViewModel
import com.android.systemui.lifecycle.repeatWhenAttached
import com.android.systemui.lockscreen.LockScreenWidgets
import com.android.systemui.res.R
import com.android.systemui.util.ProgressImageView
import com.android.systemui.utils.lifecycle.repeatOnLifecycle
import kotlin.math.max
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.launch

/**
 * Our clock style with the widgets below it, in a preview of the lock screen. The views are the ones
 * of the lock screen and sit where it has them while there are no notifications. They are only there
 * while the preview shows them, so otherwise nothing is registered.
 */
@SuppressLint("ViewConstructor")
internal class PreviewCustomClock(
    context: Context,
    private val viewModel: KeyguardPreviewClockViewModel,
    private val wallpaperColors: WallpaperColors?,
    private val isFullWidthShade: Boolean,
    private val dimmedAlpha: Float,
) : FrameLayout(context) {
    private var clock: ClockStyle? = null
    private var widgets: LockScreenWidgets? = null
    private var infoWidgets: List<ProgressImageView> = emptyList()
    private var isLargeClock = false

    val isShowing: Boolean
        get() = clock != null

    init {
        // A ConstraintSet needs one
        id = View.generateViewId()
        clipChildren = false
        descendantFocusability = FOCUS_BLOCK_DESCENDANTS
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    /** The widgets would switch the real Wi-Fi or flashlight. What is behind gets the touch. */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean = false

    fun bind(): DisposableHandle = repeatWhenAttached {
        repeatOnLifecycle(Lifecycle.State.STARTED) {
            launch {
                viewModel.previewClockSize.collect {
                    isLargeClock = it == ClockSizeSetting.DYNAMIC
                    clock?.setLargeClock(isLargeClock, animate = false)
                }
            }
            launch {
                viewModel.requestedStyle.collect { style ->
                    clock?.setPreview(style ?: LockscreenPreviewStyle.STORED, tone())
                    widgets?.setPreview(style ?: LockscreenPreviewStyle.STORED)
                    infoWidgets.forEach { it.setPreview(style ?: LockscreenPreviewStyle.STORED) }
                }
            }
            launch { viewModel.showCustomClock.collect { if (it) addViews() else clear() } }
        }
    }

    private fun clear() {
        removeAllViews()
        clock = null
        widgets = null
        infoWidgets = emptyList()
    }

    private fun addViews() {
        if (clock != null) return
        val style = viewModel.requestedStyle.value ?: LockscreenPreviewStyle.STORED
        val inflater = LayoutInflater.from(context)
        val column =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                clipChildren = false
                alpha = dimmedAlpha
            }
        val newClock =
            inflater.inflate(R.layout.keyguard_clock_style, column, false) as ClockStyle
        newClock.scaleX = MAX_LARGE_CLOCK_SCALE
        newClock.scaleY = MAX_LARGE_CLOCK_SCALE
        newClock.setPreview(style, tone())
        newClock.setLargeClock(isLargeClock, animate = false)
        val newWidgets =
            inflater.inflate(R.layout.keyguard_clock_widgets, column, false) as LockScreenWidgets
        newWidgets.setPreview(style)
        val newInfo = inflater.inflate(R.layout.keyguard_info_widgets, column, false)
        infoWidgets =
            (newInfo as ViewGroup).children.filterIsInstance<ProgressImageView>().toList()
        infoWidgets.forEach { it.setPreview(style) }

        column.addView(newClock, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        column.addView(newInfo)
        column.addView(newWidgets, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        clock = newClock
        widgets = newWidgets
        addView(column, columnParams())
    }

    private fun columnParams(): LayoutParams {
        val sides =
            resources.getDimensionPixelSize(R.dimen.notification_side_paddings_single) +
                resources.getDimensionPixelSize(R.dimen.notification_panel_margin_horizontal)
        val params = LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        if (!isFullWidthShade) {
            // The half beside the notifications, which open from the start with separate panels
            params.width = resources.displayMetrics.widthPixels / 2 - sides * 2
            val isAtEnd = readInt("dual_shade", 1) != 0 && readInt("dual_shade_swap_sides", 0) == 0
            params.gravity = if (isAtEnd) Gravity.END else Gravity.START
        }
        params.marginStart = sides
        params.marginEnd = sides
        params.topMargin =
            statusBarHeight() + resources.getDimensionPixelSize(R.dimen.keyguard_clock_top_margin)
        return params
    }

    /** As SystemBarUtilsProxy has it for the status bar of the lock screen. */
    private fun statusBarHeight(): Int {
        val inset = context.display.cutout?.waterfallInsets?.top ?: 0
        return max(
            SystemBarUtils.getStatusBarHeight(context),
            resources.getDimensionPixelSize(R.dimen.status_bar_header_height_keyguard) + inset,
        )
    }

    /** From the colors of the wallpaper in the request, which may not be the one that is set. */
    private fun tone(): ClockTone? =
        wallpaperColors?.let {
            ClockContrast.choose(
                it.allColors,
                it.primaryColor.toArgb(),
                resources.getFloat(R.dimen.lockscreen_behind_scrim_alpha),
            )
        }

    private fun readInt(key: String, default: Int) =
        Settings.Secure.getIntForUser(context.contentResolver, key, default, UserHandle.USER_CURRENT)
}
