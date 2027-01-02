/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.clocks

import android.graphics.Color
import com.android.internal.graphics.ColorUtils
import com.android.internal.graphics.cam.Cam
import com.android.internal.graphics.cam.CamUtils

/**
 * The color of a clock on a wallpaper.
 *
 * @param color the color of the digits
 * @param shadow the color of a soft shadow, or transparent. Only needed where a part of the area
 *   behind the clock has too little contrast to [color].
 */
data class ClockTone(val color: Int, val shadow: Int = Color.TRANSPARENT) {
    companion object {
        /** For a wallpaper that does not tell its colors, such as some live ones. */
        val UNKNOWN = ClockTone(Color.WHITE, ClockContrast.DARK_SHADOW)
    }
}

/** Chooses between light and dark digits, both with a touch of the color of the wallpaper. */
object ClockContrast {
    internal const val DARK_SHADOW = 0x73000000
    internal const val LIGHT_SHADOW = 0x73FFFFFF

    /** What large text needs at least. */
    const val MIN_CONTRAST = 3.0

    /** Below this part of the area with enough contrast, the clock gets a shadow. */
    private const val ENOUGH = .9f

    private const val LIGHT_TONE = 95f
    private const val LIGHT_CHROMA = 12f
    private const val DARK_TONE = 15f
    private const val DARK_CHROMA = 24f
    /** On black these are readable, and light up less than white. */
    private const val MIN_AOD_TONE = 55f
    private const val MAX_AOD_TONE = 80f
    /** Below this the picture is gray, and its hue only noise. */
    private const val GRAY_CHROMA = 6f

    /**
     * @param area the colors behind the clock, with how often each is there
     * @param seed the main color of the picture
     * @param dim how much black lies over the picture, from 0 to 1
     */
    fun choose(area: Map<Int, Int>, seed: Int, dim: Float = 0f): ClockTone {
        val total = area.values.sumOf { it.coerceAtLeast(0).toLong() }
        if (total <= 0L) return ClockTone.UNKNOWN

        val light = tone(seed, LIGHT_TONE, LIGHT_CHROMA)
        val dark = tone(seed, DARK_TONE, DARK_CHROMA)
        var readableLight = 0L
        var readableDark = 0L
        for ((color, count) in area) {
            if (count <= 0) continue
            val behind = dimmed(color, dim)
            if (ColorUtils.calculateContrast(light, behind) >= MIN_CONTRAST) readableLight += count
            if (ColorUtils.calculateContrast(dark, behind) >= MIN_CONTRAST) readableDark += count
        }
        // Light digits as long as they are not worse, as the lock screen had them before
        val isLight = readableLight >= readableDark
        val readable = (if (isLight) readableLight else readableDark) / total.toFloat()
        val shadow =
            when {
                readable >= ENOUGH -> Color.TRANSPARENT
                isLight -> DARK_SHADOW
                else -> LIGHT_SHADOW
            }
        return ClockTone(if (isLight) light else dark, shadow)
    }

    /** The [color] of the lock screen for the black always-on display, where it can be dark. */
    fun onAlwaysOnDisplay(color: Int): Int {
        val opaque = color or Color.BLACK
        val tone = CamUtils.lstarFromInt(opaque).coerceIn(MIN_AOD_TONE, MAX_AOD_TONE)
        return tone(opaque, tone, Float.MAX_VALUE)
    }

    private fun tone(seed: Int, tone: Float, maxChroma: Float): Int {
        val cam = Cam.fromInt(seed or Color.BLACK)
        val chroma = if (cam.chroma < GRAY_CHROMA) 0f else cam.chroma.coerceAtMost(maxChroma)
        return Cam.getInt(cam.hue, chroma, tone)
    }

    private fun dimmed(color: Int, dim: Float): Int {
        val keep = 1f - dim.coerceIn(0f, 1f)
        return Color.rgb(
            (Color.red(color) * keep).toInt(),
            (Color.green(color) * keep).toInt(),
            (Color.blue(color) * keep).toInt(),
        )
    }
}
