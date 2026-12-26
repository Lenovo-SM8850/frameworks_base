// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.ui.compose

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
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
    fun volumeWaves_appearOneByOne() {
        assertThat(volumeGlyphWaves(0.1f)).isEqualTo(0f)
        assertThat(volumeGlyphWaves(0.5f)).isEqualTo(1f)
        assertThat(volumeGlyphWaves(0.9f)).isEqualTo(2f)
        assertThat(volumeGlyphWaves(1f)).isEqualTo(2f)
    }
}
