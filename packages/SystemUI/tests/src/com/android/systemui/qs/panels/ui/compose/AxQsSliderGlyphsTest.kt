// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.ui.compose

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.res.R
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class AxQsSliderGlyphsTest : SysuiTestCase() {

    @Test
    fun level_isThePartOfTheRange() {
        assertThat(sliderGlyphLevel(5f, 0f..20f)).isEqualTo(0.25f)
        assertThat(sliderGlyphLevel(1f, 1f..5f)).isEqualTo(0f)
        assertThat(sliderGlyphLevel(9f, 1f..5f)).isEqualTo(1f)
        assertThat(sliderGlyphLevel(3f, 3f..3f)).isEqualTo(0f)
    }

    @Test
    fun brightnessRays_growWithTheLevel() {
        assertThat(brightnessGlyphRayEnd(0f)).isEqualTo(7.5f)
        assertThat(brightnessGlyphRayEnd(0.5f)).isEqualTo(8.75f)
        assertThat(brightnessGlyphRayEnd(1f)).isEqualTo(10f)
    }

    @Test
    fun automaticBrightness_growsTheDiscAndMovesTheRays() {
        assertThat(brightnessGlyphDisc(0f, 0f)).isEqualTo(3.5f)
        assertThat(brightnessGlyphDisc(1f, 0f)).isEqualTo(4.5f)
        assertThat(brightnessGlyphDisc(0f, 1f)).isEqualTo(6.5f)
        assertThat(brightnessGlyphDisc(1f, 1f)).isEqualTo(6.5f)
        assertThat(brightnessGlyphRayStart(0f)).isEqualTo(7f)
        assertThat(brightnessGlyphRayStart(1f)).isEqualTo(8.25f)
        assertThat(brightnessGlyphRayEnd(0f, 1f)).isEqualTo(8.5f)
        assertThat(brightnessGlyphRayEnd(1f, 1f)).isEqualTo(11f)
    }

    @Test
    fun brightnessSun_turnsOnceOverTheRange() {
        assertThat(brightnessGlyphRotation(0f)).isEqualTo(0f)
        assertThat(brightnessGlyphRotation(0.5f)).isEqualTo(180f)
        assertThat(brightnessGlyphRotation(1f)).isEqualTo(360f)
    }

    @Test
    fun brightnessSun_turnsTheOtherWayInRtl() {
        assertThat(brightnessGlyphRotation(0f, isRtl = true)).isEqualTo(360f)
        assertThat(brightnessGlyphRotation(0.5f, isRtl = true)).isEqualTo(180f)
        assertThat(brightnessGlyphRotation(1f, isRtl = true)).isEqualTo(0f)
    }

    @Test
    fun volume_isMutedAtTheStartOfTheRange() {
        assertThat(volumeGlyphMuted(0f, 0f..15f, R.drawable.ic_music_note)).isTrue()
        assertThat(volumeGlyphMuted(1f, 1f..15f, null)).isTrue()
        assertThat(volumeGlyphMuted(5f, 0f..15f, R.drawable.ic_music_note)).isFalse()
        assertThat(volumeGlyphMuted(5f, 0f..15f, null)).isFalse()
    }

    @Test
    fun volume_isMutedByItsIcon() {
        val muted =
            listOf(
                R.drawable.ic_volume_off,
                R.drawable.ic_volume_media_bt_mute,
                R.drawable.ic_volume_ringer_vibrate,
            )
        for (icon in muted) {
            assertThat(volumeGlyphMuted(5f, 0f..15f, icon)).isTrue()
        }
        assertThat(volumeGlyphMuted(5f, 0f..15f, R.drawable.ic_volume_media_bt)).isFalse()
    }

    @Test
    fun standardWaves_appearOneByOne() {
        val waves = ModularSliderIcons.STANDARD::waves
        assertThat(waves(0.1f)).containsExactly(0f, 0f).inOrder()
        assertThat(waves(0.5f)).containsExactly(1f, 0f).inOrder()
        assertThat(waves(0.9f)).containsExactly(1f, 1f).inOrder()
        assertThat(waves(1f)).containsExactly(1f, 1f).inOrder()
    }

    @Test
    fun colorOsWaves_appearAboveTheirLevels() {
        val waves = ModularSliderIcons.COLOROS::waves
        assertThat(waves(0f)).containsExactly(0f, 0f, 0f).inOrder()
        assertThat(waves(JUST_ABOVE_ZERO)).containsExactly(1f, 0f, 0f).inOrder()
        assertThat(waves(0.25f)).containsExactly(1f, 0f, 0f).inOrder()
        assertThat(waves(0.33f)).containsExactly(1f, 0f, 0f).inOrder()
        assertThat(waves(0.5f)).containsExactly(1f, 1f, 0f).inOrder()
        assertThat(waves(0.66f)).containsExactly(1f, 1f, 0f).inOrder()
        assertThat(waves(1f)).containsExactly(1f, 1f, 1f).inOrder()
    }

    @Test
    fun oneUiWaves_areFaintFirst() {
        val waves = ModularSliderIcons.ONE_UI::waves
        assertThat(waves(0f)).containsExactly(0f, 0f).inOrder()
        assertThat(waves(JUST_ABOVE_ZERO)).containsExactly(0f, 0f).inOrder()
        assertThat(waves(0.25f)).containsExactly(0f, 0f).inOrder()
        assertThat(waves(0.33f)).containsExactly(0.9f, 0.3f).inOrder()
        assertThat(waves(0.5f)).containsExactly(0.9f, 0.3f).inOrder()
        assertThat(waves(0.66f)).containsExactly(0.9f, 0.9f).inOrder()
        assertThat(waves(1f)).containsExactly(0.9f, 0.9f).inOrder()
    }

    @Test
    fun oneUiNote_makesRoomForWaves() {
        val icons = ModularSliderIcons.ONE_UI
        assertThat(icons.noteShift(icons.waves(0.25f))).isEqualTo(0f)
        assertThat(icons.noteShift(icons.waves(0.33f))).isEqualTo(1f)
    }

    @Test
    fun volumeGlyph_followsTheOutputInColorOs() {
        fun glyph(output: ColorOSMediaOutput) =
            ModularSliderIcons.COLOROS.volumeGlyph(R.drawable.ic_music_note, output, false)
        assertThat(glyph(ColorOSMediaOutput.Speaker)).isEqualTo(AxVolumeGlyphShape.SPEAKER)
        assertThat(glyph(ColorOSMediaOutput.Other)).isEqualTo(AxVolumeGlyphShape.SPEAKER)
        assertThat(glyph(ColorOSMediaOutput.Wired)).isEqualTo(AxVolumeGlyphShape.HEADPHONES)
        assertThat(glyph(ColorOSMediaOutput.Bluetooth)).isEqualTo(AxVolumeGlyphShape.BLUETOOTH)
    }

    @Test
    fun volumeGlyph_leavesOtherIconsAlone() {
        val icons = ModularSliderIcons.STANDARD
        fun glyph(icon: Int?) = icons.volumeGlyph(icon, ColorOSMediaOutput.Other, false)
        assertThat(glyph(R.drawable.ic_music_note)).isEqualTo(AxVolumeGlyphShape.NOTE)
        assertThat(glyph(R.drawable.ic_volume_off)).isEqualTo(AxVolumeGlyphShape.NOTE)
        assertThat(glyph(R.drawable.ic_volume_media_bt)).isNull()
        assertThat(glyph(null)).isNull()
    }

    private companion object {
        const val JUST_ABOVE_ZERO = 0.001f
    }
}
