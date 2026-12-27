// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.shared.model

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class QsSliderSettingsTest : SysuiTestCase() {
    @Test
    fun defaults_keepTheLayoutOfEveryStyle() {
        ModularQsStyle.entries.forEach { style ->
            val placement = defaultsOf(style).placement(style, collapsed = false)
            assertThat(placement.inGrid).isTrue()
            assertThat(placement.hiddenControls(ringer = true)).isEmpty()
        }
    }

    @Test
    fun never_hidesBothSliders() {
        val placement =
            defaultsOf(ModularQsStyle.COLOR_OS)
                .copy(visibility = BrightnessSliderVisibility.HIDDEN)
                .placement(ModularQsStyle.COLOR_OS, collapsed = false)
        assertThat(placement.hiddenControls(ringer = true))
            .containsExactlyElementsIn(BRIGHTNESS_CONTROL_IDS + VOLUME_CONTROL_IDS)
    }

    @Test
    fun expandedOnly_hasNoSliderInCollapsedPanel() {
        val settings =
            defaultsOf(ModularQsStyle.ONE_UI).copy(visibility = BrightnessSliderVisibility.QS_ONLY)
        val collapsed = settings.placement(ModularQsStyle.ONE_UI, collapsed = true)
        assertThat(collapsed.brightness || collapsed.volume).isFalse()
        assertThat(settings.placement(ModularQsStyle.ONE_UI, collapsed = false).brightness).isTrue()
    }

    @Test
    fun otherPosition_takesSlidersOutOfTheGrid() {
        val placement =
            defaultsOf(ModularQsStyle.HARMONY)
                .copy(position = BrightnessSliderPosition.BOTTOM)
                .placement(ModularQsStyle.HARMONY, collapsed = false)
        assertThat(placement.inGrid).isFalse()
        assertThat(placement.brightness && placement.volume).isTrue()
    }

    private fun defaultsOf(style: ModularQsStyle): QsSliderSettings =
        qsSliderDefaults(style).let { QsSliderSettings(it.visibility, it.mode, it.shape, it.position) }
}
