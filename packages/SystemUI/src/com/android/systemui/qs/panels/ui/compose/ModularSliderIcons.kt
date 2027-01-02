// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.ui.compose

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import com.android.systemui.res.R

/**
 * The icons of the sliders of a style of the modular panel, and how they follow the level, which is
 * 0 at the start of the range and 1 at its end.
 */
enum class ModularSliderIcons {
    /** The rays of the sun grow. A note or a speaker has two waves, or a cross while muted. */
    STANDARD {
        override fun waves(level: Float): List<Float> =
            listOf(1f / 3, 2f / 3).map { if (level >= it) 1f else 0f }
    },
    /** The sun turns. A speaker has three waves, or a slash while muted. */
    COLOROS {
        override val isSunTurning = true
        override val isMuteSlash = true
        override val showsOutput = true
        override val waveStartSize = .6f

        override fun waves(level: Float): List<Float> =
            listOf(0f, .33f, .66f).map { if (level > it) 1f else 0f }

        override fun waveSpec(
            waves: List<Float>,
            appears: Boolean,
            order: Int,
        ): FiniteAnimationSpec<Float> =
            if (appears) tween(durationMillis = 400, delayMillis = order * 200)
            else tween(durationMillis = 300)

        override fun muteSpec(muted: Boolean): FiniteAnimationSpec<Float> =
            tween(durationMillis = 600)

        override fun volumeGlyph(
            @DrawableRes icon: Int?,
            output: ColorOSMediaOutput,
            isDesktop: Boolean,
        ): AxVolumeGlyphShape =
            when {
                output == ColorOSMediaOutput.Wired -> AxVolumeGlyphShape.HEADPHONES
                output == ColorOSMediaOutput.Bluetooth ||
                    icon == R.drawable.ic_volume_media_bt ||
                    icon == R.drawable.ic_volume_media_bt_mute -> AxVolumeGlyphShape.BLUETOOTH
                else -> AxVolumeGlyphShape.SPEAKER
            }
    },
    /** The rays of the sun grow. A note makes room for two waves, or has a slash while muted. */
    ONE_UI {
        override val isMuteSlash = true
        override val waveStartSize = 1f

        override fun waves(level: Float): List<Float> =
            when {
                level <= .25f -> listOf(0f, 0f)
                level <= .5f -> listOf(ONE_UI_WAVE, ONE_UI_FAINT_WAVE)
                else -> listOf(ONE_UI_WAVE, ONE_UI_WAVE)
            }

        override fun noteShift(waves: List<Float>): Float = if (waves.any { it > 0f }) 1f else 0f

        override fun waveSpec(
            waves: List<Float>,
            appears: Boolean,
            order: Int,
        ): FiniteAnimationSpec<Float> =
            tween(
                durationMillis = if (waves.all { it == ONE_UI_WAVE }) 150 else 100,
                easing = LinearEasing,
            )

        override fun shiftSpec(): FiniteAnimationSpec<Float> =
            tween(durationMillis = 200, easing = CubicBezierEasing(.22f, .25f, 0f, 1f))

        override fun muteSpec(muted: Boolean): FiniteAnimationSpec<Float> =
            if (muted) spring(dampingRatio = .58f, stiffness = 300f)
            else tween(durationMillis = 100, easing = LinearEasing)
    },
    /** The rays of the sun grow. A speaker has three waves, or a slash while muted. */
    HYPER_OS {
        override val isMuteSlash = true
        override val showsOutput = true

        override fun waves(level: Float): List<Float> =
            listOf(level > 0f, level >= 1f / 3, level >= 2f / 3).map { if (it) 1f else 0f }

        override fun volumeGlyph(
            @DrawableRes icon: Int?,
            output: ColorOSMediaOutput,
            isDesktop: Boolean,
        ): AxVolumeGlyphShape =
            when {
                output == ColorOSMediaOutput.Wired ||
                    output == ColorOSMediaOutput.Bluetooth ||
                    icon == R.drawable.ic_volume_media_bt ||
                    icon == R.drawable.ic_volume_media_bt_mute -> AxVolumeGlyphShape.HEADPHONES
                else -> AxVolumeGlyphShape.SPEAKER
            }
    };

    /** Whether the sun turns with the level instead of growing its rays. */
    internal open val isSunTurning: Boolean = false

    /** Whether a slash goes through the muted icon, instead of a cross in place of the waves. */
    internal open val isMuteSlash: Boolean = false

    /** Whether headphones and Bluetooth devices have icons of their own. */
    internal open val showsOutput: Boolean = false

    /** The part of its size that a wave appears at. */
    internal open val waveStartSize: Float = .75f

    /** How strong each wave of the volume icon is, from the inner one on. */
    internal abstract fun waves(level: Float): List<Float>

    /** How far the note is moved aside for the waves. */
    internal open fun noteShift(waves: List<Float>): Float = 1f

    /**
     * How a wave gets to its place in [waves]. [order] is its place among those that appear at the
     * same time.
     */
    internal open fun waveSpec(
        waves: List<Float>,
        appears: Boolean,
        order: Int,
    ): FiniteAnimationSpec<Float> = spring()

    internal open fun shiftSpec(): FiniteAnimationSpec<Float> = spring()

    internal open fun muteSpec(muted: Boolean): FiniteAnimationSpec<Float> = spring()

    /** What to draw for the [icon] of the volume slider, null for the icon itself. */
    internal open fun volumeGlyph(
        @DrawableRes icon: Int?,
        output: ColorOSMediaOutput,
        isDesktop: Boolean,
    ): AxVolumeGlyphShape? =
        when (icon) {
            R.drawable.ic_music_note -> AxVolumeGlyphShape.NOTE
            R.drawable.ic_volume_on -> AxVolumeGlyphShape.SPEAKER
            R.drawable.ic_volume_off ->
                if (isDesktop) AxVolumeGlyphShape.SPEAKER else AxVolumeGlyphShape.NOTE
            // Audio sharing has icons of its own.
            else -> null
        }
}

// Parts of the alpha of the note. The waves are fainter than it, but still stand out from the fill.
private const val ONE_UI_WAVE = .9f
private const val ONE_UI_FAINT_WAVE = .3f
