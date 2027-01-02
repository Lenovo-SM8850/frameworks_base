/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.cos

import android.content.Context
import android.content.Intent
import android.graphics.Insets
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageButton
import android.widget.ImageView
import androidx.annotation.ColorRes
import androidx.annotation.LayoutRes
import androidx.compose.runtime.Composable
import com.android.systemui.haptics.slider.compose.ui.SliderHapticsViewModel
import com.android.systemui.volume.dialog.sliders.ui.viewmodel.VolumeDialogOverscrollViewModel
import com.android.systemui.volume.dialog.sliders.ui.viewmodel.VolumeDialogSliderViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow

interface VolumePanelLooks {
    fun current(context: Context): VolumePanelLook?
}

interface VolumePanelLook {
    val streams: Set<Int>

    @get:LayoutRes val cardLayout: Int?

    /** Whether the window of a look without a card is as large as the screen. */
    val fillsScreen: Boolean
        get() = false

    @get:LayoutRes val floatingSliderLayout: Int

    val ringerColors: RingerColors?

    fun CoroutineScope.bindPanel(view: View, host: PanelHost)

    fun onFloatingSliderAdded(container: View) {}

    fun bindCaptionsButton(button: ImageView) {}

    /** Whether the captions button keeps the fill of its background while captions are off. */
    val hasCaptionsOffFill: Boolean
        get() = false

    @ColorRes fun captionsIconColor(isEnabled: Boolean): Int?

    fun bindSettingsButton(button: ImageButton): Boolean = false

    /**
     * Styles the per-app volume button like the look's other buttons. Returns whether the look
     * colors its icon, so the stock color is left off it.
     */
    fun bindAppVolumeButton(button: ImageButton): Boolean = false

    fun settingsIntent(): Intent? = null

    @Composable fun Slider(slider: SliderHost)

    /**
     * Whether dragging past either end of a slider should rubber-band the slider container. Card
     * and pill panels keep their sliders inside a frame, so moving the container breaks the layout.
     */
    val overscrollEnabled: Boolean
        get() = true

    /**
     * How long the panel stays without a touch, in milliseconds, unless the user has set a time.
     * Null for the usual time.
     */
    fun timeoutMillis(isExpanded: Boolean): Int? = null

    /** Places the window of a card. Returns false for the middle of the edge or of the screen. */
    fun placeWindow(window: Window, isExpanded: Boolean, isLeft: Boolean): Boolean = false

    /**
     * Keeps the panel out of the bars and the cutout of the screen. Returns false for the padding
     * and the margins of the stock panel.
     */
    fun applyInsets(insets: Insets): Boolean = false

    /**
     * Draws a panel that is [fraction] of the way in from the edge of the screen. Returns false to
     * only fade a card, and to move any other panel in by its width.
     */
    fun applyShown(view: View, fraction: Float, isLeft: Boolean): Boolean = false

    interface PanelHost {
        val mainSliderContainer: View
        val floatingSlidersContainer: ViewGroup
        val showBlur: Boolean
        val isBlurSupported: StateFlow<Boolean>
        val isExpanded: StateFlow<Boolean>

        fun toggleExpanded()

        /** Closes the panel like a touch outside of it. */
        fun dismiss()

        /** Lets the panel stay for its whole time again. */
        fun resetTimeout()

        fun addTouchableBounds(vararg views: View)
    }

    class SliderHost(
        val viewModel: VolumeDialogSliderViewModel,
        val overscrollViewModel: VolumeDialogOverscrollViewModel,
        val hapticsViewModelFactory: SliderHapticsViewModel.Factory,
        val isExpanded: StateFlow<Boolean>,
    )

    class RingerColors(
        @ColorRes val icon: Int,
        @ColorRes val background: Int,
        @ColorRes val selectedIcon: Int,
        @ColorRes val selectedBackground: Int,
        val hideCard: Boolean,
    )
}
