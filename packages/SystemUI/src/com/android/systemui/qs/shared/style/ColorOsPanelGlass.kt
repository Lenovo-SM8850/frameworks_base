/*
 * SPDX-FileCopyrightText: Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.shared.style

import android.graphics.Rect
import android.util.ArraySet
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
    private val cards = ArraySet<Card>()

    /** A notification card on the panel. */
    interface Card {
        /**
         * [shown] of the panel is there, and the card is cut off at [clip] in the window, whose
         * corners have the radii [clipTopRadius] and [clipBottomRadius].
         */
        fun onPanelGlassChanged(
            shown: Float,
            clip: Rect?,
            clipTopRadius: Float,
            clipBottomRadius: Float,
        )
    }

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

    /** How much of the panel is there. */
    @JvmStatic
    fun shown(): Float {
        val shown = (visibility() * ShadeLaunchFade.alpha).coerceIn(0f, 1f)
        return if (shown < GLASS_BLUR_MIN_ALPHA) 0f else shown
    }

    /** The blur radius of the panel while [shown] of it is there. */
    @JvmStatic
    fun blurRadius(shown: Float): Int =
        (LiquidGlassTune.f("cos_panel_blur", 250f).toInt() * shown).toInt().coerceAtLeast(1)

    @JvmStatic
    fun addCard(card: Card) {
        cards.add(card)
    }

    @JvmStatic
    fun removeCard(card: Card) {
        cards.remove(card)
    }

    /** Finds out where the stack cuts off a card, null for nowhere. */
    fun interface CardClip {
        fun clipOf(card: Card): Rect?
    }

    /** Called before every frame, as the blur regions of the cards ignore the clip of the stack. */
    @JvmStatic
    fun updateCards(shown: Float, clip: CardClip, clipTopRadius: Float, clipBottomRadius: Float) {
        for (i in cards.indices) {
            val card = cards.valueAt(i)
            card.onPanelGlassChanged(shown, clip.clipOf(card), clipTopRadius, clipBottomRadius)
        }
    }

    /** The glass of a notification card. */
    @JvmStatic
    val cardMaterial: Int
        get() =
            if (panel?.isDark == false) BackgroundBlurDrawable.MATERIAL_TILE_LIGHT
            else BackgroundBlurDrawable.MATERIAL_SHADE_CARD_DARK

    /** The glass of a tile, slider or card of Quick Settings. */
    val tileMaterial: Int
        get() =
            if (panel?.isDark == false) BackgroundBlurDrawable.MATERIAL_TILE_LIGHT
            else BackgroundBlurDrawable.MATERIAL_TILE_DARK
}
