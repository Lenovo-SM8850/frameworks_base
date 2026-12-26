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
class ModularQsClockTest : SysuiTestCase() {

    @Test
    fun onlyTheHeaderClockShows_withTheNotifications() {
        assertThat(headerClockAlpha(0f)).isEqualTo(1f)
        assertThat(panelClockAlpha(0f)).isEqualTo(0f)
    }

    @Test
    fun onlyThePanelClockShows_withQuickSettings() {
        assertThat(headerClockAlpha(1f)).isEqualTo(0f)
        assertThat(panelClockAlpha(1f)).isEqualTo(1f)
    }

    @Test
    fun headerClockIsGone_beforeThePanelClockAppears() {
        listOf(0.25f, 0.5f, 0.75f).forEach { progress ->
            assertThat(minOf(headerClockAlpha(progress), panelClockAlpha(progress))).isEqualTo(0f)
        }
    }

    @Test
    fun overshoot_staysInRange() {
        assertThat(headerClockAlpha(-0.1f)).isEqualTo(1f)
        assertThat(panelClockAlpha(1.1f)).isEqualTo(1f)
    }
}
