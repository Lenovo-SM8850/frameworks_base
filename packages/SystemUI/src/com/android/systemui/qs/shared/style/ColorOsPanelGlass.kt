/*
 * SPDX-FileCopyrightText: Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.shared.style

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.internal.graphics.drawable.BackgroundBlurDrawable

/**
 * The glass behind the whole ColorOS shade, for the glass that lies on it. That has the radius of
 * the panel at every moment, so that both share one blur pass in SurfaceFlinger.
 */
object ColorOsPanelGlass {
    private var panel by mutableStateOf<Panel?>(null)

    class Panel(val isDark: Boolean, val visibility: () -> Float)

    /** Whether there is a panel, which may be faded out. */
    val isPresent: Boolean
        get() = panel != null

    fun attach(panel: Panel) {
        this.panel = panel
    }

    fun detach(panel: Panel) {
        if (this.panel === panel) this.panel = null
    }

    /** How much of the panel is there, before the fade of an app launch. */
    fun visibility(): Float = panel?.visibility?.invoke() ?: 0f

    /** The glass of a tile, slider or card of Quick Settings. */
    val tileMaterial: Int
        get() =
            if (panel?.isDark == false) BackgroundBlurDrawable.MATERIAL_TILE_LIGHT
            else BackgroundBlurDrawable.MATERIAL_TILE_DARK
}
